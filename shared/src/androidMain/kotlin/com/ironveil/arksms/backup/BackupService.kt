package com.ironveil.arksms.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Telephony
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.documentfile.provider.DocumentFile
import com.ironveil.arksms.sms.DefaultSmsApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Calendar
import kotlin.concurrent.thread

/** The one backup or restore job of the app process. The progress screens watch [state]. */
internal object BackupJobs {
    val state = MutableStateFlow<BackupJobState>(BackupJobState.Idle)
    @Volatile var cancelRequested = false

    fun clearFinished() {
        if (state.value !is BackupJobState.Running) state.value = BackupJobState.Idle
    }
}

/** [BackupController] for Android: starts [BackupService] and reads [BackupJobs]. */
internal class AndroidBackupController(private val context: Context) : BackupController {
    override val state: StateFlow<BackupJobState> = BackupJobs.state

    override fun start(folder: String, categories: Set<BackupCategory>) =
        launch(BackupService.ACTION_BACKUP, folder, categories)

    override fun startRestore(file: String, categories: Set<BackupCategory>) =
        launch(BackupService.ACTION_RESTORE, file, categories)

    private fun launch(action: String, location: String, categories: Set<BackupCategory>) {
        if (BackupJobs.state.value is BackupJobState.Running) return
        val intent = Intent(context, BackupService::class.java)
            .setAction(action)
            .putExtra(BackupService.EXTRA_LOCATION, location)
            .putExtra(BackupService.EXTRA_CATEGORIES, categories.map { it.key }.toTypedArray())
        ContextCompat.startForegroundService(context, intent)
    }

    override fun cancel() { BackupJobs.cancelRequested = true }
    override fun clearFinished() = BackupJobs.clearFinished()
}

/**
 * Runs a backup or a restore as a foreground service (type dataSync) with a progress
 * notification, so it keeps going if Andy leaves the app. A backup only reads from the phone;
 * a restore only adds texts that aren't there yet.
 */
class BackupService : Service() {
    companion object {
        const val ACTION_BACKUP = "com.ironveil.arksms.BACKUP"
        const val ACTION_RESTORE = "com.ironveil.arksms.RESTORE"
        const val EXTRA_LOCATION = "location"
        const val EXTRA_CATEGORIES = "categories"
        private const val ACTION_CANCEL = "com.ironveil.arksms.CANCEL_BACKUP"
        private const val CHANNEL_ID = "backup"
        private const val NOTIFICATION_ID = 1
        /** Progress on screen at most ~10 times a second (plan §2), the notification once a second. */
        private const val SCREEN_EVERY_MS = 100L
        private const val NOTIFICATION_EVERY_MS = 1_000L
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            BackupJobs.cancelRequested = true
            return START_NOT_STICKY
        }
        val location = intent?.getStringExtra(EXTRA_LOCATION)
        val kind = if (intent?.action == ACTION_RESTORE) JobKind.RESTORE else JobKind.BACKUP
        if (location == null || BackupJobs.state.value is BackupJobState.Running) {
            if (BackupJobs.state.value !is BackupJobState.Running) stopSelf(startId)
            return START_NOT_STICKY
        }

        createChannel()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(kind, 0, 0),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        )
        BackupJobs.cancelRequested = false
        BackupJobs.state.value = BackupJobState.Running("", TEXTS_ONLY.map { CategoryProgress(it, 0, 0) }, 0, kind)

        thread(name = "ark-${kind.name.lowercase()}") {
            BackupJobs.state.value = try {
                if (kind == JobKind.RESTORE) runRestore(location) else runBackup(location)
            } catch (e: SecurityException) {
                BackupJobState.Failed(
                    if (kind == JobKind.RESTORE) "Android didn't let Ark SMS write texts. Ark SMS must be the default texting app while it restores."
                    else "Ark SMS isn't allowed to read your texts. Allow it in Settings › Apps › Ark SMS › Permissions.",
                    kind
                )
            } catch (e: Exception) {
                BackupJobState.Failed(
                    if (kind == JobKind.RESTORE) "The restore stopped: ${e.message ?: e.javaClass.simpleName}. Texts added before this stay; restoring again adds the rest."
                    else "The backup stopped: ${e.message ?: e.javaClass.simpleName}. Nothing was saved.",
                    kind
                )
            }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    /** Android 15+: a dataSync service that runs past its daily limit must stop. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        BackupJobs.cancelRequested = true
    }

    // ---- Backup ----

    private fun runBackup(folder: String): BackupJobState {
        val started = SystemClock.elapsedRealtime()
        val tree = DocumentFile.fromTreeUri(this, Uri.parse(folder))
        if (tree == null || !tree.exists() || !tree.canWrite()) {
            return BackupJobState.Failed("Ark SMS can't open the backup folder. Tap Backup folder on Home and pick it again.")
        }

        val cursor = SmsReader.query(contentResolver)
            ?: return BackupJobState.Failed("Couldn't read the texts on this phone.")
        cursor.use { c ->
            val total = c.count
            val name = fileNameNow()
            BackupJobs.state.value = running(JobKind.BACKUP, name, 0, total, 0, started)

            val doc = tree.createFile("application/zip", name)
                ?: return BackupJobState.Failed("Couldn't create a file in the backup folder.")
            val fileName = doc.name ?: name
            val runner = BackupRunner(
                openOutput = { contentResolver.openOutputStream(doc.uri, "w") ?: error("can't write the file") },
                deleteOutput = { doc.delete() },
                isCancelled = { BackupJobs.cancelRequested }
            )
            val progress = Throttle(JobKind.BACKUP, fileName, total, started)
            val result = runner.run(manifest(total), SmsReader.iterator(c)) { done -> progress.update(done, 0) }
            return when (result) {
                BackupRunner.Result.Cancelled -> BackupJobState.Cancelled(JobKind.BACKUP)
                is BackupRunner.Result.Completed -> BackupJobState.Done(
                    fileName = fileName,
                    sizeBytes = doc.length(),
                    categories = listOf(CategoryProgress(BackupCategory.SMS, result.smsCount, total)),
                    tookMillis = SystemClock.elapsedRealtime() - started
                )
            }
        }
    }

    // ---- Restore ----

    private fun runRestore(file: String): BackupJobState {
        val started = SystemClock.elapsedRealtime()
        val kind = JobKind.RESTORE
        if (!DefaultSmsApp.isDefault(this)) {
            return BackupJobState.Failed("Ark SMS must be the default texting app to restore texts. Start the restore again and allow it.", kind)
        }
        val uri = Uri.parse(file)
        val fileName = DocumentFile.fromSingleUri(this, uri)?.name ?: "backup"
        val manifest = contentResolver.openInputStream(uri)?.use { readManifest(it) }
            ?: return BackupJobState.Failed("This file isn't an Ark SMS backup, or Ark SMS can't open it.", kind)
        val total = manifest.counts[BackupCategory.SMS.key] ?: 0

        // Every text already on the phone, as small keys (one pass, read only)
        BackupJobs.state.value = running(kind, fileName, 0, total, 0, started)
        val existing = HashSet<Long>()
        contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.BODY),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                if (BackupJobs.cancelRequested) return BackupJobState.Cancelled(kind, listOf(CategoryProgress(BackupCategory.SMS, 0, total)))
                existing += SmsMatching.key(
                    c.getStringOrNull(0), c.getLongOrNull(1), c.getLongOrNull(2)?.toInt(), c.getStringOrNull(3)
                )
            }
        } ?: return BackupJobState.Failed("Couldn't read the texts on this phone.", kind)

        val restorer = SmsRestorer(
            existingKeys = existing,
            insert = { batch ->
                val values = batch.map { r ->
                    ContentValues().apply {
                        SmsMatching.insertValues(r).forEach { (k, v) ->
                            when (v) {
                                is Int -> put(k, v)
                                is Long -> put(k, v)
                                else -> put(k, v.toString())
                            }
                        }
                    }
                }.toTypedArray()
                contentResolver.bulkInsert(Telephony.Sms.CONTENT_URI, values)
            },
            stopReason = {
                when {
                    BackupJobs.cancelRequested -> "cancelled"
                    !DefaultSmsApp.isDefault(this) -> "not default"
                    else -> null
                }
            }
        )
        val progress = Throttle(kind, fileName, total, started)
        val result = contentResolver.openInputStream(uri)?.use { input ->
            readBackupTexts(input) { texts -> restorer.run(texts) { read, skipped -> progress.update(read, skipped) } }
        } ?: return BackupJobState.Failed("Ark SMS can't open this backup file.", kind)

        val categories = listOf(CategoryProgress(BackupCategory.SMS, result.read, maxOf(total, result.read), result.skipped))
        return when (result) {
            is SmsRestorer.Result.Completed -> BackupJobState.Done(
                fileName = fileName,
                sizeBytes = DocumentFile.fromSingleUri(this, uri)?.length() ?: 0,
                categories = categories,
                tookMillis = SystemClock.elapsedRealtime() - started,
                kind = kind
            )
            is SmsRestorer.Result.Stopped ->
                if (result.reason == "cancelled") BackupJobState.Cancelled(kind, categories)
                else BackupJobState.Failed(
                    "Ark SMS stopped being the default texting app, so the restore stopped after adding " +
                        "${formatCount(result.added)} texts. Restoring the same file again adds the rest.",
                    kind
                )
        }
    }

    // ---- Shared ----

    /** Screen updates at most every 100 ms, the notification once a second. */
    private inner class Throttle(val kind: JobKind, val fileName: String, val total: Int, val started: Long) {
        private var lastScreen = 0L
        private var lastNotification = 0L

        fun update(done: Int, skipped: Int) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastScreen >= SCREEN_EVERY_MS || done == total) {
                lastScreen = now
                BackupJobs.state.value = running(kind, fileName, done, total, skipped, started)
            }
            if (now - lastNotification >= NOTIFICATION_EVERY_MS) {
                lastNotification = now
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(kind, done, total))
            }
        }
    }

    private fun running(kind: JobKind, fileName: String, done: Int, total: Int, skipped: Int, started: Long) =
        BackupJobState.Running(
            fileName = fileName,
            categories = listOf(CategoryProgress(BackupCategory.SMS, done, maxOf(total, done), skipped)),
            elapsedMillis = SystemClock.elapsedRealtime() - started,
            kind = kind
        )

    private fun fileNameNow(): String {
        val c = Calendar.getInstance()
        return BackupFormat.fileName(
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
            c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)
        )
    }

    private fun manifest(smsCount: Int): BackupManifest {
        val info = packageManager.getPackageInfo(packageName, 0)
        return BackupManifest(
            appVersion = info.versionName ?: "",
            appVersionCode = PackageInfoCompat.getLongVersionCode(info),
            phoneModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = Build.VERSION.RELEASE ?: "",
            androidSdk = Build.VERSION.SDK_INT,
            createdAt = System.currentTimeMillis(),
            included = TEXTS_ONLY.map { it.key },
            counts = mapOf(BackupCategory.SMS.key to smsCount)
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Backup and restore progress", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun notification(kind: JobKind, done: Int, total: Int) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(if (kind == JobKind.RESTORE) android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_upload)
        .setContentTitle(if (kind == JobKind.RESTORE) "Restoring texts" else "Backing up texts")
        .setContentText(if (total > 0) "${formatCount(done)} of ${formatCount(total)}" else "Getting ready…")
        .setProgress(total, done, total == 0)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(
            packageManager.getLaunchIntentForPackage(packageName)?.let {
                PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
            }
        )
        .addAction(
            0, "Cancel",
            PendingIntent.getService(
                this, 1, Intent(this, BackupService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE
            )
        )
        .build()
}

private fun android.database.Cursor.getStringOrNull(i: Int) = if (isNull(i)) null else getString(i)
private fun android.database.Cursor.getLongOrNull(i: Int) = if (isNull(i)) null else getLong(i)

/** Texts only for now; the other categories come in later versions. */
private val TEXTS_ONLY = listOf(BackupCategory.SMS)

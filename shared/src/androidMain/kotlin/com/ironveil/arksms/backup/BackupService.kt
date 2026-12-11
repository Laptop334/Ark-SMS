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
import android.provider.CallLog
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
 * a restore only adds texts and calls that aren't there yet.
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
        val keys = intent.getStringArrayExtra(EXTRA_CATEGORIES)?.toSet() ?: setOf(BackupCategory.SMS.key)
        val categories = AVAILABLE.filter { it.key in keys }.ifEmpty { listOf(BackupCategory.SMS) }

        createChannel()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(kind, null, 0, 0),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        )
        BackupJobs.cancelRequested = false
        BackupJobs.state.value = BackupJobState.Running("", categories.map { CategoryProgress(it, 0, 0) }, 0, kind)

        thread(name = "ark-${kind.name.lowercase()}") {
            var current: BackupCategory = categories.first()
            BackupJobs.state.value = try {
                if (kind == JobKind.RESTORE) runRestore(location, categories) { current = it }
                else runBackup(location, categories) { current = it }
            } catch (e: SecurityException) {
                BackupJobState.Failed(
                    when {
                        kind == JobKind.BACKUP ->
                            "Ark SMS isn't allowed to read your ${current.items}. Allow it in Settings › Apps › Ark SMS › Permissions."
                        current == BackupCategory.SMS ->
                            "Android didn't let Ark SMS write texts. Ark SMS must be the default texting app while it restores."
                        else ->
                            "Android didn't let Ark SMS add ${current.items}. Allow it in Settings › Apps › Ark SMS › Permissions."
                    },
                    kind
                )
            } catch (e: Exception) {
                BackupJobState.Failed(
                    if (kind == JobKind.RESTORE) "The restore stopped: ${e.message ?: e.javaClass.simpleName}. Items added before this stay; restoring again adds the rest."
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

    private fun runBackup(
        folder: String,
        categories: List<BackupCategory>,
        onCategory: (BackupCategory) -> Unit
    ): BackupJobState {
        val started = SystemClock.elapsedRealtime()
        val tree = DocumentFile.fromTreeUri(this, Uri.parse(folder))
        if (tree == null || !tree.exists() || !tree.canWrite()) {
            return BackupJobState.Failed("Ark SMS can't open the backup folder. Tap Backup folder on Home and pick it again.")
        }

        // Each ticked category's rows, counted before anything is written (counts go in the manifest)
        onCategory(BackupCategory.SMS)
        val smsCursor = if (BackupCategory.SMS in categories) {
            SmsReader.query(contentResolver) ?: return BackupJobState.Failed("Couldn't read the texts on this phone.")
        } else null
        smsCursor.use {
            onCategory(BackupCategory.CALLS)
            val callCursor = if (BackupCategory.CALLS in categories) {
                CallLogReader.query(contentResolver) ?: return BackupJobState.Failed("Couldn't read the call log on this phone.")
            } else null
            callCursor.use {
                val totals = buildMap {
                    smsCursor?.let { put(BackupCategory.SMS, it.count) }
                    callCursor?.let { put(BackupCategory.CALLS, it.count) }
                }
                val name = fileNameNow()
                val progress = Progress(JobKind.BACKUP, name, totals, started)
                progress.publish()

                val doc = tree.createFile("application/zip", name)
                    ?: return BackupJobState.Failed("Couldn't create a file in the backup folder.")
                val fileName = doc.name ?: name
                progress.fileName = fileName
                val runner = BackupRunner(
                    openOutput = { contentResolver.openOutputStream(doc.uri, "w") ?: error("can't write the file") },
                    deleteOutput = { doc.delete() },
                    isCancelled = { BackupJobs.cancelRequested }
                )
                val result = runner.run(
                    manifest(totals),
                    smsCursor?.let { SmsReader.iterator(it) },
                    callCursor?.let { CallLogReader.iterator(it) }
                ) { category, done ->
                    onCategory(category)
                    progress.update(category, done)
                }
                return when (result) {
                    BackupRunner.Result.Cancelled -> BackupJobState.Cancelled(JobKind.BACKUP)
                    is BackupRunner.Result.Completed -> BackupJobState.Done(
                        fileName = fileName,
                        sizeBytes = doc.length(),
                        categories = totals.map { (category, total) ->
                            val done = if (category == BackupCategory.CALLS) result.callCount else result.smsCount
                            CategoryProgress(category, done, maxOf(total, done))
                        },
                        tookMillis = SystemClock.elapsedRealtime() - started
                    )
                }
            }
        }
    }

    // ---- Restore ----

    private fun runRestore(
        file: String,
        chosen: List<BackupCategory>,
        onCategory: (BackupCategory) -> Unit
    ): BackupJobState {
        val started = SystemClock.elapsedRealtime()
        val kind = JobKind.RESTORE
        if (BackupCategory.SMS in chosen && !DefaultSmsApp.isDefault(this)) {
            return BackupJobState.Failed("Ark SMS must be the default texting app to restore texts. Start the restore again and allow it.", kind)
        }
        val uri = Uri.parse(file)
        val fileName = DocumentFile.fromSingleUri(this, uri)?.name ?: "backup"
        val manifest = contentResolver.openInputStream(uri)?.use { readManifest(it) }
            ?: return BackupJobState.Failed("This file isn't an Ark SMS backup, or Ark SMS can't open it.", kind)
        val categories = chosen.filter { it.key in manifest.included || (manifest.counts[it.key] ?: 0) > 0 }
            .ifEmpty { return BackupJobState.Failed("This backup has none of the items you ticked.", kind) }
        val totals = categories.associateWith { manifest.counts[it.key] ?: 0 }
        val progress = Progress(kind, fileName, totals, started)
        progress.publish()

        for (category in categories) {
            onCategory(category)
            val result = when (category) {
                BackupCategory.SMS -> restoreTexts(uri, progress)
                BackupCategory.CALLS -> restoreCalls(uri, progress)
                else -> continue
            } ?: return BackupJobState.Cancelled(kind, progress.categories())
            progress.set(category, result.read, result.skipped, result.notAllowed)
            if (result is Restorer.Result.Stopped) {
                return if (result.reason == "cancelled") BackupJobState.Cancelled(kind, progress.categories())
                else BackupJobState.Failed(
                    "Ark SMS stopped being the default texting app, so the restore stopped after adding " +
                        "${formatCount(result.added)} texts. Restoring the same file again adds the rest.",
                    kind
                )
            }
        }
        return BackupJobState.Done(
            fileName = fileName,
            sizeBytes = DocumentFile.fromSingleUri(this, uri)?.length() ?: 0,
            categories = progress.categories(),
            tookMillis = SystemClock.elapsedRealtime() - started,
            kind = kind
        )
    }

    /** Adds the missing texts. Null if cancelled while reading what's on the phone. */
    private fun restoreTexts(uri: Uri, progress: Progress): Restorer.Result? {
        // Every text already on the phone, as small keys (one pass, read only)
        val existing = HashSet<Long>()
        contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.BODY),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                if (BackupJobs.cancelRequested) return null
                existing += SmsMatching.key(
                    c.getStringOrNull(0), c.getLongOrNull(1), c.getLongOrNull(2)?.toInt(), c.getStringOrNull(3)
                )
            }
        } ?: error("couldn't read the texts on this phone")

        val restorer = smsRestorer(
            existingKeys = existing,
            insert = { batch ->
                contentResolver.bulkInsert(Telephony.Sms.CONTENT_URI, batch.map { contentValues(SmsMatching.insertValues(it)) }.toTypedArray())
            },
            stopReason = {
                when {
                    BackupJobs.cancelRequested -> "cancelled"
                    !DefaultSmsApp.isDefault(this) -> "not default"
                    else -> null
                }
            }
        )
        return contentResolver.openInputStream(uri)?.use { input ->
            readBackupTexts(input) { texts ->
                restorer.run(texts) { read, skipped, notAllowed -> progress.update(BackupCategory.SMS, read, skipped, notAllowed) }
            }
        } ?: error("Ark SMS can't open this backup file")
    }

    /** Adds the missing calls. Null if cancelled while reading what's on the phone. */
    private fun restoreCalls(uri: Uri, progress: Progress): Restorer.Result? {
        val existing = HashSet<Long>()
        // The call log's columns on this phone: a backup from a newer Android may carry columns
        // this one doesn't have, and Android refuses a call with an unknown column.
        val columns: Set<String>
        contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                if (BackupJobs.cancelRequested) return null
                existing += CallMatching.key(c.getStringOrNull(0), c.getLongOrNull(1), c.getLongOrNull(2), c.getLongOrNull(3)?.toInt())
            }
        } ?: error("couldn't read the call log on this phone")
        columns = contentResolver.query(CallLog.Calls.CONTENT_URI, null, "0", null, null)
            ?.use { it.columnNames.toSet() } ?: emptySet()

        val restorer = callRestorer(
            existingKeys = existing,
            insert = { batch ->
                val values = batch.map { call ->
                    contentValues(CallMatching.insertValues(call).filterKeys { columns.isEmpty() || it in columns })
                }.toTypedArray()
                contentResolver.bulkInsert(CallLog.Calls.CONTENT_URI, values)
            },
            stopReason = { if (BackupJobs.cancelRequested) "cancelled" else null }
        )
        return contentResolver.openInputStream(uri)?.use { input ->
            readBackupCalls(input) { calls ->
                restorer.run(calls) { read, skipped, notAllowed -> progress.update(BackupCategory.CALLS, read, skipped, notAllowed) }
            }
        } ?: error("Ark SMS can't open this backup file")
    }

    private fun contentValues(map: Map<String, Any>) = ContentValues().apply {
        map.forEach { (k, v) ->
            when (v) {
                is Int -> put(k, v)
                is Long -> put(k, v)
                else -> put(k, v.toString())
            }
        }
    }

    // ---- Shared ----

    /**
     * Progress of every category in the job. Screen updates at most every 100 ms, the
     * notification once a second.
     */
    private inner class Progress(
        val kind: JobKind,
        var fileName: String,
        totals: Map<BackupCategory, Int>,
        val started: Long
    ) {
        private val rows = LinkedHashMap<BackupCategory, CategoryProgress>().apply {
            totals.forEach { (c, t) -> put(c, CategoryProgress(c, 0, t)) }
        }
        private var lastScreen = 0L
        private var lastNotification = 0L

        fun categories(): List<CategoryProgress> = rows.values.toList()

        fun set(category: BackupCategory, done: Int, skipped: Int = 0, notAllowed: Int = 0) {
            val old = rows[category] ?: return
            rows[category] = CategoryProgress(category, done, maxOf(old.total, done), skipped, notAllowed)
        }

        fun publish() {
            BackupJobs.state.value = BackupJobState.Running(
                fileName = fileName,
                categories = categories(),
                elapsedMillis = SystemClock.elapsedRealtime() - started,
                kind = kind
            )
        }

        fun update(category: BackupCategory, done: Int, skipped: Int = 0, notAllowed: Int = 0) {
            set(category, done, skipped, notAllowed)
            val now = SystemClock.elapsedRealtime()
            val total = rows[category]?.total ?: 0
            if (now - lastScreen >= SCREEN_EVERY_MS || done == total) {
                lastScreen = now
                publish()
            }
            if (now - lastNotification >= NOTIFICATION_EVERY_MS) {
                lastNotification = now
                getSystemService(NotificationManager::class.java).notify(
                    NOTIFICATION_ID,
                    notification(kind, category, rows.values.sumOf { it.done }, rows.values.sumOf { it.total })
                )
            }
        }
    }

    private fun fileNameNow(): String {
        val c = Calendar.getInstance()
        return BackupFormat.fileName(
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
            c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)
        )
    }

    private fun manifest(counts: Map<BackupCategory, Int>): BackupManifest {
        val info = packageManager.getPackageInfo(packageName, 0)
        return BackupManifest(
            appVersion = info.versionName ?: "",
            appVersionCode = PackageInfoCompat.getLongVersionCode(info),
            phoneModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = Build.VERSION.RELEASE ?: "",
            androidSdk = Build.VERSION.SDK_INT,
            createdAt = System.currentTimeMillis(),
            included = counts.keys.map { it.key },
            counts = counts.mapKeys { it.key.key }
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Backup and restore progress", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun notification(kind: JobKind, category: BackupCategory?, done: Int, total: Int) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(if (kind == JobKind.RESTORE) android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_upload)
        .setContentTitle(
            (if (kind == JobKind.RESTORE) "Restoring" else "Backing up") + (category?.let { " ${it.items}" } ?: "")
        )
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

/** The categories built so far, in the order they're backed up and restored. */
private val AVAILABLE = BackupCategory.entries.filter { it.availableNow }

package com.ironveil.arksms.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Calendar
import kotlin.concurrent.thread

/** The one backup job of the app process. The progress screen watches [state]. */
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

    override fun start(folder: String, categories: Set<BackupCategory>) {
        if (BackupJobs.state.value is BackupJobState.Running) return
        val intent = Intent(context, BackupService::class.java)
            .putExtra(BackupService.EXTRA_FOLDER, folder)
            .putExtra(BackupService.EXTRA_CATEGORIES, categories.map { it.key }.toTypedArray())
        ContextCompat.startForegroundService(context, intent)
    }

    override fun cancel() { BackupJobs.cancelRequested = true }
    override fun clearFinished() = BackupJobs.clearFinished()
}

/**
 * Runs a backup as a foreground service (type dataSync) with a progress notification, so it
 * keeps going if Andy leaves the app. Only reads from the phone.
 */
class BackupService : Service() {
    companion object {
        const val EXTRA_FOLDER = "folder"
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
        val folder = intent?.getStringExtra(EXTRA_FOLDER)
        if (folder == null || BackupJobs.state.value is BackupJobState.Running) {
            if (BackupJobs.state.value !is BackupJobState.Running) stopSelf(startId)
            return START_NOT_STICKY
        }

        createChannel()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(0, 0),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        )
        BackupJobs.cancelRequested = false
        val categories = SMS_ONLY
        BackupJobs.state.value = BackupJobState.Running("", categories.map { CategoryProgress(it, 0, 0) }, 0)

        thread(name = "ark-backup") {
            BackupJobs.state.value = try {
                runBackup(folder)
            } catch (e: SecurityException) {
                BackupJobState.Failed("Ark SMS isn't allowed to read your texts. Allow it in Settings › Apps › Ark SMS › Permissions.")
            } catch (e: Exception) {
                BackupJobState.Failed("The backup stopped: ${e.message ?: e.javaClass.simpleName}. Nothing was saved.")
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
            BackupJobs.state.value = running(name, 0, total, started)

            val doc = tree.createFile("application/zip", name)
                ?: return BackupJobState.Failed("Couldn't create a file in the backup folder.")
            val fileName = doc.name ?: name
            val runner = BackupRunner(
                openOutput = { contentResolver.openOutputStream(doc.uri, "w") ?: error("can't write the file") },
                deleteOutput = { doc.delete() },
                isCancelled = { BackupJobs.cancelRequested }
            )
            var lastScreen = 0L
            var lastNotification = 0L
            val result = runner.run(manifest(total), SmsReader.iterator(c)) { done ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastScreen >= SCREEN_EVERY_MS || done == total) {
                    lastScreen = now
                    BackupJobs.state.value = running(fileName, done, total, started)
                }
                if (now - lastNotification >= NOTIFICATION_EVERY_MS) {
                    lastNotification = now
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, notification(done, total))
                }
            }
            return when (result) {
                BackupRunner.Result.Cancelled -> BackupJobState.Cancelled
                is BackupRunner.Result.Completed -> BackupJobState.Done(
                    fileName = fileName,
                    sizeBytes = doc.length(),
                    categories = listOf(CategoryProgress(BackupCategory.SMS, result.smsCount, total)),
                    tookMillis = SystemClock.elapsedRealtime() - started
                )
            }
        }
    }

    private fun running(fileName: String, done: Int, total: Int, started: Long) = BackupJobState.Running(
        fileName = fileName,
        categories = listOf(CategoryProgress(BackupCategory.SMS, done, total)),
        elapsedMillis = SystemClock.elapsedRealtime() - started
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
            included = SMS_ONLY.map { it.key },
            counts = mapOf(BackupCategory.SMS.key to smsCount)
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Backup progress", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun notification(done: Int, total: Int) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_upload)
        .setContentTitle("Backing up texts")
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

/** Phase 2 backs up texts only; the other categories come in later versions. */
private val SMS_ONLY = listOf(BackupCategory.SMS)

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
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.provider.BlockedNumberContract
import android.provider.CallLog
import android.provider.ContactsContract
import java.util.Base64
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

    override fun startRestore(file: String, categories: Set<BackupCategory>, contactAccount: ContactAccount?) =
        launch(BackupService.ACTION_RESTORE, file, categories, contactAccount)

    private fun launch(action: String, location: String, categories: Set<BackupCategory>, account: ContactAccount? = null) {
        if (BackupJobs.state.value is BackupJobState.Running) return
        val intent = Intent(context, BackupService::class.java)
            .setAction(action)
            .putExtra(BackupService.EXTRA_LOCATION, location)
            .putExtra(BackupService.EXTRA_CATEGORIES, categories.map { it.key }.toTypedArray())
            .putExtra(BackupService.EXTRA_ACCOUNT_TYPE, account?.type)
            .putExtra(BackupService.EXTRA_ACCOUNT_NAME, account?.name)
        ContextCompat.startForegroundService(context, intent)
    }

    override fun cancel() { BackupJobs.cancelRequested = true }
    override fun clearFinished() = BackupJobs.clearFinished()
}

/**
 * Runs a backup or a restore as a foreground service (type dataSync) with a progress
 * notification, so it keeps going if Andy leaves the app. A backup only reads from the phone;
 * a restore only adds texts, calls and contacts that aren't there yet.
 */
class BackupService : Service() {
    companion object {
        const val ACTION_BACKUP = "com.ironveil.arksms.BACKUP"
        const val ACTION_RESTORE = "com.ironveil.arksms.RESTORE"
        const val EXTRA_LOCATION = "location"
        const val EXTRA_CATEGORIES = "categories"
        const val EXTRA_ACCOUNT_TYPE = "account_type"
        const val EXTRA_ACCOUNT_NAME = "account_name"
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
        val accountType = intent.getStringExtra(EXTRA_ACCOUNT_TYPE)
        val accountName = intent.getStringExtra(EXTRA_ACCOUNT_NAME)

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
                if (kind == JobKind.RESTORE) runRestore(location, categories, accountType, accountName) { current = it }
                else runBackup(location, categories) { current = it }
            } catch (e: SecurityException) {
                BackupJobState.Failed(
                    when {
                        kind == JobKind.BACKUP && current == BackupCategory.BLOCKED ->
                            "Android didn't let Ark SMS read your blocked numbers. Ark SMS must be the default texting app while it backs them up."
                        kind == JobKind.BACKUP ->
                            "Ark SMS isn't allowed to read your ${current.items}. Allow it in Settings › Apps › Ark SMS › Permissions."
                        current == BackupCategory.SMS ->
                            "Android didn't let Ark SMS write texts. Ark SMS must be the default texting app while it restores."
                        current == BackupCategory.MMS ->
                            "Android didn't let Ark SMS write picture messages. Ark SMS must be the default texting app while it restores."
                        current == BackupCategory.BLOCKED ->
                            "Android didn't let Ark SMS add blocked numbers. Ark SMS must be the default texting app while it restores."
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

        // Each ticked category's rows, counted before anything is written (counts go in the manifest).
        // Everything opened here is closed at the end, whatever happens.
        val open = ArrayList<AutoCloseable>()
        try {
            onCategory(BackupCategory.SMS)
            val smsCursor = if (BackupCategory.SMS in categories) {
                (SmsReader.query(contentResolver) ?: return BackupJobState.Failed("Couldn't read the texts on this phone."))
                    .also { open += it }
            } else null
            onCategory(BackupCategory.MMS)
            val mms = if (BackupCategory.MMS in categories) {
                MmsReader(contentResolver).also {
                    open += it
                    if (!it.ok) return BackupJobState.Failed("Couldn't read the picture messages on this phone.")
                }
            } else null
            onCategory(BackupCategory.CALLS)
            val callCursor = if (BackupCategory.CALLS in categories) {
                (CallLogReader.query(contentResolver) ?: return BackupJobState.Failed("Couldn't read the call log on this phone."))
                    .also { open += it }
            } else null
            onCategory(BackupCategory.CONTACTS)
            val contacts = if (BackupCategory.CONTACTS in categories) {
                ContactsReader(contentResolver).also {
                    open += it
                    if (!it.ok) return BackupJobState.Failed("Couldn't read the contacts on this phone.")
                }
            } else null
            onCategory(BackupCategory.BLOCKED)
            val blockedCursor = if (BackupCategory.BLOCKED in categories) {
                if (!DefaultSmsApp.isDefault(this)) {
                    return BackupJobState.Failed("Ark SMS must be the default texting app to back up blocked numbers. Start the backup again and allow it, or untick Blocked numbers.")
                }
                (BlockedReader.query(contentResolver) ?: return BackupJobState.Failed("Couldn't read the blocked numbers on this phone."))
                    .also { open += it }
            } else null

            val totals = buildMap {
                smsCursor?.let { put(BackupCategory.SMS, it.count) }
                mms?.let { put(BackupCategory.MMS, it.count) }
                callCursor?.let { put(BackupCategory.CALLS, it.count) }
                contacts?.let { put(BackupCategory.CONTACTS, it.count) }
                blockedCursor?.let { put(BackupCategory.BLOCKED, it.count) }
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
            val sections = buildList {
                smsCursor?.let {
                    add(BackupRunner.Section(BackupFormat.SMS_ENTRY, BackupCategory.SMS, SmsReader.iterator(it).asSequence().map(BackupFormat::encodeSms).iterator()))
                }
                mms?.let { reader ->
                    // The messages first, then their pictures and videos in the same order
                    add(BackupRunner.Section(
                        BackupFormat.MMS_ENTRY, BackupCategory.MMS,
                        reader.iterator().asSequence().map(BackupFormat::encodeMms).iterator(),
                        files = { reader.files.asSequence().map { group -> group.map { f -> BackupRunner.FileEntry(f.entry, f::open) } }.iterator() }
                    ))
                }
                callCursor?.let {
                    add(BackupRunner.Section(BackupFormat.CALLS_ENTRY, BackupCategory.CALLS, CallLogReader.iterator(it).asSequence().map(BackupFormat::encodeCall).iterator()))
                }
                contacts?.let {
                    add(BackupRunner.Section(BackupFormat.CONTACTS_ENTRY, BackupCategory.CONTACTS, it.iterator().asSequence().map(BackupFormat::encodeContact).iterator()))
                    add(BackupRunner.Section(BackupFormat.CONTACTS_VCF_ENTRY, BackupCategory.CONTACTS, ContactsReader.vCards(contentResolver), counts = false, separator = ""))
                }
                blockedCursor?.let {
                    add(BackupRunner.Section(BackupFormat.BLOCKED_ENTRY, BackupCategory.BLOCKED, BlockedReader.iterator(it).asSequence().map(BackupFormat::encodeBlocked).iterator()))
                }
            }
            val result = runner.run(manifest(totals), sections) { category, done ->
                onCategory(category)
                progress.update(category, done)
            }
            return when (result) {
                BackupRunner.Result.Cancelled -> BackupJobState.Cancelled(JobKind.BACKUP)
                is BackupRunner.Result.Completed -> BackupJobState.Done(
                    fileName = fileName,
                    sizeBytes = doc.length(),
                    categories = totals.map { (category, total) ->
                        val done = when (category) {
                            BackupCategory.CALLS -> result.callCount
                            BackupCategory.CONTACTS -> result.contactCount
                            BackupCategory.BLOCKED -> result.blockedCount
                            BackupCategory.MMS -> result.mmsCount
                            else -> result.smsCount
                        }
                        CategoryProgress(category, done, maxOf(total, done), files = if (category == BackupCategory.MMS) result.mmsFileCount else 0)
                    },
                    tookMillis = SystemClock.elapsedRealtime() - started
                )
            }
        } finally {
            open.forEach { runCatching { it.close() } }
        }
    }

    // ---- Restore ----

    private fun runRestore(
        file: String,
        chosen: List<BackupCategory>,
        accountType: String?,
        accountName: String?,
        onCategory: (BackupCategory) -> Unit
    ): BackupJobState {
        val started = SystemClock.elapsedRealtime()
        val kind = JobKind.RESTORE
        if ((BackupCategory.SMS in chosen || BackupCategory.MMS in chosen || BackupCategory.BLOCKED in chosen) && !DefaultSmsApp.isDefault(this)) {
            return BackupJobState.Failed("Ark SMS must be the default texting app to restore texts, picture messages and blocked numbers. Start the restore again and allow it.", kind)
        }
        val uri = Uri.parse(file)
        val fileName = DocumentFile.fromSingleUri(this, uri)?.name ?: "backup"
        val manifest = contentResolver.openInputStream(uri)?.use { readManifest(it) }
            ?: return BackupJobState.Failed("This file isn't an Ark SMS backup, or Ark SMS can't open it.", kind)
        // Contacts first, so restored texts and calls show names straight away; blocked numbers
        // before texts and calls
        val categories = chosen.filter { it.key in manifest.included || (manifest.counts[it.key] ?: 0) > 0 }
            .sortedBy { RESTORE_ORDER.indexOf(it) }
            .ifEmpty { return BackupJobState.Failed("This backup has none of the items you ticked.", kind) }
        val totals = categories.associateWith { manifest.counts[it.key] ?: 0 }
        val progress = Progress(kind, fileName, totals, started)
        progress.publish()

        for (category in categories) {
            onCategory(category)
            val result = when (category) {
                BackupCategory.SMS -> restoreTexts(uri, progress)
                BackupCategory.CALLS -> restoreCalls(uri, progress)
                BackupCategory.CONTACTS -> restoreContacts(uri, progress, accountType, accountName)
                BackupCategory.BLOCKED -> restoreBlocked(uri, progress)
                BackupCategory.MMS -> restoreMms(uri, progress)
            } ?: return BackupJobState.Cancelled(kind, progress.categories())
            progress.set(category, result.read, result.skipped, result.notAllowed)
            if (result is Restorer.Result.Stopped) {
                return if (result.reason == "cancelled") BackupJobState.Cancelled(kind, progress.categories())
                else BackupJobState.Failed(
                    "Ark SMS stopped being the default texting app, so the restore stopped after adding " +
                        "${formatCount(result.added)} ${category.items}. Restoring the same file again adds the rest.",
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

    /** Adds the missing picture messages. Null if cancelled while reading what's on the phone. */
    private fun restoreMms(uri: Uri, progress: Progress): Restorer.Result? {
        // Every picture message already on the phone, as small keys (read only). Text and
        // attachment kinds come from one pass over all parts; addresses one message at a time.
        val texts = HashMap<Long, MutableList<MmsPartRecord>>()
        contentResolver.query(Uri.parse("content://mms/part"), arrayOf("mid", "ct", "text"), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (BackupJobs.cancelRequested) return null
                val mid = c.getLongOrNull(0) ?: continue
                val ct = c.getStringOrNull(1)
                val text = if (ct.equals("text/plain", ignoreCase = true)) c.getStringOrNull(2) else null
                texts.getOrPut(mid) { ArrayList(2) } += MmsPartRecord(contentType = ct, text = text)
            }
        } ?: error("couldn't read the picture messages on this phone")
        val existing = HashSet<Long>()
        contentResolver.query(Telephony.Mms.CONTENT_URI, arrayOf("_id", "msg_box", "date"), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (BackupJobs.cancelRequested) return null
                val id = c.getLong(0)
                val addresses = contentResolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address"), null, null, null)
                    ?.use { a -> buildList { while (a.moveToNext()) add(a.getStringOrNull(0)) } } ?: emptyList()
                val parts = texts.remove(id) ?: emptyList<MmsPartRecord>()
                existing += MmsMatching.key(
                    c.getLongOrNull(1)?.toInt(), c.getLongOrNull(2), addresses,
                    MmsMatching.text(parts), MmsMatching.attachmentKinds(parts)
                )
            }
        } ?: error("couldn't read the picture messages on this phone")
        texts.clear()
        val columns = contentResolver.query(Telephony.Mms.CONTENT_URI, null, "0", null, null)?.use { it.columnNames.toSet() } ?: emptySet()

        var files = 0
        val result = contentResolver.openInputStream(uri)?.use { second ->
            BackupFileReader(second).use { attachments ->
                val restorer = mmsRestorer(
                    existingKeys = existing,
                    insert = { batch -> batch.forEach { files += insertMms(it, columns, attachments) } },
                    stopReason = {
                        when {
                            BackupJobs.cancelRequested -> "cancelled"
                            !DefaultSmsApp.isDefault(this) -> "not default"
                            else -> null
                        }
                    }
                )
                contentResolver.openInputStream(uri)?.use { input ->
                    readBackupMms(input) { messages ->
                        restorer.run(messages) { read, skipped, notAllowed -> progress.update(BackupCategory.MMS, read, skipped, notAllowed) }
                    }
                }
            }
        } ?: error("Ark SMS can't open this backup file")
        progress.setFiles(BackupCategory.MMS, files)
        return result
    }

    /**
     * Writes one picture message: the message, its addresses, then its parts with their bytes
     * from [attachments]. If Android refuses part of it, the half-written message Ark SMS just
     * added is taken out again, so no broken message is left; returns the attachments added.
     */
    private fun insertMms(m: MmsRecord, columns: Set<String>, attachments: BackupFileReader): Int {
        val threadId = Telephony.Threads.getOrCreateThreadId(this, MmsMatching.conversationMembers(m).toSet())
        val values = contentValues(MmsMatching.insertValues(m).filterKeys { columns.isEmpty() || it in columns }).apply {
            put(Telephony.Mms.THREAD_ID, threadId)
        }
        val uri = contentResolver.insert(Telephony.Mms.CONTENT_URI, values) ?: error("the message store refused a picture message")
        try {
            val id = uri.lastPathSegment ?: error("no id for a picture message")
            for (a in m.addr) {
                contentResolver.insert(Uri.parse("content://mms/$id/addr"), ContentValues().apply {
                    put("address", a.address ?: "")
                    put("type", a.type ?: MmsMatching.ADDR_TO)
                    put("charset", a.charset ?: 106)
                })
            }
            var files = 0
            for (p in m.parts) {
                val partUri = contentResolver.insert(Uri.parse("content://mms/$id/part"), contentValues(MmsMatching.partValues(p)))
                    ?: error("the message store refused part of a picture message")
                val file = p.file ?: continue
                val copied = attachments.copy(file) {
                    contentResolver.openOutputStream(partUri) ?: error("couldn't write part of a picture message")
                }
                if (copied) files++
            }
            return files
        } catch (e: Exception) {
            runCatching { contentResolver.delete(uri, null, null) }
            throw e
        }
    }

    /** Adds the numbers that aren't blocked yet. Null if cancelled while reading the phone's. */
    private fun restoreBlocked(uri: Uri, progress: Progress): Restorer.Result? {
        val existing = HashSet<Long>()
        (BlockedReader.query(contentResolver) ?: error("couldn't read the blocked numbers on this phone")).use { c ->
            BlockedReader.iterator(c).forEach {
                if (BackupJobs.cancelRequested) return null
                existing += BlockedMatching.keys(it)
            }
        }
        val restorer = blockedRestorer(
            existingKeys = existing,
            insert = { batch ->
                val values = batch.map { b ->
                    ContentValues().apply {
                        put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, b.originalNumber)
                        b.e164Number?.let { put(BlockedNumberContract.BlockedNumbers.COLUMN_E164_NUMBER, it) }
                    }
                }.toTypedArray()
                contentResolver.bulkInsert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, values)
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
            readBackupBlocked(input) { numbers ->
                restorer.run(numbers) { read, skipped, notAllowed -> progress.update(BackupCategory.BLOCKED, read, skipped, notAllowed) }
            }
        } ?: error("Ark SMS can't open this backup file")
    }

    /** Adds the missing contacts into the chosen account. Null if cancelled while reading the phone's. */
    private fun restoreContacts(uri: Uri, progress: Progress, accountType: String?, accountName: String?): Restorer.Result? {
        // Every contact already on the phone: its name alone, and name + each number or email
        val existing = HashSet<Long>()
        contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1, ContactsContract.Data.DISPLAY_NAME),
            "${ContactsContract.Data.MIMETYPE} IN (?, ?, ?)",
            arrayOf(ContactMatching.NAME, ContactMatching.PHONE, ContactMatching.EMAIL),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                if (BackupJobs.cancelRequested) return null
                val name = c.getStringOrNull(2)
                existing += ContactMatching.nameKey(name)
                when (c.getStringOrNull(0)) {
                    ContactMatching.PHONE -> existing += ContactMatching.phoneKey(name, c.getStringOrNull(1))
                    ContactMatching.EMAIL -> existing += ContactMatching.emailKey(name, c.getStringOrNull(1))
                }
            }
        } ?: error("couldn't read the contacts on this phone")

        val restorer = contactRestorer(
            existingKeys = existing,
            insert = { batch -> insertContacts(batch, accountType, accountName) },
            stopReason = { if (BackupJobs.cancelRequested) "cancelled" else null }
        )
        return contentResolver.openInputStream(uri)?.use { input ->
            readBackupContacts(input) { contacts ->
                restorer.run(contacts) { read, skipped, notAllowed -> progress.update(BackupCategory.CONTACTS, read, skipped, notAllowed) }
            }
        } ?: error("Ark SMS can't open this backup file")
    }

    /**
     * Writes a batch of contacts: one new raw contact each in the chosen account, with its
     * details. Photos go in one by one afterwards (they can be large).
     */
    private fun insertContacts(batch: List<ContactRecord>, accountType: String?, accountName: String?) {
        val ops = ArrayList<ContentProviderOperation>()
        val photos = ArrayList<Pair<Int, ContactData>>() // (index of the raw contact's op, photo)
        for (contact in batch) {
            val rawIndex = ops.size
            ops += ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, accountType)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, accountName)
                .apply {
                    contact.starred?.let { withValue(ContactsContract.RawContacts.STARRED, it) }
                    contact.customRingtone?.let { withValue(ContactsContract.RawContacts.CUSTOM_RINGTONE, it) }
                    contact.sendToVoicemail?.let { withValue(ContactsContract.RawContacts.SEND_TO_VOICEMAIL, it) }
                }
                .withYieldAllowed(true)
                .build()
            for (row in contact.data) {
                if (row.data15Base64 != null) {
                    photos += rawIndex to row
                    continue
                }
                ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIndex)
                    .withValue(ContactsContract.Data.MIMETYPE, row.mimetype)
                    .apply {
                        row.isPrimary?.let { withValue(ContactsContract.Data.IS_PRIMARY, it) }
                        row.isSuperPrimary?.let { withValue(ContactsContract.Data.IS_SUPER_PRIMARY, it) }
                        row.dataColumns().forEach { (k, v) -> withValue(k, v) }
                    }
                    .build()
            }
        }
        val results = contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
        for ((rawIndex, photo) in photos) {
            val rawId = results.getOrNull(rawIndex)?.uri?.let { ContentUris.parseId(it) } ?: continue
            // A photo Android can't take (too big, broken) is left out; the contact still goes in
            runCatching {
                contentResolver.insert(ContactsContract.Data.CONTENT_URI, ContentValues().apply {
                    put(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                    put(ContactsContract.Data.MIMETYPE, ContactMatching.PHOTO)
                    put(ContactsContract.Data.IS_SUPER_PRIMARY, 1)
                    put(ContactsContract.CommonDataKinds.Photo.PHOTO, Base64.getDecoder().decode(photo.data15Base64))
                })
            }
        }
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
            rows[category] = CategoryProgress(category, done, maxOf(old.total, done), skipped, notAllowed, old.files)
        }

        fun setFiles(category: BackupCategory, files: Int) {
            val old = rows[category] ?: return
            rows[category] = old.copy(files = files)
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

/** The categories built so far, in the order they're backed up. */
private val AVAILABLE = BackupCategory.entries.filter { it.availableNow }

/** The order a restore goes in. */
private val RESTORE_ORDER = listOf(
    BackupCategory.CONTACTS, BackupCategory.BLOCKED, BackupCategory.SMS, BackupCategory.MMS, BackupCategory.CALLS
)

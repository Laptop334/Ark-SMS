package com.ironveil.arksms.backup

import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream

/**
 * Adds the items from a backup that aren't on the phone yet ("skip what's there"): texts or
 * calls. Plain Java, no Android classes, so the unit tests run it against a fake store.
 *
 * Never deletes or edits anything: the only thing it does to the phone is [insert].
 *
 * @param existingKeys keys of every item already on the phone. Items added here are added to
 *   it too, so the same item twice in one file is written once.
 * @param keys an item's keys: it's already on the phone if any of them is in [existingKeys]
 *   (texts and calls have one; a contact has one per number or email).
 * @param rememberKeys the keys an added item puts into [existingKeys].
 * @param prepare turns a backed-up item into what is written back, or null if Android won't let
 *   Ark SMS add it (counted as not allowed).
 * @param insert writes a batch of prepared items.
 * @param stopReason checked between batches: non-null stops the restore (Cancel, or Ark SMS is
 *   no longer the default texting app).
 */
class Restorer<T>(
    private val existingKeys: MutableSet<Long>,
    private val keys: (T) -> List<Long>,
    private val rememberKeys: (T) -> List<Long> = keys,
    private val prepare: (T) -> T?,
    private val insert: (List<T>) -> Unit,
    private val stopReason: () -> String?,
    private val batchSize: Int = 100
) {
    sealed interface Result {
        val read: Int
        val skipped: Int
        val notAllowed: Int
        val added get() = read - skipped - notAllowed

        data class Completed(
            override val read: Int,
            override val skipped: Int,
            override val notAllowed: Int = 0
        ) : Result

        data class Stopped(
            val reason: String,
            override val read: Int,
            override val skipped: Int,
            override val notAllowed: Int = 0
        ) : Result
    }

    /** [onProgress] gets (items read, items skipped, items not allowed) after each one. */
    fun run(items: Iterator<T>, onProgress: (Int, Int, Int) -> Unit): Result {
        var read = 0
        var skipped = 0
        var notAllowed = 0
        val batch = ArrayList<T>(batchSize)

        fun flush(): String? {
            stopReason()?.let { return it }
            if (batch.isNotEmpty()) {
                insert(batch.toList())
                batch.clear()
            }
            return null
        }

        stopReason()?.let { return Result.Stopped(it, 0, 0) }
        while (items.hasNext()) {
            val item = prepare(items.next())
            when {
                item == null -> notAllowed++
                keys(item).any { it in existingKeys } -> skipped++
                else -> {
                    existingKeys += rememberKeys(item)
                    batch += item
                }
            }
            read++
            if (batch.size >= batchSize) {
                // Items counted as read but not written yet: report them as not done
                flush()?.let { return Result.Stopped(it, read - batch.size, skipped, notAllowed) }
            }
            onProgress(read, skipped, notAllowed)
        }
        val pending = batch.size
        flush()?.let { return Result.Stopped(it, read - pending, skipped, notAllowed) }
        return Result.Completed(read, skipped, notAllowed)
    }
}

/** A [Restorer] for texts: outbox and queued texts come back as failed ([SmsMatching.forRestore]). */
fun smsRestorer(
    existingKeys: MutableSet<Long>,
    insert: (List<SmsRecord>) -> Unit,
    stopReason: () -> String?,
    batchSize: Int = 100
) = Restorer(existingKeys, { listOf(SmsMatching.key(it)) }, prepare = SmsMatching::forRestore, insert = insert, stopReason = stopReason, batchSize = batchSize)

/** A [Restorer] for calls: voicemail entries are not allowed, the rest come back as seen. */
fun callRestorer(
    existingKeys: MutableSet<Long>,
    insert: (List<CallRecord>) -> Unit,
    stopReason: () -> String?,
    batchSize: Int = 100
) = Restorer(existingKeys, { listOf(CallMatching.key(it)) }, prepare = CallMatching::forRestore, insert = insert, stopReason = stopReason, batchSize = batchSize)

/**
 * A [Restorer] for contacts: skipped if the same name shares a number or email with one on the
 * phone; only Android's standard details are written back.
 */
fun contactRestorer(
    existingKeys: MutableSet<Long>,
    insert: (List<ContactRecord>) -> Unit,
    stopReason: () -> String?,
    batchSize: Int = 50
) = Restorer(
    existingKeys, ContactMatching::keys, ContactMatching::rememberKeys,
    ContactMatching::forRestore, insert, stopReason, batchSize
)

/**
 * Streams one `.jsonl` file out of a backup zip, a line at a time, and hands the items to
 * [block] (an empty iterator if the file doesn't have that entry, e.g. an older backup without
 * calls). Blank lines are ignored.
 */
fun <R, T> readBackupEntry(
    input: InputStream,
    entryName: String,
    decode: (String) -> R,
    block: (Iterator<R>) -> T
): T = ZipInputStream(input.buffered()).use { zip ->
    var entry = zip.nextEntry
    while (entry != null && entry.name != entryName) entry = zip.nextEntry
    if (entry == null) return@use block(emptyList<R>().iterator())
    val reader = zip.bufferedReader(Charsets.UTF_8)
    val items = generateSequence { reader.readLine() }
        .filter { it.isNotBlank() }
        .map(decode)
        .iterator()
    block(items)
}

/** The texts (`sms.jsonl`) of a backup zip, streamed. */
fun <T> readBackupTexts(input: InputStream, block: (Iterator<SmsRecord>) -> T): T =
    readBackupEntry(input, BackupFormat.SMS_ENTRY, BackupFormat::decodeSms, block)

/** A [Restorer] for blocked numbers: skipped if the number is already blocked. */
fun blockedRestorer(
    existingKeys: MutableSet<Long>,
    insert: (List<BlockedRecord>) -> Unit,
    stopReason: () -> String?,
    batchSize: Int = 50
) = Restorer(existingKeys, BlockedMatching::keys, prepare = BlockedMatching::forRestore, insert = insert, stopReason = stopReason, batchSize = batchSize)

/** The blocked numbers (`blocked.jsonl`) of a backup zip, streamed. Older backups have none. */
fun <T> readBackupBlocked(input: InputStream, block: (Iterator<BlockedRecord>) -> T): T =
    readBackupEntry(input, BackupFormat.BLOCKED_ENTRY, BackupFormat::decodeBlocked, block)

/** The contacts (`contacts.jsonl`) of a backup zip, streamed. Older backups have none. */
fun <T> readBackupContacts(input: InputStream, block: (Iterator<ContactRecord>) -> T): T =
    readBackupEntry(input, BackupFormat.CONTACTS_ENTRY, BackupFormat::decodeContact, block)

/** The calls (`calls.jsonl`) of a backup zip, streamed. Older backups have none. */
fun <T> readBackupCalls(input: InputStream, block: (Iterator<CallRecord>) -> T): T =
    readBackupEntry(input, BackupFormat.CALLS_ENTRY, BackupFormat::decodeCall, block)

/**
 * A [Restorer] for picture messages: skipped if the same message is on the phone; one waiting
 * to be sent (outbox) or with no one to file it under is not allowed.
 */
fun mmsRestorer(
    existingKeys: MutableSet<Long>,
    insert: (List<MmsRecord>) -> Unit,
    stopReason: () -> String?,
    batchSize: Int = 10
) = Restorer(
    existingKeys, { listOf(MmsMatching.key(it)) },
    prepare = { r -> MmsMatching.forRestore(r)?.takeIf { MmsMatching.conversationMembers(it).isNotEmpty() } },
    insert = insert, stopReason = stopReason, batchSize = batchSize
)

/** The picture messages (`mms.jsonl`) of a backup zip, streamed. Older backups have none. */
fun <T> readBackupMms(input: InputStream, block: (Iterator<MmsRecord>) -> T): T =
    readBackupEntry(input, BackupFormat.MMS_ENTRY, BackupFormat::decodeMms, block)

/**
 * The attachment files of a backup zip (`mms/parts/…`), read from a second stream of the same
 * file while `mms.jsonl` is read from the first. Files are asked for in the order they were
 * written, so this only ever moves forward: one pass, nothing held in memory.
 */
class BackupFileReader(input: InputStream) : AutoCloseable {
    private val zip = ZipInputStream(input.buffered())
    private var finished = false

    /** Copies the file [name] into the stream [open] gives; false if the backup doesn't have it. */
    fun copy(name: String, open: () -> OutputStream): Boolean {
        if (finished) return false
        var entry = zip.nextEntry
        while (entry != null && entry.name != name) entry = zip.nextEntry
        if (entry == null) {
            finished = true
            return false
        }
        open().use { zip.copyTo(it, 64 * 1024) }
        return true
    }

    override fun close() = zip.close()
}

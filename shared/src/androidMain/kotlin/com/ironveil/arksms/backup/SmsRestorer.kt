package com.ironveil.arksms.backup

import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Adds the texts from a backup that aren't on the phone yet ("skip what's there"). Plain Java,
 * no Android classes, so the unit tests run it against a fake message store.
 *
 * Never deletes or edits anything: the only thing it does to the phone is [insert].
 *
 * @param existingKeys [SmsMatching.key]s of every text already on the phone. Texts added here
 *   are added to it too, so the same text twice in one file is written once.
 * @param insert writes a batch of texts (already passed through [SmsMatching.forRestore]).
 * @param stopReason checked between batches: non-null stops the restore (Cancel, or Ark SMS is
 *   no longer the default texting app).
 */
class SmsRestorer(
    private val existingKeys: MutableSet<Long>,
    private val insert: (List<SmsRecord>) -> Unit,
    private val stopReason: () -> String?,
    private val batchSize: Int = 100
) {
    sealed interface Result {
        val read: Int
        val skipped: Int
        val added get() = read - skipped

        data class Completed(override val read: Int, override val skipped: Int) : Result
        data class Stopped(val reason: String, override val read: Int, override val skipped: Int) : Result
    }

    /** [onProgress] gets (texts read, texts skipped) after each one. */
    fun run(texts: Iterator<SmsRecord>, onProgress: (Int, Int) -> Unit): Result {
        var read = 0
        var skipped = 0
        val batch = ArrayList<SmsRecord>(batchSize)

        fun flush(): String? {
            stopReason()?.let { return it }
            if (batch.isNotEmpty()) {
                insert(batch.toList())
                batch.clear()
            }
            return null
        }

        stopReason()?.let { return Result.Stopped(it, 0, 0) }
        while (texts.hasNext()) {
            val text = SmsMatching.forRestore(texts.next())
            val key = SmsMatching.key(text)
            if (!existingKeys.add(key)) skipped++ else batch += text
            read++
            if (batch.size >= batchSize) {
                // Texts counted as read but not written yet: report them as not done
                flush()?.let { return Result.Stopped(it, read - batch.size, skipped) }
            }
            onProgress(read, skipped)
        }
        val pending = batch.size
        flush()?.let { return Result.Stopped(it, read - pending, skipped) }
        return Result.Completed(read, skipped)
    }
}

/**
 * Streams the texts out of a backup zip, one line of `sms.jsonl` at a time, and hands them to
 * [block] (an empty iterator if the file has no texts). Blank lines are ignored.
 */
fun <T> readBackupTexts(input: InputStream, block: (Iterator<SmsRecord>) -> T): T =
    ZipInputStream(input.buffered()).use { zip ->
        var entry = zip.nextEntry
        while (entry != null && entry.name != BackupFormat.SMS_ENTRY) entry = zip.nextEntry
        if (entry == null) return@use block(emptyList<SmsRecord>().iterator())
        val reader = zip.bufferedReader(Charsets.UTF_8)
        val texts = generateSequence { reader.readLine() }
            .filter { it.isNotBlank() }
            .map { BackupFormat.decodeSms(it) }
            .iterator()
        block(texts)
    }

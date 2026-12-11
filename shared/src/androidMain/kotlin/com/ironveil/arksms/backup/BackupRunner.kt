package com.ironveil.arksms.backup

import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Writes one backup zip as a stream (never loads every text into memory). Plain Java, no Android
 * classes, so the unit tests run it with ordinary files.
 *
 * Anything but a finished backup (Cancel, an error) deletes the half-written file through
 * [deleteOutput], so no broken backup is left behind.
 */
class BackupRunner(
    private val openOutput: () -> OutputStream,
    private val deleteOutput: () -> Unit,
    private val isCancelled: () -> Boolean
) {
    sealed interface Result {
        data class Completed(val smsCount: Int, val callCount: Int = 0) : Result
        data object Cancelled : Result
    }

    /** Texts only (the Phase 2 shape, kept for the tests). */
    fun run(manifest: BackupManifest, sms: Iterator<SmsRecord>, onProgress: (Int) -> Unit): Result =
        run(manifest, sms, null) { _, done -> onProgress(done) }

    /**
     * [manifest] goes in first (so reading a file's details is quick), then every text from
     * [sms] into `sms.jsonl` and every call from [calls] into `calls.jsonl`. A null source means
     * that category wasn't ticked: its file is left out. [onProgress] gets the category and the
     * number of its items written so far after each one.
     */
    fun run(
        manifest: BackupManifest,
        sms: Iterator<SmsRecord>?,
        calls: Iterator<CallRecord>?,
        onProgress: (BackupCategory, Int) -> Unit
    ): Result {
        var finished = false
        try {
            ZipOutputStream(BufferedOutputStream(openOutput(), 64 * 1024)).use { zip ->
                val writer = zip.bufferedWriter(Charsets.UTF_8)

                zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST_ENTRY))
                writer.write(BackupFormat.encodeManifest(manifest))
                writer.flush()
                zip.closeEntry()

                /** Writes one `.jsonl` entry; null if cancelled part-way. */
                fun <T> section(entry: String, items: Iterator<T>?, category: BackupCategory, encode: (T) -> String): Int? {
                    if (items == null) return 0
                    zip.putNextEntry(ZipEntry(entry))
                    var done = 0
                    while (items.hasNext()) {
                        if (isCancelled()) return null
                        writer.write(encode(items.next()))
                        writer.write("\n")
                        done++
                        onProgress(category, done)
                    }
                    writer.flush()
                    zip.closeEntry()
                    return done
                }

                val smsDone = section(BackupFormat.SMS_ENTRY, sms, BackupCategory.SMS, BackupFormat::encodeSms)
                    ?: return Result.Cancelled
                val callsDone = section(BackupFormat.CALLS_ENTRY, calls, BackupCategory.CALLS, BackupFormat::encodeCall)
                    ?: return Result.Cancelled

                if (isCancelled()) return Result.Cancelled
                finished = true
                return Result.Completed(smsDone, callsDone)
            }
        } finally {
            // Runs after the zip is closed: delete what was written unless it's complete
            if (!finished) runCatching { deleteOutput() }
        }
    }
}

/** Reads `manifest.json` from a backup zip, or null if it isn't a readable Ark SMS backup. */
fun readManifest(input: InputStream): BackupManifest? = runCatching {
    ZipInputStream(input.buffered()).use { zip ->
        var entry = zip.nextEntry
        while (entry != null && entry.name != BackupFormat.MANIFEST_ENTRY) entry = zip.nextEntry
        entry?.let { BackupFormat.decodeManifest(zip.readBytes().decodeToString()) }
    }
}.getOrNull()

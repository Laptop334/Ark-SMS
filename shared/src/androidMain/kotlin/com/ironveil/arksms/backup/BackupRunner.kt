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
        data class Completed(val smsCount: Int) : Result
        data object Cancelled : Result
    }

    /**
     * [manifest] goes in first (so reading a file's details is quick), then every text from
     * [sms]. [onProgress] gets the number of texts written so far after each one.
     */
    fun run(manifest: BackupManifest, sms: Iterator<SmsRecord>, onProgress: (Int) -> Unit): Result {
        var finished = false
        try {
            ZipOutputStream(BufferedOutputStream(openOutput(), 64 * 1024)).use { zip ->
                val writer = zip.bufferedWriter(Charsets.UTF_8)

                zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST_ENTRY))
                writer.write(BackupFormat.encodeManifest(manifest))
                writer.flush()
                zip.closeEntry()

                zip.putNextEntry(ZipEntry(BackupFormat.SMS_ENTRY))
                var done = 0
                while (sms.hasNext()) {
                    if (isCancelled()) return Result.Cancelled
                    writer.write(BackupFormat.encodeSms(sms.next()))
                    writer.write("\n")
                    done++
                    onProgress(done)
                }
                writer.flush()
                zip.closeEntry()

                if (isCancelled()) return Result.Cancelled
                finished = true
                return Result.Completed(done)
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

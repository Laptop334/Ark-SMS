package com.ironveil.arksms.backup

import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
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
        data class Completed(
            val smsCount: Int,
            val callCount: Int = 0,
            val contactCount: Int = 0,
            val blockedCount: Int = 0,
            val mmsCount: Int = 0,
            /** Pictures, videos and audio files saved with the picture messages. */
            val mmsFileCount: Int = 0
        ) : Result
        data object Cancelled : Result
    }

    /** One file in the zip: [lines] are written one after another, each followed by [separator]. */
    class Section(
        val entry: String,
        val category: BackupCategory,
        val lines: Iterator<String>,
        /** Whether each line counts towards [category]'s progress (the `.vcf` copy doesn't). */
        val counts: Boolean = true,
        val separator: String = "\n",
        /**
         * Binary files written after the lines (picture-message attachments): one list per item,
         * in the same order as [lines]. Asked for only once every line is written. When set, an
         * item counts as done once its files are written, not when its line is.
         */
        val files: (() -> Iterator<List<FileEntry>>)? = null
    )

    /** One binary file in the zip. [open] gives its bytes, or null if it's gone (an empty file is written). */
    class FileEntry(val name: String, val open: () -> InputStream?)

    /** Texts only (the Phase 2 shape, kept for the tests). */
    fun run(manifest: BackupManifest, sms: Iterator<SmsRecord>, onProgress: (Int) -> Unit): Result =
        run(manifest, sms, null) { _, done -> onProgress(done) }

    /** Texts and calls; a null source means that category wasn't ticked and its file is left out. */
    fun run(
        manifest: BackupManifest,
        sms: Iterator<SmsRecord>?,
        calls: Iterator<CallRecord>?,
        onProgress: (BackupCategory, Int) -> Unit
    ): Result = run(
        manifest,
        listOfNotNull(
            sms?.let { Section(BackupFormat.SMS_ENTRY, BackupCategory.SMS, it.asSequence().map(BackupFormat::encodeSms).iterator()) },
            calls?.let { Section(BackupFormat.CALLS_ENTRY, BackupCategory.CALLS, it.asSequence().map(BackupFormat::encodeCall).iterator()) }
        ),
        onProgress
    )

    /**
     * [manifest] goes in first (so reading a file's details is quick), then each of [sections]
     * as its own file. [onProgress] gets the category and the number of its items written so
     * far after each one.
     */
    fun run(manifest: BackupManifest, sections: List<Section>, onProgress: (BackupCategory, Int) -> Unit): Result {
        var finished = false
        try {
            ZipOutputStream(BufferedOutputStream(openOutput(), 64 * 1024)).use { zip ->
                val writer = zip.bufferedWriter(Charsets.UTF_8)

                zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST_ENTRY))
                writer.write(BackupFormat.encodeManifest(manifest))
                writer.flush()
                zip.closeEntry()

                val counts = HashMap<BackupCategory, Int>()
                var fileCount = 0
                for (section in sections) {
                    zip.putNextEntry(ZipEntry(section.entry))
                    var done = 0
                    val countLines = section.counts && section.files == null
                    while (section.lines.hasNext()) {
                        if (isCancelled()) return Result.Cancelled
                        writer.write(section.lines.next())
                        writer.write(section.separator)
                        if (countLines) {
                            done++
                            onProgress(section.category, done)
                        }
                    }
                    writer.flush()
                    zip.closeEntry()
                    section.files?.let { groups ->
                        // Pictures and videos are already compressed: store them quickly
                        zip.setLevel(Deflater.BEST_SPEED)
                        for (group in groups()) {
                            for (file in group) {
                                if (isCancelled()) return Result.Cancelled
                                zip.putNextEntry(ZipEntry(file.name))
                                file.open()?.use { it.copyTo(zip, 64 * 1024) }
                                zip.closeEntry()
                                fileCount++
                            }
                            done++
                            onProgress(section.category, done)
                        }
                        zip.setLevel(Deflater.DEFAULT_COMPRESSION)
                    }
                    if (section.counts) counts[section.category] = done
                }

                if (isCancelled()) return Result.Cancelled
                finished = true
                return Result.Completed(
                    counts[BackupCategory.SMS] ?: 0,
                    counts[BackupCategory.CALLS] ?: 0,
                    counts[BackupCategory.CONTACTS] ?: 0,
                    counts[BackupCategory.BLOCKED] ?: 0,
                    counts[BackupCategory.MMS] ?: 0,
                    fileCount
                )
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

package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.BackupManifest
import com.ironveil.arksms.backup.BackupRunner
import com.ironveil.arksms.backup.SmsRecord
import com.ironveil.arksms.backup.readManifest
import java.io.File
import java.util.zip.ZipFile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The zip writer, run against a real temporary file. */
class BackupRunnerTest {
    private val dir = File(System.getProperty("java.io.tmpdir"), "arksms-test-${System.nanoTime()}").apply { mkdirs() }
    private val file = File(dir, BackupFormat.fileName(2026, 12, 11, 15, 40))

    @AfterTest
    fun cleanUp() { dir.deleteRecursively() }

    private fun texts(n: Int) = (1..n).map { SmsRecord(id = it.toLong(), address = "555-01$it", date = it * 1000L, type = 1, body = "Text $it 🎉") }
    private fun manifest(n: Int) = BackupManifest(createdAt = 1_765_400_000_000, included = listOf("sms"), counts = mapOf("sms" to n))

    private fun runner(cancelAfter: Int? = null, written: () -> Int = { 0 }) = BackupRunner(
        openOutput = { file.outputStream() },
        deleteOutput = { file.delete() },
        isCancelled = { cancelAfter != null && written() >= cancelAfter }
    )

    @Test
    fun writesManifestFirstThenEveryText() {
        val result = runner().run(manifest(3), texts(3).iterator()) {}
        assertEquals(BackupRunner.Result.Completed(3), result)
        ZipFile(file).use { zip ->
            assertEquals(listOf("manifest.json", "sms.jsonl"), zip.entries().toList().map { it.name })
            val lines = zip.getInputStream(zip.getEntry("sms.jsonl")).bufferedReader().readLines()
            assertEquals(texts(3), lines.map { BackupFormat.decodeSms(it) })
        }
        assertEquals(manifest(3), file.inputStream().use { readManifest(it) })
    }

    @Test
    fun cancelLeavesNoFile() {
        var done = 0
        val result = runner(cancelAfter = 50, written = { done }).run(manifest(1000), texts(1000).iterator()) { done = it }
        assertIs<BackupRunner.Result.Cancelled>(result)
        assertEquals(50, done)
        assertFalse(file.exists(), "a cancelled backup must not leave a file")
    }

    @Test
    fun cancelBeforeAnyTextLeavesNoFile() {
        val result = runner(cancelAfter = 0).run(manifest(0), emptyList<SmsRecord>().iterator()) {}
        assertIs<BackupRunner.Result.Cancelled>(result)
        assertFalse(file.exists())
    }

    @Test
    fun errorMidwayLeavesNoFile() {
        val broken = sequence { yield(texts(1)[0]); error("phone went away") }.iterator()
        assertFailsWith<IllegalStateException> { runner().run(manifest(2), broken) {} }
        assertFalse(file.exists())
    }

    @Test
    fun progressCountsEveryText() {
        val seen = mutableListOf<Int>()
        runner().run(manifest(5), texts(5).iterator()) { seen += it }
        assertEquals(listOf(1, 2, 3, 4, 5), seen)
    }

    @Test
    fun readManifestOfANonBackupIsNull() {
        file.writeText("not a zip")
        assertNull(file.inputStream().use { readManifest(it) })
    }

    /** §9: one small saved file per format version must always import. */
    @Test
    fun formatVersion1SampleStillReads() {
        val sample = javaClass.getResourceAsStream("/backups/format1_sample.zip")
        assertNotNull(sample, "sample file missing from test resources")
        val bytes = sample.use { it.readBytes() }
        val m = readManifest(bytes.inputStream())
        assertNotNull(m)
        assertEquals(1, m.formatVersion)
        val sampleFile = File(dir, "sample.zip").apply { writeBytes(bytes) }
        ZipFile(sampleFile).use { zip ->
            val texts = zip.getInputStream(zip.getEntry("sms.jsonl")).bufferedReader().readLines()
                .filter { it.isNotBlank() }.map { BackupFormat.decodeSms(it) }
            assertEquals(m.counts["sms"], texts.size)
            assertTrue(texts.any { it.body?.contains("🎉") == true })
            assertTrue(texts.any { it.address == null }) // a draft
        }
    }
}

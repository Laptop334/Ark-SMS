package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.BackupManifest
import com.ironveil.arksms.backup.BackupRunner
import com.ironveil.arksms.backup.SmsMatching
import com.ironveil.arksms.backup.SmsRecord
import com.ironveil.arksms.backup.Restorer
import com.ironveil.arksms.backup.smsRestorer
import com.ironveil.arksms.backup.readBackupTexts
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Restore against a fake message store (a list), the way the service runs it. */
class SmsRestorerTest {
    private class FakeStore {
        val texts = mutableListOf<SmsRecord>()
        fun keys() = texts.map { SmsMatching.key(it) }.toHashSet()
    }

    private fun texts(n: Int) = (1..n).map {
        SmsRecord(id = it.toLong(), threadId = 1, address = "+1 555-010-${1000 + it}", date = 1_765_400_000_000 + it * 60_000L, type = 1, body = "Text $it")
    }

    private fun restore(store: FakeStore, from: List<SmsRecord>, stop: () -> String? = { null }) =
        smsRestorer(store.keys(), insert = { store.texts += it }, stopReason = stop, batchSize = 10)
            .run(from.iterator()) { _, _, _ -> }

    @Test
    fun addsOnlyWhatIsMissing() {
        val backup = texts(50)
        val store = FakeStore().apply { texts += backup.take(30).map { SmsMatching.forRestore(it) } }
        val result = restore(store, backup)
        assertEquals(Restorer.Result.Completed(read = 50, skipped = 30), result)
        assertEquals(20, result.added)
        assertEquals(50, store.texts.size)
    }

    @Test
    fun restoringTheSameFileTwiceAddsNothingTheSecondTime() {
        val backup = texts(37)
        val store = FakeStore()
        assertEquals(37, restore(store, backup).added)
        val second = restore(store, backup)
        assertEquals(0, second.added)
        assertEquals(37, second.skipped)
        assertEquals(37, store.texts.size)
    }

    @Test
    fun phoneNumbersWrittenDifferentlyStillMatch() {
        val onPhone = SmsRecord(address = "5550101001", date = 1_765_400_060_500, type = 1, body = "Text 1")
        val store = FakeStore().apply { texts += onPhone }
        val result = restore(store, texts(1)) // "+1 555-010-1001", same second
        assertEquals(1, result.skipped)
        assertEquals(1, store.texts.size)
    }

    @Test
    fun sameTimeDifferentBodyIsAdded() {
        val backup = texts(1)
        val store = FakeStore().apply { texts += SmsMatching.forRestore(backup[0]).copy(body = "Something else") }
        assertEquals(1, restore(store, backup).added)
    }

    @Test
    fun neverWritesIdsOrThreads() {
        val store = FakeStore()
        restore(store, texts(5))
        assertTrue(store.texts.all { it.id == null && it.threadId == null })
    }

    @Test
    fun stopsBetweenBatchesAndCountsOnlyWhatWasWritten() {
        val store = FakeStore()
        var calls = 0
        val result = restore(store, texts(35), stop = { if (++calls > 3) "not default" else null })
        assertIs<Restorer.Result.Stopped>(result)
        assertEquals(store.texts.size, result.added)
        assertTrue(store.texts.size < 35)
    }

    @Test
    fun readsTextsBackFromABackupFile() {
        val out = ByteArrayOutputStream()
        val backup = texts(12)
        BackupRunner({ out }, {}, { false }).run(BackupManifest(counts = mapOf("sms" to 12)), backup.iterator()) {}
        val read = readBackupTexts(out.toByteArray().inputStream()) { it.asSequence().toList() }
        assertEquals(backup, read)
    }

    @Test
    fun formatVersion1SampleRestores() {
        val bytes = javaClass.getResourceAsStream("/backups/format1_sample.zip")!!.use { it.readBytes() }
        val store = FakeStore()
        val result = readBackupTexts(bytes.inputStream()) { texts ->
            smsRestorer(store.keys(), { store.texts += it }, { null }).run(texts) { _, _, _ -> }
        }
        assertEquals(3, result.added)
        assertEquals("Thanks!\nSee you soon", store.texts[1].body)
        val again = readBackupTexts(bytes.inputStream()) { texts ->
            smsRestorer(store.keys(), { store.texts += it }, { null }).run(texts) { _, _, _ -> }
        }
        assertEquals(0, again.added)
    }

    @Test
    fun aFileWithoutTextsRestoresNothing() {
        val out = ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry(BackupFormat.MANIFEST_ENTRY))
            z.write(BackupFormat.encodeManifest(BackupManifest()).toByteArray())
            z.closeEntry()
        }
        val n = readBackupTexts(out.toByteArray().inputStream()) { it.asSequence().count() }
        assertEquals(0, n)
    }
}

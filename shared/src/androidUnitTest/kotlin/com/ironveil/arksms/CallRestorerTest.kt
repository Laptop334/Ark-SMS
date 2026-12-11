package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.BackupManifest
import com.ironveil.arksms.backup.BackupRunner
import com.ironveil.arksms.backup.CallMatching
import com.ironveil.arksms.backup.CallRecord
import com.ironveil.arksms.backup.Restorer
import com.ironveil.arksms.backup.SmsRecord
import com.ironveil.arksms.backup.callRestorer
import com.ironveil.arksms.backup.readBackupCalls
import com.ironveil.arksms.backup.readBackupTexts
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Call-log backup and restore against a fake call log (a list). */
class CallRestorerTest {
    private class FakeCallLog {
        val calls = mutableListOf<CallRecord>()
        fun keys() = calls.map { CallMatching.key(it) }.toHashSet()
    }

    private fun calls(n: Int) = (1..n).map {
        CallRecord(id = it.toLong(), number = "+1 555-010-${1000 + it}", date = 1_797_000_000_000 + it * 60_000L, duration = it * 7L, type = 1 + it % 3, isNew = 1)
    }

    private fun restore(log: FakeCallLog, from: List<CallRecord>) =
        callRestorer(log.keys(), insert = { log.calls += it }, stopReason = { null }, batchSize = 10)
            .run(from.iterator()) { _, _, _ -> }

    @Test
    fun addsOnlyMissingCallsAndTwiceAddsNothing() {
        val backup = calls(25)
        val log = FakeCallLog().apply { calls += backup.take(5).map { CallMatching.forRestore(it)!! } }
        assertEquals(Restorer.Result.Completed(read = 25, skipped = 5), restore(log, backup))
        assertEquals(25, log.calls.size)
        val again = restore(log, backup)
        assertEquals(0, again.added)
        assertEquals(25, again.skipped)
        assertTrue(log.calls.all { it.isNew == 0 && it.id == null })
    }

    @Test
    fun voicemailIsCountedAsNotAllowed() {
        val backup = calls(3) + CallRecord(number = "5550100004", date = 1, duration = 20, type = CallMatching.TYPE_VOICEMAIL)
        val log = FakeCallLog()
        val result = restore(log, backup)
        assertEquals(1, result.notAllowed)
        assertEquals(3, result.added)
        assertEquals(3, log.calls.size)
    }

    @Test
    fun backupWritesTextsAndCallsAndReadsThemBack() {
        val out = ByteArrayOutputStream()
        val texts = listOf(SmsRecord(address = "555", date = 1, type = 1, body = "hi"))
        val backup = calls(4)
        val result = BackupRunner({ out }, {}, { false })
            .run(BackupManifest(counts = mapOf("sms" to 1, "calls" to 4)), texts.iterator(), backup.iterator()) { _, _ -> }
        assertEquals(BackupRunner.Result.Completed(1, 4), result)
        assertEquals(backup, readBackupCalls(out.toByteArray().inputStream()) { it.asSequence().toList() })
        assertEquals(texts, readBackupTexts(out.toByteArray().inputStream()) { it.asSequence().toList() })
    }

    @Test
    fun callsOnlyBackupHasNoTextsFile() {
        val out = ByteArrayOutputStream()
        BackupRunner({ out }, {}, { false })
            .run(BackupManifest(counts = mapOf("calls" to 2)), null, calls(2).iterator()) { _, _ -> }
        val names = ZipInputStream(out.toByteArray().inputStream()).use { z ->
            generateSequence { z.nextEntry?.name }.toList()
        }
        assertEquals(listOf(BackupFormat.MANIFEST_ENTRY, BackupFormat.CALLS_ENTRY), names)
    }

    @Test
    fun olderBackupWithoutCallsStillRestoresItsTexts() {
        val bytes = javaClass.getResourceAsStream("/backups/format1_sample.zip")!!.use { it.readBytes() }
        assertEquals(0, readBackupCalls(bytes.inputStream()) { it.asSequence().count() })
        assertEquals(3, readBackupTexts(bytes.inputStream()) { it.asSequence().count() })
    }

    @Test
    fun sampleWithCallsRestores() {
        val bytes = javaClass.getResourceAsStream("/backups/format1_with_calls.zip")!!.use { it.readBytes() }
        val log = FakeCallLog()
        val result = readBackupCalls(bytes.inputStream()) { restoreFrom(log, it) }
        assertEquals(5, result.read)
        assertEquals(4, result.added)
        assertEquals(1, result.notAllowed)
        assertEquals(36_000L, log.calls[3].duration)
        assertEquals("", log.calls[2].number)
        assertEquals(2, readBackupTexts(bytes.inputStream()) { it.asSequence().count() })
        val again = readBackupCalls(bytes.inputStream()) { restoreFrom(log, it) }
        assertEquals(0, again.added)
    }

    private fun restoreFrom(log: FakeCallLog, it: Iterator<CallRecord>) =
        callRestorer(log.keys(), { log.calls += it }, { null }).run(it) { _, _, _ -> }
}

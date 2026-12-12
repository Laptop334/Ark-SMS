package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupCategory
import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.BackupManifest
import com.ironveil.arksms.backup.BackupRunner
import com.ironveil.arksms.backup.BlockedMatching
import com.ironveil.arksms.backup.BlockedRecord
import com.ironveil.arksms.backup.blockedRestorer
import com.ironveil.arksms.backup.readBackupBlocked
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/** Blocked-numbers restore against a fake block list. */
class BlockedRestorerTest {
    private class FakeBlockList {
        val numbers = mutableListOf<BlockedRecord>()
        fun keys() = numbers.flatMap { BlockedMatching.keys(it) }.toHashSet()
    }

    private fun sample() = javaClass.getResourceAsStream("/backups/format1_with_blocked.zip")!!.use { it.readBytes() }

    private fun restore(list: FakeBlockList, bytes: ByteArray) = readBackupBlocked(bytes.inputStream()) { items ->
        blockedRestorer(list.keys(), { list.numbers += it }, { null }).run(items) { _, _, _ -> }
    }

    @Test
    fun addsOnlyNumbersNotBlockedYetAndTwiceAddsNothing() {
        val list = FakeBlockList().apply { numbers += BlockedRecord(originalNumber = "5550100500") }
        val result = restore(list, sample())
        assertEquals(4, result.read)
        assertEquals(1, result.skipped)
        assertEquals(3, result.added)
        assertEquals(0, restore(list, sample()).added)
        assertEquals(4, list.numbers.size)
    }

    @Test
    fun backupWritesBlockedNumbersAndReadsThemBack() {
        val out = ByteArrayOutputStream()
        val numbers = readBackupBlocked(sample().inputStream()) { it.asSequence().toList() }
        val result = BackupRunner({ out }, {}, { false }).run(
            BackupManifest(counts = mapOf("blocked" to 4)),
            listOf(BackupRunner.Section(BackupFormat.BLOCKED_ENTRY, BackupCategory.BLOCKED, numbers.asSequence().map(BackupFormat::encodeBlocked).iterator()))
        ) { _, _ -> }
        assertEquals(BackupRunner.Result.Completed(0, 0, 0, 4), result)
        assertEquals(numbers, readBackupBlocked(out.toByteArray().inputStream()) { it.asSequence().toList() })
    }

    @Test
    fun olderBackupsHaveNoBlockedNumbers() {
        val bytes = javaClass.getResourceAsStream("/backups/format1_sample.zip")!!.use { it.readBytes() }
        assertEquals(0, readBackupBlocked(bytes.inputStream()) { it.asSequence().count() })
    }
}

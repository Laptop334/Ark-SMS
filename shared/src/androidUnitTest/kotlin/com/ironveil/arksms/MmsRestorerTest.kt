package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupCategory
import com.ironveil.arksms.backup.BackupFileReader
import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.BackupManifest
import com.ironveil.arksms.backup.BackupRunner
import com.ironveil.arksms.backup.MmsMatching
import com.ironveil.arksms.backup.MmsRecord
import com.ironveil.arksms.backup.mmsRestorer
import com.ironveil.arksms.backup.readBackupMms
import com.ironveil.arksms.backup.readBackupTexts
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** Picture-message backup and restore against a fake message store. */
class MmsRestorerTest {
    /** A message as the fake store holds it: the record, its conversation and its attachments' bytes. */
    private class Stored(val record: MmsRecord, val members: Set<String>, val files: List<ByteArray>)

    private class FakeStore {
        val messages = mutableListOf<Stored>()
        fun keys() = messages.map { MmsMatching.key(it.record) }.toHashSet()
    }

    private fun sample() = javaClass.getResourceAsStream("/backups/format1_with_mms.zip")!!.use { it.readBytes() }

    private fun zipFiles(bytes: ByteArray): Map<String, ByteArray> = ZipInputStream(bytes.inputStream()).use { zip ->
        buildMap {
            var e = zip.nextEntry
            while (e != null) {
                if (e.name.startsWith(BackupFormat.MMS_PARTS_PREFIX)) put(e.name, zip.readBytes())
                e = zip.nextEntry
            }
        }
    }

    /** What BackupService does: the lines from one stream, the attachments from a second one. */
    private fun restore(store: FakeStore, bytes: ByteArray) = BackupFileReader(bytes.inputStream()).use { files ->
        readBackupMms(bytes.inputStream()) { items ->
            mmsRestorer(store.keys(), { batch ->
                batch.forEach { m ->
                    val copied = m.parts.mapNotNull { p ->
                        p.file?.let { name -> ByteArrayOutputStream().also { out -> files.copy(name) { out } }.toByteArray() }
                    }
                    store.messages += Stored(m, MmsMatching.conversationMembers(m).toSet(), copied)
                }
            }, { null }).run(items) { _, _, _ -> }
        }
    }

    @Test
    fun restoresPicturesTextAndGroupsSkippingWhatsThereAndOutbox() {
        val store = FakeStore()
        val bytes = sample()
        val all = readBackupMms(bytes.inputStream()) { it.asSequence().toList() }
        // The group text is already on the phone
        store.messages += Stored(all[1], setOf("5550777", "5552049"), emptyList())

        val result = restore(store, bytes)
        assertEquals(4, result.read)
        assertEquals(1, result.skipped)
        assertEquals(1, result.notAllowed) // waiting to send
        assertEquals(2, result.added)

        val files = zipFiles(bytes)
        val picture = store.messages[1]
        assertEquals("Look at this sunset", MmsMatching.text(picture.record.parts))
        assertEquals(setOf("5550777"), picture.members)
        assertContentEquals(files.getValue("mms/parts/11_1"), picture.files.single())

        val sentToGroup = store.messages[2]
        assertEquals(setOf("5550777", "5552049"), sentToGroup.members)
        assertEquals(2, sentToGroup.record.msgBox)
        assertContentEquals(files.getValue("mms/parts/13_1"), sentToGroup.files.single())

        // Restoring again adds nothing
        assertEquals(0, restore(store, bytes).added)
        assertEquals(3, store.messages.size)
    }

    @Test
    fun backupWritesMessagesThenTheirFilesInOrder() {
        val bytes = sample()
        val messages = readBackupMms(bytes.inputStream()) { it.asSequence().toList() }
        val files = zipFiles(bytes)
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        val result = BackupRunner({ out }, {}, { false }).run(
            BackupManifest(counts = mapOf("mms" to messages.size)),
            listOf(
                BackupRunner.Section(
                    BackupFormat.MMS_ENTRY, BackupCategory.MMS,
                    messages.asSequence().map(BackupFormat::encodeMms).iterator(),
                    files = {
                        messages.map { m -> m.parts.mapNotNull { p -> p.file?.let { f -> BackupRunner.FileEntry(f) { files.getValue(f).inputStream() } } } }.iterator()
                    }
                )
            )
        ) { _, done -> progress += done }
        assertEquals(BackupRunner.Result.Completed(0, mmsCount = 4, mmsFileCount = 3), result)
        assertEquals(listOf(1, 2, 3, 4), progress)
        val written = out.toByteArray()
        assertEquals(messages, readBackupMms(written.inputStream()) { it.asSequence().toList() })
        val back = zipFiles(written)
        assertEquals(files.keys.toList(), back.keys.toList())
        files.forEach { (name, data) -> assertContentEquals(data, back.getValue(name)) }
    }

    @Test
    fun aMissingFileIsWrittenEmptySoTheRestStayInPlace() {
        val out = ByteArrayOutputStream()
        BackupRunner({ out }, {}, { false }).run(
            BackupManifest(),
            listOf(
                BackupRunner.Section(
                    BackupFormat.MMS_ENTRY, BackupCategory.MMS, listOf("{}", "{}").iterator(),
                    files = { listOf(listOf(BackupRunner.FileEntry("mms/parts/1_1") { null }), listOf(BackupRunner.FileEntry("mms/parts/2_1") { "x".byteInputStream() })).iterator() }
                )
            )
        ) { _, _ -> }
        BackupFileReader(out.toByteArray().inputStream()).use { r ->
            val a = ByteArrayOutputStream(); val b = ByteArrayOutputStream()
            assertEquals(true, r.copy("mms/parts/1_1") { a })
            assertEquals(true, r.copy("mms/parts/2_1") { b })
            assertEquals(0, a.size())
            assertEquals("x", b.toString())
        }
    }

    @Test
    fun olderBackupsHaveNoPictureMessagesAndTextsStillRead() {
        val old = javaClass.getResourceAsStream("/backups/format1_sample.zip")!!.use { it.readBytes() }
        assertEquals(0, readBackupMms(old.inputStream()) { it.asSequence().count() })
        assertEquals(1, readBackupTexts(sample().inputStream()) { it.asSequence().count() })
    }
}

package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.BackupManifest
import com.ironveil.arksms.backup.BackupRunner
import com.ironveil.arksms.backup.BackupCategory
import com.ironveil.arksms.backup.ContactMatching
import com.ironveil.arksms.backup.ContactRecord
import com.ironveil.arksms.backup.contactRestorer
import com.ironveil.arksms.backup.readBackupContacts
import com.ironveil.arksms.backup.readBackupTexts
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Contacts restore against a fake contact list. */
class ContactRestorerTest {
    private class FakeContacts {
        val contacts = mutableListOf<ContactRecord>()
        fun keys() = contacts.flatMap { ContactMatching.rememberKeys(it) }.toHashSet()
    }

    private fun sample() = javaClass.getResourceAsStream("/backups/format1_with_contacts.zip")!!.use { it.readBytes() }

    private fun restore(store: FakeContacts, bytes: ByteArray) = readBackupContacts(bytes.inputStream()) { items ->
        contactRestorer(store.keys(), { store.contacts += it }, { null }, batchSize = 2).run(items) { _, _, _ -> }
    }

    @Test
    fun sampleRestoresWithPhotoNumbersAndNames() {
        val store = FakeContacts()
        val result = restore(store, sample())
        assertEquals(4, result.read)
        // José's WhatsApp entry has only WhatsApp details: not restored
        assertEquals(1, result.notAllowed)
        assertEquals(3, result.added)
        val jose = store.contacts.first { it.displayName == "José Müller" }
        assertEquals(2, jose.data.count { it.mimetype == ContactMatching.PHONE })
        assertNotNull(jose.data.first { it.mimetype == ContactMatching.PHOTO }.data15Base64)
        assertEquals("Met in 🗼 Tokyo", store.contacts.first { it.displayName == "王小明" }.data[2].data1)
    }

    @Test
    fun restoringTwiceAddsNothing() {
        val store = FakeContacts()
        restore(store, sample())
        val again = restore(store, sample())
        assertEquals(0, again.added)
        assertEquals(3, again.skipped)
    }

    @Test
    fun aContactAlreadyOnThePhoneIsSkipped() {
        val store = FakeContacts()
        val first = readBackupContacts(sample().inputStream()) { it.next() }
        store.contacts += ContactMatching.forRestore(first)!!.copy(data = first.data.filter { it.mimetype == ContactMatching.NAME || it.data1 == "555-010-2002" })
        val result = restore(store, sample())
        assertEquals(1, result.skipped)
        assertEquals(2, result.added)
    }

    @Test
    fun backupWritesContactsAndTheirVcf() {
        val out = ByteArrayOutputStream()
        val contacts = readBackupContacts(sample().inputStream()) { it.asSequence().toList() }
        val result = BackupRunner({ out }, {}, { false }).run(
            BackupManifest(counts = mapOf("contacts" to 4)),
            listOf(
                BackupRunner.Section(BackupFormat.CONTACTS_ENTRY, BackupCategory.CONTACTS, contacts.asSequence().map(BackupFormat::encodeContact).iterator()),
                BackupRunner.Section(BackupFormat.CONTACTS_VCF_ENTRY, BackupCategory.CONTACTS, listOf("BEGIN:VCARD\r\nEND:VCARD\r\n").iterator(), counts = false, separator = "")
            )
        ) { _, _ -> }
        assertEquals(BackupRunner.Result.Completed(0, 0, 4), result)
        assertEquals(contacts, readBackupContacts(out.toByteArray().inputStream()) { it.asSequence().toList() })
        val names = ZipInputStream(out.toByteArray().inputStream()).use { z -> generateSequence { z.nextEntry?.name }.toList() }
        assertEquals(listOf(BackupFormat.MANIFEST_ENTRY, BackupFormat.CONTACTS_ENTRY, BackupFormat.CONTACTS_VCF_ENTRY), names)
    }

    @Test
    fun olderBackupsHaveNoContactsAndStillRestoreTexts() {
        val bytes = javaClass.getResourceAsStream("/backups/format1_sample.zip")!!.use { it.readBytes() }
        assertEquals(0, readBackupContacts(bytes.inputStream()) { it.asSequence().count() })
        assertTrue(readBackupTexts(bytes.inputStream()) { it.asSequence().count() } == 3)
    }
}

package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.ContactData
import com.ironveil.arksms.backup.ContactMatching
import com.ironveil.arksms.backup.ContactMatching.EMAIL
import com.ironveil.arksms.backup.ContactMatching.NAME
import com.ironveil.arksms.backup.ContactMatching.PHONE
import com.ironveil.arksms.backup.ContactMatching.PHOTO
import com.ironveil.arksms.backup.ContactRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContactMatchingTest {
    private val jose = ContactRecord(
        id = 1, accountType = "com.google", accountName = "a@example.com", displayName = "José Müller", starred = 1,
        data = listOf(
            ContactData(mimetype = NAME, data1 = "José Müller", data2 = "José", data3 = "Müller"),
            ContactData(mimetype = PHONE, data1 = "+1 555-010-2001", data2 = "2", isPrimary = 1),
            ContactData(mimetype = PHONE, data1 = "555-010-2002", data2 = "1"),
            ContactData(mimetype = EMAIL, data1 = "jose@example.com"),
            ContactData(mimetype = PHOTO, data15Base64 = "iVBORw0KGgo="),
            ContactData(mimetype = "vnd.android.cursor.item/group_membership", data1 = "6")
        )
    )

    @Test
    fun contactRoundTripsThroughJsonWithPhotoAndNonEnglishNames() {
        assertEquals(jose, BackupFormat.decodeContact(BackupFormat.encodeContact(jose)))
        val wang = ContactRecord(displayName = "王小明 🎉", data = listOf(ContactData(mimetype = NAME, data1 = "王小明 🎉")))
        assertEquals(wang, BackupFormat.decodeContact(BackupFormat.encodeContact(wang)))
        assertEquals(ContactRecord(), BackupFormat.decodeContact("{}"))
    }

    @Test
    fun keysUseAndroidColumnNames() {
        val line = BackupFormat.encodeContact(jose)
        listOf("\"account_type\"", "\"display_name\"", "\"starred\"", "\"mimetype\"", "\"data1\"", "\"is_primary\"")
            .forEach { assertTrue(it in line, it) }
    }

    @Test
    fun sameNameAndASharedNumberMatchesWhateverTheFormat() {
        val onPhone = ContactMatching.phoneKey("josé  müller", "5550102001")
        assertTrue(onPhone in ContactMatching.keys(jose))
        assertTrue(ContactMatching.emailKey("JOSÉ MÜLLER", " Jose@Example.com ") in ContactMatching.keys(jose))
    }

    @Test
    fun sameNameWithoutASharedNumberIsADifferentContact() {
        val keys = ContactMatching.keys(jose)
        assertTrue(ContactMatching.phoneKey("José Müller", "5550109999") !in keys)
        assertTrue(ContactMatching.phoneKey("Someone Else", "5550102001") !in keys)
        assertTrue(ContactMatching.nameKey("José Müller") !in keys)
    }

    @Test
    fun aContactWithNoNumberOrEmailMatchesOnItsName() {
        val plumber = ContactRecord(displayName = "Plumber", data = listOf(ContactData(mimetype = NAME, data1 = "Plumber")))
        assertEquals(listOf(ContactMatching.nameKey("plumber")), ContactMatching.keys(plumber))
        assertTrue(ContactMatching.nameKey("José Müller") in ContactMatching.rememberKeys(jose))
    }

    @Test
    fun restoreKeepsStandardDetailsOnly() {
        val r = ContactMatching.forRestore(jose)!!
        assertNull(r.id)
        assertEquals(5, r.data.size)
        assertTrue(r.data.none { it.mimetype!!.endsWith("group_membership") })
        val whatsApp = ContactRecord(data = listOf(ContactData(mimetype = "vnd.android.cursor.item/vnd.com.whatsapp.profile", data1 = "x")))
        assertNull(ContactMatching.forRestore(whatsApp))
    }

    @Test
    fun anyMissingIsFalseWhenEveryContactIsAlreadyOnThePhone() {
        val onPhone = ContactMatching.rememberKeys(jose).toSet()
        assertEquals(false, ContactMatching.anyMissing(listOf(jose).iterator(), onPhone))
        // Other apps' contacts can't be restored, so they don't count as missing
        val whatsApp = ContactRecord(data = listOf(ContactData(mimetype = "vnd.android.cursor.item/vnd.com.whatsapp.profile", data1 = "x")))
        assertEquals(false, ContactMatching.anyMissing(listOf(jose, whatsApp).iterator(), onPhone))
        assertEquals(false, ContactMatching.anyMissing(emptyList<ContactRecord>().iterator(), emptySet()))
    }

    @Test
    fun anyMissingIsTrueWhenOneContactIsNew() {
        val onPhone = ContactMatching.rememberKeys(jose).toSet()
        val ana = ContactRecord(displayName = "Ana", data = listOf(ContactData(mimetype = PHONE, data1 = "555-0199")))
        assertTrue(ContactMatching.anyMissing(listOf(jose, ana).iterator(), onPhone))
        assertTrue(ContactMatching.anyMissing(listOf(jose).iterator(), emptySet()))
    }
}

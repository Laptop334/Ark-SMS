package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.MmsAddr
import com.ironveil.arksms.backup.MmsMatching
import com.ironveil.arksms.backup.MmsPartRecord
import com.ironveil.arksms.backup.MmsRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MmsMatchingTest {
    private val picture = MmsRecord(
        id = 11, threadId = 59, date = 1_797_093_998, msgBox = 1, creator = "com.example",
        addr = listOf(MmsAddr("5550777", 137), MmsAddr("+15555215554", 151)),
        parts = listOf(
            MmsPartRecord(seq = -1, contentType = "application/smil", text = "<smil/>"),
            MmsPartRecord(seq = 0, contentType = "image/jpeg", file = "mms/parts/11_1"),
            MmsPartRecord(seq = 0, contentType = "text/plain", text = "Look at this sunset")
        )
    )

    @Test
    fun sameMessageMatchesWhateverTheNumberFormatOrAddressOrder() {
        val other = picture.copy(id = 99, addr = listOf(MmsAddr("5555215554", 151), MmsAddr("+1 555-0777", 137)))
        // "+1 555-0777" keeps all its digits; only 10+ digit tails are trimmed
        assertNotEquals(MmsMatching.key(picture), MmsMatching.key(other))
        val same = picture.copy(id = 99, addr = listOf(MmsAddr("555 5215554", 151), MmsAddr("5550777", 137)))
        assertEquals(MmsMatching.key(picture), MmsMatching.key(same))
    }

    @Test
    fun ownSenderTokenIsIgnored() {
        val sent = MmsRecord(date = 5, msgBox = 2, addr = listOf(MmsAddr("insert-address-token", 137), MmsAddr("5550777", 151)))
        val sentNoToken = sent.copy(addr = listOf(MmsAddr("5550777", 151)))
        assertEquals(MmsMatching.key(sent), MmsMatching.key(sentNoToken))
    }

    @Test
    fun differentTextBoxTimeOrAttachmentsAreDifferentMessages() {
        val k = MmsMatching.key(picture)
        assertNotEquals(k, MmsMatching.key(picture.copy(msgBox = 2)))
        assertNotEquals(k, MmsMatching.key(picture.copy(date = picture.date!! + 1)))
        assertNotEquals(k, MmsMatching.key(picture.copy(parts = picture.parts.dropLast(1))))
        assertNotEquals(k, MmsMatching.key(picture.copy(parts = picture.parts.map {
            if (it.contentType == "image/jpeg") it.copy(contentType = "video/mp4") else it
        })))
    }

    @Test
    fun restoreDropsIdsAndNeverRestoresMessagesWaitingToSend() {
        val r = MmsMatching.forRestore(picture)!!
        assertNull(r.id)
        assertNull(r.threadId)
        assertNull(r.creator)
        assertNull(MmsMatching.forRestore(picture.copy(msgBox = MmsMatching.BOX_OUTBOX)))
        val values = MmsMatching.insertValues(r)
        assertEquals(1, values["msg_box"])
        assertTrue("_id" !in values && "thread_id" !in values && "creator" !in values)
    }

    @Test
    fun conversationMembersFromBackupOrFromAddresses() {
        assertEquals(listOf("a", "b"), MmsMatching.conversationMembers(picture.copy(members = listOf("a", "b"))))
        // Received one-to-one: just the sender (not this phone's number)
        assertEquals(listOf("5550777"), MmsMatching.conversationMembers(picture))
        // Received group: sender and the other recipients
        val group = picture.copy(addr = listOf(MmsAddr("5550777", 137), MmsAddr("+15555215554", 151), MmsAddr("5552049", 151)))
        assertEquals(listOf("5550777", "+15555215554", "5552049"), MmsMatching.conversationMembers(group))
        // Sent: every recipient
        val sent = MmsRecord(msgBox = 2, addr = listOf(MmsAddr("insert-address-token", 137), MmsAddr("5550777", 151), MmsAddr("5552049", 130)))
        assertEquals(listOf("5550777", "5552049"), MmsMatching.conversationMembers(sent))
    }

    @Test
    fun storedKeysUseAndroidNames() {
        val line = BackupFormat.encodeMms(picture.copy(members = listOf("5550777")))
        listOf("\"msg_box\"", "\"date\"", "\"members\"", "\"addr\"", "\"parts\"", "\"ct\"", "\"file\"", "\"text\"").forEach {
            assertTrue(it in line, "missing $it in $line")
        }
        assertEquals(picture.copy(members = listOf("5550777")), BackupFormat.decodeMms(line))
        assertEquals(1, MmsMatching.fileCount(picture))
        assertEquals("mms/parts/11_1", BackupFormat.mmsPartEntry(11, 1))
    }
}

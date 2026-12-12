package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.BlockedMatching
import com.ironveil.arksms.backup.BlockedRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BlockedMatchingTest {
    @Test
    fun blockedNumberRoundTripsWithAndroidNames() {
        val b = BlockedRecord(id = 3, originalNumber = "+1 555-010-0500", e164Number = "+15550100500")
        val line = BackupFormat.encodeBlocked(b)
        assertEquals(b, BackupFormat.decodeBlocked(line))
        assertTrue("\"original_number\"" in line && "\"e164_number\"" in line)
        assertEquals(BlockedRecord(), BackupFormat.decodeBlocked("{}"))
    }

    @Test
    fun numbersWrittenDifferentlyMatch() {
        assertEquals(BlockedMatching.key("+1 555-010-0500"), BlockedMatching.key("5550100500"))
        assertTrue(BlockedMatching.key("5550100500") in BlockedMatching.keys(BlockedRecord(originalNumber = "555 010 0500")))
    }

    @Test
    fun shortCodesAndEmailsKeepEverything() {
        assertNotEquals(BlockedMatching.key("72345"), BlockedMatching.key("12345"))
        assertEquals(BlockedMatching.key("Spam@Example.com"), BlockedMatching.key("spam@example.com"))
    }

    @Test
    fun restoreDropsIdAndEmptyInternationalForm() {
        val r = BlockedMatching.forRestore(BlockedRecord(id = 9, originalNumber = "5550100501", e164Number = ""))!!
        assertNull(r.id)
        assertNull(r.e164Number)
        assertNull(BlockedMatching.forRestore(BlockedRecord(id = 1, originalNumber = " ")))
    }
}

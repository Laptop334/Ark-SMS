package com.ironveil.arksms

import com.ironveil.arksms.backup.SmsMatching
import com.ironveil.arksms.backup.SmsRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmsMatchingTest {
    private val t = 1_765_400_000_123L

    @Test
    fun sameTextTwiceMatches() {
        assertEquals(SmsMatching.key("5550100001", t, 1, "Hi"), SmsMatching.key("5550100001", t, 1, "Hi"))
    }

    @Test
    fun sameTimeDifferentBodyDoesNotMatch() {
        assertNotEquals(SmsMatching.key("5550100001", t, 1, "Hi"), SmsMatching.key("5550100001", t, 1, "Hi!"))
    }

    @Test
    fun differentTypeOrNumberDoesNotMatch() {
        assertNotEquals(SmsMatching.key("5550100001", t, 1, "Hi"), SmsMatching.key("5550100001", t, 2, "Hi"))
        assertNotEquals(SmsMatching.key("5550100001", t, 1, "Hi"), SmsMatching.key("5550100002", t, 1, "Hi"))
    }

    @Test
    fun timeMatchesToTheSecond() {
        assertEquals(SmsMatching.key("555", 1_000_000L, 1, "x"), SmsMatching.key("555", 1_000_999L, 1, "x"))
        assertNotEquals(SmsMatching.key("555", 1_000_000L, 1, "x"), SmsMatching.key("555", 1_001_000L, 1, "x"))
    }

    @Test
    fun numberFormatsMatch() {
        val n = SmsMatching.normalizeAddress("5550100001")
        listOf("+1 555-010-0001", "+15550100001", "(555) 010-0001", "1 555 010 0001", "555.010.0001")
            .forEach { assertEquals(n, SmsMatching.normalizeAddress(it), it) }
        assertEquals(SmsMatching.key("+1 555-010-0001", t, 1, "Hi"), SmsMatching.key("5550100001", t, 1, "Hi"))
    }

    @Test
    fun shortCodesAndNamesStayWhole() {
        assertEquals("12345", SmsMatching.normalizeAddress("12345"))
        assertEquals("amazon", SmsMatching.normalizeAddress("AMAZON"))
        assertNotEquals(SmsMatching.normalizeAddress("12345"), SmsMatching.normalizeAddress("2345"))
        assertEquals("", SmsMatching.normalizeAddress(null))
    }

    @Test
    fun textsWaitingToSendComeBackAsFailed() {
        assertEquals(SmsMatching.TYPE_FAILED, SmsMatching.restoredType(SmsMatching.TYPE_OUTBOX))
        assertEquals(SmsMatching.TYPE_FAILED, SmsMatching.restoredType(SmsMatching.TYPE_QUEUED))
        assertEquals(1, SmsMatching.restoredType(1))
        assertEquals(2, SmsMatching.restoredType(2))
        assertEquals(3, SmsMatching.restoredType(3))
        assertNull(SmsMatching.restoredType(null))
    }

    @Test
    fun restoreLeavesOutIdThreadContactAndCreator() {
        val r = SmsRecord(
            id = 9, threadId = 4, address = "555", person = 2, date = t, dateSent = t - 5, type = 4,
            read = 1, seen = 1, body = "Hi", creator = "x", subId = 1, locked = 0, status = -1
        )
        val values = SmsMatching.insertValues(SmsMatching.forRestore(r))
        listOf("_id", "thread_id", "person", "creator").forEach { assertFalse(it in values, it) }
        assertEquals(5, values["type"]) // outbox → failed
        assertEquals("Hi", values["body"])
        assertEquals(t, values["date"])
        assertEquals(1L, values["sub_id"])
        assertTrue(values.values.none { it == null })
    }
}

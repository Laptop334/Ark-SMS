package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.CallMatching
import com.ironveil.arksms.backup.CallRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CallMatchingTest {
    private val call = CallRecord(
        id = 7, number = "+1 555-010-1001", date = 1_797_000_120_456, duration = 754, type = 2,
        isNew = 1, presentation = 1, countryIso = "US", cachedName = "Sam"
    )

    @Test
    fun callRoundTripsThroughJson() {
        assertEquals(call, BackupFormat.decodeCall(BackupFormat.encodeCall(call)))
    }

    @Test
    fun keysUseAndroidColumnNames() {
        val line = BackupFormat.encodeCall(call)
        listOf("\"_id\"", "\"number\"", "\"date\"", "\"duration\"", "\"type\"", "\"new\"", "\"countryiso\"", "\"name\"")
            .forEach { assertTrue(it in line, "$it in $line") }
    }

    @Test
    fun hiddenNumberVeryLongCallAndEmptyFieldsSurvive() {
        val hidden = CallRecord(number = "", date = 1, duration = 360_000L, type = 1, presentation = 2)
        assertEquals(hidden, BackupFormat.decodeCall(BackupFormat.encodeCall(hidden)))
        assertEquals(CallRecord(), BackupFormat.decodeCall("{}"))
        assertEquals(5L, BackupFormat.decodeCall("""{"duration":5,"a_column_from_the_future":"x"}""").duration)
    }

    @Test
    fun sameCallMatchesWhateverTheNumberFormat() {
        val onPhone = call.copy(id = 99, number = "5550101001", date = 1_797_000_120_999, isNew = 0)
        assertEquals(CallMatching.key(call), CallMatching.key(onPhone))
    }

    @Test
    fun differentDurationTypeOrSecondIsADifferentCall() {
        val k = CallMatching.key(call)
        assertNotEquals(k, CallMatching.key(call.copy(duration = 755)))
        assertNotEquals(k, CallMatching.key(call.copy(type = 1)))
        assertNotEquals(k, CallMatching.key(call.copy(date = call.date!! + 1_000)))
    }

    @Test
    fun restoredCallsAreSeenAndHaveNoId() {
        val r = CallMatching.forRestore(call)!!
        assertNull(r.id)
        assertEquals(0, r.isNew)
        assertFalse("_id" in CallMatching.insertValues(r))
        assertEquals(0, CallMatching.insertValues(r)["new"])
    }

    @Test
    fun voicemailIsNotRestored() {
        assertNull(CallMatching.forRestore(call.copy(type = CallMatching.TYPE_VOICEMAIL)))
    }
}

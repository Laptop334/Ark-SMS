package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupCategory
import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.BackupJobState
import com.ironveil.arksms.backup.BackupManifest
import com.ironveil.arksms.backup.CategoryProgress
import com.ironveil.arksms.backup.SmsRecord
import com.ironveil.arksms.backup.formatBytes
import com.ironveil.arksms.backup.formatCount
import com.ironveil.arksms.backup.formatDuration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupFormatTest {
    private val full = SmsRecord(
        id = 42, threadId = 7, address = "+1 555-0100", person = 3, date = 1_765_400_000_123,
        dateSent = 1_765_400_000_000, protocol = 0, read = 1, status = -1, type = 1,
        replyPathPresent = 0, subject = "Hi", body = "Hello", serviceCenter = "+15550000",
        locked = 0, subId = 1, errorCode = 0, creator = "com.google.android.apps.messaging", seen = 1
    )

    private fun roundTrip(r: SmsRecord) = BackupFormat.decodeSms(BackupFormat.encodeSms(r))

    @Test
    fun smsRoundTripKeepsEveryField() = assertEquals(full, roundTrip(full))

    @Test
    fun smsRoundTripEmoji() {
        val r = full.copy(body = "Happy birthday 🎉🎂 👨‍👩‍👧 café ñ 日本語 مرحبا")
        assertEquals(r, roundTrip(r))
    }

    @Test
    fun smsRoundTripLongTextWithLineBreaksStaysOnOneLine() {
        val body = buildString { repeat(2_000) { append("line $it \"quoted\" \\ tab\t\n") } }
        val line = BackupFormat.encodeSms(full.copy(body = body))
        assertFalse(line.contains('\n'), "one text must be one line of sms.jsonl")
        assertEquals(body, BackupFormat.decodeSms(line).body)
    }

    @Test
    fun smsRoundTripNullFields() {
        val r = SmsRecord(date = 1L, type = 3) // a draft: no address, no body
        assertEquals(r, roundTrip(r))
        assertEquals(SmsRecord(), roundTrip(SmsRecord()))
    }

    @Test
    fun smsUsesAndroidColumnNamesAsKeys() {
        val line = BackupFormat.encodeSms(full)
        listOf("\"_id\"", "\"thread_id\"", "\"date_sent\"", "\"reply_path_present\"", "\"service_center\"", "\"sub_id\"")
            .forEach { assertTrue(line.contains(it), "missing $it") }
    }

    @Test
    fun manifestRoundTrip() {
        val m = BackupManifest(
            appVersion = "0.1.1", appVersionCode = 2, phoneModel = "Google Pixel", androidVersion = "16",
            androidSdk = 36, createdAt = 1_765_400_000_000, included = listOf("sms"), counts = mapOf("sms" to 18_532)
        )
        assertEquals(m, BackupFormat.decodeManifest(BackupFormat.encodeManifest(m)))
    }

    @Test
    fun manifestReadsVersion1Text() {
        val text = """{"formatVersion":1,"appName":"Ark SMS","appVersion":"0.1.1","appVersionCode":2,
            "phoneModel":"Google Pixel","androidVersion":"16","androidSdk":36,"createdAt":1765400000000,
            "included":["sms"],"counts":{"sms":3}}"""
        val m = BackupFormat.decodeManifest(text)
        assertEquals(1, m.formatVersion)
        assertEquals(3, m.counts["sms"])
        assertEquals(listOf("sms"), m.included)
    }

    @Test
    fun unknownKeysAreIgnoredAndMissingKeysGetDefaults() {
        val m = BackupFormat.decodeManifest("""{"formatVersion":9,"somethingNew":{"a":1},"counts":{"sms":5}}""")
        assertEquals(9, m.formatVersion)
        assertEquals(5, m.counts["sms"])
        assertEquals("", m.phoneModel)
        assertEquals(0L, m.createdAt)
        val r = BackupFormat.decodeSms("""{"body":"hi","newField":true}""")
        assertEquals("hi", r.body)
        assertNull(r.address)
    }

    @Test
    fun fileName() {
        val name = BackupFormat.fileName(2026, 12, 1, 9, 5)
        assertEquals("ArkSMS_backup_2026-12-01_0905.zip", name)
        assertTrue(BackupFormat.isBackupFileName(name))
        assertFalse(BackupFormat.isBackupFileName("holiday.zip"))
    }

    @Test
    fun categoryKeysNeverChange() {
        assertEquals(listOf("sms", "mms", "calls", "contacts", "blocked"), BackupCategory.entries.map { it.key })
    }

    @Test
    fun progressFractionAndTimeLeft() {
        val s = BackupJobState.Running("f", listOf(CategoryProgress(BackupCategory.SMS, 250, 1000)), elapsedMillis = 10_000)
        assertEquals(0.25f, s.fraction)
        assertEquals(30_000L, s.millisLeft)
        assertEquals(0f, BackupJobState.Running("f", listOf(CategoryProgress(BackupCategory.SMS, 0, 0)), 0).fraction)
        assertNull(BackupJobState.Running("f", listOf(CategoryProgress(BackupCategory.SMS, 0, 10)), 5_000).millisLeft)
    }

    @Test
    fun formatting() {
        assertEquals("18,532", formatCount(18_532))
        assertEquals("999", formatCount(999))
        assertEquals("1,000,000", formatCount(1_000_000))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("2.0 MB", formatBytes(2L * 1024 * 1024))
        assertEquals("42 s", formatDuration(42_000))
        assertEquals("1 min 5 s", formatDuration(65_000))
    }
}

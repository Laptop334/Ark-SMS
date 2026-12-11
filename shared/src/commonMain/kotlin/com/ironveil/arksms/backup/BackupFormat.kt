package com.ironveil.arksms.backup

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The backup file format (plan §5). One `.zip` per backup:
 * - `manifest.json` (written first, so the file list reads it quickly): [BackupManifest]
 * - `sms.jsonl`: one [SmsRecord] per line
 * - `calls.jsonl`: one [CallRecord] per line (from 0.1.3; older files just don't have it)
 *
 * Rules: [FORMAT_VERSION] goes up when the format changes; **never rename a stored key** (the
 * `@SerialName`s below); unknown keys are ignored and missing keys get defaults, so older files
 * always import.
 */
object BackupFormat {
    const val FORMAT_VERSION = 1
    const val MANIFEST_ENTRY = "manifest.json"
    const val SMS_ENTRY = "sms.jsonl"
    const val CALLS_ENTRY = "calls.jsonl"
    const val FILE_PREFIX = "ArkSMS_backup_"
    const val FILE_EXTENSION = ".zip"

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        coerceInputValues = true
    }

    /** `ArkSMS_backup_YYYY-MM-DD_HHmm.zip` */
    fun fileName(year: Int, month: Int, day: Int, hour: Int, minute: Int): String =
        FILE_PREFIX + "$year-${two(month)}-${two(day)}_${two(hour)}${two(minute)}" + FILE_EXTENSION

    fun isBackupFileName(name: String): Boolean =
        name.startsWith(FILE_PREFIX) && name.endsWith(FILE_EXTENSION)

    fun encodeSms(record: SmsRecord): String = json.encodeToString(SmsRecord.serializer(), record)
    fun decodeSms(line: String): SmsRecord = json.decodeFromString(SmsRecord.serializer(), line)
    fun encodeCall(record: CallRecord): String = json.encodeToString(CallRecord.serializer(), record)
    fun decodeCall(line: String): CallRecord = json.decodeFromString(CallRecord.serializer(), line)
    fun encodeManifest(m: BackupManifest): String = json.encodeToString(BackupManifest.serializer(), m)
    fun decodeManifest(text: String): BackupManifest = json.decodeFromString(BackupManifest.serializer(), text)

    private fun two(n: Int) = n.toString().padStart(2, '0')
}

/** What a backup can hold. [key] is stored in files: never change it. */
enum class BackupCategory(
    val key: String,
    val label: String,
    val availableNow: Boolean,
    /** What one item is called, in the plural ("texts", "calls"). */
    val items: String
) {
    SMS("sms", "Texts", true, "texts"),
    MMS("mms", "Picture messages (MMS)", false, "picture messages"),
    CALLS("calls", "Call log", true, "calls"),
    CONTACTS("contacts", "Contacts", false, "contacts"),
    BLOCKED("blocked", "Blocked numbers", false, "blocked numbers");

    /** The file in the backup zip holding this category, if it has one yet. */
    val entry: String?
        get() = when (this) {
            SMS -> BackupFormat.SMS_ENTRY
            CALLS -> BackupFormat.CALLS_ENTRY
            else -> null
        }

    companion object {
        fun byKey(key: String) = entries.firstOrNull { it.key == key }
    }
}

@Serializable
data class BackupManifest(
    @SerialName("formatVersion") val formatVersion: Int = BackupFormat.FORMAT_VERSION,
    @SerialName("appName") val appName: String = "Ark SMS",
    @SerialName("appVersion") val appVersion: String = "",
    @SerialName("appVersionCode") val appVersionCode: Long = 0,
    @SerialName("phoneModel") val phoneModel: String = "",
    @SerialName("androidVersion") val androidVersion: String = "",
    @SerialName("androidSdk") val androidSdk: Int = 0,
    /** When the backup was made, milliseconds since 1970 (UTC). */
    @SerialName("createdAt") val createdAt: Long = 0,
    /** [BackupCategory.key]s that were ticked. */
    @SerialName("included") val included: List<String> = emptyList(),
    /** Items saved per [BackupCategory.key]. */
    @SerialName("counts") val counts: Map<String, Int> = emptyMap()
)

/**
 * One text, with Android's own `Telephony.Sms` column names as keys. Every field is optional:
 * a phone that lacks a column just leaves it out.
 */
@Serializable
data class SmsRecord(
    @SerialName("_id") val id: Long? = null,
    @SerialName("thread_id") val threadId: Long? = null,
    @SerialName("address") val address: String? = null,
    @SerialName("person") val person: Long? = null,
    @SerialName("date") val date: Long? = null,
    @SerialName("date_sent") val dateSent: Long? = null,
    @SerialName("protocol") val protocol: Int? = null,
    @SerialName("read") val read: Int? = null,
    @SerialName("status") val status: Int? = null,
    @SerialName("type") val type: Int? = null,
    @SerialName("reply_path_present") val replyPathPresent: Int? = null,
    @SerialName("subject") val subject: String? = null,
    @SerialName("body") val body: String? = null,
    @SerialName("service_center") val serviceCenter: String? = null,
    @SerialName("locked") val locked: Int? = null,
    @SerialName("sub_id") val subId: Long? = null,
    @SerialName("error_code") val errorCode: Int? = null,
    @SerialName("creator") val creator: String? = null,
    @SerialName("seen") val seen: Int? = null
)

/**
 * One call-log entry, with Android's own `CallLog.Calls` column names as keys. Every field is
 * optional: a phone that lacks a column just leaves it out.
 */
@Serializable
data class CallRecord(
    @SerialName("_id") val id: Long? = null,
    @SerialName("number") val number: String? = null,
    @SerialName("date") val date: Long? = null,
    /** Seconds. */
    @SerialName("duration") val duration: Long? = null,
    /** 1 incoming, 2 outgoing, 3 missed, 4 voicemail, 5 rejected, 6 blocked, 7 answered elsewhere. */
    @SerialName("type") val type: Int? = null,
    @SerialName("new") val isNew: Int? = null,
    @SerialName("is_read") val isRead: Int? = null,
    @SerialName("presentation") val presentation: Int? = null,
    @SerialName("features") val features: Int? = null,
    @SerialName("countryiso") val countryIso: String? = null,
    @SerialName("geocoded_location") val geocodedLocation: String? = null,
    @SerialName("post_dial_digits") val postDialDigits: String? = null,
    @SerialName("via_number") val viaNumber: String? = null,
    @SerialName("subscription_component_name") val phoneAccountComponent: String? = null,
    @SerialName("subscription_id") val phoneAccountId: String? = null,
    @SerialName("data_usage") val dataUsage: Long? = null,
    @SerialName("name") val cachedName: String? = null,
    @SerialName("numbertype") val cachedNumberType: Int? = null,
    @SerialName("numberlabel") val cachedNumberLabel: String? = null,
    @SerialName("block_reason") val blockReason: Int? = null,
    @SerialName("call_screening_app_name") val callScreeningAppName: String? = null,
    @SerialName("call_screening_component_name") val callScreeningComponent: String? = null,
    @SerialName("missed_reason") val missedReason: Long? = null
)

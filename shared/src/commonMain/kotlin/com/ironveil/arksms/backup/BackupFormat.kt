package com.ironveil.arksms.backup

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The backup file format (plan §5). One `.zip` per backup:
 * - `manifest.json` (written first, so the file list reads it quickly): [BackupManifest]
 * - `sms.jsonl`: one [SmsRecord] per line
 * - `calls.jsonl`: one [CallRecord] per line (from 0.1.3; older files just don't have it)
 * - `contacts.jsonl`: one [ContactRecord] per line (from 0.1.4): what Ark SMS restores from
 * - `contacts.vcf`: the same contacts as standard vCards made by Android, for any contacts app
 * - `blocked.jsonl`: one [BlockedRecord] per line (from 0.1.5)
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
    const val CONTACTS_ENTRY = "contacts.jsonl"
    const val CONTACTS_VCF_ENTRY = "contacts.vcf"
    const val BLOCKED_ENTRY = "blocked.jsonl"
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
    fun encodeContact(record: ContactRecord): String = json.encodeToString(ContactRecord.serializer(), record)
    fun decodeContact(line: String): ContactRecord = json.decodeFromString(ContactRecord.serializer(), line)
    fun encodeBlocked(record: BlockedRecord): String = json.encodeToString(BlockedRecord.serializer(), record)
    fun decodeBlocked(line: String): BlockedRecord = json.decodeFromString(BlockedRecord.serializer(), line)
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
    CONTACTS("contacts", "Contacts", true, "contacts"),
    BLOCKED("blocked", "Blocked numbers", true, "blocked numbers");

    /** The file in the backup zip holding this category, if it has one yet. */
    val entry: String?
        get() = when (this) {
            SMS -> BackupFormat.SMS_ENTRY
            CALLS -> BackupFormat.CALLS_ENTRY
            CONTACTS -> BackupFormat.CONTACTS_ENTRY
            BLOCKED -> BackupFormat.BLOCKED_ENTRY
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

/**
 * One contact as the phone stores it (one "raw contact": a contact from one account), with
 * Android's own `ContactsContract` column names as keys. Every field is optional.
 */
@Serializable
data class ContactRecord(
    @SerialName("_id") val id: Long? = null,
    /** The account it came from (kept for information; restore puts it where Andy picks). */
    @SerialName("account_type") val accountType: String? = null,
    @SerialName("account_name") val accountName: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("starred") val starred: Int? = null,
    @SerialName("custom_ringtone") val customRingtone: String? = null,
    @SerialName("send_to_voicemail") val sendToVoicemail: Int? = null,
    /** Its details: name, numbers, emails, addresses, photo… one row each. */
    @SerialName("data") val data: List<ContactData> = emptyList()
)

/**
 * One detail of a contact: a row of Android's `ContactsContract.Data` table. What `data1`…
 * `data15` mean depends on [mimetype] (for a phone number `data1` is the number, `data2` its
 * type…). A photo's bytes go in [data15Base64].
 */
@Serializable
data class ContactData(
    @SerialName("mimetype") val mimetype: String? = null,
    @SerialName("is_primary") val isPrimary: Int? = null,
    @SerialName("is_super_primary") val isSuperPrimary: Int? = null,
    @SerialName("data1") val data1: String? = null,
    @SerialName("data2") val data2: String? = null,
    @SerialName("data3") val data3: String? = null,
    @SerialName("data4") val data4: String? = null,
    @SerialName("data5") val data5: String? = null,
    @SerialName("data6") val data6: String? = null,
    @SerialName("data7") val data7: String? = null,
    @SerialName("data8") val data8: String? = null,
    @SerialName("data9") val data9: String? = null,
    @SerialName("data10") val data10: String? = null,
    @SerialName("data11") val data11: String? = null,
    @SerialName("data12") val data12: String? = null,
    @SerialName("data13") val data13: String? = null,
    @SerialName("data14") val data14: String? = null,
    @SerialName("data15") val data15: String? = null,
    /** A photo (or any other binary `data15`), Base64. Full size when the phone had it. */
    @SerialName("data15_base64") val data15Base64: String? = null
) {
    /** `data1`…`data14` by number (1-based), for writing them back. */
    fun dataColumns(): List<Pair<String, String>> = listOfNotNull(
        data1?.let { "data1" to it }, data2?.let { "data2" to it }, data3?.let { "data3" to it },
        data4?.let { "data4" to it }, data5?.let { "data5" to it }, data6?.let { "data6" to it },
        data7?.let { "data7" to it }, data8?.let { "data8" to it }, data9?.let { "data9" to it },
        data10?.let { "data10" to it }, data11?.let { "data11" to it }, data12?.let { "data12" to it },
        data13?.let { "data13" to it }, data14?.let { "data14" to it }, data15?.let { "data15" to it }
    )
}

/** One blocked number, with Android's own `BlockedNumberContract` column names as keys. */
@Serializable
data class BlockedRecord(
    @SerialName("_id") val id: Long? = null,
    /** The number (or email, or short code) as it was blocked. */
    @SerialName("original_number") val originalNumber: String? = null,
    /** The same number in international form, when Android worked it out. */
    @SerialName("e164_number") val e164Number: String? = null
)

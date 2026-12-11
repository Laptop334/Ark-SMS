package com.ironveil.arksms.backup

/**
 * "Skip what's there" for texts (plan §5): a text is already on the phone when the number,
 * the time (to the second), the type and the body all match. Keys are 64-bit hashes so a phone
 * with 100,000+ texts needs only a few MB to remember them.
 */
object SmsMatching {
    /** Android's text types (`Telephony.Sms.MESSAGE_TYPE_*`). */
    const val TYPE_OUTBOX = 4
    const val TYPE_FAILED = 5
    const val TYPE_QUEUED = 6

    /**
     * Numbers compare by their last 10 digits, so `+1 555-010-0001` and `5550100001` match.
     * Short codes keep all their digits; names like "AMAZON" compare without case or spaces.
     */
    fun normalizeAddress(address: String?): String {
        if (address == null) return ""
        val digits = address.filter { it.isDigit() }
        return if (digits.length >= 7 && digits.length * 2 >= address.count { !it.isWhitespace() }) {
            digits.takeLast(10)
        } else {
            address.filterNot { it.isWhitespace() }.lowercase()
        }
    }

    fun key(address: String?, dateMillis: Long?, type: Int?, body: String?): Long =
        hash("${normalizeAddress(address)}\u0001${(dateMillis ?: 0) / 1000}\u0001${type ?: 0}\u0001${body ?: ""}")

    fun key(r: SmsRecord): Long = key(r.address, r.date, r.type, r.body)

    /**
     * Ark SMS never sends a text: texts that were waiting to go out (outbox, queued) come back
     * as failed, so no texting app sends them after a restore.
     */
    fun restoredType(type: Int?): Int? = when (type) {
        TYPE_OUTBOX, TYPE_QUEUED -> TYPE_FAILED
        else -> type
    }

    /**
     * The text as it is written back: Android picks the new row's id and conversation (thread)
     * itself, so those aren't copied, nor the contact link (`person`) or `creator`.
     */
    fun forRestore(r: SmsRecord): SmsRecord =
        r.copy(id = null, threadId = null, person = null, creator = null, type = restoredType(r.type))

    /** The columns written for a restored text, by Android's column names. Nulls are left out. */
    fun insertValues(r: SmsRecord): Map<String, Any> = buildMap {
        r.address?.let { put("address", it) }
        r.body?.let { put("body", it) }
        r.date?.let { put("date", it) }
        r.dateSent?.let { put("date_sent", it) }
        r.type?.let { put("type", it) }
        r.read?.let { put("read", it) }
        r.seen?.let { put("seen", it) }
        r.status?.let { put("status", it) }
        r.subject?.let { put("subject", it) }
        r.serviceCenter?.let { put("service_center", it) }
        r.locked?.let { put("locked", it) }
        r.subId?.let { put("sub_id", it) }
        r.errorCode?.let { put("error_code", it) }
        r.protocol?.let { put("protocol", it) }
        r.replyPathPresent?.let { put("reply_path_present", it) }
    }

    /** FNV-1a, 64 bits: small, fast and the same on every phone. */
    internal fun hash(s: String): Long {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (b in s.encodeToByteArray()) {
            h = h xor (b.toLong() and 0xff)
            h *= 0x100000001b3L
        }
        return h
    }
}

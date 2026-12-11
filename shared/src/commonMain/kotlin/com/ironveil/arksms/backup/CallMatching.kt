package com.ironveil.arksms.backup

/**
 * "Skip what's there" for the call log (plan §5): a call is already on the phone when the
 * number (last 10 digits, as for texts), the time (to the second), the duration and the type
 * all match. Keys are 64-bit hashes, like [SmsMatching].
 */
object CallMatching {
    const val TYPE_VOICEMAIL = 4

    fun key(number: String?, dateMillis: Long?, duration: Long?, type: Int?): Long =
        SmsMatching.hash(
            "${SmsMatching.normalizeAddress(number)}\u0001${(dateMillis ?: 0) / 1000}\u0001${duration ?: 0}\u0001${type ?: 0}"
        )

    fun key(c: CallRecord): Long = key(c.number, c.date, c.duration, c.type)

    /**
     * The call as it is written back, or null if Android won't let Ark SMS add it: voicemail
     * entries can only be added by the voicemail app. Android picks the new row's id. Restored
     * calls are marked as already seen (`new` = 0) so the Phone app doesn't raise a missed-call
     * alert for every old missed call.
     */
    fun forRestore(c: CallRecord): CallRecord? =
        if (c.type == TYPE_VOICEMAIL) null else c.copy(id = null, isNew = 0)

    /** The columns written for a restored call, by Android's column names. Nulls are left out. */
    fun insertValues(c: CallRecord): Map<String, Any> = buildMap {
        c.number?.let { put("number", it) }
        c.date?.let { put("date", it) }
        c.duration?.let { put("duration", it) }
        c.type?.let { put("type", it) }
        c.isNew?.let { put("new", it) }
        c.isRead?.let { put("is_read", it) }
        c.presentation?.let { put("presentation", it) }
        c.features?.let { put("features", it) }
        c.countryIso?.let { put("countryiso", it) }
        c.geocodedLocation?.let { put("geocoded_location", it) }
        c.postDialDigits?.let { put("post_dial_digits", it) }
        c.viaNumber?.let { put("via_number", it) }
        c.phoneAccountComponent?.let { put("subscription_component_name", it) }
        c.phoneAccountId?.let { put("subscription_id", it) }
        c.dataUsage?.let { put("data_usage", it) }
        c.cachedName?.let { put("name", it) }
        c.cachedNumberType?.let { put("numbertype", it) }
        c.cachedNumberLabel?.let { put("numberlabel", it) }
        c.blockReason?.let { put("block_reason", it) }
        c.callScreeningAppName?.let { put("call_screening_app_name", it) }
        c.callScreeningComponent?.let { put("call_screening_component_name", it) }
        c.missedReason?.let { put("missed_reason", it) }
    }
}

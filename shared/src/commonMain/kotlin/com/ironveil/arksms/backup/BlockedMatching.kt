package com.ironveil.arksms.backup

/**
 * "Skip what's there" for blocked numbers (plan §5): a number is already blocked when its
 * normalized form (last 10 digits; short codes and names keep everything) matches, by its own
 * form or its international form.
 */
object BlockedMatching {
    fun key(number: String?): Long = SmsMatching.hash("b\u0001${SmsMatching.normalizeAddress(number)}")

    /** One key per form Android kept (as blocked, international). */
    fun keys(b: BlockedRecord): List<Long> =
        listOfNotNull(b.originalNumber, b.e164Number).filter { it.isNotBlank() }.map(::key).distinct()

    /** The number as it is written back (Android picks the id), or null if it has no number. */
    fun forRestore(b: BlockedRecord): BlockedRecord? =
        if (b.originalNumber.isNullOrBlank()) null else b.copy(id = null, e164Number = b.e164Number?.takeIf { it.isNotBlank() })
}

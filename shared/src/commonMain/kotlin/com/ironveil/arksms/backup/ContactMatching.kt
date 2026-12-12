package com.ironveil.arksms.backup

/**
 * "Skip what's there" for contacts (plan §5): a contact is already on the phone when it has the
 * same name and shares at least one phone number or email. A contact with no number or email
 * matches on its name alone. Keys are 64-bit hashes, like [SmsMatching].
 */
object ContactMatching {
    const val NAME = "vnd.android.cursor.item/name"
    const val PHONE = "vnd.android.cursor.item/phone_v2"
    const val EMAIL = "vnd.android.cursor.item/email_v2"
    const val PHOTO = "vnd.android.cursor.item/photo"

    /**
     * The kinds of detail Ark SMS writes back: Android's standard ones. Group memberships belong
     * to one account, and other apps' rows (WhatsApp, Signal…) only make sense to those apps, so
     * they stay in the backup but aren't restored.
     */
    val RESTORED_KINDS = setOf(
        NAME, PHONE, EMAIL, PHOTO,
        "vnd.android.cursor.item/postal-address_v2",
        "vnd.android.cursor.item/organization",
        "vnd.android.cursor.item/im",
        "vnd.android.cursor.item/nickname",
        "vnd.android.cursor.item/note",
        "vnd.android.cursor.item/website",
        "vnd.android.cursor.item/contact_event",
        "vnd.android.cursor.item/relation",
        "vnd.android.cursor.item/sip_address",
        "vnd.android.cursor.item/identity"
    )

    /** Names compare without case or extra spaces. */
    fun normalizeName(name: String?): String =
        name.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").lowercase()

    fun nameKey(name: String?): Long = SmsMatching.hash("${normalizeName(name)}\u0001")
    fun phoneKey(name: String?, number: String?): Long =
        SmsMatching.hash("${normalizeName(name)}\u0001p\u0001${SmsMatching.normalizeAddress(number)}")
    fun emailKey(name: String?, email: String?): Long =
        SmsMatching.hash("${normalizeName(name)}\u0001e\u0001${email.orEmpty().trim().lowercase()}")

    /** The contact's name: its name detail, or the name the phone showed for it. */
    fun name(c: ContactRecord): String? =
        c.data.firstOrNull { it.mimetype == NAME && !it.data1.isNullOrBlank() }?.data1 ?: c.displayName

    /** The keys to look for: any one already on the phone means the contact is there. */
    fun keys(c: ContactRecord): List<Long> {
        val name = name(c)
        val keys = c.data.mapNotNull {
            when {
                it.data1.isNullOrBlank() -> null
                it.mimetype == PHONE -> phoneKey(name, it.data1)
                it.mimetype == EMAIL -> emailKey(name, it.data1)
                else -> null
            }
        }
        return keys.ifEmpty { listOf(nameKey(name)) }
    }

    /** The keys a contact adds once it's on the phone: [keys] plus its name alone. */
    fun rememberKeys(c: ContactRecord): List<Long> = keys(c) + nameKey(name(c))

    /**
     * The contact as it is written back (only [RESTORED_KINDS]; Android picks the new id and the
     * account is the one Andy picks), or null if it has none of those details.
     */
    fun forRestore(c: ContactRecord): ContactRecord? {
        val kept = c.data.filter { it.mimetype in RESTORED_KINDS }
        return if (kept.isEmpty()) null else c.copy(id = null, data = kept)
    }

    /**
     * Whether a restore of [contacts] would add any: one that can be restored and isn't on the
     * phone yet ([existingKeys]). Stops at the first one, so a backup full of new contacts
     * answers at once.
     */
    fun anyMissing(contacts: Iterator<ContactRecord>, existingKeys: Set<Long>): Boolean {
        for (c in contacts) {
            val restorable = forRestore(c) ?: continue
            if (keys(restorable).none { it in existingKeys }) return true
        }
        return false
    }
}

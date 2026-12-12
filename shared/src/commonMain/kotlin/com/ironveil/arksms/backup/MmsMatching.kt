package com.ironveil.arksms.backup

/**
 * "Skip what's there" for picture messages (decided in the Phase 7 spike): a picture message is
 * already on the phone when its box (received, sent…), its time (to the second), its addresses,
 * its text and the kinds of its attachments all match. Attachment sizes aren't used: reading
 * them means reading every picture already on the phone.
 */
object MmsMatching {
    const val BOX_INBOX = 1
    const val BOX_SENT = 2
    const val BOX_DRAFTS = 3
    const val BOX_OUTBOX = 4

    const val ADDR_FROM = 137
    const val ADDR_TO = 151
    const val ADDR_CC = 130
    const val ADDR_BCC = 129

    /** What Android puts as the sender of a message this phone sent. */
    const val OWN_ADDRESS_TOKEN = "insert-address-token"

    private const val SMIL = "application/smil"

    /** The text of a message: its plain-text parts, joined. */
    fun text(parts: List<MmsPartRecord>): String =
        parts.filter { it.contentType.equals("text/plain", ignoreCase = true) }.joinToString("\n") { it.text ?: "" }

    /** The kinds of attachment (not text, not the layout), sorted: `image/jpeg,video/mp4`. */
    fun attachmentKinds(parts: List<MmsPartRecord>): String =
        parts.mapNotNull { it.contentType?.lowercase() }
            .filter { it != "text/plain" && it != SMIL }
            .sorted().joinToString(",")

    fun key(box: Int?, dateSeconds: Long?, addresses: List<String?>, text: String, kinds: String): Long {
        val addrs = addresses.filterNotNull()
            .filter { it.isNotBlank() && it != OWN_ADDRESS_TOKEN }
            .map { SmsMatching.normalizeAddress(it) }
            .distinct().sorted().joinToString(",")
        return SmsMatching.hash("m\u0001${box ?: 0}\u0001${dateSeconds ?: 0}\u0001$addrs\u0001$text\u0001$kinds")
    }

    fun key(r: MmsRecord): Long = key(r.msgBox, r.date, r.addr.map { it.address }, text(r.parts), attachmentKinds(r.parts))

    /**
     * Ark SMS never sends a message: one still waiting to go out (outbox) isn't restored, or the
     * texting app would send it. Null means "not allowed". The id and conversation aren't
     * copied (Android picks them), nor `creator`.
     */
    fun forRestore(r: MmsRecord): MmsRecord? {
        if (r.msgBox == BOX_OUTBOX) return null
        return r.copy(id = null, threadId = null, creator = null)
    }

    /**
     * Who the conversation is with: the saved [MmsRecord.members], or, for a backup without them,
     * worked out from the addresses (the sender and the other recipients of a received group
     * message; every recipient of a sent one). This phone's own number may be among them when it
     * can't be told apart; that only adds it to the group's name.
     */
    fun conversationMembers(r: MmsRecord): List<String> {
        if (r.members.isNotEmpty()) return r.members
        fun of(vararg types: Int) = r.addr.filter { a -> a.type?.let { it in types } == true }.mapNotNull { it.address }
            .filter { it.isNotBlank() && it != OWN_ADDRESS_TOKEN }
        val members = if (r.msgBox == BOX_INBOX || r.msgBox == null && of(ADDR_FROM).isNotEmpty()) {
            val others = of(ADDR_TO, ADDR_CC)
            of(ADDR_FROM) + if (others.size > 1) others else emptyList()
        } else {
            of(ADDR_TO, ADDR_CC, ADDR_BCC)
        }
        return members.distinctBy { SmsMatching.normalizeAddress(it) }
    }

    /**
     * The message's columns as they are written back, by Android's column names. Nulls are left
     * out; so are the id, conversation and `creator` (Android sets them).
     */
    fun insertValues(r: MmsRecord): Map<String, Any> = buildMap {
        r.date?.let { put("date", it) }
        r.dateSent?.let { put("date_sent", it) }
        r.msgBox?.let { put("msg_box", it) }
        r.read?.let { put("read", it) }
        r.seen?.let { put("seen", it) }
        r.textOnly?.let { put("text_only", it) }
        r.messageId?.let { put("m_id", it) }
        r.subject?.let { put("sub", it) }
        r.subjectCharset?.let { put("sub_cs", it) }
        r.contentType?.let { put("ct_t", it) }
        r.contentLocation?.let { put("ct_l", it) }
        r.expiry?.let { put("exp", it) }
        r.messageClass?.let { put("m_cls", it) }
        r.messageType?.let { put("m_type", it) }
        r.version?.let { put("v", it) }
        r.messageSize?.let { put("m_size", it) }
        r.priority?.let { put("pri", it) }
        r.readReport?.let { put("rr", it) }
        r.reportAllowed?.let { put("rpt_a", it) }
        r.responseStatus?.let { put("resp_st", it) }
        r.status?.let { put("st", it) }
        r.transactionId?.let { put("tr_id", it) }
        r.retrieveStatus?.let { put("retr_st", it) }
        r.retrieveText?.let { put("retr_txt", it) }
        r.retrieveTextCharset?.let { put("retr_txt_cs", it) }
        r.readStatus?.let { put("read_status", it) }
        r.contentClass?.let { put("ct_cls", it) }
        r.responseText?.let { put("resp_txt", it) }
        r.deliveryTime?.let { put("d_tm", it) }
        r.deliveryReport?.let { put("d_rpt", it) }
        r.locked?.let { put("locked", it) }
        r.subId?.let { put("sub_id", it) }
    }

    /** A part's columns as written back (its bytes go in separately). */
    fun partValues(p: MmsPartRecord): Map<String, Any> = buildMap {
        p.seq?.let { put("seq", it) }
        p.contentType?.let { put("ct", it) }
        p.name?.let { put("name", it) }
        p.charset?.let { put("chset", it) }
        p.contentDisposition?.let { put("cd", it) }
        p.filename?.let { put("fn", it) }
        p.contentId?.let { put("cid", it) }
        p.contentLocation?.let { put("cl", it) }
        p.ctStart?.let { put("ctt_s", it) }
        p.ctType?.let { put("ctt_t", it) }
        p.text?.let { put("text", it) }
    }

    /** Pictures, videos and audio in a message (parts with bytes). */
    fun fileCount(r: MmsRecord): Int = r.parts.count { it.file != null }
}

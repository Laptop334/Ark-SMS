package com.ironveil.arksms.mms

import java.nio.charset.Charset

/**
 * Reads the two kinds of MMS data a default texting app receives (OMA MMS Encapsulation, WAP
 * WSP encoding):
 * - **M-Notification.ind** (from the WAP push): "a picture message is waiting at this address";
 * - **M-Retrieve.conf** (the downloaded message): headers plus the parts (text, pictures, …).
 *
 * Written for Ark SMS from the published OMA/WAP specs, covering what's needed to save a
 * received message. Unknown headers are skipped using WSP's general value rules, so new or
 * carrier-specific headers don't break it. Plain Java, no Android classes, so tests run it.
 */
data class MmsPdu(
    val messageType: Int,
    val transactionId: String? = null,
    val messageId: String? = null,
    val version: Int? = null,
    /** Seconds since 1970. */
    val date: Long? = null,
    val from: String? = null,
    val to: List<String> = emptyList(),
    val cc: List<String> = emptyList(),
    val bcc: List<String> = emptyList(),
    val subject: String? = null,
    val subjectCharset: Int? = null,
    val contentLocation: String? = null,
    val contentType: String? = null,
    val messageClass: String? = null,
    val priority: Int? = null,
    val messageSize: Long? = null,
    /** Seconds: absolute (since 1970) when [expiryIsRelative] is false, else seconds from now. */
    val expiry: Long? = null,
    val expiryIsRelative: Boolean = false,
    val parts: List<MmsPart> = emptyList()
) {
    companion object {
        const val TYPE_NOTIFICATION_IND = 0x82
        const val TYPE_RETRIEVE_CONF = 0x84
    }
}

class MmsPart(
    val contentType: String,
    val charset: Int? = null,
    val name: String? = null,
    val filename: String? = null,
    val contentId: String? = null,
    val contentLocation: String? = null,
    val data: ByteArray
) {
    val isText get() = contentType.startsWith("text/", ignoreCase = true) || contentType.equals("application/smil", ignoreCase = true)

    /** The part as text, decoded with its own charset (UTF-8 if none is given). */
    fun text(): String = MmsCharsets.decode(data, charset ?: MmsCharsets.UTF_8)
}

class MmsParseException(message: String) : Exception(message)

object MmsCharsets {
    const val UTF_8 = 106

    fun decode(bytes: ByteArray, mib: Int): String {
        val name = when (mib) {
            3 -> "US-ASCII"
            4 -> "ISO-8859-1"
            106 -> "UTF-8"
            1000 -> "UTF-16BE" // ISO-10646-UCS-2
            1013 -> "UTF-16BE"
            1014 -> "UTF-16LE"
            1015 -> "UTF-16"
            17 -> "Shift_JIS"
            2026 -> "Big5"
            2025 -> "GB2312"
            113 -> "GBK"
            114 -> "GB18030"
            36 -> "KS_C_5601-1987"
            38 -> "EUC-KR"
            18 -> "EUC-JP"
            39 -> "ISO-2022-JP"
            in 5..13 -> "ISO-8859-${mib - 3}"
            2252 -> "windows-1252"
            else -> "UTF-8"
        }
        val cs = runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
        return String(bytes, cs)
    }
}

object MmsPduParser {
    // MMS header field codes (without the high bit)
    private const val BCC = 0x01
    private const val CC = 0x02
    private const val CONTENT_LOCATION = 0x03
    private const val CONTENT_TYPE = 0x04
    private const val DATE = 0x05
    private const val EXPIRY = 0x08
    private const val FROM = 0x09
    private const val MESSAGE_CLASS = 0x0A
    private const val MESSAGE_ID = 0x0B
    private const val MESSAGE_TYPE = 0x0C
    private const val MMS_VERSION = 0x0D
    private const val MESSAGE_SIZE = 0x0E
    private const val PRIORITY = 0x0F
    private const val SUBJECT = 0x16
    private const val TO = 0x17
    private const val TRANSACTION_ID = 0x18

    fun parse(bytes: ByteArray): MmsPdu {
        val r = Reader(bytes)
        var pdu = MmsPdu(messageType = 0)
        val to = mutableListOf<String>()
        val cc = mutableListOf<String>()
        val bcc = mutableListOf<String>()
        while (r.hasMore()) {
            val field = r.peek()
            if (field < 0x80) {
                // Application header: token-text name, then a text value
                r.textString(); r.textString()
                continue
            }
            r.byte()
            when (field and 0x7F) {
                MESSAGE_TYPE -> pdu = pdu.copy(messageType = r.byte())
                TRANSACTION_ID -> pdu = pdu.copy(transactionId = r.textString())
                MESSAGE_ID -> pdu = pdu.copy(messageId = r.textString())
                MMS_VERSION -> pdu = pdu.copy(version = r.integer().toInt())
                DATE -> pdu = pdu.copy(date = r.longInteger())
                FROM -> pdu = pdu.copy(from = r.from())
                TO -> to += address(r.encodedString().first)
                CC -> cc += address(r.encodedString().first)
                BCC -> bcc += address(r.encodedString().first)
                SUBJECT -> r.encodedString().let { (s, cs) -> pdu = pdu.copy(subject = s, subjectCharset = cs) }
                CONTENT_LOCATION -> pdu = pdu.copy(contentLocation = r.textString())
                MESSAGE_CLASS -> pdu = pdu.copy(messageClass = r.messageClass())
                PRIORITY -> pdu = pdu.copy(priority = r.byte())
                MESSAGE_SIZE -> pdu = pdu.copy(messageSize = r.longInteger())
                EXPIRY -> r.expiry().let { (v, rel) -> pdu = pdu.copy(expiry = v, expiryIsRelative = rel) }
                CONTENT_TYPE -> {
                    // Always the last header: the message body follows
                    val type = r.contentType().type
                    pdu = pdu.copy(contentType = type)
                    val parts = if (type.startsWith("application/vnd.wap.multipart", true) || type.startsWith("multipart/", true)) {
                        r.multipart()
                    } else if (r.hasMore()) {
                        listOf(MmsPart(contentType = type, data = r.rest()))
                    } else emptyList()
                    pdu = pdu.copy(parts = parts)
                    break
                }
                else -> r.skipValue()
            }
        }
        if (pdu.messageType == 0) throw MmsParseException("no message type")
        return pdu.copy(to = to, cc = cc, bcc = bcc)
    }

    /** `+15551234/TYPE=PLMN` → `+15551234` */
    fun address(raw: String): String = raw.substringBefore("/TYPE=").trim()

    internal data class ContentType(val type: String, val params: Map<Int, Any> = emptyMap(), val textParams: Map<String, String> = emptyMap())

    // WSP parameter codes used by parts and multipart/related
    private const val P_CHARSET = 0x01
    private const val P_TYPE_OLD = 0x03
    private const val P_NAME_OLD = 0x05
    private const val P_FILENAME_OLD = 0x06
    private const val P_TYPE = 0x09
    private const val P_START_OLD = 0x0A
    private const val P_START_INFO_OLD = 0x0B
    private const val P_NAME = 0x17
    private const val P_FILENAME = 0x18
    private const val P_START = 0x19
    private const val P_START_INFO = 0x1A

    // WSP part header codes
    private const val H_CONTENT_LOCATION = 0x0E
    private const val H_CONTENT_DISPOSITION_OLD = 0x2E
    private const val H_CONTENT_ID = 0x40
    private const val H_CONTENT_DISPOSITION = 0x45

    private class Reader(val b: ByteArray, var pos: Int = 0, val end: Int = b.size) {
        fun hasMore() = pos < end
        fun peek(): Int = if (pos < end) b[pos].toInt() and 0xFF else throw MmsParseException("ran out of data")
        fun byte(): Int = peek().also { pos++ }
        fun bytes(n: Int): ByteArray {
            if (n < 0 || pos + n > end) throw MmsParseException("length $n runs past the end")
            return b.copyOfRange(pos, pos + n).also { pos += n }
        }
        fun rest(): ByteArray = bytes(end - pos)

        fun uintvar(): Long {
            var v = 0L
            repeat(5) {
                val x = byte()
                v = (v shl 7) or (x and 0x7F).toLong()
                if (x and 0x80 == 0) return v
            }
            throw MmsParseException("uintvar too long")
        }

        /** Value-length: 0–30 directly, 31 then a uintvar. */
        fun valueLength(): Int {
            val x = byte()
            return when {
                x <= 30 -> x
                x == 31 -> uintvar().toInt()
                else -> throw MmsParseException("bad value length $x")
            }
        }

        /** Text-string (an optional 0x7F quote, or a leading '"' for quoted strings), up to 0x00. */
        fun textBytes(): ByteArray {
            if (peek() == 0x7F || peek() == 0x22) pos++
            val start = pos
            while (pos < end && b[pos].toInt() != 0) pos++
            val out = b.copyOfRange(start, pos)
            if (pos < end) pos++ // the 0x00
            return out
        }
        fun textString(): String = String(textBytes(), Charsets.UTF_8)

        fun longInteger(): Long {
            val n = byte()
            if (n > 30) throw MmsParseException("bad long integer length $n")
            var v = 0L
            repeat(n) { v = (v shl 8) or byte().toLong() }
            return v
        }

        /** Integer-value: a short integer (high bit set) or a long integer. */
        fun integer(): Long = if (peek() and 0x80 != 0) (byte() and 0x7F).toLong() else longInteger()

        /** Encoded-string-value: a text, or a length + charset + text. Returns (text, charset). */
        fun encodedString(): Pair<String, Int?> {
            val x = peek()
            if (x > 31) return textString() to null
            val len = valueLength()
            val stop = pos + len
            val charset = integer().toInt()
            val text = MmsCharsets.decode(textBytes(), charset)
            pos = stop
            return text to charset
        }

        fun from(): String? {
            val len = valueLength()
            val stop = pos + len
            val token = byte()
            val value = if (token == 0x80) address(encodedString().first) else null // 0x81: "insert my address"
            pos = stop
            return value
        }

        fun messageClass(): String = when (peek()) {
            0x80 -> "personal".also { pos++ }
            0x81 -> "advertisement".also { pos++ }
            0x82 -> "informational".also { pos++ }
            0x83 -> "auto".also { pos++ }
            else -> textString()
        }

        fun expiry(): Pair<Long, Boolean> {
            val len = valueLength()
            val stop = pos + len
            val token = byte()
            val v = longInteger()
            pos = stop
            return v to (token == 0x81)
        }

        /** Skips one WSP value of any kind (used for headers Ark SMS doesn't need). */
        fun skipValue() {
            val x = peek()
            when {
                x <= 31 -> { val n = valueLength(); bytes(n) }
                x < 0x80 -> textBytes()
                else -> pos++
            }
        }

        fun contentType(): ContentType {
            val x = peek()
            if (x >= 0x80) return ContentType(wellKnownType(byte() and 0x7F))
            if (x > 31) return ContentType(textString())
            val len = valueLength()
            val stop = pos + len
            val type = when {
                peek() >= 0x80 -> wellKnownType(byte() and 0x7F)
                peek() > 31 -> textString()
                else -> wellKnownType(integer().toInt()) // long-integer type code
            }
            val params = mutableMapOf<Int, Any>()
            val textParams = mutableMapOf<String, String>()
            while (pos < stop) {
                val p = peek()
                if (p < 0x80) {
                    // Untyped parameter: name, then an integer or a text
                    val name = textString()
                    val v = if (peek() in 32..127 || peek() == 0) textString() else integer().toString()
                    textParams[name.lowercase()] = v
                    continue
                }
                pos++
                when (val code = p and 0x7F) {
                    P_CHARSET -> params[code] = if (peek() > 31 && peek() < 0x80) textString() else integer()
                    P_TYPE_OLD, P_TYPE -> params[P_TYPE] = if (peek() >= 0x80) wellKnownType(byte() and 0x7F) else textString()
                    P_NAME_OLD, P_NAME -> params[P_NAME] = textString()
                    P_FILENAME_OLD, P_FILENAME -> params[P_FILENAME] = textString()
                    P_START_OLD, P_START -> params[P_START] = textString()
                    P_START_INFO_OLD, P_START_INFO -> params[P_START_INFO] = textString()
                    else -> skipValue()
                }
            }
            pos = stop
            return ContentType(type, params, textParams)
        }

        fun multipart(): List<MmsPart> {
            val count = uintvar().toInt()
            val parts = ArrayList<MmsPart>(count.coerceAtMost(64))
            repeat(count) {
                val headersLen = uintvar().toInt()
                val dataLen = uintvar().toInt()
                val headersEnd = pos + headersLen
                val ct = contentType()
                var contentId: String? = null
                var contentLocation: String? = null
                var dispositionName: String? = null
                while (pos < headersEnd) {
                    val h = peek()
                    if (h < 0x80) { textString(); textString(); continue }
                    pos++
                    when (h and 0x7F) {
                        H_CONTENT_LOCATION -> contentLocation = textString()
                        H_CONTENT_ID -> contentId = textString().trim('<', '>', '"').let { "<$it>" }
                        H_CONTENT_DISPOSITION_OLD, H_CONTENT_DISPOSITION -> {
                            val len = valueLength()
                            val stop = pos + len
                            if (pos < stop) skipValue() // form-data / attachment / inline
                            while (pos < stop) {
                                val p = peek()
                                if (p >= 0x80 && (p and 0x7F) in listOf(P_FILENAME_OLD, P_FILENAME, P_NAME_OLD, P_NAME)) {
                                    pos++; dispositionName = textString()
                                } else if (p >= 0x80) { pos++; skipValue() } else { textString(); skipValue() }
                            }
                            pos = stop
                        }
                        else -> skipValue()
                    }
                }
                pos = headersEnd
                val data = bytes(dataLen)
                val charset = (ct.params[P_CHARSET] as? Long)?.toInt()
                    ?: (ct.params[P_CHARSET] as? String)?.let { name -> charsetByName(name) }
                    ?: ct.textParams["charset"]?.let { name -> charsetByName(name) }
                parts += MmsPart(
                    contentType = ct.type.lowercase(),
                    charset = charset,
                    name = ct.params[P_NAME] as? String ?: ct.textParams["name"],
                    filename = ct.params[P_FILENAME] as? String ?: dispositionName,
                    contentId = contentId,
                    contentLocation = contentLocation,
                    data = data
                )
            }
            return parts
        }
    }

    private fun charsetByName(name: String): Int? = when (name.lowercase()) {
        "utf-8" -> 106
        "us-ascii" -> 3
        "iso-8859-1" -> 4
        "utf-16" -> 1015
        "iso-10646-ucs-2" -> 1000
        else -> null
    }

    /** WSP well-known content types (WAP-230 table 40). */
    internal fun wellKnownType(code: Int): String = WELL_KNOWN_TYPES.getOrNull(code) ?: "application/octet-stream"

    private val WELL_KNOWN_TYPES = listOf(
        "*/*", "text/*", "text/html", "text/plain", "text/x-hdml", "text/x-ttml", "text/x-vCalendar",
        "text/x-vCard", "text/vnd.wap.wml", "text/vnd.wap.wmlscript", "text/vnd.wap.wta-event",
        "multipart/*", "multipart/mixed", "multipart/form-data", "multipart/byterantes", "multipart/alternative",
        "application/*", "application/java-vm", "application/x-www-form-urlencoded", "application/x-hdmlc",
        "application/vnd.wap.wmlc", "application/vnd.wap.wmlscriptc", "application/vnd.wap.wta-eventc",
        "application/vnd.wap.uaprof", "application/vnd.wap.wtls-ca-certificate",
        "application/vnd.wap.wtls-user-certificate", "application/x-x509-ca-cert", "application/x-x509-user-cert",
        "image/*", "image/gif", "image/jpeg", "image/tiff", "image/png", "image/vnd.wap.wbmp",
        "application/vnd.wap.multipart.*", "application/vnd.wap.multipart.mixed",
        "application/vnd.wap.multipart.form-data", "application/vnd.wap.multipart.byteranges",
        "application/vnd.wap.multipart.alternative", "application/xml", "text/xml", "application/vnd.wap.wbxml",
        "application/x-x968-cross-cert", "application/x-x968-ca-cert", "application/x-x968-user-cert",
        "text/vnd.wap.si", "application/vnd.wap.sic", "text/vnd.wap.sl", "application/vnd.wap.slc",
        "text/vnd.wap.co", "application/vnd.wap.coc", "application/vnd.wap.multipart.related",
        "application/vnd.wap.sia", "text/vnd.wap.connectivity-xml", "application/vnd.wap.connectivity-wbxml",
        "application/pkcs7-mime", "application/vnd.wap.hashed-certificate", "application/vnd.wap.signed-certificate",
        "application/vnd.wap.cert-response", "application/xhtml+xml", "application/wml+xml", "text/css",
        "application/vnd.wap.mms-message", "application/vnd.wap.rollover-certificate",
        "application/vnd.wap.locc+wbxml", "application/vnd.wap.loc+xml", "application/vnd.syncml.dm+wbxml",
        "application/vnd.syncml.dm+xml", "application/vnd.syncml.notification", "application/vnd.wap.xhtml+xml",
        "application/vnd.wv.csp.cir", "application/vnd.oma.dd+xml", "application/vnd.oma.drm.message",
        "application/vnd.oma.drm.content", "application/vnd.oma.drm.rights+xml",
        "application/vnd.oma.drm.rights+wbxml", "application/vnd.wv.csp+xml", "application/vnd.wv.csp+wbxml",
        "application/vnd.syncml.ds.notification", "audio/*", "video/*", "application/vnd.oma.dd2+xml",
        "application/mikey"
    )
}

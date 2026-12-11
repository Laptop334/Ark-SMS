package com.ironveil.arksms

import com.ironveil.arksms.mms.MmsPdu
import com.ironveil.arksms.mms.MmsPduParser
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Sample picture-message data built byte by byte from the OMA MMS encapsulation and WAP WSP
 * specs, the way a carrier sends it.
 */
class MmsPduParserTest {
    private class Pdu {
        val out = ByteArrayOutputStream()
        fun b(vararg x: Int) = apply { x.forEach { out.write(it) } }
        fun text(s: String) = apply { out.write(s.toByteArray(Charsets.UTF_8)); out.write(0) }
        fun bytes(a: ByteArray) = apply { out.write(a) }
        fun uintvar(v: Int) = apply {
            val groups = mutableListOf<Int>()
            var n = v
            do { groups += n and 0x7F; n = n shr 7 } while (n > 0)
            groups.reversed().forEachIndexed { i, g -> out.write(if (i < groups.size - 1) g or 0x80 else g) }
        }
        /** A value-length prefix (short form, or 0x1F + uintvar), then the value. */
        fun withLength(body: Pdu) = apply {
            val a = body.out.toByteArray()
            if (a.size <= 30) out.write(a.size) else { out.write(31); uintvar(a.size) }
            out.write(a)
        }
        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private fun notification() = Pdu()
        .b(0x8C, 0x82)                                   // message type: notification-ind
        .b(0x98).text("T-12345")                          // transaction id
        .b(0x8D, 0x92)                                   // MMS version 1.2
        .b(0x89).withLength(Pdu().b(0x80).text("+15550100001/TYPE=PLMN")) // from
        .b(0x8A, 0x80)                                   // class: personal
        .b(0x8E).b(0x02, 0x0B, 0xB8)                     // size 3000 bytes
        .b(0x88).withLength(Pdu().b(0x81).b(0x03, 0x03, 0xF4, 0x80)) // expires in 259200 s
        .b(0xE1).b(0x05).b(1, 2, 3, 4, 5)                 // a header Ark SMS doesn't know (skipped)
        .b(0x83).text("http://mmsc.example.net/get?id=abc") // content location
        .toByteArray()

    @Test
    fun readsANotification() {
        val pdu = MmsPduParser.parse(notification())
        assertEquals(MmsPdu.TYPE_NOTIFICATION_IND, pdu.messageType)
        assertEquals("T-12345", pdu.transactionId)
        assertEquals(0x12, pdu.version)
        assertEquals("+15550100001", pdu.from)
        assertEquals("personal", pdu.messageClass)
        assertEquals(3000L, pdu.messageSize)
        assertEquals(259200L, pdu.expiry)
        assertTrue(pdu.expiryIsRelative)
        assertEquals("http://mmsc.example.net/get?id=abc", pdu.contentLocation)
        assertTrue(pdu.parts.isEmpty())
    }

    private val jpeg = ByteArray(700) { (it * 7).toByte() }

    private fun groupPictureMessage(): ByteArray {
        val textPart = "Happy birthday 🎉 from all of us".toByteArray(Charsets.UTF_8)
        val smil = "<smil><body><par><img src=\"image.jpg\"/><text src=\"text_0.txt\"/></par></body></smil>".toByteArray()

        fun part(contentType: Pdu, headers: Pdu, data: ByteArray) = Pdu().apply {
            val ct = contentType.toByteArray()
            val h = headers.toByteArray()
            uintvar(ct.size + h.size); uintvar(data.size); bytes(ct); bytes(h); bytes(data)
        }.toByteArray()

        val body = Pdu().uintvar(3)
            // SMIL as a text content type
            .bytes(part(Pdu().text("application/smil"), Pdu().b(0xC0).b(0x22).text("<smil>"), smil))
            // text/plain; charset=utf-8, Content-Location text_0.txt, Content-ID <text0>
            .bytes(part(Pdu().withLength(Pdu().b(0x83).b(0x81, 0xEA)), Pdu().b(0x8E).text("text_0.txt").b(0xC0).b(0x22).text("<text0>"), textPart))
            // image/jpeg; name=image.jpg (well-known type 0x1E, name param 0x85)
            .bytes(part(Pdu().withLength(Pdu().b(0x9E).b(0x85).text("image.jpg")), Pdu().b(0x8E).text("image.jpg"), jpeg))

        return Pdu()
            .b(0x8C, 0x84)                                 // retrieve-conf
            .b(0x98).text("T-12345")
            .b(0x8D, 0x92)
            .b(0x8B).text("msg-789@mmsc")                  // message id
            .b(0x85).b(0x04, 0x69, 0x3A, 0xA3, 0x80)        // date (seconds)
            .b(0x89).withLength(Pdu().b(0x80).text("+15550100001/TYPE=PLMN"))
            .b(0x97).text("+15550100002/TYPE=PLMN")         // to (several)
            .b(0x97).text("+15550100003/TYPE=PLMN")
            .b(0x82).text("+15550100004/TYPE=PLMN")         // cc
            .b(0x96).withLength(Pdu().b(0xEA).text("Party 🎈")) // subject, UTF-8
            .b(0x8F, 0x81)                                 // priority normal
            .b(0x84).withLength(Pdu().b(0xB3).b(0x8A).text("<smil>").b(0x89).text("application/smil")) // multipart/related
            .bytes(body.toByteArray())
            .toByteArray()
    }

    @Test
    fun readsAGroupPictureMessage() {
        val pdu = MmsPduParser.parse(groupPictureMessage())
        assertEquals(MmsPdu.TYPE_RETRIEVE_CONF, pdu.messageType)
        assertEquals("msg-789@mmsc", pdu.messageId)
        assertEquals(0x693AA380L, pdu.date)
        assertEquals("+15550100001", pdu.from)
        assertEquals(listOf("+15550100002", "+15550100003"), pdu.to)
        assertEquals(listOf("+15550100004"), pdu.cc)
        assertEquals("Party 🎈", pdu.subject)
        assertEquals(106, pdu.subjectCharset)
        assertEquals("application/vnd.wap.multipart.related", pdu.contentType)
        assertEquals(3, pdu.parts.size)

        val (smil, text, image) = pdu.parts
        assertEquals("application/smil", smil.contentType)
        assertEquals("<smil>", smil.contentId)
        assertTrue(smil.isText)

        assertEquals("text/plain", text.contentType)
        assertEquals(106, text.charset)
        assertEquals("text_0.txt", text.contentLocation)
        assertEquals("<text0>", text.contentId)
        assertEquals("Happy birthday 🎉 from all of us", text.text())

        assertEquals("image/jpeg", image.contentType)
        assertEquals("image.jpg", image.name)
        assertEquals("image.jpg", image.contentLocation)
        assertFalse(image.isText)
        assertContentEquals(jpeg, image.data)
    }

    @Test
    fun aOneToOneMessageHasOneRecipient() {
        val pdu = MmsPduParser.parse(
            Pdu().b(0x8C, 0x84).b(0x98).text("T1").b(0x8D, 0x92)
                .b(0x89).withLength(Pdu().b(0x80).text("5550100001/TYPE=PLMN"))
                .b(0x97).text("5550100009/TYPE=PLMN")
                .b(0x84).b(0x83)                           // text/plain, not multipart
                .bytes("hello".toByteArray())
                .toByteArray()
        )
        assertEquals(listOf("5550100009"), pdu.to)
        assertTrue(pdu.cc.isEmpty())
        assertEquals("hello", pdu.parts.single().text())
    }

    @Test
    fun insertAddressTokenMeansNoSender() {
        val pdu = MmsPduParser.parse(
            Pdu().b(0x8C, 0x82).b(0x89).withLength(Pdu().b(0x81)).b(0x83).text("http://x").toByteArray()
        )
        assertNull(pdu.from)
        assertEquals("http://x", pdu.contentLocation)
    }

    @Test
    fun brokenDataIsRefusedNotCrashed() {
        assertFailsWith<Exception> { MmsPduParser.parse(byteArrayOf()) }
        assertFailsWith<Exception> { MmsPduParser.parse(byteArrayOf(0x8C.toByte(), 0x84.toByte(), 0x84.toByte(), 0x1F)) }
    }

    @Test
    fun addressesLoseTheirTypeSuffix() {
        assertEquals("+15551234", MmsPduParser.address("+15551234/TYPE=PLMN"))
        assertEquals("a@b.com", MmsPduParser.address("a@b.com"))
    }
}

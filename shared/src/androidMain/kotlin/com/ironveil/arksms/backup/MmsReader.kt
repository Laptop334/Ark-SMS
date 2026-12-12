package com.ironveil.arksms.backup

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony
import java.io.InputStream

/**
 * Reads the phone's picture messages (needs READ_SMS). Only reads; never changes anything.
 *
 * A backup goes through them once for `mms.jsonl` ([iterator]); the bytes of their pictures,
 * videos and audio are copied afterwards, in the same order ([PartFile]), so the zip never needs
 * a whole message in memory.
 */
class MmsReader(private val resolver: ContentResolver) : AutoCloseable {
    /** One attachment to copy into the zip: its entry name and the part's row in the phone's store. */
    class PartFile(val entry: String, private val partId: Long, private val resolver: ContentResolver) {
        /** The part's bytes, or null if it's gone since (deleted while the backup ran). */
        fun open(): InputStream? = runCatching { resolver.openInputStream(Uri.parse("content://mms/part/$partId")) }.getOrNull()
    }

    private val cursor: Cursor? = resolver.query(Telephony.Mms.CONTENT_URI, null, null, null, "${Telephony.Mms.DATE} ASC, ${Telephony.Mms._ID} ASC")
    private val members = HashMap<Long, List<String>>()

    val ok get() = cursor != null
    val count get() = cursor?.count ?: 0

    /** The attachments of each message read so far, one list per message, in order. */
    val files = ArrayList<List<PartFile>>()

    fun iterator(): Iterator<MmsRecord> {
        val c = cursor ?: return emptyList<MmsRecord>().iterator()
        val col = Columns(c)
        return iterator {
            while (c.moveToNext()) {
                val base = col.read(c)
                val id = base.id ?: continue
                val partFiles = ArrayList<PartFile>()
                val parts = readParts(id, partFiles)
                files += partFiles
                yield(
                    base.copy(
                        members = base.threadId?.let { t -> members.getOrPut(t) { threadMembers(t) } } ?: emptyList(),
                        addr = readAddresses(id),
                        parts = parts
                    )
                )
            }
        }
    }

    override fun close() { cursor?.close() }

    private fun readAddresses(id: Long): List<MmsAddr> =
        resolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address", "type", "charset"), null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) add(MmsAddr(c.str(0), c.int(1), c.int(2)))
            }
        } ?: emptyList()

    private fun readParts(id: Long, files: MutableList<PartFile>): List<MmsPartRecord> =
        resolver.query(Uri.parse("content://mms/$id/part"), null, null, null, "${Telephony.Mms.Part._ID} ASC")?.use { c ->
            val n = c.columnNames.withIndex().associate { (i, name) -> name to i }
            fun s(name: String) = n[name]?.let { c.str(it) }
            fun i(name: String) = n[name]?.let { c.int(it) }
            buildList {
                var number = 0
                while (c.moveToNext()) {
                    val partId = n["_id"]?.let { c.long(it) } ?: continue
                    val hasData = n["_data"]?.let { !c.isNull(it) } == true
                    val file = if (hasData) BackupFormat.mmsPartEntry(id, number) else null
                    file?.let { files += PartFile(it, partId, resolver) }
                    add(
                        MmsPartRecord(
                            seq = i("seq"), contentType = s("ct"), name = s("name"), charset = i("chset"),
                            contentDisposition = s("cd"), filename = s("fn"), contentId = s("cid"),
                            contentLocation = s("cl"), ctStart = i("ctt_s"), ctType = s("ctt_t"),
                            text = s("text"), file = file
                        )
                    )
                    number++
                }
            }
        } ?: emptyList()

    /** Who a conversation is with, from Android's own list (never includes this phone's number). */
    private fun threadMembers(threadId: Long): List<String> = runCatching {
        val ids = resolver.query(
            Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("_id", "recipient_ids"),
            "_id=$threadId", null, null
        )?.use { if (it.moveToFirst()) it.str(1) else null } ?: return@runCatching emptyList()
        ids.split(' ').filter { it.isNotBlank() }.mapNotNull { rid ->
            resolver.query(Uri.parse("content://mms-sms/canonical-address/$rid"), null, null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getColumnIndex("address").takeIf { it >= 0 }?.let { c.str(it) } else null
            }
        }
    }.getOrDefault(emptyList())

    private class Columns(c: Cursor) {
        private val names = c.columnNames.withIndex().associate { (i, n) -> n to i }
        private fun idx(c: Cursor, name: String) = names[name]?.takeIf { !c.isNull(it) }
        private fun l(c: Cursor, n: String) = idx(c, n)?.let { c.getLong(it) }
        private fun i(c: Cursor, n: String) = idx(c, n)?.let { c.getInt(it) }
        private fun s(c: Cursor, n: String) = idx(c, n)?.let { c.getString(it) }

        fun read(c: Cursor) = MmsRecord(
            id = l(c, "_id"), threadId = l(c, "thread_id"), date = l(c, "date"), dateSent = l(c, "date_sent"),
            msgBox = i(c, "msg_box"), read = i(c, "read"), seen = i(c, "seen"), textOnly = i(c, "text_only"),
            messageId = s(c, "m_id"), subject = s(c, "sub"), subjectCharset = i(c, "sub_cs"),
            contentType = s(c, "ct_t"), contentLocation = s(c, "ct_l"), expiry = l(c, "exp"),
            messageClass = s(c, "m_cls"), messageType = i(c, "m_type"), version = i(c, "v"),
            messageSize = l(c, "m_size"), priority = i(c, "pri"), readReport = i(c, "rr"),
            reportAllowed = i(c, "rpt_a"), responseStatus = i(c, "resp_st"), status = i(c, "st"),
            transactionId = s(c, "tr_id"), retrieveStatus = i(c, "retr_st"), retrieveText = s(c, "retr_txt"),
            retrieveTextCharset = i(c, "retr_txt_cs"), readStatus = i(c, "read_status"),
            contentClass = i(c, "ct_cls"), responseText = s(c, "resp_txt"), deliveryTime = l(c, "d_tm"),
            deliveryReport = i(c, "d_rpt"), locked = i(c, "locked"), subId = l(c, "sub_id"),
            creator = s(c, "creator")
        )
    }
}

private fun Cursor.str(i: Int) = if (isNull(i)) null else getString(i)
private fun Cursor.int(i: Int) = if (isNull(i)) null else getInt(i)
private fun Cursor.long(i: Int) = if (isNull(i)) null else getLong(i)

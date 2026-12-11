package com.ironveil.arksms.backup

import android.content.ContentResolver
import android.database.Cursor
import android.provider.Telephony

/** Reads the phone's texts (needs READ_SMS). Only reads; never changes anything. */
object SmsReader {
    /** Every text in every box (inbox, sent, drafts, outbox, failed), oldest first. */
    fun query(resolver: ContentResolver): Cursor? =
        resolver.query(Telephony.Sms.CONTENT_URI, null, null, null, "${Telephony.Sms.DATE} ASC")

    /** Walks [cursor] one row at a time. The caller closes the cursor. */
    fun iterator(cursor: Cursor): Iterator<SmsRecord> {
        val col = Columns(cursor)
        return iterator {
            while (cursor.moveToNext()) yield(col.read(cursor))
        }
    }

    private class Columns(c: Cursor) {
        private val names = c.columnNames.withIndex().associate { (i, n) -> n to i }

        fun read(c: Cursor) = SmsRecord(
            id = long(c, Telephony.Sms._ID),
            threadId = long(c, Telephony.Sms.THREAD_ID),
            address = string(c, Telephony.Sms.ADDRESS),
            person = long(c, Telephony.Sms.PERSON),
            date = long(c, Telephony.Sms.DATE),
            dateSent = long(c, Telephony.Sms.DATE_SENT),
            protocol = int(c, Telephony.Sms.PROTOCOL),
            read = int(c, Telephony.Sms.READ),
            status = int(c, Telephony.Sms.STATUS),
            type = int(c, Telephony.Sms.TYPE),
            replyPathPresent = int(c, Telephony.Sms.REPLY_PATH_PRESENT),
            subject = string(c, Telephony.Sms.SUBJECT),
            body = string(c, Telephony.Sms.BODY),
            serviceCenter = string(c, Telephony.Sms.SERVICE_CENTER),
            locked = int(c, Telephony.Sms.LOCKED),
            subId = long(c, Telephony.Sms.SUBSCRIPTION_ID),
            errorCode = int(c, Telephony.Sms.ERROR_CODE),
            creator = string(c, Telephony.Sms.CREATOR),
            seen = int(c, Telephony.Sms.SEEN)
        )

        private fun index(c: Cursor, name: String): Int? =
            names[name]?.takeIf { !c.isNull(it) }

        private fun long(c: Cursor, name: String) = index(c, name)?.let { c.getLong(it) }
        private fun int(c: Cursor, name: String) = index(c, name)?.let { c.getInt(it) }
        private fun string(c: Cursor, name: String) = index(c, name)?.let { c.getString(it) }
    }
}

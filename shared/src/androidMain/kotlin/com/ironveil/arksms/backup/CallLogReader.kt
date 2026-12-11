package com.ironveil.arksms.backup

import android.content.ContentResolver
import android.database.Cursor
import android.provider.CallLog

/** Reads the phone's call log (needs READ_CALL_LOG). Only reads; never changes anything. */
object CallLogReader {
    /** Every call, oldest first. */
    fun query(resolver: ContentResolver): Cursor? =
        resolver.query(CallLog.Calls.CONTENT_URI, null, null, null, "${CallLog.Calls.DATE} ASC")

    /** Walks [cursor] one row at a time. The caller closes the cursor. */
    fun iterator(cursor: Cursor): Iterator<CallRecord> {
        val col = Columns(cursor)
        return iterator {
            while (cursor.moveToNext()) yield(col.read(cursor))
        }
    }

    /** Column names spelled out: some are newer than minSdk 26, and a phone may lack any of them. */
    private class Columns(c: Cursor) {
        private val names = c.columnNames.withIndex().associate { (i, n) -> n to i }

        fun read(c: Cursor) = CallRecord(
            id = long(c, "_id"),
            number = string(c, "number"),
            date = long(c, "date"),
            duration = long(c, "duration"),
            type = int(c, "type"),
            isNew = int(c, "new"),
            isRead = int(c, "is_read"),
            presentation = int(c, "presentation"),
            features = int(c, "features"),
            countryIso = string(c, "countryiso"),
            geocodedLocation = string(c, "geocoded_location"),
            postDialDigits = string(c, "post_dial_digits"),
            viaNumber = string(c, "via_number"),
            phoneAccountComponent = string(c, "subscription_component_name"),
            phoneAccountId = string(c, "subscription_id"),
            dataUsage = long(c, "data_usage"),
            cachedName = string(c, "name"),
            cachedNumberType = int(c, "numbertype"),
            cachedNumberLabel = string(c, "numberlabel"),
            blockReason = int(c, "block_reason"),
            callScreeningAppName = string(c, "call_screening_app_name"),
            callScreeningComponent = string(c, "call_screening_component_name"),
            missedReason = long(c, "missed_reason")
        )

        private fun index(c: Cursor, name: String): Int? =
            names[name]?.takeIf { !c.isNull(it) }

        private fun long(c: Cursor, name: String) = index(c, name)?.let { c.getLong(it) }
        private fun int(c: Cursor, name: String) = index(c, name)?.let { c.getInt(it) }
        private fun string(c: Cursor, name: String) = index(c, name)?.let { c.getString(it) }
    }
}

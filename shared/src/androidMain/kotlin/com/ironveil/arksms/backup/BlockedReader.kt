package com.ironveil.arksms.backup

import android.content.ContentResolver
import android.database.Cursor
import android.provider.BlockedNumberContract.BlockedNumbers

/**
 * Reads the phone's blocked numbers. Android lets only the default texting (or phone) app do
 * this, so Ark SMS must be the default texting app. Only reads.
 */
object BlockedReader {
    fun query(resolver: ContentResolver): Cursor? = resolver.query(
        BlockedNumbers.CONTENT_URI,
        arrayOf(BlockedNumbers.COLUMN_ID, BlockedNumbers.COLUMN_ORIGINAL_NUMBER, BlockedNumbers.COLUMN_E164_NUMBER),
        null, null, "${BlockedNumbers.COLUMN_ID} ASC"
    )

    fun iterator(cursor: Cursor): Iterator<BlockedRecord> = iterator {
        while (cursor.moveToNext()) {
            yield(
                BlockedRecord(
                    id = if (cursor.isNull(0)) null else cursor.getLong(0),
                    originalNumber = if (cursor.isNull(1)) null else cursor.getString(1),
                    e164Number = if (cursor.isNull(2)) null else cursor.getString(2)
                )
            )
        }
    }
}

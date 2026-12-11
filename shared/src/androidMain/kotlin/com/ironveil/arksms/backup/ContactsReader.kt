package com.ironveil.arksms.backup

import android.content.ContentResolver
import android.content.ContentUris
import android.database.Cursor
import android.provider.ContactsContract
import java.util.Base64

/** Reads the phone's contacts (needs READ_CONTACTS). Only reads; never changes anything. */
class ContactsReader(private val resolver: ContentResolver) : AutoCloseable {
    private val raw: Cursor? = resolver.query(
        ContactsContract.RawContacts.CONTENT_URI,
        arrayOf("_id", "account_type", "account_name", "display_name", "starred", "custom_ringtone", "send_to_voicemail"),
        "deleted = 0", null, "_id ASC"
    )
    private val data: Cursor? = resolver.query(
        ContactsContract.Data.CONTENT_URI,
        arrayOf("raw_contact_id", "mimetype", "is_primary", "is_super_primary") + (1..15).map { "data$it" },
        null, null, "raw_contact_id ASC"
    )

    /** Whether both tables could be read. */
    val ok get() = raw != null && data != null

    /** How many contacts (raw contacts) there are. */
    val count get() = raw?.count ?: 0

    /** Every contact with its details, oldest first: the two tables walked side by side. */
    fun iterator(): Iterator<ContactRecord> = iterator {
        val r = raw ?: return@iterator
        val d = data ?: return@iterator
        var hasData = d.moveToNext()
        while (r.moveToNext()) {
            val id = r.getLong(0)
            // Details of contacts that no longer exist (deleted) come first: skip them
            while (hasData && d.getLong(0) < id) hasData = d.moveToNext()
            val rows = ArrayList<ContactData>()
            while (hasData && d.getLong(0) == id) {
                rows += row(d)
                hasData = d.moveToNext()
            }
            yield(
                ContactRecord(
                    id = id,
                    accountType = r.str(1),
                    accountName = r.str(2),
                    displayName = r.str(3),
                    starred = r.int(4),
                    customRingtone = r.str(5),
                    sendToVoicemail = r.int(6),
                    data = rows
                )
            )
        }
    }

    private fun row(d: Cursor): ContactData {
        val mimetype = d.str(1)
        fun col(n: Int) = d.str(3 + n)
        // data15 is binary for a photo (the small copy); the full-size photo is a file whose id is data14
        var data15: String? = null
        var data15Base64: String? = null
        val i15 = 3 + 15
        if (!d.isNull(i15)) {
            if (d.getType(i15) == Cursor.FIELD_TYPE_BLOB) data15Base64 = Base64.getEncoder().encodeToString(d.getBlob(i15))
            else data15 = d.getString(i15)
        }
        if (mimetype == ContactMatching.PHOTO) {
            fullPhoto(col(14))?.let { data15Base64 = Base64.getEncoder().encodeToString(it) }
        }
        return ContactData(
            mimetype = mimetype, isPrimary = d.int(2), isSuperPrimary = d.int(3),
            data1 = col(1), data2 = col(2), data3 = col(3), data4 = col(4), data5 = col(5),
            data6 = col(6), data7 = col(7), data8 = col(8), data9 = col(9), data10 = col(10),
            data11 = col(11), data12 = col(12), data13 = col(13),
            // A photo's data14 is a file id on this phone only: not worth keeping
            data14 = if (mimetype == ContactMatching.PHOTO) null else col(14),
            data15 = data15, data15Base64 = data15Base64
        )
    }

    private fun fullPhoto(fileId: String?): ByteArray? {
        val id = fileId?.toLongOrNull() ?: return null
        return runCatching {
            resolver.openAssetFileDescriptor(ContentUris.withAppendedId(ContactsContract.DisplayPhoto.CONTENT_URI, id), "r")
                ?.use { it.createInputStream().readBytes() }
        }.getOrNull()
    }

    override fun close() {
        raw?.close()
        data?.close()
    }

    companion object {
        /**
         * Every contact as a standard vCard, made by Android one contact at a time. A contact
         * Android can't export is left out of the `.vcf` (it's still in `contacts.jsonl`).
         */
        fun vCards(resolver: ContentResolver): Iterator<String> = iterator {
            resolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.LOOKUP_KEY), null, null, "_id ASC")
                ?.use { c ->
                    while (c.moveToNext()) {
                        val key = c.getString(0) ?: continue
                        val uri = android.net.Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, key)
                        val card = runCatching {
                            resolver.openAssetFileDescriptor(uri, "r")?.use { it.createInputStream().readBytes().decodeToString() }
                        }.getOrNull()
                        if (!card.isNullOrBlank()) yield(card)
                    }
                }
        }
    }
}

private fun Cursor.str(i: Int) = if (isNull(i)) null else getString(i)
private fun Cursor.int(i: Int) = if (isNull(i)) null else getInt(i)

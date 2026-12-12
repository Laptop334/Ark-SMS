package com.ironveil.arksms.backup

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract

/**
 * Keys of every contact already on the phone: its name alone, and name + each number or email
 * ([ContactMatching]). Null if [stop] asked to stop while reading. Throws if Android won't
 * let Ark SMS read the contacts.
 */
internal fun existingContactKeys(resolver: ContentResolver, stop: () -> Boolean = { false }): HashSet<Long>? {
    val existing = HashSet<Long>()
    resolver.query(
        ContactsContract.Data.CONTENT_URI,
        arrayOf(ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1, ContactsContract.Data.DISPLAY_NAME),
        "${ContactsContract.Data.MIMETYPE} IN (?, ?, ?)",
        arrayOf(ContactMatching.NAME, ContactMatching.PHONE, ContactMatching.EMAIL),
        null
    )?.use { c ->
        while (c.moveToNext()) {
            if (stop()) return null
            val name = if (c.isNull(2)) null else c.getString(2)
            existing += ContactMatching.nameKey(name)
            val data = if (c.isNull(1)) null else c.getString(1)
            when (if (c.isNull(0)) null else c.getString(0)) {
                ContactMatching.PHONE -> existing += ContactMatching.phoneKey(name, data)
                ContactMatching.EMAIL -> existing += ContactMatching.emailKey(name, data)
            }
        }
    } ?: error("couldn't read the contacts on this phone")
    return existing
}

/**
 * Whether restoring the backup at [file] would add any contact (so Ark SMS only asks where
 * contacts should go when there's something to add). Reads only: slow, call off the main
 * thread. If it can't tell, it says yes, so the question is asked as before.
 */
fun backupHasMissingContacts(context: Context, file: String): Boolean = runCatching {
    val existing = existingContactKeys(context.contentResolver) ?: return true
    context.contentResolver.openInputStream(Uri.parse(file))?.use { input ->
        readBackupContacts(input) { ContactMatching.anyMissing(it, existing) }
    } ?: true
}.getOrDefault(true)

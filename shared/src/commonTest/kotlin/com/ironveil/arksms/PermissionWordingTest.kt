package com.ironveil.arksms

import com.ironveil.arksms.backup.BackupCategory.BLOCKED
import com.ironveil.arksms.backup.BackupCategory.CALLS
import com.ironveil.arksms.backup.BackupCategory.CONTACTS
import com.ironveil.arksms.backup.BackupCategory.MMS
import com.ironveil.arksms.backup.BackupCategory.SMS
import com.ironveil.arksms.ui.permissionNames
import kotlin.test.Test
import kotlin.test.assertEquals

class PermissionWordingTest {
    @Test
    fun namesOnlyWhatIsAskedForAsOneList() {
        assertEquals("texts, call log and contacts", permissionNames(setOf(SMS, MMS, CALLS, CONTACTS, BLOCKED)))
        assertEquals("call log", permissionNames(setOf(CALLS)))
        assertEquals("texts and contacts", permissionNames(setOf(MMS, CONTACTS)))
        assertEquals("texts", permissionNames(setOf(SMS, MMS)))
        assertEquals("", permissionNames(setOf(BLOCKED)))
    }
}

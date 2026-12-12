package com.ironveil.arksms.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.ironveil.arksms.backup.BackupCategory
import com.ironveil.arksms.backup.BackupController
import com.ironveil.arksms.backup.BackupFileInfo
import com.ironveil.arksms.backup.BackupFolderAccess
import com.ironveil.arksms.backup.BackupJobState
import com.ironveil.arksms.backup.ContactAccount
import com.ironveil.arksms.rememberContactAccounts
import com.ironveil.arksms.rememberContactsMissingCheck
import com.ironveil.arksms.rememberCanBlockNumbers
import com.ironveil.arksms.ionicons.PeopleOutline
import com.ironveil.arksms.ionicons.PersonCircleOutline
import com.ironveil.arksms.ionicons.PhonePortraitOutline
import com.ironveil.arksms.backup.formatBytes
import com.ironveil.arksms.backup.formatCount
import com.ironveil.arksms.formatDateTime
import com.ironveil.arksms.ionicons.ArchiveOutline
import com.ironveil.arksms.ionicons.ChatbubblesOutline
import com.ironveil.arksms.ionicons.Checkbox
import com.ironveil.arksms.ionicons.SquareOutline
import com.ironveil.arksms.ionicons.CloudDownloadOutline
import com.ironveil.arksms.ionicons.DocumentOutline
import com.ironveil.arksms.ionicons.Ionicons
import com.ironveil.arksms.rememberBackupFilePicker
import com.ironveil.arksms.rememberBackupPermissionRequest
import com.ironveil.arksms.rememberDefaultSmsAppState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Restore: pick a backup (from the folder or anywhere), see what's in it, then the explain
 * screen and Android's "make Ark SMS the default texting app" prompt, then the same progress
 * screen as backups. Ends with Switch back.
 */
@Composable
fun RestoreScreen(
    folder: String?,
    folderAccess: BackupFolderAccess,
    controller: BackupController,
    initialFile: String?,
    onFinished: () -> Unit
) {
    val state by controller.state.collectAsState()
    val sms = rememberDefaultSmsAppState()
    DisposableEffect(Unit) { onDispose { controller.clearFinished() } }

    var chosen by rememberSaveable { mutableStateOf(initialFile) }
    var explaining by rememberSaveable { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var callsDenied by rememberSaveable { mutableStateOf(false) }
    /** Keys of the ticked categories; null until the file's details are read. */
    var ticked by rememberSaveable(chosen) { mutableStateOf<List<String>?>(null) }
    var choosingAccount by rememberSaveable { mutableStateOf(false) }
    /** Checking whether the backup has any contact the phone lacks, before asking where they go. */
    var checkingContacts by rememberSaveable { mutableStateOf(false) }
    val contactsMissing = rememberContactsMissingCheck()
    /** Where new contacts go, once Andy has picked. */
    var account by remember { mutableStateOf<ContactAccount?>(null) }
    val pickFile = rememberBackupFilePicker { chosen = it; explaining = false; choosingAccount = false }
    val selected = BackupCategory.entries.filter { ticked?.contains(it.key) == true }.toSet()

    fun startRestore() {
        chosen?.let { controller.startRestore(it, selected, account) }
        explaining = false
        choosingAccount = false
    }
    /** After the account (if contacts are ticked): the default-app step for texts, or start. */
    fun afterAccount() {
        choosingAccount = false
        val needsRole = BackupCategory.SMS in selected || BackupCategory.MMS in selected || BackupCategory.BLOCKED in selected
        if (needsRole && !sms.isDefault) explaining = true else startRestore()
    }
    val permission = rememberBackupPermissionRequest(restore = true) { granted ->
        // Texts need the default-app role (a later step); calls and contacts need their
        // permissions; notifications are optional
        callsDenied = !granted
        when {
            !granted -> {}
            BackupCategory.CONTACTS in selected -> checkingContacts = true
            else -> afterAccount()
        }
    }
    if (checkingContacts) LaunchedEffect(Unit) {
        val file = chosen
        // Only ask where contacts go when at least one would be added
        val missing = file == null || withContext(Dispatchers.Default) { contactsMissing(file) }
        checkingContacts = false
        if (missing) choosingAccount = true else afterAccount()
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val file = chosen
        when {
            state != BackupJobState.Idle -> JobStatus(
                state,
                onCancel = controller::cancel,
                onFinished = onFinished,
                onSwitchBack = if (sms.isDefault) sms.openDefaultAppsSettings else null
            )
            file == null -> FileChoice(folder, folderAccess, onChoose = { chosen = it }, onPickFile = pickFile)
            checkingContacts -> Heading(Ionicons.PeopleOutline, "Checking contacts…")
            choosingAccount -> AccountChoice(
                onPick = { account = it; afterAccount() },
                onBack = { choosingAccount = false }
            )
            explaining -> Explain(
                purpose = "Android only lets the default texting app add texts, picture messages and blocked numbers to the phone, so Ark SMS asks to be it while it restores.",
                whenDone = "When the restore is done, tap Switch back and pick your usual texting app again.",
                refused = refused,
                onMakeDefault = {
                    sms.request { granted ->
                        refused = !granted
                        if (granted) startRestore()
                    }
                },
                onOpenSettings = sms.openDefaultAppsSettings,
                onBack = { explaining = false }
            )
            else -> FileDetails(
                file, folderAccess,
                ticked = ticked,
                onTicked = { ticked = it; callsDenied = false },
                callsDenied = callsDenied,
                onOtherFile = { chosen = null },
                onContinue = { permission.request(selected) }
            )
        }
    }
}

@Composable
private fun FileChoice(
    folder: String?,
    folderAccess: BackupFolderAccess,
    onChoose: (String) -> Unit,
    onPickFile: () -> Unit
) {
    val files by produceState<List<BackupFileInfo>?>(null, folder) {
        value = folder?.let { withContext(Dispatchers.Default) { folderAccess.listBackups(it) } } ?: emptyList()
    }
    SectionTitle("Choose a backup")
    when {
        files == null -> Text("Looking in the backup folder…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        files!!.isEmpty() -> Text(
            if (folder == null) "No backup folder chosen yet. Pick a backup file below."
            else "No backups in the backup folder. Pick a backup file saved somewhere else below.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        else -> files!!.forEach { f ->
            RowCard(Ionicons.ArchiveOutline, f.name, describe(f)) { onChoose(f.location) }
        }
    }
    RowCard(Ionicons.DocumentOutline, "Pick a file…", "A backup saved somewhere else, such as Downloads or a cloud app", onPickFile)
}

@Composable
private fun FileDetails(
    file: String,
    folderAccess: BackupFolderAccess,
    ticked: List<String>?,
    onTicked: (List<String>) -> Unit,
    callsDenied: Boolean,
    onOtherFile: () -> Unit,
    onContinue: () -> Unit
) {
    val info by produceState<BackupFileInfo?>(null, file) {
        value = withContext(Dispatchers.Default) { folderAccess.describe(file) }
    }
    val i = info
    val m = i?.manifest
    SectionTitle("Backup")
    AppCard {
        if (i == null) {
            Text("Reading the file…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(i.name, style = MaterialTheme.typography.titleMedium)
            if (m == null) {
                Text("This isn't an Ark SMS backup, or Ark SMS can't open it.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
            } else {
                Text(
                    buildString {
                        append("Made ${formatDateTime(i.createdAt)}")
                        if (m.phoneModel.isNotBlank()) append(" on ${m.phoneModel}")
                        append(" · ${formatBytes(i.sizeBytes)}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }

    if (m != null) {
        // Everything Ark SMS can restore from this file starts ticked
        val canBlock = rememberCanBlockNumbers()
        val restorable = BackupCategory.entries
            .filter { it.availableNow && (m.counts[it.key] ?: 0) > 0 && (it != BackupCategory.BLOCKED || canBlock) }
            .map { it.key }
        LaunchedEffect(m) { if (ticked == null) onTicked(restorable) }
        val on = ticked ?: restorable
        SectionTitle("What to restore")
        AppCard {
            BackupCategory.entries.forEach { c ->
                val count = m.counts[c.key]
                val can = c.key in restorable
                val isOn = can && c.key in on
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .then(if (can) Modifier.clickable { onTicked(if (isOn) on - c.key else on + c.key) } else Modifier)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (isOn) Ionicons.Checkbox else Ionicons.SquareOutline,
                        null,
                        tint = if (can) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(24.dp)
                    )
                    Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(c.label, color = if (can) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            when {
                                !c.availableNow -> "Coming in a later version"
                                c == BackupCategory.BLOCKED && !canBlock && (count ?: 0) > 0 -> "This phone's user can't block numbers"
                                count == null || count == 0 -> "Not in this backup"
                                else -> "${formatCount(count)} in this backup"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        Text(
            buildString {
                append("Only what's missing is added. Items already on the phone are skipped, and nothing on the phone is changed or deleted.")
                if (BackupCategory.CONTACTS.key in on) append(" Ark SMS will ask to read and add contacts, then which account to add them to.")
                if (BackupCategory.CALLS.key in on) append(" Ark SMS will ask to read and add to your call log.")
                if (BackupCategory.SMS.key in on || BackupCategory.MMS.key in on || BackupCategory.BLOCKED.key in on) {
                    append(" For texts, picture messages and blocked numbers, Ark SMS is your texting app for a moment.")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        if (callsDenied) {
            Text(
                "Ark SMS can't restore these without permission to read and add to them. If Android doesn't ask again, allow it in Settings › Apps › Ark SMS › Permissions, or untick what it can't restore.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        BigButton("Continue", Ionicons.CloudDownloadOutline, enabled = on.isNotEmpty(), onClick = onContinue)
    }
    OutlinedButton(
        onClick = onOtherFile,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) { Text("Choose another backup") }
}

/** Where restored contacts go: the phone's contact accounts, then "This phone only". */
@Composable
private fun AccountChoice(onPick: (ContactAccount) -> Unit, onBack: () -> Unit) {
    val load = rememberContactAccounts()
    val accounts by produceState<List<ContactAccount>?>(null) {
        value = withContext(Dispatchers.Default) { load() }
    }
    Heading(Ionicons.PeopleOutline, "Where should contacts go?")
    Text(
        "Contacts that aren't on the phone yet are added to the account you pick. Contacts already on the phone aren't changed.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    val list = accounts
    if (list == null) {
        Text("Looking for accounts…", color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        list.forEach { a ->
            RowCard(
                if (a.isPhoneOnly) Ionicons.PhonePortraitOutline else Ionicons.PersonCircleOutline,
                a.label,
                if (a.isPhoneOnly) "Kept on this phone only; not synced anywhere"
                else "Synced by the phone with this account, like your other contacts there"
            ) { onPick(a) }
        }
    }
    OutlinedButton(onClick = onBack, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Text("Back")
    }
}

/**
 * Why Ark SMS asks to be the default texting app ([purpose]), what happens meanwhile, and the
 * button that asks Android. Used by restores and by backups of blocked numbers. [extra] adds
 * buttons under the request (for example "Back up without blocked numbers").
 */
@Composable
internal fun Explain(
    purpose: String,
    whenDone: String,
    refused: Boolean,
    onMakeDefault: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
    extra: @Composable () -> Unit = {}
) {
    Heading(Ionicons.ChatbubblesOutline, "Ark SMS needs to be your texting app for a moment")
    AppCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(purpose)
            Text("Meanwhile, any text or picture message that arrives is saved to your messages and you get a notification. Nothing is lost.")
            Text("Ark SMS never sends texts. To send one, switch back first.")
            Text(whenDone)
        }
    }
    if (refused) {
        Text(
            "Android didn't make Ark SMS the default texting app. If it doesn't ask again, pick Ark SMS in Default apps › SMS app, then come back.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
    BigButton("Make Ark SMS the default", null, onClick = onMakeDefault)
    if (refused) {
        OutlinedButton(onClick = onOpenSettings, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Open Default apps")
        }
    }
    extra()
    OutlinedButton(onClick = onBack, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Text("Back")
    }
}

@Composable
private fun RowCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** `Dec 11, 2026, 3:40 PM · 1,234 texts · 210.5 KB` */
internal fun describe(file: BackupFileInfo): String = buildList {
    add(formatDateTime(file.createdAt))
    file.manifest?.counts?.get(BackupCategory.SMS.key)?.let { add("${formatCount(it)} texts") }
    file.manifest?.counts?.get(BackupCategory.MMS.key)?.let { add("${formatCount(it)} picture messages") }
    file.manifest?.counts?.get(BackupCategory.CALLS.key)?.let { add("${formatCount(it)} calls") }
    file.manifest?.counts?.get(BackupCategory.CONTACTS.key)?.let { add("${formatCount(it)} contacts") }
    file.manifest?.counts?.get(BackupCategory.BLOCKED.key)?.let { add("${formatCount(it)} blocked") }
    add(formatBytes(file.sizeBytes))
}.joinToString(" · ")

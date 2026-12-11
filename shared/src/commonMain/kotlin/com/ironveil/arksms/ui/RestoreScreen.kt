package com.ironveil.arksms.ui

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
    val pickFile = rememberBackupFilePicker { chosen = it; explaining = false }

    fun startRestore() {
        chosen?.let { controller.startRestore(it, setOf(BackupCategory.SMS)) }
        explaining = false
    }
    val permission = rememberBackupPermissionRequest { _ ->
        // Reading texts is granted with the default-app role anyway; notifications are optional
        if (sms.isDefault) startRestore() else explaining = true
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
            explaining -> Explain(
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
            else -> FileDetails(file, folderAccess, onOtherFile = { chosen = null }, onContinue = permission.request)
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
        SectionTitle("What to restore")
        AppCard {
            BackupCategory.entries.forEach { c ->
                val count = m.counts[c.key]
                val can = c.availableNow && count != null
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (can) Ionicons.Checkbox else Ionicons.SquareOutline,
                        null,
                        tint = if (can) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(24.dp)
                    )
                    Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(c.label, color = if (can) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            when {
                                !c.availableNow -> "Coming in a later version"
                                count == null -> "Not in this backup"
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
            "Only what's missing is added. Texts already on the phone are skipped, and nothing on the phone is changed or deleted.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        BigButton("Continue", Ionicons.CloudDownloadOutline, enabled = (m.counts[BackupCategory.SMS.key] ?: 0) > 0, onClick = onContinue)
    }
    OutlinedButton(
        onClick = onOtherFile,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) { Text("Choose another backup") }
}

@Composable
private fun Explain(refused: Boolean, onMakeDefault: () -> Unit, onOpenSettings: () -> Unit, onBack: () -> Unit) {
    Heading(Ionicons.ChatbubblesOutline, "Ark SMS needs to be your texting app for a moment")
    AppCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Android only lets the default texting app add texts to the phone, so Ark SMS asks to be it while it restores.")
            Text("Meanwhile, any text or picture message that arrives is saved to your messages and you get a notification. Nothing is lost.")
            Text("Ark SMS never sends texts. To send one, switch back first.")
            Text("When the restore is done, tap Switch back and pick your usual texting app again.")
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
    add(formatBytes(file.sizeBytes))
}.joinToString(" · ")

package com.ironveil.arksms.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import com.ironveil.arksms.backup.JobKind
import com.ironveil.arksms.rememberDefaultSmsAppState
import com.ironveil.arksms.ionicons.AlertCircleOutline
import com.ironveil.arksms.ionicons.ArchiveOutline
import com.ironveil.arksms.ionicons.CloudDownloadOutline
import com.ironveil.arksms.ionicons.CloudUploadOutline
import com.ironveil.arksms.ionicons.FolderOpenOutline
import com.ironveil.arksms.ionicons.Ionicons
import com.ironveil.arksms.ionicons.TimeOutline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Home: Back up now and Restore, then the backup folder, the last backup and the backup files
 * found in the folder (newest first), and a Switch back reminder while Ark SMS is still the
 * default texting app after a restore.
 */
@Composable
fun HomeScreen(
    folder: String?,
    folderAccess: BackupFolderAccess,
    controller: BackupController,
    onBackUpNow: () -> Unit,
    onPickFolder: () -> Unit,
    /** Opens Restore, with a backup file already chosen or null to choose one. */
    onRestore: (String?) -> Unit
) {
    val sms = rememberDefaultSmsAppState()
    val job by controller.state.collectAsState()
    // Read the folder off the main thread; again whenever a backup finishes
    val finishedKey = job !is BackupJobState.Running
    val folderName by produceState<String?>(null, folder) {
        value = folder?.let { withContext(Dispatchers.Default) { folderAccess.displayName(it) } }
    }
    val files by produceState<List<BackupFileInfo>?>(null, folder, finishedKey) {
        value = folder?.let { withContext(Dispatchers.Default) { folderAccess.listBackups(it) } } ?: emptyList()
    }
    var opened by remember { mutableStateOf<BackupFileInfo?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Reminder after a restore (plan §4): shown every time until Andy has switched back
        if (sms.isDefault && job !is BackupJobState.Running) {
            ActionCard(
                Ionicons.AlertCircleOutline, "Switch back to your texting app",
                "Ark SMS is still your default texting app, so you can't send texts. Tap to pick your usual one.",
                onClick = sms.openDefaultAppsSettings
            )
        }
        ActionCard(
            Ionicons.CloudUploadOutline, "Back up now",
            (job as? BackupJobState.Running)?.let { "Backing up… ${(it.fraction * 100).toInt()}%. Tap to watch." }
                ?: "Texts and call log for now. Picture messages, contacts and blocked numbers come in later versions.",
            onClick = onBackUpNow
        )
        ActionCard(
            Ionicons.CloudDownloadOutline, "Restore",
            (job as? BackupJobState.Running)?.takeIf { it.kind == JobKind.RESTORE }
                ?.let { "Restoring… ${(it.fraction * 100).toInt()}%. Tap to watch." }
                ?: "Put a backup back on this phone. Only what's missing is added.",
            onClick = { onRestore(null) }
        )

        SectionTitle("Backups")
        ActionCard(
            Ionicons.FolderOpenOutline, "Backup folder",
            when {
                folder == null -> "Not chosen yet. Tap to choose."
                folderName != null -> "$folderName · tap to change"
                else -> "Ark SMS can't open the saved folder. Tap to pick it again."
            },
            onClick = onPickFolder
        )
        val newest = files?.firstOrNull()
        ActionCard(
            Ionicons.TimeOutline, "Last backup",
            when {
                files == null -> "Looking…"
                newest == null -> "None yet"
                else -> describe(newest)
            },
            onClick = newest?.let { { opened = it } }
        )

        if (!files.isNullOrEmpty()) {
            SectionTitle("Backup files")
            files!!.forEach { file ->
                ActionCard(Ionicons.ArchiveOutline, file.name, describe(file), onClick = { opened = file })
            }
        }
    }

    opened?.let { file ->
        AlertDialog(
            onDismissRequest = { opened = null },
            confirmButton = {
                if (file.manifest != null) {
                    TextButton(onClick = { opened = null; onRestore(file.location) }) { Text("Restore") }
                }
            },
            dismissButton = { TextButton(onClick = { opened = null }) { Text("Close") } },
            title = { Text(file.name, style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Made ${formatDateTime(file.createdAt)}")
                    val m = file.manifest
                    if (m == null) {
                        Text("Ark SMS couldn't read this file's details.")
                    } else {
                        if (m.phoneModel.isNotBlank()) Text("On ${m.phoneModel}, Android ${m.androidVersion}")
                        m.counts.forEach { (key, count) ->
                            Text("${BackupCategory.byKey(key)?.label ?: key}: ${formatCount(count)}")
                        }
                    }
                    Text("Size ${formatBytes(file.sizeBytes)}")
                }
            }
        )
    }
}

@Composable
private fun ActionCard(icon: ImageVector, title: String, subtitle: String, onClick: (() -> Unit)? = null) {
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

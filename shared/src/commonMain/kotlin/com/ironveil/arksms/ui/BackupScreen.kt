package com.ironveil.arksms.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ironveil.arksms.backup.BackupCategory
import com.ironveil.arksms.backup.BackupController
import com.ironveil.arksms.backup.BackupFolderAccess
import com.ironveil.arksms.backup.BackupJobState
import com.ironveil.arksms.backup.CategoryProgress
import com.ironveil.arksms.backup.formatBytes
import com.ironveil.arksms.backup.formatCount
import com.ironveil.arksms.backup.formatDuration
import com.ironveil.arksms.ionicons.AlertCircleOutline
import com.ironveil.arksms.ionicons.CheckmarkCircle
import com.ironveil.arksms.ionicons.Checkbox
import com.ironveil.arksms.ionicons.CloseCircleOutline
import com.ironveil.arksms.ionicons.CloseOutline
import com.ironveil.arksms.ionicons.CloudUploadOutline
import com.ironveil.arksms.ionicons.FolderOpenOutline
import com.ironveil.arksms.ionicons.Ionicons
import com.ironveil.arksms.ionicons.SquareOutline
import com.ironveil.arksms.rememberBackupPermissionRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Back up: the checklist and Start, then the progress screen (ring, a bar per category,
 * Cancel), then the done summary. Shows whatever the running job says, so leaving and coming
 * back lands on the progress screen.
 */
@Composable
fun BackupScreen(
    folder: String?,
    folderAccess: BackupFolderAccess,
    controller: BackupController,
    onPickFolder: () -> Unit,
    onFinished: () -> Unit
) {
    val state by controller.state.collectAsState()
    // Leaving after Done, Cancelled or Failed puts the job back to Idle (a running one keeps going)
    DisposableEffect(Unit) { onDispose { controller.clearFinished() } }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (val s = state) {
            BackupJobState.Idle -> Checklist(folder, folderAccess, controller, onPickFolder)
            is BackupJobState.Running -> Progress(s, onCancel = controller::cancel)
            is BackupJobState.Done -> DoneSummary(s, onFinished)
            BackupJobState.Cancelled -> Outcome(
                Ionicons.CloseCircleOutline, "Backup cancelled",
                "The half-made file was deleted, so no broken backup is left behind.", onFinished
            )
            is BackupJobState.Failed -> Outcome(Ionicons.AlertCircleOutline, "Backup didn't finish", s.message, onFinished)
        }
    }
}

@Composable
private fun Checklist(
    folder: String?,
    folderAccess: BackupFolderAccess,
    controller: BackupController,
    onPickFolder: () -> Unit
) {
    var ticked by rememberSaveable { mutableStateOf(setOf(BackupCategory.SMS.key)) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val folderName by produceState<String?>(null, folder) {
        value = folder?.let { withContext(Dispatchers.Default) { folderAccess.displayName(it) } }
    }
    val permission = rememberBackupPermissionRequest { granted ->
        denied = !granted
        if (granted && folder != null) {
            controller.start(folder, BackupCategory.entries.filter { it.key in ticked }.toSet())
        }
    }

    SectionTitle("What to back up")
    AppCard {
        BackupCategory.entries.forEach { category ->
            val on = category.availableNow && category.key in ticked
            Row(
                modifier = Modifier.fillMaxWidth()
                    .then(
                        if (category.availableNow) Modifier.clickable {
                            ticked = if (on) ticked - category.key else ticked + category.key
                        } else Modifier
                    )
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (on) Ionicons.Checkbox else Ionicons.SquareOutline,
                    contentDescription = null,
                    tint = if (category.availableNow) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(24.dp)
                )
                Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(
                        category.label,
                        color = if (category.availableNow) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!category.availableNow) {
                        Text(
                            "Coming in a later version",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    SectionTitle("Save to")
    AppCard(onClick = onPickFolder) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ionicons.FolderOpenOutline, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                Text(folderName ?: "Choose a folder", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (folderName != null) "Tap to change" else "Ark SMS can't open the saved folder. Tap to pick one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (!permission.granted) {
        Text(
            if (denied) "Ark SMS can't back up texts without permission to read them. If Android doesn't ask again, allow it in Settings › Apps › Ark SMS › Permissions."
            else "Ark SMS will ask to read your texts. It only reads them: nothing on the phone is changed. It also asks to show a progress notification.",
            style = MaterialTheme.typography.bodySmall,
            color = if (denied) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }

    BigButton(
        "Start",
        Ionicons.CloudUploadOutline,
        enabled = ticked.isNotEmpty() && folderName != null,
        onClick = permission.request
    )
}

@Composable
private fun Progress(s: BackupJobState.Running, onCancel: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(modifier = Modifier.size(220.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { s.fraction },
                modifier = Modifier.fillMaxSize(),
                strokeWidth = 14.dp,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(s.fraction * 100).toInt()}%", style = MaterialTheme.typography.displayMedium)
                Text("backed up", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    s.categories.forEach { CategoryBar(it) }

    Text(
        buildString {
            append("Time so far ${formatDuration(s.elapsedMillis)}")
            s.millisLeft?.let { append(" · about ${formatDuration(it)} left") }
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )

    OutlinedButton(
        onClick = onCancel,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) {
        Icon(Ionicons.CloseOutline, null, modifier = Modifier.size(20.dp))
        Text("Cancel", modifier = Modifier.padding(start = 8.dp))
    }
    Text(
        "You can leave Ark SMS; the backup keeps going. Cancel deletes the half-made file.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun CategoryBar(p: CategoryProgress) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.category.label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(
                "${formatCount(p.done)} / ${formatCount(p.total)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { if (p.total == 0) 0f else p.done.toFloat() / p.total },
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(6.dp),
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round
        )
    }
}

@Composable
private fun DoneSummary(s: BackupJobState.Done, onFinished: () -> Unit) {
    Heading(Ionicons.CheckmarkCircle, "Backup done")
    AppCard {
        s.categories.forEach { SummaryRow(it.category.label, formatCount(it.done)) }
        SummaryRow("File", s.fileName)
        SummaryRow("Size", formatBytes(s.sizeBytes))
        SummaryRow("Time taken", formatDuration(s.tookMillis))
    }
    BigButton("Done", null, onClick = onFinished)
}

@Composable
private fun Outcome(icon: ImageVector, title: String, message: String, onFinished: () -> Unit) {
    Heading(icon, title)
    AppCard { Text(message) }
    BigButton("OK", null, onClick = onFinished)
}

@Composable
private fun Heading(icon: ImageVector, title: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 16.dp))
        Text(value, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp)
    )
}

@Composable
private fun BigButton(text: String, icon: ImageVector?, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) {
        if (icon != null) Icon(icon, null, modifier = Modifier.size(20.dp).padding(end = 0.dp))
        Text(text, modifier = Modifier.padding(start = if (icon != null) 8.dp else 0.dp))
    }
}

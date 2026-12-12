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
import com.ironveil.arksms.backup.JobKind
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
import com.ironveil.arksms.rememberCanBlockNumbers
import com.ironveil.arksms.rememberDefaultSmsAppState
import com.ironveil.arksms.DefaultSmsAppState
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
    val sms = rememberDefaultSmsAppState()
    // Leaving after Done, Cancelled or Failed puts the job back to Idle (a running one keeps going)
    DisposableEffect(Unit) { onDispose { controller.clearFinished() } }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (val s = state) {
            BackupJobState.Idle -> Checklist(folder, folderAccess, controller, sms, onPickFolder)
            // Switch back after backing up blocked numbers (Ark SMS was the default texting app)
            else -> JobStatus(
                s, onCancel = controller::cancel, onFinished = onFinished,
                onSwitchBack = if (sms.isDefault) sms.openDefaultAppsSettings else null
            )
        }
    }
}

/**
 * The running job, or how it ended: used by both Back up and Restore. [onSwitchBack] (shown
 * after a restore while Ark SMS is still the default texting app) opens Default apps settings.
 */
@Composable
internal fun JobStatus(
    s: BackupJobState,
    onCancel: () -> Unit,
    onFinished: () -> Unit,
    onSwitchBack: (() -> Unit)?
) {
    val restore = when (s) {
        is BackupJobState.Running -> s.kind == JobKind.RESTORE
        is BackupJobState.Done -> s.kind == JobKind.RESTORE
        is BackupJobState.Cancelled -> s.kind == JobKind.RESTORE
        is BackupJobState.Failed -> s.kind == JobKind.RESTORE
        BackupJobState.Idle -> false
    }
    when (s) {
        BackupJobState.Idle -> {}
        is BackupJobState.Running -> Progress(s, onCancel)
        is BackupJobState.Done -> DoneSummary(s, onFinished, onSwitchBack)
        is BackupJobState.Cancelled -> if (restore) {
            val added = s.categories.filter { it.done > 0 }
                .joinToString(" and ") { "${formatCount(it.added)} ${it.category.items}" }
                .ifEmpty { "nothing" }
            Outcome(
                Ionicons.CloseCircleOutline, "Restore cancelled",
                "Ark SMS added $added before you cancelled. Nothing else on the phone was changed. Restoring the same file again adds the rest.",
                onFinished, onSwitchBack
            )
        } else Outcome(
            Ionicons.CloseCircleOutline, "Backup cancelled",
            "The half-made file was deleted, so no broken backup is left behind.", onFinished, onSwitchBack
        )
        is BackupJobState.Failed -> Outcome(
            Ionicons.AlertCircleOutline, if (restore) "Restore didn't finish" else "Backup didn't finish",
            s.message, onFinished, onSwitchBack
        )
    }
}

@Composable
private fun Checklist(
    folder: String?,
    folderAccess: BackupFolderAccess,
    controller: BackupController,
    sms: DefaultSmsAppState,
    onPickFolder: () -> Unit
) {
    val canBlock = rememberCanBlockNumbers()
    var explaining by rememberSaveable { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var ticked by rememberSaveable { mutableStateOf(BackupCategory.entries.filter { it.availableNow }.map { it.key }.toSet()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val folderName by produceState<String?>(null, folder) {
        value = folder?.let { withContext(Dispatchers.Default) { folderAccess.displayName(it) } }
    }
    val usable = BackupCategory.entries.filter { it.availableNow && (it != BackupCategory.BLOCKED || canBlock) }
    val chosen = usable.filter { it.key in ticked }.toSet()
    fun start(categories: Set<BackupCategory>) {
        explaining = false
        if (folder != null && categories.isNotEmpty()) controller.start(folder, categories)
    }
    val permission = rememberBackupPermissionRequest(restore = false) { granted ->
        denied = !granted
        when {
            !granted -> {}
            // Only the default texting app may read blocked numbers
            BackupCategory.BLOCKED in chosen && !sms.isDefault -> explaining = true
            else -> start(chosen)
        }
    }
    if (explaining) {
        Explain(
            purpose = "Android only lets the default texting app read your blocked numbers, so Ark SMS asks to be it while it backs them up.",
            whenDone = "When the backup is done, tap Switch back and pick your usual texting app again.",
            refused = refused,
            onMakeDefault = {
                sms.request { granted ->
                    refused = !granted
                    if (granted) start(chosen)
                }
            },
            onOpenSettings = sms.openDefaultAppsSettings,
            onBack = { explaining = false },
            extra = {
                // Skip blocked numbers instead of switching the texting app
                if ((chosen - BackupCategory.BLOCKED).isNotEmpty()) OutlinedButton(
                    onClick = { start(chosen - BackupCategory.BLOCKED) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("Back up without blocked numbers") }
            }
        )
        return
    }

    SectionTitle("What to back up")
    AppCard {
        BackupCategory.entries.forEach { category ->
            val can = category in usable
            val on = can && category.key in ticked
            Row(
                modifier = Modifier.fillMaxWidth()
                    .then(
                        if (can) Modifier.clickable {
                            ticked = if (on) ticked - category.key else ticked + category.key
                        } else Modifier
                    )
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (on) Ionicons.Checkbox else Ionicons.SquareOutline,
                    contentDescription = null,
                    tint = if (can) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(24.dp)
                )
                Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(
                        category.label,
                        color = if (can) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!can) {
                        Text(
                            if (category.availableNow) "This phone's user can't block numbers" else "Coming in a later version",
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

    // Only what still needs permission (blocked numbers need the texting app role instead)
    val missing = chosen.filter { it != BackupCategory.BLOCKED && !permission.granted(setOf(it)) }.toSet()
    if (missing.isNotEmpty()) {
        val what = permissionNames(missing)
        Text(
            if (denied) "Ark SMS can't back up without permission to read your $what. If Android doesn't ask again, allow it in Settings › Apps › Ark SMS › Permissions."
            else "Ark SMS will ask to read your $what. It only reads: nothing on the phone is changed. It also asks to show a progress notification.",
            style = MaterialTheme.typography.bodySmall,
            color = if (denied) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }

    if (BackupCategory.BLOCKED in chosen && !sms.isDefault) {
        Text(
            "For blocked numbers, Ark SMS will ask to be your texting app for a moment.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }

    BigButton(
        "Start",
        Ionicons.CloudUploadOutline,
        enabled = chosen.isNotEmpty() && folderName != null,
        onClick = { permission.request(chosen) }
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
                Text(if (s.kind == JobKind.RESTORE) "restored" else "backed up", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    s.categories.forEach { CategoryBar(it, showSkipped = s.kind == JobKind.RESTORE) }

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
        if (s.kind == JobKind.RESTORE) "You can leave Ark SMS; the restore keeps going. Cancel stops it; what was already added stays."
        else "You can leave Ark SMS; the backup keeps going. Cancel deletes the half-made file.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun CategoryBar(p: CategoryProgress, showSkipped: Boolean) {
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
        if (showSkipped && p.skipped > 0) {
            Text(
                "${formatCount(p.skipped)} already on the phone (skipped)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        if (showSkipped && p.notAllowed > 0) {
            Text(
                "${formatCount(p.notAllowed)} ${notAllowedText(p.category)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

/** Why some items of a category can't be restored. */
private fun notAllowedText(c: BackupCategory) = when (c) {
    BackupCategory.CALLS -> "voicemail entries (Android lets only the voicemail app add them)"
    BackupCategory.CONTACTS -> "contacts with only other apps' details, such as WhatsApp (not added)"
    BackupCategory.MMS -> "picture messages still waiting to be sent (not added: Ark SMS never sends a message)"
    else -> "not allowed by Android"
}

@Composable
private fun DoneSummary(s: BackupJobState.Done, onFinished: () -> Unit, onSwitchBack: (() -> Unit)?) {
    if (s.kind == JobKind.RESTORE) {
        Heading(Ionicons.CheckmarkCircle, "Restore done")
        AppCard {
            val several = s.categories.size > 1
            s.categories.forEach {
                val items = it.category.items.replaceFirstChar { c -> c.uppercase() }
                SummaryRow("$items added", formatCount(it.added))
                if (it.category == BackupCategory.MMS && it.files > 0) SummaryRow("Pictures, videos and audio added", formatCount(it.files))
                SummaryRow(if (several) "$items already on the phone" else "Already on the phone", formatCount(it.skipped))
                if (it.notAllowed > 0) SummaryRow(
                    when (it.category) {
                        BackupCategory.CALLS -> "Voicemail entries not added"
                        BackupCategory.MMS -> "Waiting to send, not added"
                        else -> "Other apps' contacts not added"
                    },
                    formatCount(it.notAllowed)
                )
            }
            SummaryRow("From", s.fileName)
            SummaryRow("Time taken", formatDuration(s.tookMillis))
        }
        if (s.categories.any { (it.category == BackupCategory.SMS || it.category == BackupCategory.MMS) && it.added > 0 }) {
            // Phase 9 finding: Google Messages deletes the text and the picture message that share an _id
            AppCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Keep this backup", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "In testing, deleting a restored message in Google Messages also deleted a different one (a text and a picture message). If a message goes missing, restore this file again: only what's missing is added.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        SwitchBackOrDone(onFinished, onSwitchBack)
    } else {
        Heading(Ionicons.CheckmarkCircle, "Backup done")
        AppCard {
            s.categories.forEach {
                SummaryRow(it.category.label, formatCount(it.done))
                if (it.category == BackupCategory.MMS && it.files > 0) SummaryRow("Pictures, videos and audio", formatCount(it.files))
            }
            SummaryRow("File", s.fileName)
            SummaryRow("Size", formatBytes(s.sizeBytes))
            SummaryRow("Time taken", formatDuration(s.tookMillis))
        }
        SwitchBackOrDone(onFinished, onSwitchBack)
    }
}

@Composable
private fun Outcome(icon: ImageVector, title: String, message: String, onFinished: () -> Unit, onSwitchBack: (() -> Unit)?) {
    Heading(icon, title)
    AppCard { Text(message) }
    SwitchBackOrDone(onFinished, onSwitchBack)
}

/** After a restore: Switch back while Ark SMS is still the default texting app, then Done. */
@Composable
private fun SwitchBackOrDone(onFinished: () -> Unit, onSwitchBack: (() -> Unit)?) {
    if (onSwitchBack == null) {
        BigButton("Done", null, onClick = onFinished)
        return
    }
    Text(
        "Ark SMS is still your default texting app. Switch back to your usual one so you can send texts again.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    BigButton("Switch back", null, onClick = onSwitchBack)
    OutlinedButton(
        onClick = onFinished,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) { Text("Done") }
}

@Composable
internal fun Heading(icon: ImageVector, title: String) {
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
internal fun BigButton(text: String, icon: ImageVector?, enabled: Boolean = true, onClick: () -> Unit) {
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

/**
 * What Ark SMS asks to read for [categories], as a list for a sentence: "texts, call log and
 * contacts". Texts and picture messages share one permission, so they're named once.
 */
internal fun permissionNames(categories: Set<BackupCategory>): String {
    val names = buildList {
        if (BackupCategory.SMS in categories || BackupCategory.MMS in categories) add("texts")
        if (BackupCategory.CALLS in categories) add("call log")
        if (BackupCategory.CONTACTS in categories) add("contacts")
    }
    return when (names.size) {
        0 -> ""
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    }
}

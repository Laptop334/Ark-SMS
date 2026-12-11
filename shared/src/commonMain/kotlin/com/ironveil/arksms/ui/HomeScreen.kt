package com.ironveil.arksms.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.ironveil.arksms.ionicons.CloudDownloadOutline
import com.ironveil.arksms.ionicons.CloudUploadOutline
import com.ironveil.arksms.ionicons.FolderOpenOutline
import com.ironveil.arksms.ionicons.Ionicons
import com.ironveil.arksms.ionicons.TimeOutline

/**
 * Home: Back up now and Restore, then the backup folder and the last backup.
 * Phase 1 shows them as "coming soon"; Phase 2 (backup) and Phase 3 (restore) make them work.
 */
@Composable
fun HomeScreen() {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ActionCard(Ionicons.CloudUploadOutline, "Back up now", "Texts, picture messages, call log, contacts and blocked numbers. Coming soon.")
        ActionCard(Ionicons.CloudDownloadOutline, "Restore", "Put a backup back on this phone. Coming soon.")
        Text(
            "Backups",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 4.dp)
        )
        ActionCard(Ionicons.FolderOpenOutline, "Backup folder", "Not chosen yet")
        ActionCard(Ionicons.TimeOutline, "Last backup", "None yet")
    }
}

@Composable
private fun ActionCard(icon: ImageVector, title: String, subtitle: String) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

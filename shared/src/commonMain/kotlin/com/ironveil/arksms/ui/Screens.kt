package com.ironveil.arksms.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ironveil.arksms.AppInfo
import com.ironveil.arksms.rememberAppVersion
import com.ironveil.arksms.data.AppSettings
import com.ironveil.arksms.data.SettingsState
import com.ironveil.arksms.data.ThemeMode
import com.ironveil.arksms.theme.AccentColor
import com.ironveil.arksms.theme.isDark
import com.ironveil.arksms.ionicons.Ionicons
import com.ironveil.arksms.ionicons.AddCircleOutline
import com.ironveil.arksms.ionicons.CheckmarkOutline
import com.ironveil.arksms.ionicons.ChevronForwardOutline
import com.ironveil.arksms.ionicons.ChevronDownOutline
import com.ironveil.arksms.ionicons.ChevronUpOutline
import com.ironveil.arksms.ionicons.byNameOrDefault
import com.ironveil.arksms.ionicons.Star
import com.ironveil.arksms.ionicons.StarOutline
import com.ironveil.arksms.ionicons.TrashOutline

@Composable
fun AboutScreen() {
    Column(
        // Bottom space so the last card scrolls clear of the floating toolbar
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AppCard {
            Text(AppInfo.NAME, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Text(
                "Backs up and restores your texts, picture messages, call log, blocked numbers and contacts. Everything stays on your phone: Ark SMS never goes online. Backups are saved only where you choose.",
                modifier = Modifier.padding(top = 8.dp)
            )
            val version = rememberAppVersion()
            if (version.isNotEmpty()) Text(
                version,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        CreditsCard()
    }
}

/** Who made the parts inside Ark SMS, with the licence texts they ask to be passed on. */
@Composable
private fun CreditsCard() {
    var showMit by rememberSaveable { mutableStateOf(false) }
    var showApache by rememberSaveable { mutableStateOf(false) }
    AppCard {
        Text("Credits", style = MaterialTheme.typography.titleMedium)
        Text(
            "Ark SMS is built with these open-source parts. Thank you to their makers.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
        Credits.all.forEach { c ->
            Column(modifier = Modifier.padding(top = 12.dp)) {
                Text(c.name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${c.by} · ${c.license}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        LicenseToggle("MIT License (Ionicons)", showMit) { showMit = !showMit }
        if (showMit) LicenseText(Credits.mitText)
        LicenseToggle(Credits.APACHE, showApache) { showApache = !showApache }
        if (showApache) LicenseText(Credits.apacheText)
    }
}

@Composable
private fun LicenseToggle(title: String, open: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (open) "Hide $title" else "Show $title",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        Icon(
            if (open) Ionicons.ChevronUpOutline else Ionicons.ChevronDownOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun LicenseText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

/** Settings with Appearance: theme, AMOLED, accent color. Add your own groups below. */
@Composable
fun SettingsScreen(state: SettingsState) {
    val settings = state.settings
    val dark = settings.isDark()
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SettingsGroup(title = "Theme") {
            ChoiceChips(ThemeMode.entries, settings.themeMode, { it.label }) { state.setThemeMode(it) }
        }
        // AMOLED is for the dark theme only (the saved choice is kept)
        if (dark) {
            SettingsGroup(title = "AMOLED Colors") {
                SwitchRow("Use AMOLED colors", settings.amoled) { state.setAmoled(it) }
            }
        }
        SettingsGroup(title = "Accent Color") {
            SwitchRow("Use wallpaper colors (Android 12+)", settings.dynamicColor) { state.setDynamicColor(it) }
            if (!settings.dynamicColor) {
                Text(
                    "Select accent color",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                AccentPicker(settings, dark) { state.setAccent(it) }
            }
        }
        SettingsGroup(title = "Screen") {
            SwitchRow("Keep screen on", settings.keepScreenOn) { state.setKeepScreenOn(it) }
            Text(
                "The screen stays on while Ark SMS is open, so a long backup or restore isn't cut short. It sleeps as usual once you leave the app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AccentPicker(settings: AppSettings, dark: Boolean, onPick: (AccentColor) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AccentColor.entries.forEach { accent ->
            val color = accent.swatch(dark, settings.amoled)
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape).background(color).clickable { onPick(accent) },
                contentAlignment = Alignment.Center
            ) {
                if (accent == settings.accent) {
                    Icon(Ionicons.CheckmarkOutline, contentDescription = "${accent.label}, selected",
                        tint = if (color.luminance() > 0.5f) Color.Black else Color.White)
                }
            }
        }
    }
}

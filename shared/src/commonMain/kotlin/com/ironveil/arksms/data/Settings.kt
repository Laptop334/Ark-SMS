package com.ironveil.arksms.data

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ironveil.arksms.rememberKeyValueStore
import com.ironveil.arksms.theme.AccentColor

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

/** Tiny platform key-value storage (SharedPreferences on Android, NSUserDefaults on iOS). */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

/** The default accent. rename.sh changes this line when you pick an accent. */
val DEFAULT_ACCENT = AccentColor.Green

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val accent: AccentColor = DEFAULT_ACCENT,
    val dynamicColor: Boolean = false,
    val amoled: Boolean = false,
    /** Keep the screen on while Ark SMS is open (plan: Settings › Keep screen on, default on). */
    val keepScreenOn: Boolean = true,
    /** Where backups are saved: the folder Android's picker returned (a content:// address), or null. */
    val backupFolder: String? = null
)

/** Settings that survive restarts. Read `settings`, change them with the setters. */
class SettingsState(private val store: KeyValueStore) {
    var settings by mutableStateOf(load())
        private set

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            themeMode = ThemeMode.entries.firstOrNull { it.name == store.getString("theme") } ?: d.themeMode,
            accent = AccentColor.entries.firstOrNull { it.name == store.getString("accent") } ?: d.accent,
            dynamicColor = store.getString("dynamic") == "true",
            amoled = store.getString("amoled") == "true",
            keepScreenOn = store.getString("keep_screen_on")?.let { it == "true" } ?: d.keepScreenOn,
            backupFolder = store.getString("backup_folder")?.takeIf { it.isNotBlank() }
        )
    }

    fun setThemeMode(v: ThemeMode) { store.putString("theme", v.name); settings = settings.copy(themeMode = v) }
    fun setAccent(v: AccentColor) { store.putString("accent", v.name); settings = settings.copy(accent = v) }
    fun setDynamicColor(v: Boolean) { store.putString("dynamic", v.toString()); settings = settings.copy(dynamicColor = v) }
    fun setAmoled(v: Boolean) { store.putString("amoled", v.toString()); settings = settings.copy(amoled = v) }
    fun setKeepScreenOn(v: Boolean) { store.putString("keep_screen_on", v.toString()); settings = settings.copy(keepScreenOn = v) }
    fun setBackupFolder(v: String) { store.putString("backup_folder", v); settings = settings.copy(backupFolder = v) }
}

@Composable
fun rememberSettingsState(): SettingsState {
    val store = rememberKeyValueStore()
    return remember(store) { SettingsState(store) }
}

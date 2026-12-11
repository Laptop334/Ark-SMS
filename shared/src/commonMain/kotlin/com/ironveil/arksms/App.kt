package com.ironveil.arksms

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.ironveil.arksms.data.rememberSettingsState
import com.ironveil.arksms.theme.AppTheme
import com.ironveil.arksms.ui.AboutScreen
import com.ironveil.arksms.ui.BackupScreen
import com.ironveil.arksms.ui.RestoreScreen
import com.ironveil.arksms.ui.AppSideMenu
import com.ironveil.arksms.ui.Destination
import com.ironveil.arksms.ui.FloatingBottomBar
import com.ironveil.arksms.ui.HomeScreen
import com.ironveil.arksms.ui.SettingsScreen
import com.ironveil.arksms.ionicons.Ionicons
import com.ironveil.arksms.ionicons.MenuOutline

/**
 * The app shell. No navigation library: `destination` picks the top-level screen (like GoalFlow). Gray top bar with the menu button,
 * floating bottom toolbar, side menu with Settings pinned at the bottom.
 */
@Composable
fun App() {
    val settingsState = rememberSettingsState()
    KeepScreenOn(settingsState.settings.keepScreenOn)
    AppTheme(settingsState.settings) {
        var destination by remember { mutableStateOf(Destination.HOME) }
        var menuOpen by remember { mutableStateOf(false) }
        val backup = rememberBackupController()
        val folderAccess = rememberBackupFolderAccess()
        val folder = settingsState.settings.backupFolder
        // First backup: pick the folder, then go on to the backup screen
        var backupAfterPick by remember { mutableStateOf(false) }
        // The backup file Restore opens with (null: choose one there)
        var restoreFile by remember { mutableStateOf<String?>(null) }
        val pickFolder = rememberFolderPicker { picked ->
            settingsState.setBackupFolder(picked)
            if (backupAfterPick) destination = Destination.BACKUP
            backupAfterPick = false
        }

        // Back: close the menu, then return to Home
        PlatformBackHandler(enabled = menuOpen) { menuOpen = false }
        PlatformBackHandler(enabled = !menuOpen && destination != Destination.HOME) {
            destination = Destination.HOME
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    TopAppBar(
                        title = { Text(if (destination == Destination.HOME) AppInfo.NAME else destination.label) },
                        navigationIcon = {
                            IconButton(onClick = { menuOpen = true }) { Icon(Ionicons.MenuOutline, "Menu") }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                            actionIconContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    )
                },
                bottomBar = { FloatingBottomBar(Destination.BOTTOM_TABS, destination) { destination = it } }
            ) { padding ->
                Box(modifier = Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
                    when (destination) {
                        Destination.HOME -> HomeScreen(
                            folder = folder,
                            folderAccess = folderAccess,
                            controller = backup,
                            onBackUpNow = {
                                if (folder == null) { backupAfterPick = true; pickFolder() }
                                else destination = Destination.BACKUP
                            },
                            onPickFolder = { backupAfterPick = false; pickFolder() },
                            onRestore = { restoreFile = it; destination = Destination.RESTORE }
                        )
                        Destination.RESTORE -> RestoreScreen(
                            folder = folder,
                            folderAccess = folderAccess,
                            controller = backup,
                            initialFile = restoreFile,
                            onFinished = { destination = Destination.HOME }
                        )
                        Destination.BACKUP -> BackupScreen(
                            folder = folder,
                            folderAccess = folderAccess,
                            controller = backup,
                            onPickFolder = { backupAfterPick = false; pickFolder() },
                            onFinished = { destination = Destination.HOME }
                        )
                        Destination.ABOUT -> AboutScreen()
                        Destination.SETTINGS -> SettingsScreen(settingsState)
                    }
                }
            }
            AppSideMenu(
                open = menuOpen,
                current = destination,
                onDismiss = { menuOpen = false },
                onSelect = { destination = it; menuOpen = false }
            )
        }
    }
}

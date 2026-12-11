package com.ironveil.arksms

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import com.ironveil.arksms.backup.BackupController
import com.ironveil.arksms.backup.BackupFolderAccess
import com.ironveil.arksms.data.KeyValueStore

/** Platform pieces. Anything that needs the phone's own APIs goes behind `expect`, like these. */

/** The Android back button / gesture (does nothing on iOS). */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)

/** Wallpaper-based colors (Android 12+), or null where not available. */
@Composable
expect fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme?

@Composable
expect fun rememberKeyValueStore(): KeyValueStore

/** Keeps the screen from turning off while this is shown and [enabled] (Android). Nothing on iOS. */
@Composable
expect fun KeepScreenOn(enabled: Boolean)

/** Runs backups (a foreground service on Android). */
@Composable
expect fun rememberBackupController(): BackupController

@Composable
expect fun rememberBackupFolderAccess(): BackupFolderAccess

/**
 * Android's folder picker. Call the returned function to open it; [onPicked] gets the folder's
 * address once Ark SMS has been given lasting access to it.
 */
@Composable
expect fun rememberFolderPicker(onPicked: (String) -> Unit): () -> Unit

/** Whether Ark SMS may read texts, and a way to ask (also asks for notifications). */
class PermissionRequest(val granted: Boolean, val request: () -> Unit)

@Composable
expect fun rememberBackupPermissionRequest(onResult: (granted: Boolean) -> Unit): PermissionRequest

/** A date and time in the phone's own format. */
expect fun formatDateTime(millis: Long): String

/**
 * Whether Ark SMS is the phone's default texting app (checked again whenever the app comes
 * back to the front), a way to ask Android to make it the default, and Android's Default apps
 * settings, where Andy switches back to his usual texting app.
 */
class DefaultSmsAppState(
    val isDefault: Boolean,
    val request: (onResult: (granted: Boolean) -> Unit) -> Unit,
    val openDefaultAppsSettings: () -> Unit
)

@Composable
expect fun rememberDefaultSmsAppState(): DefaultSmsAppState

/** Android's file picker for a backup zip saved anywhere; [onPicked] gets the file's address. */
@Composable
expect fun rememberBackupFilePicker(onPicked: (String) -> Unit): () -> Unit

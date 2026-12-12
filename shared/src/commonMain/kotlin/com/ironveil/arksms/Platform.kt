package com.ironveil.arksms

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import com.ironveil.arksms.backup.BackupCategory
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

/**
 * Whether Ark SMS has the permissions a backup or restore of some categories needs, and a way
 * to ask for them (also asks for notifications, which are optional).
 */
class PermissionRequest(
    val granted: (Set<BackupCategory>) -> Boolean,
    val request: (Set<BackupCategory>) -> Unit
)

/**
 * Backup needs read access (texts, call log); restore needs to write the call log (texts are
 * written through the default texting app role instead). [onResult] gets whether everything
 * needed was granted.
 */
@Composable
expect fun rememberBackupPermissionRequest(restore: Boolean, onResult: (granted: Boolean) -> Unit): PermissionRequest

/**
 * The places restored contacts can go: accounts on the phone that keep contacts (Google…),
 * then "This phone only". Needs the contacts permission. Slow: call off the main thread.
 */
@Composable
expect fun rememberContactAccounts(): () -> List<com.ironveil.arksms.backup.ContactAccount>

/** Whether this phone's user may block numbers at all (some work or secondary profiles can't). */
@Composable
expect fun rememberCanBlockNumbers(): Boolean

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

/**
 * Whether restoring a backup file would add any contact, so the "Where should contacts go?"
 * question is skipped when there's nothing to add. Needs the contacts permission. Slow: call
 * off the main thread. Answers yes when it can't tell.
 */
@Composable
expect fun rememberContactsMissingCheck(): (file: String) -> Boolean

/** The installed version for About, like "Version 0.1.9 (build 10)". */
@Composable
expect fun rememberAppVersion(): String

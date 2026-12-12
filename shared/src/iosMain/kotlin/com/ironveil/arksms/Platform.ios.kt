package com.ironveil.arksms

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.ironveil.arksms.data.KeyValueStore
import platform.Foundation.NSUserDefaults

// Not compiled on a Mac without Xcode; kept tiny on purpose.

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {}

@Composable
actual fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme? = null

@Composable
actual fun rememberKeyValueStore(): KeyValueStore = remember {
    object : KeyValueStore {
        override fun getString(key: String): String? = NSUserDefaults.standardUserDefaults.stringForKey(key)
        override fun putString(key: String, value: String) {
            NSUserDefaults.standardUserDefaults.setObject(value, forKey = key)
        }
    }
}

// TODO(iOS): Ark SMS is Android only (iOS gives apps no access to texts); nothing to do here.
@Composable
actual fun KeepScreenOn(enabled: Boolean) {}

// Ark SMS can't back up on iPhone (no access to texts); these do nothing.
private object NoBackups : com.ironveil.arksms.backup.BackupController, com.ironveil.arksms.backup.BackupFolderAccess {
    override val state = kotlinx.coroutines.flow.MutableStateFlow<com.ironveil.arksms.backup.BackupJobState>(
        com.ironveil.arksms.backup.BackupJobState.Idle
    )
    override fun start(folder: String, categories: Set<com.ironveil.arksms.backup.BackupCategory>) {}
    override fun startRestore(
        file: String,
        categories: Set<com.ironveil.arksms.backup.BackupCategory>,
        contactAccount: com.ironveil.arksms.backup.ContactAccount?
    ) {}
    override fun describe(file: String): com.ironveil.arksms.backup.BackupFileInfo? = null
    override fun cancel() {}
    override fun clearFinished() {}
    override fun displayName(folder: String): String? = null
    override fun listBackups(folder: String) = emptyList<com.ironveil.arksms.backup.BackupFileInfo>()
}

@Composable
actual fun rememberCanBlockNumbers(): Boolean = false

@Composable
actual fun rememberContactAccounts(): () -> List<com.ironveil.arksms.backup.ContactAccount> = { emptyList() }

@Composable
actual fun rememberBackupController(): com.ironveil.arksms.backup.BackupController = NoBackups

@Composable
actual fun rememberBackupFolderAccess(): com.ironveil.arksms.backup.BackupFolderAccess = NoBackups

@Composable
actual fun rememberFolderPicker(onPicked: (String) -> Unit): () -> Unit = {}

@Composable
actual fun rememberBackupPermissionRequest(restore: Boolean, onResult: (granted: Boolean) -> Unit) =
    PermissionRequest({ false }, {})

actual fun formatDateTime(millis: Long): String = millis.toString()

@Composable
actual fun rememberDefaultSmsAppState() = DefaultSmsAppState(false, { it(false) }, {})

@Composable
actual fun rememberBackupFilePicker(onPicked: (String) -> Unit): () -> Unit = {}

@Composable
actual fun rememberContactsMissingCheck(): (file: String) -> Boolean = { true }

@Composable
actual fun rememberAppVersion(): String = ""

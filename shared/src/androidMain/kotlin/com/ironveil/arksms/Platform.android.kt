package com.ironveil.arksms

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.ironveil.arksms.backup.BackupCategory
import com.ironveil.arksms.backup.ContactAccount
import com.ironveil.arksms.backup.AndroidBackupController
import com.ironveil.arksms.backup.BackupController
import com.ironveil.arksms.backup.BackupFileInfo
import com.ironveil.arksms.backup.BackupFolderAccess
import com.ironveil.arksms.backup.BackupFormat
import com.ironveil.arksms.backup.readManifest
import com.ironveil.arksms.sms.DefaultSmsApp
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.provider.Settings
import android.provider.Telephony
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.ironveil.arksms.data.KeyValueStore

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)

@Composable
actual fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme? {
    if (Build.VERSION.SDK_INT < 31) return null
    val context = LocalContext.current
    return if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
}

@Composable
actual fun rememberKeyValueStore(): KeyValueStore {
    val context = LocalContext.current
    return remember {
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        object : KeyValueStore {
            override fun getString(key: String) = prefs.getString(key, null)
            override fun putString(key: String, value: String) { prefs.edit().putString(key, value).apply() }
        }
    }
}

/**
 * FLAG_KEEP_SCREEN_ON on the activity's window: the screen stays on only while Ark SMS is in
 * front; leaving the app lets the phone sleep as usual. No wake-lock permission needed.
 */
@Composable
actual fun KeepScreenOn(enabled: Boolean) {
    val context = LocalContext.current
    DisposableEffect(enabled) {
        var c = context
        while (c !is Activity && c is ContextWrapper) c = c.baseContext
        val window = (c as? Activity)?.window
        if (enabled) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

@Composable
actual fun rememberBackupController(): BackupController {
    val context = LocalContext.current.applicationContext
    return remember { AndroidBackupController(context) }
}

@Composable
actual fun rememberBackupFolderAccess(): BackupFolderAccess {
    val context = LocalContext.current.applicationContext
    return remember { AndroidBackupFolderAccess(context) }
}

private class AndroidBackupFolderAccess(private val context: Context) : BackupFolderAccess {
    private fun tree(folder: String): DocumentFile? {
        val uri = Uri.parse(folder)
        val allowed = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        if (!allowed) return null
        return DocumentFile.fromTreeUri(context, uri)?.takeIf { it.exists() }
    }

    override fun displayName(folder: String): String? = runCatching { tree(folder)?.name }.getOrNull()

    override fun listBackups(folder: String): List<BackupFileInfo> {
        val tree = tree(folder) ?: return emptyList()
        return tree.listFiles()
            .filter { it.isFile && BackupFormat.isBackupFileName(it.name ?: "") }
            .map { file ->
                BackupFileInfo(
                    name = file.name ?: "",
                    sizeBytes = file.length(),
                    lastModified = file.lastModified(),
                    manifest = runCatching {
                        context.contentResolver.openInputStream(file.uri)?.use { readManifest(it) }
                    }.getOrNull(),
                    location = file.uri.toString()
                )
            }
            .sortedByDescending { it.createdAt }
    }

    override fun describe(file: String): BackupFileInfo? = runCatching {
        val uri = Uri.parse(file)
        val doc = DocumentFile.fromSingleUri(context, uri) ?: return null
        BackupFileInfo(
            name = doc.name ?: "backup",
            sizeBytes = doc.length(),
            lastModified = doc.lastModified(),
            manifest = context.contentResolver.openInputStream(uri)?.use { readManifest(it) },
            location = file
        )
    }.getOrNull()
}

@Composable
actual fun rememberFolderPicker(onPicked: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val currentOnPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // Keep access after restarts
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            currentOnPicked(uri.toString())
        }
    }
    return { launcher.launch(null) }
}

@Composable
actual fun rememberBackupPermissionRequest(restore: Boolean, onResult: (granted: Boolean) -> Unit): PermissionRequest {
    val context = LocalContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    fun needed(categories: Set<BackupCategory>) = buildList {
        if ((BackupCategory.SMS in categories || BackupCategory.MMS in categories) && !restore) add(Manifest.permission.READ_SMS)
        if (BackupCategory.CALLS in categories) {
            add(Manifest.permission.READ_CALL_LOG)
            if (restore) add(Manifest.permission.WRITE_CALL_LOG)
        }
        if (BackupCategory.CONTACTS in categories) {
            add(Manifest.permission.READ_CONTACTS)
            if (restore) add(Manifest.permission.WRITE_CONTACTS)
        }
    }
    // Bumped after Android answers, so screens showing `granted` look again
    var answered by remember { mutableStateOf(0) }
    var asked by remember { mutableStateOf(emptySet<BackupCategory>()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        answered++
        currentOnResult(needed(asked).all { has(it) })
    }
    return PermissionRequest(
        granted = { categories -> answered.let { _ -> needed(categories).all { has(it) } } },
        request = { categories ->
            val wanted = needed(categories) +
                if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
            asked = categories
            if (wanted.all { has(it) }) currentOnResult(true) else launcher.launch(wanted.toTypedArray())
        }
    )
}

@Composable
actual fun rememberCanBlockNumbers(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching { android.provider.BlockedNumberContract.canCurrentUserBlockNumbers(context) }.getOrDefault(true)
    }
}

@Composable
actual fun rememberContactAccounts(): () -> List<ContactAccount> {
    val context = LocalContext.current.applicationContext
    return remember { { contactAccounts(context) } }
}

/**
 * Accounts that keep contacts and can take new ones (their contacts sync adapter uploads), as
 * Android shows them to Ark SMS, plus any such account that already has contacts on the phone;
 * Google first, "This phone only" last.
 */
private fun contactAccounts(context: Context): List<ContactAccount> {
    val writable = runCatching {
        android.content.ContentResolver.getSyncAdapterTypes()
            .filter { it.authority == android.provider.ContactsContract.AUTHORITY && it.supportsUploading() }
            .map { it.accountType }.toSet()
    }.getOrDefault(emptySet())
    val found = LinkedHashSet<Pair<String, String>>()
    runCatching {
        android.accounts.AccountManager.get(context).accounts
            .filter { it.type in writable }
            .forEach { found += it.type to it.name }
    }
    runCatching {
        context.contentResolver.query(
            android.provider.ContactsContract.RawContacts.CONTENT_URI,
            arrayOf("account_type", "account_name"), "deleted = 0 AND account_type IS NOT NULL", null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val type = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                if (type in writable) found += type to name
            }
        }
    }
    val labels = runCatching {
        android.accounts.AccountManager.get(context).authenticatorTypes.associate { a ->
            a.type to runCatching { context.packageManager.getResourcesForApplication(a.packageName).getString(a.labelId) }.getOrNull()
        }
    }.getOrDefault(emptyMap())
    val accounts = found
        .sortedBy { (type, _) -> if (type == "com.google") 0 else 1 }
        .map { (type, name) ->
            val kind = if (type == "com.google") "Google" else labels[type] ?: type
            ContactAccount(type, name, "$kind · $name")
        }
    return accounts + ContactAccount(null, null, "This phone only")
}

actual fun formatDateTime(millis: Long): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        .format(java.util.Date(millis))

@Composable
actual fun rememberDefaultSmsAppState(): DefaultSmsAppState {
    val context = LocalContext.current
    var isDefault by remember { mutableStateOf(DefaultSmsApp.isDefault(context)) }
    // Checked again each time Ark SMS comes back (for example from Default apps settings)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) isDefault = DefaultSmsApp.isDefault(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val pending = remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault = DefaultSmsApp.isDefault(context)
        pending.value?.invoke(isDefault)
        pending.value = null
    }
    return DefaultSmsAppState(
        isDefault = isDefault,
        request = { onResult ->
            if (DefaultSmsApp.isDefault(context)) onResult(true)
            else {
                pending.value = onResult
                val intent = if (Build.VERSION.SDK_INT >= 29) {
                    context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_SMS)
                } else {
                    Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                        .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
                }
                launcher.launch(intent)
            }
        },
        openDefaultAppsSettings = { openDefaultAppsSettings(context) }
    )
}

/** Android's Default apps settings (where the default texting app is picked). */
fun openDefaultAppsSettings(context: Context) {
    val flags = Intent.FLAG_ACTIVITY_NEW_TASK
    try {
        context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(flags))
    } catch (e: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(flags))
    }
}

@Composable
actual fun rememberBackupFilePicker(onPicked: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val currentOnPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            currentOnPicked(uri.toString())
        }
    }
    return { launcher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
}

@Composable
actual fun rememberContactsMissingCheck(): (file: String) -> Boolean {
    val context = LocalContext.current.applicationContext
    return remember { { file -> com.ironveil.arksms.backup.backupHasMissingContacts(context, file) } }
}

@Composable
actual fun rememberAppVersion(): String {
    val context = LocalContext.current
    return remember {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "Version ${info.versionName} (build ${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)})"
        }.getOrDefault("")
    }
}

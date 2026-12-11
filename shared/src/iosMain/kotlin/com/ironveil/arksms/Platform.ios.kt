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

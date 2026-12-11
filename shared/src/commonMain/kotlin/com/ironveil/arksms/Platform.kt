package com.ironveil.arksms

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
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

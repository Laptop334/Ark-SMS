package com.ironveil.arksms.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironveil.arksms.data.AppSettings
import com.ironveil.arksms.data.ThemeMode
import com.ironveil.arksms.platformDynamicColorScheme

@Composable
fun AppSettings.isDark(): Boolean = when (themeMode) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

/** 16dp rounding everywhere; the bottom toolbar uses 28dp on its own (see BottomBar.kt). */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val AppTypography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    )
)

/**
 * Colors, in this order: AMOLED (dark only, true black), then wallpaper colors if turned on
 * (Android 12+), else the accent's own light or dark scheme.
 */
@Composable
fun AppTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = settings.isDark()
    val a = settings.accent
    val dynamic = if (settings.dynamicColor) platformDynamicColorScheme(dark) else null
    val base = when {
        dark && settings.amoled -> darkColorScheme(
            primary = a.amoledPrimary, secondary = a.darkSecondary, tertiary = a.darkTertiary,
            background = Color.Black, surface = Color.Black,
            surfaceVariant = Color(0xFF1C1C1C),
            surfaceContainerLow = Color(0xFF0A0A0A),
            surfaceContainer = Color(0xFF101010),
            surfaceContainerHigh = Color(0xFF181818),
            surfaceContainerHighest = Color(0xFF222222),
            outlineVariant = Color(0xFF2E2E2E)
        )
        dynamic != null -> dynamic
        dark -> darkColorScheme(primary = a.darkPrimary, secondary = a.darkSecondary, tertiary = a.darkTertiary)
        else -> lightColorScheme(primary = a.lightPrimary, secondary = a.lightSecondary, tertiary = a.lightTertiary)
    }
    // As in GoalFlow: no tinted background behind selected navigation items
    val scheme = base.copy(secondaryContainer = Color.Transparent)
    MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
}

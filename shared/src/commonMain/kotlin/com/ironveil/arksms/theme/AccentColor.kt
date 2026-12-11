package com.ironveil.arksms.theme

import androidx.compose.ui.graphics.Color

/**
 * The accent choices (Settings > Appearance). Each has a light and a dark palette, and a brighter
 * color for true-black AMOLED. Teal, Purple, Sky, Green and Orange are GoalFlow's palettes;
 * Indigo, Rose and Copper come from Atlas. Add or remove entries freely.
 */
enum class AccentColor(
    val label: String,
    val lightPrimary: Color, val lightSecondary: Color, val lightTertiary: Color,
    val darkPrimary: Color, val darkSecondary: Color, val darkTertiary: Color,
    val amoledPrimary: Color
) {
    Teal("Teal",
        Color(0xFF006A63), Color(0xFF4A6360), Color(0xFF456172),
        Color(0xFF82D0C9), Color(0xFFB0CFCB), Color(0xFFA4C4D7), Color(0xFF26A69A)),
    Indigo("Indigo",
        Color(0xFF4355B9), Color(0xFF5B5D72), Color(0xFF77536D),
        Color(0xFFBAC3FF), Color(0xFFC3C5DD), Color(0xFFE6BAD7), Color(0xFF8C9EFF)),
    Purple("Purple",
        Color(0xFF6750A4), Color(0xFF625B71), Color(0xFF7D5260),
        Color(0xFFD0BCFF), Color(0xFFCCC2DC), Color(0xFFEFB8C8), Color(0xFFBB86FC)),
    Sky("Sky",
        Color(0xFF38618C), Color(0xFF555F71), Color(0xFF6E5676),
        Color(0xFFA6C8FF), Color(0xFFBFC6DC), Color(0xFFDEBBDE), Color(0xFF64B5F6)),
    Green("Green",
        Color(0xFF4B634B), Color(0xFF56624B), Color(0xFF386666),
        Color(0xFFB3D0B3), Color(0xFFBFCBAD), Color(0xFF9FB28C), Color(0xFF66BB6A)),
    Orange("Orange",
        Color(0xFF8E5100), Color(0xFF705D46), Color(0xFF5A6335),
        Color(0xFFFFB868), Color(0xFFD4C3B2), Color(0xFFB7CEA7), Color(0xFFFF9800)),
    Rose("Rose",
        Color(0xFF9C4058), Color(0xFF75565D), Color(0xFF7A5831),
        Color(0xFFFFB1C2), Color(0xFFE3BDC4), Color(0xFFEBBF90), Color(0xFFFF5C85)),
    Copper("Copper",
        Color(0xFF9A4521), Color(0xFF77574A), Color(0xFF6B5E2F),
        Color(0xFFFFB597), Color(0xFFE7BDB0), Color(0xFFD7C78D), Color(0xFFFF8A50));

    /** The color shown in the accent picker. */
    fun swatch(dark: Boolean, amoled: Boolean): Color = when {
        dark && amoled -> amoledPrimary
        dark -> darkPrimary
        else -> lightPrimary
    }
}

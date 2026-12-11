package com.ironveil.arksms.ui

import androidx.compose.ui.graphics.vector.ImageVector
import com.ironveil.arksms.ionicons.Ionicons
import com.ironveil.arksms.ionicons.CloudUpload
import com.ironveil.arksms.ionicons.CloudUploadOutline
import com.ironveil.arksms.ionicons.CloudDownload
import com.ironveil.arksms.ionicons.CloudDownloadOutline
import com.ironveil.arksms.ionicons.Home
import com.ironveil.arksms.ionicons.HomeOutline
import com.ironveil.arksms.ionicons.InformationCircle
import com.ironveil.arksms.ionicons.InformationCircleOutline
import com.ironveil.arksms.ionicons.Settings
import com.ironveil.arksms.ionicons.SettingsOutline

/**
 * Every top-level screen. Add yours here: it shows in the side menu, and in the bottom toolbar if
 * you also add it to [BOTTOM_TABS] (keep that to 4 or fewer). Settings is pinned to the bottom of
 * the side menu, so it isn't in [MENU_SECTIONS].
 *
 * Icons: [icon] is the outline Ionicon, [selectedIcon] the filled one shown while you're on that
 * section. Draw them with [icon] (selected).
 */
enum class Destination(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    HOME("Home", Ionicons.HomeOutline, Ionicons.Home),
    /** Opened from Home's Back up now card; not in the menu or toolbar. */
    BACKUP("Back up", Ionicons.CloudUploadOutline, Ionicons.CloudUpload),
    /** Opened from Home's Restore card or a backup file; not in the menu or toolbar. */
    RESTORE("Restore", Ionicons.CloudDownloadOutline, Ionicons.CloudDownload),
    ABOUT("About", Ionicons.InformationCircleOutline, Ionicons.InformationCircle),
    SETTINGS("Settings", Ionicons.SettingsOutline, Ionicons.Settings);

    /** Outline normally, filled while this is the section you're on. */
    fun icon(selected: Boolean = false): ImageVector = if (selected) selectedIcon else icon

    companion object {
        val BOTTOM_TABS = listOf(HOME, ABOUT)
        val MENU_SECTIONS = listOf(HOME, ABOUT)
    }
}

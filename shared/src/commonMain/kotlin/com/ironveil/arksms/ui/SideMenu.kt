package com.ironveil.arksms.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.ironveil.arksms.AppInfo

/**
 * Side menu from the hamburger button: slides in from the left over about half the screen (60%
 * here). One accent-tinted button per section (the current one filled solid), the app name in the
 * accent color on top, and Settings pinned at the bottom in gray with an outline.
 * Tap outside, swipe left or press Back to close.
 */
@Composable
fun AppSideMenu(
    open: Boolean,
    current: Destination,
    onDismiss: () -> Unit,
    onSelect: (Destination) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(visible = open, enter = fadeIn(), exit = fadeOut()) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss
                )
            )
        }
        AnimatedVisibility(visible = open, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
            Surface(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(min(maxWidth * 0.6f, 360.dp))
                    .pointerInput(Unit) {
                        var dragged = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { dragged = 0f },
                            onHorizontalDrag = { _, amount ->
                                dragged += amount
                                if (dragged < -48.dp.toPx()) { dragged = 0f; onDismiss() }
                            }
                        )
                    },
                shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 2.dp,
                shadowElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 12.dp, vertical = 16.dp)
                ) {
                    Text(
                        AppInfo.NAME,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, bottom = 16.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Destination.MENU_SECTIONS.forEach { d -> SideMenuButton(d, d == current) { onSelect(d) } }
                    }
                    Spacer(modifier = Modifier.padding(top = 8.dp))
                    SideMenuButton(Destination.SETTINGS, current == Destination.SETTINGS) { onSelect(Destination.SETTINGS) }
                }
            }
        }
    }
}

@Composable
private fun SideMenuButton(destination: Destination, selected: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val isSettings = destination == Destination.SETTINGS
    val shape = RoundedCornerShape(16.dp)
    val container = when {
        isSettings -> MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp)
        selected -> accent
        else -> accent.copy(alpha = 0.2f)
    }
    val onAccent = selected && !isSettings
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(container)
            .then(
                if (isSettings) Modifier.border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) accent else MaterialTheme.colorScheme.outline,
                    shape = shape
                ) else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            destination.icon(selected), contentDescription = null,
            tint = when {
                isSettings -> MaterialTheme.colorScheme.onSurface
                selected -> MaterialTheme.colorScheme.onPrimary
                else -> accent
            }
        )
        Text(
            destination.label,
            style = MaterialTheme.typography.titleSmall,
            color = if (onAccent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

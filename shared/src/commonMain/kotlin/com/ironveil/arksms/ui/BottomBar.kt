package com.ironveil.arksms.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The bottom toolbar's corners: rounder than the 16dp used everywhere else. */
private val BottomBarShape = RoundedCornerShape(28.dp)

/**
 * Floating bottom toolbar: centered, only as wide as its tabs (one tab makes a small bar, four a
 * wide one), 28dp corners, thin gray outline, an accent ring around the tab you're on.
 */
@Composable
fun FloatingBottomBar(tabs: List<Destination>, current: Destination, onSelect: (Destination) -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp, top = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = BottomBarShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 3.dp,
            shadowElevation = 6.dp,
            border = appCardBorder()
        ) {
            Row(modifier = Modifier.height(60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                tabs.forEach { d ->
                    val selected = d == current
                    Column(
                        modifier = Modifier.width(88.dp).fillMaxHeight().clip(BottomBarShape).clickable { onSelect(d) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier.size(34.dp).then(
                                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier
                            ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                d.icon(selected), contentDescription = d.label,
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Text(
                            d.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

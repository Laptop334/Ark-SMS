package com.ironveil.arksms.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ironveil.arksms.ionicons.CloseCircle
import com.ironveil.arksms.ionicons.IonStyle
import com.ironveil.arksms.ionicons.Ionicons
import com.ironveil.arksms.ionicons.SearchOutline
import com.ironveil.arksms.ionicons.all
import com.ironveil.arksms.ionicons.search
import kotlinx.coroutines.launch

/**
 * A sheet for choosing any Ionicon, with a search box (names and Ionicons' keywords), style chips
 * (Outline / Filled / Logos) and a grid. Nothing app-specific: call it from any screen.
 *
 * @param current the Ionicons name now in use ("restaurant-outline"), or null. It's ringed in the
 *   grid, and the sheet opens on its style.
 * @param tint the icons' color, e.g. readableItemColor(item.color).
 * @param onPick gets the picked icon's Ionicons name; store that. The sheet then closes and calls
 *   [onDismiss].
 * @param onDismiss closes the sheet (Back, swipe down, tap outside, or after a pick).
 * @param styles which style chips to offer; an app can leave out [IonStyle.Logo].
 */
@Composable
fun IconPickerSheet(
    current: String?,
    tint: Color,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    styles: List<IonStyle> = IonStyle.entries
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val startStyle = remember(current) {
        Ionicons.all.firstOrNull { it.name == current }?.style?.takeIf { it in styles } ?: styles.first()
    }
    // Saved as text so they survive rotation on every platform.
    var query by rememberSaveable { mutableStateOf("") }
    var styleName by rememberSaveable { mutableStateOf(startStyle.name) }
    val style = IonStyle.valueOf(styleName)
    val results = remember(query, style) { Ionicons.search(query, style) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight().imePadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Choose an icon", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search icons") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Ionicons.SearchOutline, contentDescription = null) },
                trailingIcon = if (query.isEmpty()) null else {
                    { IconButton(onClick = { query = "" }) { Icon(Ionicons.CloseCircle, contentDescription = "Clear search") } }
                },
                modifier = Modifier.fillMaxWidth()
            )
            if (styles.size > 1) {
                ChoiceChips(
                    options = styles,
                    selected = style,
                    label = { if (it == IonStyle.Logo) "Logos" else it.name },
                    onSelect = { styleName = it.name }
                )
            }
            if (results.isEmpty()) {
                Text(
                    "No icons match \"${query.trim()}\".",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(56.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(results, key = { it.name }) { info ->
                        val picked = info.name == current
                        Box(modifier = Modifier.padding(4.dp), contentAlignment = Alignment.Center) {
                            Box(
                                modifier = Modifier.size(48.dp).clip(CircleShape)
                                    .then(if (picked) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                                    .clickable {
                                        onPick(info.name)
                                        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    info.vector,
                                    contentDescription = info.name.replace('-', ' '),
                                    tint = tint,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

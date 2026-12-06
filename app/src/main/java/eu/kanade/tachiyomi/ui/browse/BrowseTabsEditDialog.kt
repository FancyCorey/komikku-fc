package eu.kanade.tachiyomi.ui.browse

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource

// KMK -->

/** Rearrange the Browse tabs, and show or hide each one. Changes apply as they are made. */
@Composable
fun BrowseTabsEditDialog(
    order: List<String>,
    hidden: Set<String>,
    hideable: Set<String>,
    titles: Map<String, StringResource>,
    onMove: (key: String, delta: Int) -> Unit,
    onShowChange: (key: String, shown: Boolean) -> Unit,
    onReset: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(KMR.strings.browse_tabs_edit)) },
        text = {
            LazyColumn {
                itemsIndexed(order, key = { _, key -> key }) { index, key ->
                    val title = titles[key]?.let { stringResource(it) } ?: key
                    val moveUp = stringResource(KMR.strings.browse_tabs_move_up, title)
                    val moveDown = stringResource(KMR.strings.browse_tabs_move_down, title)
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (key in hidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onMove(key, -1) }, enabled = index > 0) {
                            Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = moveUp)
                        }
                        IconButton(onClick = { onMove(key, 1) }, enabled = index < order.lastIndex) {
                            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = moveDown)
                        }
                        val showLabel = stringResource(KMR.strings.browse_tabs_show, title)
                        val colorScheme = MaterialTheme.colorScheme
                        Switch(
                            checked = key !in hidden,
                            onCheckedChange = { onShowChange(key, it) },
                            // Sources and Extensions always show: one is how Browse starts, the other manages sources
                            enabled = key in hideable,
                            // A locked tab is still shown, so its switch keeps the "on" look, only a little softer
                            colors = SwitchDefaults.colors(
                                disabledCheckedTrackColor = colorScheme.primary.copy(alpha = 0.6f),
                                disabledCheckedThumbColor = colorScheme.onPrimary,
                                disabledCheckedBorderColor = Color.Transparent,
                                disabledCheckedIconColor = colorScheme.primary,
                            ),
                            modifier = Modifier.semantics { contentDescription = showLabel },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) { Text(stringResource(MR.strings.action_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onReset) { Text(stringResource(MR.strings.action_reset)) }
        },
    )
}

// KMK <--

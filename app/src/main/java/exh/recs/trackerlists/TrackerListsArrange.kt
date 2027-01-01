package exh.recs.trackerlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import eu.kanade.presentation.track.components.TrackLogoIcon
import eu.kanade.tachiyomi.data.track.TrackerManager
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.ListGroupHeader
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private val placeLabels = mapOf(
    TrackerListsPlace.TOP to KMR.strings.for_you_tracker_lists_place_top,
    TrackerListsPlace.BETWEEN to KMR.strings.for_you_tracker_lists_place_middle,
    TrackerListsPlace.BOTTOM to KMR.strings.for_you_tracker_lists_place_bottom,
    TrackerListsPlace.HIDDEN to KMR.strings.for_you_tracker_lists_place_hidden,
)

/**
 * Changes are saved at once, like the switches of the sources.
 *
 * @param middle how many sources are above the lists when they are put in the middle.
 */
@Composable
internal fun TrackerListsArrange(screenModel: TrackerListsScreenModel, middle: Int, modifier: Modifier = Modifier) {
    val state by screenModel.state.collectAsState()
    val trackerManager = remember { Injekt.get<TrackerManager>() }
    val listState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        val all = screenModel.state.value.all
        screenModel.move(all.indexOfFirst { it.name == from.key }, all.indexOfFirst { it.name == to.key })
    }
    val moveUp = stringResource(KMR.strings.action_move_up)
    val moveDown = stringResource(KMR.strings.action_move_down)
    LazyColumn(state = listState, modifier = modifier) {
        item {
            ListGroupHeader(stringResource(KMR.strings.for_you_tracker_lists_place))
            FlowRow(
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                placeLabels.forEach { (place, label) ->
                    FilterChip(selected = place == state.place, onClick = { if (place != state.place) screenModel.place(TrackerListsSpot(place, middle)) }, label = { Text(stringResource(label)) })
                }
            }
            Text(
                text = stringResource(KMR.strings.for_you_tracker_lists_place_hint),
                modifier = Modifier.padding(MaterialTheme.padding.medium),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(state.all, key = { it.name }) { service ->
            val index = state.all.indexOf(service)
            val checked = service.name in state.enabled
            ReorderableItem(reorderableState, service.name) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(checked, role = Role.Switch) { screenModel.setEnabled(service, it) }
                        .semantics {
                            customActions = listOfNotNull(
                                CustomAccessibilityAction(moveUp) {
                                    screenModel.move(index, index - 1)
                                    true
                                }.takeIf { index > 0 },
                                CustomAccessibilityAction(moveDown) {
                                    screenModel.move(index, index + 1)
                                    true
                                }.takeIf { index < state.all.lastIndex },
                            )
                        }
                        .padding(end = MaterialTheme.padding.medium),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DragHandle,
                        contentDescription = null,
                        modifier = Modifier.draggableHandle().padding(MaterialTheme.padding.medium),
                    )
                    TrackLogoIcon(service.tracker(trackerManager))
                    Text(service.title, Modifier.weight(1f).padding(horizontal = MaterialTheme.padding.medium))
                    Switch(checked = checked, onCheckedChange = null)
                }
            }
        }
        item {
            Text(
                text = stringResource(KMR.strings.for_you_tracker_lists_account),
                modifier = Modifier.padding(MaterialTheme.padding.medium),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The lists as one row among the sources, so they can be dragged between any two of them. */
@Composable
internal fun ReorderableCollectionItemScope.TrackerListsSourceRow(
    trackers: List<TrackerListService>,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
) {
    val title = stringResource(KMR.strings.for_you_tracker_lists_title)
    val moveUp = stringResource(KMR.strings.action_move_up)
    val moveDown = stringResource(KMR.strings.action_move_down)
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.extraSmall),
    ) {
        Row(Modifier.padding(MaterialTheme.padding.small), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.DragHandle,
                contentDescription = stringResource(KMR.strings.accessibility_reorder_source, title),
                modifier = Modifier
                    .padding(MaterialTheme.padding.small)
                    .draggableHandle()
                    .semantics {
                        customActions = listOfNotNull(
                            onMoveUp?.let { move ->
                                CustomAccessibilityAction(moveUp) {
                                    move()
                                    true
                                }
                            },
                            onMoveDown?.let { move ->
                                CustomAccessibilityAction(moveDown) {
                                    move()
                                    true
                                }
                            },
                        )
                    },
            )
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = trackers.joinToString { it.title },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

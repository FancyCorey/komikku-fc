package exh.recs.trackerlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.browse.components.EmptyResultItem
import eu.kanade.presentation.browse.components.GlobalSearchLoadingResultItem
import eu.kanade.presentation.browse.components.InLibraryBadge
import eu.kanade.presentation.library.components.CommonMangaItemDefaults
import eu.kanade.presentation.manga.components.MangaCover
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.BadgeGroup
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/** @param enabled false while manga are being selected: these titles come from no source, so they can't be. */
@Composable
internal fun TrackerListsRow(
    state: TrackerListsScreenModel.State,
    enabled: Boolean,
    onLoad: () -> Unit,
    onChooseService: (TrackerListService) -> Unit,
    onChooseSort: (TrackerListSort) -> Unit,
    onPlace: (TrackerListsPlace) -> Unit,
    onArrange: () -> Unit,
    onOpen: (TrackerListEntry) -> Unit,
) {
    val service = state.service ?: return
    LaunchedEffect(Unit) { onLoad() }
    Column(Modifier.fillMaxWidth().padding(top = MaterialTheme.padding.small)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = MaterialTheme.padding.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (state.shown.size == 1) {
                    stringResource(KMR.strings.for_you_tracker_lists_on, service.title)
                } else {
                    stringResource(KMR.strings.for_you_tracker_lists_title)
                },
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            SortChoice(state.sort, service.sorts, onChooseSort)
            TrackerListsMenu(state.place, onPlace, onArrange)
        }
        if (state.shown.size > 1) {
            FlowRow(
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                state.shown.forEach {
                    FilterChip(selected = it == service, onClick = { onChooseService(it) }, label = { Text(it.title) })
                }
            }
        }
        val entries = state.entries
        when {
            state.failed -> Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(KMR.strings.for_you_tracker_lists_failed, service.title), Modifier.weight(1f))
                TextButton(onClick = onLoad) { Text(stringResource(MR.strings.action_retry)) }
            }
            entries == null -> GlobalSearchLoadingResultItem()
            entries.isEmpty() -> EmptyResultItem()
            // Another list starts at its first title
            else -> key(service, state.sort) {
                LazyRow(
                    state = rememberLazyListState(),
                    contentPadding = PaddingValues(MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
                ) {
                    items(entries, key = { it.id }) { entry ->
                        TrackerListTitleCard(entry, enabled) { onOpen(entry) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SortChoice(sort: TrackerListSort, sorts: List<TrackerListSort>, onChoose: (TrackerListSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(stringResource(sort.label))
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            sorts.forEach {
                DropdownMenuItem(
                    text = { Text(stringResource(it.label)) },
                    trailingIcon = { if (it == sort) Icon(Icons.Outlined.Check, contentDescription = null) },
                    modifier = Modifier.semantics { selected = it == sort },
                    onClick = {
                        open = false
                        onChoose(it)
                    },
                )
            }
        }
    }
}

@Composable
private fun TrackerListsMenu(place: TrackerListsPlace, onPlace: (TrackerListsPlace) -> Unit, onArrange: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(KMR.strings.for_you_tracker_lists_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                TrackerListsPlace.TOP to MR.strings.action_move_to_top,
                TrackerListsPlace.BOTTOM to MR.strings.action_move_to_bottom,
            ).filter { it.first != place }.forEach { (target, label) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        open = false
                        onPlace(target)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.for_you_tracker_lists_choose)) },
                onClick = {
                    open = false
                    onArrange()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.for_you_tracker_lists_hide)) },
                onClick = {
                    open = false
                    onPlace(TrackerListsPlace.HIDDEN)
                },
            )
        }
    }
}

@Composable
private fun TrackerListTitleCard(entry: TrackerListEntry, enabled: Boolean, onClick: () -> Unit) {
    val inLibrary = entry.mangaId != null
    Column(
        modifier = Modifier
            .width(96.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(4.dp),
    ) {
        Box {
            MangaCover.Book(
                data = entry.coverUrl,
                modifier = Modifier.fillMaxWidth(),
                alpha = if (inLibrary) CommonMangaItemDefaults.BrowseFavoriteCoverAlpha else 1f,
            )
            if (inLibrary) {
                BadgeGroup(Modifier.padding(4.dp).align(Alignment.TopStart)) { InLibraryBadge(enabled = true) }
            }
        }
        Text(
            text = entry.title,
            modifier = Modifier.padding(4.dp),
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = MaterialTheme.typography.labelMedium.fontSize,
                lineHeight = MaterialTheme.typography.bodySmall.lineHeight,
            ),
            minLines = 2,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

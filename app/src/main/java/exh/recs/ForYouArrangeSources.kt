package exh.recs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import eu.kanade.tachiyomi.R
import exh.recs.settings.RecommendationsSettingsScreenModel
import exh.recs.settings.SourceAutoArrangeHeader
import exh.recs.settings.SourcePriorityItem
import exh.recs.sourceprefs.RecommendationSourcePreferenceStore
import exh.recs.trackerlists.TrackerListsArrange
import exh.recs.trackerlists.TrackerListsScreenModel
import exh.recs.trackerlists.TrackerListsSourceRow
import exh.recs.trackerlists.TrackerListsSpot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import androidx.compose.ui.res.stringResource as androidStringResource

// KMK v0.8.25 -->
private val arrangementSaver = listSaver<ForYouArrangementSnapshot?, ArrayList<Long>>(
    save = { snapshot ->
        snapshot?.let { listOf(ArrayList(it.order), ArrayList(it.excludedIds)) }.orEmpty()
    },
    restore = { ForYouArrangementSnapshot(it[0], it[1].toSet()) },
)

private const val TRACKER_LISTS_ROW = "tracker_lists"

/**
 * Arrange the For You sources on the page itself. The same rows and the same model as Recommendation Settings > For You
 * feed (order, enable switch, like and dislike), so the stored order, its undo entry and the boosted top three behave
 * exactly as there. Done and Back compare confirmed source choices with the saved opening snapshot.
 */
@Composable
internal fun ForYouArrangeSources(
    screenModel: RecommendationsSettingsScreenModel,
    trackerLists: TrackerListsScreenModel,
    showTrackerLists: Boolean,
    onShowTrackerLists: (Boolean) -> Unit,
    displayedSourceIds: List<Long>,
    onDone: (arrangementChanged: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by screenModel.state.collectAsState()
    val scope = rememberCoroutineScope()
    var initialArrangement by rememberSaveable(stateSaver = arrangementSaver) {
        mutableStateOf<ForYouArrangementSnapshot?>(null)
    }
    var readAttempt by remember { mutableIntStateOf(0) }
    var readFailed by remember { mutableStateOf(false) }
    var exitReadFailed by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    val isSaving = state.savingSourceIds.isNotEmpty()
    val canEdit = initialArrangement != null && !finishing
    val lazyListState = rememberLazyListState()
    var reordered by rememberSaveable { mutableStateOf(false) }
    val displayOrder = remember(state.orderedSources, displayedSourceIds, state.autoArrangeSources, state.pinnedSourceIds, reordered) {
        if (state.autoArrangeSources && !reordered) {
            RecommendationSourceOrdering.alignWithFeed(state.orderedSources, displayedSourceIds, state.pinnedSourceIds.toSet())
        } else {
            state.orderedSources
        }
    }
    val sourcesState: SnapshotStateList<eu.kanade.tachiyomi.source.Source> = remember { displayOrder.toMutableStateList() }

    LaunchedEffect(readAttempt) {
        if (initialArrangement == null) {
            try {
                initialArrangement = screenModel.readForYouArrangement()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                readFailed = true
            }
        }
    }

    fun moveSource(fromIndex: Int, toIndex: Int) {
        if (!canEdit) return
        if (fromIndex !in sourcesState.indices || toIndex !in sourcesState.indices || fromIndex == toIndex) return
        reordered = true
        val item = sourcesState.removeAt(fromIndex)
        sourcesState.add(toIndex, item)
        screenModel.setSourceOrder(sourcesState.map { it.id }, /* KMK --> */ movedSourceId = item.id /* KMK <-- */)
    }

    // The tracker lists are one more row here. Null when they are hidden or every tracker is off.
    val trackerListsState by trackerLists.state.collectAsState()
    val displayed = remember(displayedSourceIds) { displayedSourceIds.toSet() }
    var trackerIndex by remember { mutableIntStateOf(trackerListsState.spot.indexAmong(displayOrder.map { it.id }, displayed)) }
    val rows: List<Any> = if (trackerListsState.visible) {
        sourcesState.toMutableList<Any>().apply { add(trackerIndex.coerceIn(0, size), TRACKER_LISTS_ROW) }
    } else {
        sourcesState.toList()
    }
    fun rowKey(row: Any): Any = (row as? eu.kanade.tachiyomi.source.Source)?.id ?: row

    fun moveRow(fromKey: Any, toKey: Any) {
        if (!canEdit) return
        val shown: List<Any> = if (trackerListsState.visible) {
            sourcesState.toMutableList<Any>().apply { add(trackerIndex.coerceIn(0, size), TRACKER_LISTS_ROW) }
        } else {
            sourcesState.toList()
        }
        val keys = shown.map(::rowKey).toMutableList()
        val from = keys.indexOf(fromKey)
        val to = keys.indexOf(toKey)
        if (from == -1 || to == -1 || from == to) return
        keys.add(to, keys.removeAt(from))
        val sourceIds = keys.filterIsInstance<Long>()
        // A source that only passes the tracker lists keeps its own place.
        if (fromKey is Long) moveSource(sourcesState.indexOfFirst { it.id == fromKey }, sourceIds.indexOf(fromKey))
        if (trackerListsState.visible) {
            trackerIndex = keys.indexOf(TRACKER_LISTS_ROW)
            val spot = TrackerListsSpot.at(trackerIndex, sourceIds, displayed)
            if (spot != TrackerListsSpot.at(trackerListsState.spot.indexAmong(sourceIds, displayed), sourceIds, displayed)) trackerLists.place(spot)
        }
    }

    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to -> moveRow(from.key, to.key) }

    LaunchedEffect(trackerListsState.spot, displayed, displayOrder, reorderableState.isAnyItemDragging) {
        if (reorderableState.isAnyItemDragging) return@LaunchedEffect
        val ids = displayOrder.map { it.id }
        val saved = trackerListsState.spot.indexAmong(ids, displayed)
        // Sources missing from the page don't count, so keep the row where it was dropped if that is the same spot.
        if (TrackerListsSpot.at(trackerIndex, ids, displayed) != TrackerListsSpot.at(saved, ids, displayed)) trackerIndex = saved
    }

    LaunchedEffect(displayOrder, reorderableState.isAnyItemDragging) {
        if (!reorderableState.isAnyItemDragging && sourcesState != displayOrder) {
            sourcesState.clear()
            sourcesState.addAll(displayOrder)
        }
    }

    val finish: () -> Unit = {
        if (!finishing && screenModel.state.value.savingSourceIds.isEmpty()) {
            val before = initialArrangement
            if (before == null) {
                onDone(false)
            } else {
                finishing = true
                exitReadFailed = false
                scope.launch {
                    try {
                        onDone(before != screenModel.readForYouArrangement())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        exitReadFailed = true
                    } finally {
                        finishing = false
                    }
                }
            }
        }
    }
    BackHandler(onBack = finish)

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = if (showTrackerLists) 1 else 0) {
            listOf(MR.strings.label_sources, KMR.strings.for_you_tracker_lists_tab).forEachIndexed { index, label ->
                Tab(
                    selected = showTrackerLists == (index == 1),
                    onClick = { onShowTrackerLists(index == 1) },
                    text = { Text(stringResource(label)) },
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        ) {
            Text(
                text = stringResource(if (showTrackerLists) KMR.strings.for_you_tracker_lists_hint else KMR.strings.rec_arrange_sources_hint),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = finish, enabled = !finishing && !isSaving) {
                Text(text = stringResource(KMR.strings.rec_arrange_sources_done))
            }
        }
        if (showTrackerLists && !exitReadFailed) {
            TrackerListsArrange(
                screenModel = trackerLists,
                middle = (if (displayedSourceIds.isEmpty()) sourcesState.size else displayedSourceIds.size).let { (it + 1) / 2 },
                modifier = Modifier.weight(1f),
            )
            return@Column
        }
        if (readFailed || exitReadFailed || state.sourceSelectionReadFailed) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = androidStringResource(R.string.kmk_for_you_source_selection_load_failed),
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(
                    onClick = {
                        if (state.sourceSelectionReadFailed) screenModel.retrySourceSelectionRead()
                        if (readFailed) {
                            readFailed = false
                            readAttempt++
                        }
                        if (exitReadFailed) finish()
                    },
                ) { Text(stringResource(MR.strings.action_retry)) }
            }
        } else if (isSaving) {
            Text(
                text = androidStringResource(R.string.kmk_for_you_source_saving),
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
            )
        }
        // KMK -->
        SourceAutoArrangeHeader(
            enabled = state.autoArrangeSources,
            pinnedCount = state.pinnedSourceIds.count { id -> sourcesState.any { it.id == id } },
            onEnabledChange = screenModel::setAutoArrangeSources,
            onReleaseAll = screenModel::clearSourcePins,
        )
        // KMK <--
        LazyColumn(state = lazyListState, modifier = Modifier.weight(1f)) {
            items(items = rows, key = ::rowKey) { row ->
                val rowIndex = rows.indexOf(row)
                val moveUp = rows.getOrNull(rowIndex - 1)?.let { above -> { moveRow(rowKey(row), rowKey(above)) } }
                val moveDown = rows.getOrNull(rowIndex + 1)?.let { below -> { moveRow(rowKey(row), rowKey(below)) } }
                val source = row as? eu.kanade.tachiyomi.source.Source
                if (source == null) {
                    ReorderableItem(reorderableState, rowKey(row)) {
                        TrackerListsSourceRow(trackerListsState.shown, onMoveUp = moveUp, onMoveDown = moveDown)
                    }
                    return@items
                }
                val index = sourcesState.indexOfFirst { it.id == source.id }
                val installedKey = RecommendationSourcePreferenceStore.installedKey(source.id)
                val reaction = exh.recs.sourceprefs.SourceReactions.reactionOf(
                    installedKey,
                    loved = state.lovedSourceKeys,
                    liked = state.likedSourceKeys,
                    disliked = state.dislikedSourceKeys,
                )
                ReorderableItem(reorderableState, source.id) {
                    SourcePriorityItem(
                        source = source,
                        rank = index + 1,
                        isBoosted = source.id in state.boostedSourceIds,
                        enabled = source.id !in state.disabledSourceIds,
                        toggleEnabled = canEdit && state.sourceSelectionReady && source.id !in state.savingSourceIds,
                        toggleFailed = source.id in state.failedSourceSaveIds,
                        status = state.sourceStatuses[source.id],
                        fitStats = state.sourceFitStats[source.id],
                        onToggle = { enabled -> screenModel.setSourceIncluded(source.id, enabled) },
                        reaction = reaction,
                        onReact = { if (canEdit) screenModel.setInstalledSourcePreference(source.id, it) },
                        // KMK -->
                        pinned = if (state.autoArrangeSources) source.id in state.pinnedSourceIds else null,
                        onPinnedChange = { pinned ->
                            if (canEdit) {
                                if (pinned) {
                                    reordered = true
                                    screenModel.pinSourceAtDisplayedPosition(source.id, sourcesState.map { it.id }.filter { it in displayedSourceIds })
                                } else {
                                    screenModel.setSourcePinned(source.id, false)
                                }
                            }
                        },
                        // KMK <--
                        onMoveUp = moveUp,
                        onMoveDown = moveDown,
                    )
                }
            }
        }
    }
}
// KMK <--

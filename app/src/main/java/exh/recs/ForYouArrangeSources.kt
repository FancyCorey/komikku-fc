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

/**
 * Arrange the For You sources on the page itself. The same rows and the same model as Recommendation Settings > For You
 * feed (order, enable switch, like and dislike), so the stored order, its undo entry and the boosted top three behave
 * exactly as there. Done and Back compare confirmed source choices with the saved opening snapshot.
 */
@Composable
internal fun ForYouArrangeSources(
    screenModel: RecommendationsSettingsScreenModel,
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

    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromId = from.key as? Long ?: return@rememberReorderableLazyListState
        val toId = to.key as? Long ?: return@rememberReorderableLazyListState
        val fromIndex = sourcesState.indexOfFirst { it.id == fromId }
        val toIndex = sourcesState.indexOfFirst { it.id == toId }
        if (fromIndex == -1 || toIndex == -1) return@rememberReorderableLazyListState
        moveSource(fromIndex, toIndex.coerceIn(0, sourcesState.lastIndex))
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        ) {
            Text(
                text = stringResource(KMR.strings.rec_arrange_sources_hint),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = finish, enabled = !finishing && !isSaving) {
                Text(text = stringResource(KMR.strings.rec_arrange_sources_done))
            }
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
            items(items = sourcesState, key = { it.id }) { source ->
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
                        onMoveUp = if (index > 0) {
                            { moveSource(index, index - 1) }
                        } else {
                            null
                        },
                        onMoveDown = if (index < sourcesState.lastIndex) {
                            { moveSource(index, index + 1) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}
// KMK <--

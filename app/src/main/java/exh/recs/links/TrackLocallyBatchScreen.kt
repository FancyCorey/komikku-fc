package exh.recs.links

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.LocalTrackStatusDialog
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.manga.track.StartLocalTracking
import exh.recs.matching.CrossExtensionMatchMode
import exh.recs.matching.CrossExtensionMatchScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.ui.res.stringResource as androidStringResource

// KMK v0.9.0 -->
/** What a row will do when tracked. */
sealed interface TrackLocallyTarget {
    data class Group(val choice: GroupChoice) : TrackLocallyTarget
    data object OnItsOwn : TrackLocallyTarget
    data object ChooseGroup : TrackLocallyTarget
    data object Skip : TrackLocallyTarget
}

enum class TrackLocallyResult { ADDED, TRACKED, SKIPPED, NEEDS_GROUP, SETUP_INCOMPLETE, FAILED }

@Immutable
data class TrackLocallyRow(
    val manga: Manga,
    val sourceLabel: String,
    val matching: Boolean = true,
    val matches: GroupMatches? = null,
    /** The group it is already in, if any; tracking it then joins that group's record. */
    val existingGroup: GroupChoice? = null,
    val target: TrackLocallyTarget = TrackLocallyTarget.OnItsOwn,
    val result: TrackLocallyResult? = null,
    val pendingSetup: PendingGroupTracking? = null,
    val groupChanged: Boolean = false,
    val keepSeparate: Boolean = false,
)

object TrackLocallyBatchPolicy {
    /** The default for a row: the one group with its name, a choice when several groups share it, otherwise on its own. */
    fun defaultTarget(matches: GroupMatches?): TrackLocallyTarget {
        if (matches == null) return TrackLocallyTarget.OnItsOwn
        matches.preselected?.let { id -> matches.all.firstOrNull { it.groupId == id }?.let { return TrackLocallyTarget.Group(it) } }
        return if (matches.exact.count { !it.rejected } > 1) TrackLocallyTarget.ChooseGroup else TrackLocallyTarget.OnItsOwn
    }

    fun resolved(row: TrackLocallyRow, group: GroupChoice?, matches: GroupMatches?, tracked: Boolean): TrackLocallyRow {
        val target = when {
            row.target == TrackLocallyTarget.Skip -> TrackLocallyTarget.Skip
            group != null || (row.matching && tracked) -> TrackLocallyTarget.OnItsOwn
            row.matching -> defaultTarget(matches)
            row.target is TrackLocallyTarget.Group ->
                matches?.all
                    ?.find { it.groupId == row.target.choice.groupId && !it.rejected }
                    ?.let { TrackLocallyTarget.Group(it) } ?: (if (matches == null) TrackLocallyTarget.OnItsOwn else TrackLocallyTarget.ChooseGroup)
            row.target == TrackLocallyTarget.ChooseGroup && matches == null -> TrackLocallyTarget.OnItsOwn
            else -> row.target
        }
        return row.copy(
            matching = false,
            existingGroup = group,
            matches = matches,
            target = target,
            result = if (tracked) TrackLocallyResult.TRACKED else null,
        )
    }

    /** Rows Track all runs: not done yet (or waiting for a group), not skipped. */
    fun runnable(row: TrackLocallyRow): Boolean =
        !row.matching && (row.result == null || row.result == TrackLocallyResult.NEEDS_GROUP || row.result == TrackLocallyResult.FAILED)

    fun editable(row: TrackLocallyRow, running: Boolean): Boolean =
        !running && !row.matching && row.pendingSetup == null && row.result != TrackLocallyResult.ADDED && row.result != TrackLocallyResult.TRACKED

    fun showOtherVersionsInline(row: TrackLocallyRow): Boolean =
        row.manga.source != LocalSource.ID && !row.matching && row.pendingSetup == null &&
            row.existingGroup == null && row.target == TrackLocallyTarget.OnItsOwn

    fun canFindOtherVersions(row: TrackLocallyRow, busy: Boolean): Boolean =
        !busy && row.manga.source != LocalSource.ID &&
            (editable(row, running = false) || (showOtherVersionsInline(row) && row.result == TrackLocallyResult.TRACKED))

    /** Track all is offered while at least one row would be added or tracked. */
    fun canTrack(rows: List<TrackLocallyRow>): Boolean =
        rows.any { runnable(it) && it.target != TrackLocallyTarget.Skip && it.target != TrackLocallyTarget.ChooseGroup }

    /** Leaving discards unsubmitted choices or the retry for a partially completed join. */
    fun shouldConfirmLeave(rows: List<TrackLocallyRow>, ranOnce: Boolean): Boolean =
        rows.any { it.pendingSetup != null } || (!ranOnce && rows.any { it.result == null && it.target != TrackLocallyTarget.Skip })
}

class TrackLocallyBatchScreenModel(
    private val mangaIds: List<Long>,
    private val getManga: GetManga = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val finder: Lazy<GroupMatchFinder> = lazy { GroupMatchFinder() },
    private val joinAction: Lazy<GroupJoinAction> = lazy { GroupJoinAction() },
    private val startLocalTracking: Lazy<StartLocalTracking> = lazy { StartLocalTracking() },
) : StateScreenModel<TrackLocallyBatchScreenModel.State>(State()) {

    @Immutable
    data class State(
        val rows: List<TrackLocallyRow> = emptyList(),
        val running: Boolean = false,
        val ranOnce: Boolean = false,
        val statusForManga: Manga? = null,
        val finishingSetup: Long? = null,
        val preparingOtherVersions: Boolean = false,
    ) {
        val matching: Boolean get() = rows.any { it.matching }
        val busy: Boolean get() = running || preparingOtherVersions || statusForManga != null
        val canTrack: Boolean get() = !matching && !busy && TrackLocallyBatchPolicy.canTrack(rows)
    }

    init {
        screenModelScope.launch { load() }
    }

    private suspend fun load() {
        val manga = mangaIds.distinct().mapNotNull { getManga.await(it) }
        mutableState.update { state ->
            state.copy(rows = manga.map { TrackLocallyRow(it, sourceManager.get(it.source)?.name ?: it.source.toString()) })
        }
        // groups are read once for the whole list; each row then only compares names
        val session = try {
            finder.value.session()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        manga.indices.forEach { index ->
            val row = try {
                resolvedRow(state.value.rows[index], session)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.value.rows[index].copy(matching = false)
            }
            mutableState.update { it.copy(rows = it.rows.toMutableList().also { rows -> rows[index] = row }) }
        }
    }

    private suspend fun resolvedRow(row: TrackLocallyRow, session: GroupMatchFinder.Session?): TrackLocallyRow {
        val manga = row.manga
        val tracked = localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url) != null
        val group = session?.groupOf(manga)
        val matches = if (group == null) session?.find(manga) else null
        return TrackLocallyBatchPolicy.resolved(row, group, matches, tracked)
    }

    private var visitingMangaId: Long? = null

    suspend fun prepareOtherVersions(mangaId: Long): LocalTrackedWorkStatus? {
        val current = state.value
        val row = current.rows.firstOrNull { it.manga.id == mangaId } ?: return null
        if (visitingMangaId != null || !TrackLocallyBatchPolicy.canFindOtherVersions(row, current.busy)) return null
        mutableState.update { it.copy(preparingOtherVersions = true) }
        try {
            val workId = localTrackerRepository.getWorkIdBySourceUrl(row.manga.source, row.manga.url)
            val status = workId?.let { localTrackerRepository.getWork(it)?.status } ?: requestStatus(row.manga)
            if (status != null) visitingMangaId = mangaId
            return status
        } finally {
            mutableState.update { it.copy(preparingOtherVersions = false) }
        }
    }

    fun refreshAfterVisit() {
        val mangaId = visitingMangaId ?: return
        visitingMangaId = null
        val index = state.value.rows.indexOfFirst { it.manga.id == mangaId }
        if (index >= 0) screenModelScope.launch { refreshRow(index, afterVisit = true) }
    }

    private suspend fun refreshRow(index: Int, afterVisit: Boolean = false) {
        val row = state.value.rows[index]
        updateRow(index, row.copy(matching = true))
        val refreshed = try {
            val updated = resolvedRow(row, finder.value.session())
            if (afterVisit && updated.result == null &&
                row.result != TrackLocallyResult.TRACKED && row.result != TrackLocallyResult.ADDED &&
                updated.target == row.target && updated.existingGroup?.groupId == row.existingGroup?.groupId
            ) {
                updated.copy(result = row.result)
            } else {
                updated
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (afterVisit) row else row.copy(result = TrackLocallyResult.FAILED)
        }
        updateRow(index, refreshed)
    }

    private fun updateRow(index: Int, row: TrackLocallyRow) {
        mutableState.update { it.copy(rows = it.rows.toMutableList().also { rows -> rows[index] = row }) }
    }

    private var statusChoice: CompletableDeferred<LocalTrackedWorkStatus?>? = null

    fun chooseStatus(status: LocalTrackedWorkStatus?) {
        statusChoice?.complete(status)
    }

    private suspend fun requestStatus(manga: Manga): LocalTrackedWorkStatus? {
        if (sourcePreferences.automaticLocalTrackingStatusInferenceEnabled().get()) return startLocalTracking.value.inferStatus(manga)
        val choice = CompletableDeferred<LocalTrackedWorkStatus?>()
        statusChoice = choice
        mutableState.update { it.copy(statusForManga = manga) }
        return try {
            choice.await()
        } finally {
            statusChoice = null
            mutableState.update { it.copy(statusForManga = null) }
        }
    }

    fun setTarget(index: Int, target: TrackLocallyTarget) {
        mutableState.update { state ->
            val rows = state.rows.toMutableList()
            val row = rows.getOrNull(index) ?: return@update state
            if (!TrackLocallyBatchPolicy.editable(row, state.busy)) return@update state
            rows[index] = row.copy(
                target = target,
                result = null,
                groupChanged = false,
                keepSeparate = target == TrackLocallyTarget.OnItsOwn,
            )
            state.copy(rows = rows)
        }
    }

    fun trackAll() {
        if (!state.value.canTrack) return
        mutableState.update { it.copy(running = true) }
        screenModelScope.launch {
            try {
                for ((index, row) in state.value.rows.withIndex()) {
                    if (!TrackLocallyBatchPolicy.runnable(row)) continue
                    val result = try {
                        when (val target = row.target) {
                            TrackLocallyTarget.Skip -> TrackLocallyResult.SKIPPED
                            TrackLocallyTarget.ChooseGroup -> TrackLocallyResult.NEEDS_GROUP
                            is TrackLocallyTarget.Group -> {
                                // Ask before linking so cancelling a manual status choice leaves this row untouched.
                                val status = if (manualStatusNeeded(target.choice)) requestStatus(row.manga) ?: break else null
                                when (val joined = joinAction.value.save(row.manga, target.choice.groupId)) {
                                    GroupJoinResult.Rejected -> {
                                        refuse(index, target.choice.groupId)
                                        TrackLocallyResult.NEEDS_GROUP
                                    }
                                    GroupJoinResult.Unavailable -> {
                                        refreshRow(index)
                                        continue
                                    }
                                    is GroupJoinResult.Saved -> {
                                        val saved = row.copy(
                                            target = TrackLocallyTarget.OnItsOwn,
                                            existingGroup = target.choice,
                                            matches = null,
                                            result = TrackLocallyResult.SETUP_INCOMPLETE,
                                            pendingSetup = PendingGroupTracking(joined, status),
                                            groupChanged = false,
                                        )
                                        updateRow(index, saved)
                                        if (!finishSetup(index, saved)) break
                                        continue
                                    }
                                    is GroupJoinResult.Added -> error("A membership save cannot finish tracking setup")
                                }
                            }
                            TrackLocallyTarget.OnItsOwn -> {
                                if (row.keepSeparate && !joinAction.value.keepOnItsOwn(row.manga, sourcePreferences)) {
                                    TrackLocallyResult.FAILED
                                } else {
                                    if (!ensureTracked(row.manga, null)) break
                                    TrackLocallyResult.TRACKED
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        TrackLocallyResult.FAILED
                    }
                    mutableState.update { it.copy(rows = it.rows.toMutableList().also { rows -> rows[index] = rows[index].copy(result = result) }) }
                }
            } finally {
                mutableState.update { state ->
                    state.copy(running = false, ranOnce = state.ranOnce || state.rows.any { it.result != null })
                }
            }
        }
    }

    /** Returns false only when the user cancels a status prompt, stopping the batch. */
    private suspend fun finishSetup(index: Int, row: TrackLocallyRow): Boolean {
        val pending = requireNotNull(row.pendingSetup)
        mutableState.update { it.copy(finishingSetup = row.manga.id) }
        try {
            when (val joined = joinAction.value.resume(pending.saved)) {
                GroupJoinResult.Unavailable, GroupJoinResult.Rejected -> {
                    invalidateSetup(index, row)
                    return true
                }
                is GroupJoinResult.Added -> if (!joined.sharingComplete) return true
                is GroupJoinResult.Saved -> error("Retry must use the saved membership")
            }

            val start = startLocalTracking.value
            val isCurrent: suspend () -> Boolean = { joinAction.value.isCurrentLocked(pending.saved) }
            var result = start.completeBatchSetup(row.manga, pending.status, pending.localSetup, isCurrent)
            if (result == StartLocalTracking.BatchSetupResult.NEEDS_STATUS) {
                val status = requestStatus(row.manga) ?: return false
                // Retain the answer across an I/O failure. completeBatchSetup validates the link again.
                updateRow(index, row.copy(pendingSetup = pending.copy(status = status)))
                result = start.completeBatchSetup(row.manga, status, pending.localSetup, isCurrent)
            }
            when (result) {
                StartLocalTracking.BatchSetupResult.COMPLETE ->
                    updateRow(index, row.copy(result = TrackLocallyResult.ADDED, pendingSetup = null))
                StartLocalTracking.BatchSetupResult.MEMBERSHIP_CHANGED -> invalidateSetup(index, row)
                StartLocalTracking.BatchSetupResult.NEEDS_STATUS -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep the saved link, accepted status and completed steps available for retry.
        } finally {
            mutableState.update { it.copy(finishingSetup = null) }
        }
        return true
    }

    private suspend fun invalidateSetup(index: Int, row: TrackLocallyRow) {
        updateRow(index, row.copy(pendingSetup = null, existingGroup = null, result = null, groupChanged = true))
        refreshRow(index)
    }

    fun retrySetup(index: Int) {
        val current = state.value
        val row = current.rows.getOrNull(index) ?: return
        if (row.pendingSetup == null || current.busy) return
        mutableState.update { it.copy(running = true) }
        screenModelScope.launch {
            try {
                finishSetup(index, row)
            } finally {
                mutableState.update { it.copy(running = false) }
            }
        }
    }

    private fun refuse(index: Int, groupId: String) {
        mutableState.update { state ->
            val rows = state.rows.toMutableList()
            val row = rows[index]
            rows[index] = row.copy(
                matches = row.matches?.let { GroupMatches.markRejected(it, groupId) },
                target = TrackLocallyTarget.ChooseGroup,
            )
            state.copy(rows = rows)
        }
    }

    private fun manualStatusNeeded(group: GroupChoice): Boolean =
        !sourcePreferences.automaticLocalTrackingStatusInferenceEnabled().get() &&
            !(group.tracking != null && sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get())

    private suspend fun ensureTracked(manga: Manga, selected: LocalTrackedWorkStatus?): Boolean {
        if (localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url) != null) return true
        val status = selected ?: requestStatus(manga) ?: return false
        startLocalTracking.value.start(manga, status)
        return true
    }
}

/** Track locally for several manga at once, laid out like the original Komikku migration list. */
class TrackLocallyBatchScreen(private val mangaIds: List<Long>) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val model = rememberScreenModel { TrackLocallyBatchScreenModel(mangaIds) }
        val state by model.state.collectAsState()
        LaunchedEffect(model, navigator.lastItem.key) {
            if (navigator.lastItem.key == key) model.refreshAfterVisit()
        }
        val scope = rememberCoroutineScope()
        var picking by remember { mutableStateOf<Int?>(null) }
        var confirmLeave by remember { mutableStateOf(false) }
        val hideNames = exh.util.rememberEvaluationModeEnabled()

        fun findOtherVersions(mangaId: Long) {
            scope.launch {
                val status = model.prepareOtherVersions(mangaId) ?: return@launch
                picking = null
                navigator.push(CrossExtensionMatchScreen.fromMode(mangaId, CrossExtensionMatchMode.LocalTracking(status)))
            }
        }

        val leave: () -> Unit = {
            if (!state.busy) {
                if (TrackLocallyBatchPolicy.shouldConfirmLeave(state.rows, state.ranOnce)) confirmLeave = true else navigator.pop()
            }
        }
        BackHandler(enabled = state.busy || TrackLocallyBatchPolicy.shouldConfirmLeave(state.rows, state.ranOnce), onBack = leave)

        Scaffold(topBar = { scroll ->
            AppBar(
                title = stringResource(KMR.strings.track_locally_batch_title, state.rows.size),
                navigateUp = leave,
                actions = {
                    TextButton(onClick = model::trackAll, enabled = state.canTrack) {
                        Text(stringResource(KMR.strings.track_locally_track_all))
                    }
                },
                scrollBehavior = scroll,
            )
        }) { padding ->
            LazyColumn(contentPadding = padding) {
                itemsIndexed(state.rows, key = { _, row -> row.manga.id }) { index, row ->
                    Column {
                        BatchRow(
                            row = row,
                            running = state.busy,
                            sourceLabel = if (hideNames) exh.util.EvaluationModeFormatter.sourceLabel(row.manga.source) else row.sourceLabel,
                            onChooseGroup = { picking = index },
                            onOnItsOwn = { model.setTarget(index, TrackLocallyTarget.OnItsOwn) },
                            onFindOtherVersions = { findOtherVersions(row.manga.id) },
                            onSkip = { model.setTarget(index, TrackLocallyTarget.Skip) },
                        )
                        BatchOtherVersionsAction(row, busy = state.busy) { findOtherVersions(row.manga.id) }
                        BatchSetupStatus(
                            row = row,
                            finishing = state.finishingSetup == row.manga.id,
                            retryEnabled = !state.busy,
                            onRetry = { model.retrySetup(index) },
                        )
                    }
                }
            }
        }

        picking?.let { index ->
            val row = state.rows.getOrNull(index)
            val matches = row?.matches
            if (row == null || matches == null) {
                picking = null
            } else {
                GroupPickerDialog(
                    mangaTitle = row.manga.title,
                    sourceLabel = if (hideNames) exh.util.EvaluationModeFormatter.sourceLabel(row.manga.source) else row.sourceLabel,
                    matches = matches.copy(preselected = (row.target as? TrackLocallyTarget.Group)?.choice?.groupId),
                    onAddToGroup = { choice ->
                        model.setTarget(index, TrackLocallyTarget.Group(choice))
                        picking = null
                    },
                    onTrackOnItsOwn = {
                        model.setTarget(index, TrackLocallyTarget.OnItsOwn)
                        picking = null
                    },
                    onFindOtherVersions = if (row.manga.source != LocalSource.ID) {
                        { findOtherVersions(row.manga.id) }
                    } else {
                        null
                    },
                    onDismiss = { picking = null },
                    visible = !state.busy,
                )
            }
        }

        state.statusForManga?.let { manga ->
            androidx.compose.runtime.key(manga.id) {
                LocalTrackStatusDialog(
                    currentStatus = null,
                    onStatusSelected = model::chooseStatus,
                    onRemove = {},
                    onDismissRequest = { model.chooseStatus(null) },
                    mangaTitle = manga.title,
                )
            }
        }
        if (confirmLeave) {
            AlertDialog(
                onDismissRequest = { confirmLeave = false },
                title = { Text(stringResource(KMR.strings.track_locally_leave_title)) },
                text = {
                    if (state.rows.any { it.pendingSetup != null }) {
                        Text(androidStringResource(R.string.kmk_batch_tracking_leave_incomplete))
                    } else {
                        val pending = state.rows.count { it.result == null && it.target != TrackLocallyTarget.Skip }
                        Text(pluralStringResource(KMR.plurals.track_locally_leave_message, pending, pending))
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmLeave = false
                        navigator.pop()
                    }) { Text(stringResource(KMR.strings.track_locally_leave)) }
                },
                dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(KMR.strings.track_locally_stay)) } },
            )
        }
    }
}

@Composable
private fun BatchSetupStatus(row: TrackLocallyRow, finishing: Boolean, retryEnabled: Boolean, onRetry: () -> Unit) {
    val status = when {
        finishing -> androidStringResource(R.string.kmk_batch_tracking_finishing_setup)
        row.pendingSetup != null -> stringResource(KMR.strings.track_locally_setup_incomplete)
        row.groupChanged -> androidStringResource(R.string.kmk_batch_tracking_group_changed)
        row.result == TrackLocallyResult.ADDED -> stringResource(KMR.strings.track_locally_state_added)
        else -> return
    }
    Column(
        Modifier.fillMaxWidth().padding(
            start = MaterialTheme.padding.medium,
            end = MaterialTheme.padding.medium,
            bottom = MaterialTheme.padding.small,
        ),
    ) {
        Text(
            text = status,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = if (row.result == TrackLocallyResult.ADDED) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        if (row.pendingSetup != null) {
            val retryDescription = androidStringResource(R.string.kmk_batch_tracking_retry_title, row.manga.title)
            TextButton(
                onClick = onRetry,
                enabled = retryEnabled,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).semantics { contentDescription = retryDescription },
            ) {
                Text(
                    text = stringResource(KMR.strings.track_locally_retry_setup),
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
    }
}

@Composable
internal fun BatchOtherVersionsAction(row: TrackLocallyRow, busy: Boolean, onClick: () -> Unit) {
    if (!TrackLocallyBatchPolicy.showOtherVersionsInline(row)) return
    TextButton(
        onClick = onClick,
        enabled = TrackLocallyBatchPolicy.canFindOtherVersions(row, busy),
        modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
    ) {
        Text(stringResource(KMR.strings.local_tracking_other_versions))
    }
}

@Composable
private fun BatchRow(
    row: TrackLocallyRow,
    running: Boolean,
    sourceLabel: String,
    onChooseGroup: () -> Unit,
    onOnItsOwn: () -> Unit,
    onFindOtherVersions: () -> Unit,
    onSkip: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MangaCover.Book(data = row.manga.asMangaCover(), modifier = Modifier.width(40.dp).height(56.dp))
        Column(Modifier.weight(1f).padding(horizontal = MaterialTheme.padding.small)) {
            Text(row.manga.title, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
            Text(sourceLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        (row.target as? TrackLocallyTarget.Group)?.choice?.let { choice ->
            MangaCover.Book(
                data = choice.cover?.asMangaCover(),
                contentDescription = choice.label,
                modifier = Modifier.padding(start = MaterialTheme.padding.small).width(40.dp).height(56.dp),
            )
        }
        Column(Modifier.weight(1f).padding(horizontal = MaterialTheme.padding.small)) {
            if (row.matching) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                val (title, detail) = when (val target = row.target) {
                    is TrackLocallyTarget.Group ->
                        target.choice.label to
                            pluralStringResource(KMR.plurals.link_group_management_source_count, target.choice.versionCount, target.choice.versionCount)
                    TrackLocallyTarget.ChooseGroup -> stringResource(KMR.strings.track_locally_choose_group) to null
                    TrackLocallyTarget.Skip -> stringResource(KMR.strings.track_locally_skip) to null
                    TrackLocallyTarget.OnItsOwn -> row.existingGroup?.let { group ->
                        stringResource(KMR.strings.track_locally_already_in, group.label) to
                            pluralStringResource(KMR.plurals.link_group_management_source_count, group.versionCount, group.versionCount)
                    } ?: (stringResource(KMR.strings.track_locally_on_its_own) to stringResource(KMR.strings.track_locally_no_group))
                }
                Text(title, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                val resultText = when (row.result) {
                    TrackLocallyResult.TRACKED -> stringResource(KMR.strings.track_locally_state_tracked)
                    TrackLocallyResult.SKIPPED -> stringResource(KMR.strings.track_locally_state_skipped)
                    TrackLocallyResult.NEEDS_GROUP -> stringResource(KMR.strings.track_locally_state_needs_group)
                    TrackLocallyResult.FAILED -> stringResource(KMR.strings.track_locally_state_failed)
                    TrackLocallyResult.ADDED, TrackLocallyResult.SETUP_INCOMPLETE, null -> null
                }
                (resultText ?: detail)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (row.result) {
                            TrackLocallyResult.NEEDS_GROUP, TrackLocallyResult.FAILED -> MaterialTheme.colorScheme.error
                            TrackLocallyResult.ADDED, TrackLocallyResult.TRACKED -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
        var menu by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { menu = true }, enabled = TrackLocallyBatchPolicy.editable(row, running)) {
                Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(KMR.strings.link_group_management_member_actions, row.manga.title))
            }
            DropdownMenu(expanded = menu && !running, onDismissRequest = { menu = false }) {
                if (row.matches != null) {
                    DropdownMenuItem(text = { Text(stringResource(KMR.strings.track_locally_choose_group)) }, onClick = {
                        menu = false
                        onChooseGroup()
                    })
                }
                if (row.existingGroup == null) {
                    DropdownMenuItem(text = { Text(stringResource(KMR.strings.group_picker_on_its_own)) }, onClick = {
                        menu = false
                        onOnItsOwn()
                    })
                }
                if (!TrackLocallyBatchPolicy.showOtherVersionsInline(row) && TrackLocallyBatchPolicy.canFindOtherVersions(row, running)) {
                    DropdownMenuItem(text = { Text(stringResource(KMR.strings.local_tracking_other_versions)) }, onClick = {
                        menu = false
                        onFindOtherVersions()
                    })
                }
                DropdownMenuItem(text = { Text(stringResource(KMR.strings.track_locally_skip)) }, onClick = {
                    menu = false
                    onSkip()
                })
            }
        }
    }
}
// KMK <--

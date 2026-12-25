package exh.recs.links

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.NavigatorAdaptiveSheet
import eu.kanade.presentation.components.TRACKING_SHEET_DISMISS_FRACTION
import eu.kanade.presentation.manga.components.LocalTrackStatusDialog
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.manga.track.BatchExternalTrackingScreen
import eu.kanade.tachiyomi.ui.manga.track.StartLocalTracking
import eu.kanade.tachiyomi.ui.manga.track.eligibleLocalTrackers
import exh.recs.matching.CrossExtensionMatchMode
import exh.recs.matching.CrossExtensionMatchScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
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
import androidx.compose.ui.res.pluralStringResource as androidPluralStringResource
import androidx.compose.ui.res.stringResource as androidStringResource

// KMK v0.9.0 -->
/** What a row will do when tracked. */
sealed interface TrackLocallyTarget {
    data class Group(val choice: GroupChoice) : TrackLocallyTarget
    data object OnItsOwn : TrackLocallyTarget
    data object ChooseGroup : TrackLocallyTarget
    data object Skip : TrackLocallyTarget
}

enum class TrackLocallyResult { ADDED, TRACKED, SKIPPED, NEEDS_GROUP, NEEDS_STATUS, SETUP_INCOMPLETE, FAILED }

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
    val pendingStart: StartLocalTracking.PendingStart? = null,
    val trackedBeforeBatch: Boolean? = null,
    val trackingUnavailable: Boolean = false,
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
                    ?.find {
                        it.groupId == row.target.choice.groupId && !it.rejected &&
                            it.overlapMembers == row.target.choice.overlapMembers
                    }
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
            trackedBeforeBatch = tracked,
            trackingUnavailable = false,
        )
    }

    fun requiresRecoveryChoice(row: TrackLocallyRow): Boolean =
        row.groupChanged && row.target == TrackLocallyTarget.ChooseGroup

    fun runnable(row: TrackLocallyRow): Boolean =
        !row.matching && !row.trackingUnavailable && !requiresRecoveryChoice(row) &&
            (row.result == null || row.result == TrackLocallyResult.NEEDS_GROUP || row.result == TrackLocallyResult.NEEDS_STATUS || row.result == TrackLocallyResult.FAILED)

    fun editable(row: TrackLocallyRow, running: Boolean): Boolean =
        !running && !row.matching && !row.trackingUnavailable && row.pendingSetup == null && row.pendingStart == null &&
            row.result != TrackLocallyResult.ADDED &&
            (row.result != TrackLocallyResult.TRACKED || (row.trackedBeforeBatch != null && row.existingGroup == null))

    fun canFindGroup(row: TrackLocallyRow, busy: Boolean): Boolean =
        !busy && !row.matching && !row.trackingUnavailable && row.existingGroup == null && row.matches != null &&
            (editable(row, running = false) || (row.trackedBeforeBatch == true && row.result == TrackLocallyResult.TRACKED))

    // KMK v0.9.0: a manga already in a group can move to another group or leave it, tracked or not
    fun canRegroup(row: TrackLocallyRow, busy: Boolean): Boolean =
        !busy && !row.matching && row.existingGroup != null && row.pendingSetup == null && row.pendingStart == null &&
            !requiresRecoveryChoice(row)

    fun showOtherVersionsInline(row: TrackLocallyRow): Boolean =
        row.manga.source != LocalSource.ID && !row.matching && row.pendingSetup == null && row.pendingStart == null &&
            row.existingGroup == null && row.target == TrackLocallyTarget.OnItsOwn

    fun canFindOtherVersions(row: TrackLocallyRow, busy: Boolean): Boolean =
        !busy && row.manga.source != LocalSource.ID &&
            (editable(row, running = false) || (showOtherVersionsInline(row) && row.result == TrackLocallyResult.TRACKED))

    private fun trackable(row: TrackLocallyRow): Boolean =
        runnable(row) && row.target != TrackLocallyTarget.Skip && row.target != TrackLocallyTarget.ChooseGroup

    fun skipped(row: TrackLocallyRow): Boolean = row.target == TrackLocallyTarget.Skip || row.result == TrackLocallyResult.SKIPPED

    fun externalIds(rows: List<TrackLocallyRow>): List<Long> = rows
        .filterNot(::skipped)
        .map { it.manga.id }
        .distinct()

    fun trackableCount(rows: List<TrackLocallyRow>): Int = rows.count(::trackable)

    fun canTrack(rows: List<TrackLocallyRow>): Boolean = rows.any(::trackable)

    fun remainingWork(rows: List<TrackLocallyRow>): Int = rows.count { row ->
        row.pendingSetup != null || (
            row.target != TrackLocallyTarget.Skip &&
                row.result != TrackLocallyResult.SKIPPED &&
                row.result != TrackLocallyResult.TRACKED &&
                row.result != TrackLocallyResult.ADDED
            )
    }

    /** Keep the selected editions in their original order within the ungrouped and grouped sections. */
    fun orderedRows(rows: List<TrackLocallyRow>, originalOrder: List<Long>): List<TrackLocallyRow> {
        val order = originalOrder.withIndex().associate { it.value to it.index }
        return rows.sortedWith(
            compareBy<TrackLocallyRow> { it.existingGroup != null }
                .thenBy { order[it.manga.id] ?: Int.MAX_VALUE },
        )
    }
}

@Immutable
data class TrackLocallyBatchProgress(
    val runId: String,
    val mangaIds: List<Long>,
    val currentMangaId: Long? = null,
    val completed: Int = 0,
    val running: Boolean = false,
)

/** Keeps a confirmed batch and its result rows alive while For You is visible. */
object TrackLocallyBatchRunner {
    private var activeJob: Job? = null
    private val sessions = linkedMapOf<String, TrackLocallyBatchScreenModel>()
    private val mutableProgress = MutableStateFlow<TrackLocallyBatchProgress?>(null)
    val progress: StateFlow<TrackLocallyBatchProgress?> = mutableProgress.asStateFlow()

    fun runId(mangaIds: List<Long>): String = mangaIds.distinct().sorted().joinToString(",")

    fun model(mangaIds: List<Long>): TrackLocallyBatchScreenModel {
        val ids = mangaIds.distinct()
        val id = runId(ids)
        return sessions[id] ?: TrackLocallyBatchScreenModel(ids)
    }

    fun canStart(runId: String): Boolean =
        mutableProgress.value?.let { !it.running || it.runId == runId } ?: true

    internal fun start(model: TrackLocallyBatchScreenModel, mangaIds: List<Long>, work: suspend () -> Unit): Boolean {
        val id = runId(mangaIds)
        if (activeJob?.isActive == true || mutableProgress.value?.running == true) return false
        sessions.clear()
        sessions[id] = model
        mutableProgress.value = TrackLocallyBatchProgress(id, mangaIds.distinct(), running = true)
        activeJob = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                work()
            } finally {
                mutableProgress.update { run ->
                    if (run?.runId == id) run.copy(currentMangaId = null, completed = model.state.value.rows.count { it.result != null }, running = false) else run
                }
                activeJob = null
            }
        }
        return true
    }

    internal fun rowStarted(runId: String, mangaId: Long) {
        mutableProgress.update { run -> if (run?.runId == runId) run.copy(currentMangaId = mangaId) else run }
    }

    internal fun rowFinished(runId: String, model: TrackLocallyBatchScreenModel) {
        mutableProgress.update { run ->
            if (run?.runId == runId) run.copy(completed = model.state.value.rows.count { it.result != null }, currentMangaId = null) else run
        }
    }

    fun screen(runId: String): TrackLocallyBatchScreen? =
        sessions[runId]?.let { TrackLocallyBatchScreen(it.mangaIds) }

    internal fun finished(runId: String) {
        sessions.remove(runId)
        if (mutableProgress.value?.runId == runId && mutableProgress.value?.running != true) {
            mutableProgress.value = null
        }
    }
}

class TrackLocallyBatchScreenModel internal constructor(
    internal val mangaIds: List<Long>,
    private val getManga: GetManga = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val finder: Lazy<GroupMatchFinder> = lazy { GroupMatchFinder() },
    private val joinAction: Lazy<GroupJoinAction> = lazy { GroupJoinAction() },
    private val startLocalTracking: Lazy<StartLocalTracking> = lazy { StartLocalTracking() },
    private val groupWrites: Lazy<LinkGroupMembershipWrites> = lazy { LinkGroupMembershipWrites.create() },
) : StateScreenModel<TrackLocallyBatchScreenModel.State>(State()) {

    // KMK v0.9.0 -->
    /** The groups a manga already in a group can move to. */
    @Immutable
    data class MoveRequest(val mangaId: Long, val matches: GroupMatches)

    enum class GroupEditKind { MOVED, REMOVED, REMOVED_UNTRACKED, CONFLICT, CHANGED, FAILED, UNDO_PENDING, UNDO_FAILED }

    /** What the last group change did, shown once with Undo when it saved. */
    @Immutable
    data class GroupEdit(val id: Long, val kind: GroupEditKind, val title: String, val groupLabel: String? = null, val undoEntryId: String? = null)
    // KMK <--

    @Immutable
    data class State(
        val rows: List<TrackLocallyRow> = emptyList(),
        val running: Boolean = false,
        val statusForManga: Manga? = null,
        val finishingSetup: Long? = null,
        val preparingOtherVersions: Boolean = false,
        val refreshingGroups: Boolean = false,
        // KMK v0.9.0: changing the group of a manga already in one
        val moving: MoveRequest? = null,
        val groupEdit: GroupEdit? = null,
    ) {
        val matching: Boolean get() = rows.any { it.matching }
        val busy: Boolean get() = running || preparingOtherVersions || statusForManga != null
        val canTrack: Boolean get() = !matching && !busy && !refreshingGroups && TrackLocallyBatchPolicy.canTrack(rows)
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
                state.value.rows[index].copy(matching = false, trackingUnavailable = true)
            }
            mutableState.update { it.copy(rows = it.rows.toMutableList().also { rows -> rows[index] = row }) }
        }
        mutableState.update { current -> current.copy(rows = TrackLocallyBatchPolicy.orderedRows(current.rows, mangaIds.distinct())) }
    }

    private data class RowFacts(val group: GroupChoice?, val matches: GroupMatches?, val tracked: Boolean)

    private suspend fun rowFacts(manga: Manga, session: GroupMatchFinder.Session?): RowFacts {
        val tracked = localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url) != null
        val group = session?.groupOf(manga)
        return RowFacts(group, if (group == null) session?.find(manga) else null, tracked)
    }

    private suspend fun resolvedRow(row: TrackLocallyRow, session: GroupMatchFinder.Session?): TrackLocallyRow {
        val (group, matches, tracked) = rowFacts(row.manga, session)
        return TrackLocallyBatchPolicy.resolved(row, group, matches, tracked)
    }

    private var visitingMangaId: Long? = null

    suspend fun prepareOtherVersions(mangaId: Long): LocalTrackedWorkStatus? {
        val current = state.value
        val row = current.rows.firstOrNull { it.manga.id == mangaId } ?: return null
        if (visitingMangaId != null || current.matching || current.refreshingGroups ||
            !TrackLocallyBatchPolicy.canFindOtherVersions(row, current.busy)
        ) {
            return null
        }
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

    /** Call immediately before pushing the same-name group review screen. */
    fun prepareGroupReview(mangaId: Long): Boolean {
        val current = state.value
        val row = current.rows.firstOrNull { it.manga.id == mangaId } ?: return false
        if (visitingMangaId != null || current.matching || current.refreshingGroups ||
            !TrackLocallyBatchPolicy.editable(row, current.busy)
        ) {
            return false
        }
        if ((row.matches?.exact?.distinctBy { it.groupId }?.size ?: 0) < 2) return false
        visitingMangaId = mangaId
        return true
    }

    fun refreshAfterVisit() {
        if (visitingMangaId == null) return
        visitingMangaId = null
        mutableState.update { it.copy(refreshingGroups = true) }
        screenModelScope.launch {
            try {
                refreshBatch()
            } finally {
                mutableState.update { it.copy(refreshingGroups = false) }
            }
        }
    }

    private suspend fun refreshBatch() {
        val session = try {
            finder.value.session()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        val facts = state.value.rows.mapNotNull { row ->
            try {
                row.manga.id to rowFacts(row.manga, session)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }.toMap()
        // The lookups suspend. Reconcile data against the current selection, including edits made while they ran.
        mutableState.update { current ->
            current.copy(
                rows = TrackLocallyBatchPolicy.orderedRows(
                    current.rows.map { row ->
                        facts[row.manga.id]?.let { refreshChoice(row, it) } ?: row
                    },
                    mangaIds.distinct(),
                ),
            )
        }
    }

    private fun refreshChoice(row: TrackLocallyRow, facts: RowFacts): TrackLocallyRow {
        val (group, matches, tracked) = facts
        val refreshed = TrackLocallyBatchPolicy.resolved(row, group, matches, tracked)
        if (TrackLocallyBatchPolicy.requiresRecoveryChoice(row)) {
            return refreshed.copy(target = row.target, result = row.result)
        }
        val lostChoice = group == null && row.target is TrackLocallyTarget.Group &&
            refreshed.target !is TrackLocallyTarget.Group
        val target = when {
            lostChoice -> TrackLocallyTarget.ChooseGroup
            group == null && row.target == TrackLocallyTarget.ChooseGroup -> row.target
            else -> refreshed.target
        }
        val result = when {
            row.pendingSetup != null || row.pendingStart != null || row.target == TrackLocallyTarget.Skip -> row.result
            row.result == TrackLocallyResult.ADDED || row.result == TrackLocallyResult.TRACKED -> row.result
            row.result == TrackLocallyResult.FAILED -> row.result
            lostChoice -> TrackLocallyResult.NEEDS_GROUP
            // An existing local record does not complete a pending group choice.
            row.result == TrackLocallyResult.NEEDS_GROUP && target == TrackLocallyTarget.ChooseGroup -> row.result
            row.result == TrackLocallyResult.NEEDS_STATUS && target is TrackLocallyTarget.Group -> row.result
            tracked -> TrackLocallyResult.TRACKED
            row.result == TrackLocallyResult.NEEDS_GROUP && target != TrackLocallyTarget.ChooseGroup -> null
            else -> row.result
        }
        return refreshed.copy(
            target = target,
            result = result,
            groupChanged = row.groupChanged || lostChoice,
            // Keep the batch result separate from the tracking record that the batch just saved.
            trackedBeforeBatch = when (row.result) {
                TrackLocallyResult.TRACKED, TrackLocallyResult.ADDED -> row.trackedBeforeBatch
                else -> refreshed.trackedBeforeBatch
            },
        )
    }

    private fun updateRow(index: Int, row: TrackLocallyRow) {
        mutableState.update { it.copy(rows = it.rows.toMutableList().also { rows -> rows[index] = row }) }
    }

    private var statusChoice: CompletableDeferred<LocalTrackedWorkStatus?>? = null
    private var screenVisible = true

    internal fun setScreenVisible(visible: Boolean) {
        screenVisible = visible
        if (!visible) statusChoice?.complete(null)
    }

    fun chooseStatus(status: LocalTrackedWorkStatus?) {
        statusChoice?.complete(status)
    }

    private suspend fun requestStatus(manga: Manga): LocalTrackedWorkStatus? {
        if (sourcePreferences.automaticLocalTrackingStatusInferenceEnabled().get()) return startLocalTracking.value.inferStatus(manga)
        if (!screenVisible) return null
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

    fun includeSkipped(index: Int) {
        val row = state.value.rows.getOrNull(index) ?: return
        if (row.target != TrackLocallyTarget.Skip) return
        setTarget(index, TrackLocallyBatchPolicy.defaultTarget(row.matches), keepSeparate = false)
    }

    fun setTarget(
        index: Int,
        target: TrackLocallyTarget,
        keepSeparate: Boolean = target == TrackLocallyTarget.OnItsOwn,
    ) {
        mutableState.update { state ->
            val rows = state.rows.toMutableList()
            val row = rows.getOrNull(index) ?: return@update state
            if (TrackerAutoLinker.run.value?.let { !it.finished && row.manga.id in it.ids } == true) return@update state
            if (!TrackLocallyBatchPolicy.editable(row, state.busy)) return@update state
            rows[index] = row.copy(
                target = target,
                result = null,
                groupChanged = false,
                keepSeparate = keepSeparate && row.existingGroup == null,
            )
            state.copy(rows = rows)
        }
    }

    fun trackAll() {
        if (visitingMangaId != null || !state.value.canTrack || !TrackLocallyBatchRunner.canStart(TrackLocallyBatchRunner.runId(mangaIds))) return
        mutableState.update { it.copy(running = true) }
        if (!TrackLocallyBatchRunner.start(this, mangaIds) { runBatch() }) {
            mutableState.update { it.copy(running = false) }
        }
    }

    private suspend fun runBatch() {
        var refreshNeeded = false
        try {
            val batchId = TrackLocallyBatchRunner.runId(mangaIds)
            for (row in state.value.rows.toList()) {
                val index = state.value.rows.indexOfFirst { it.manga.id == row.manga.id }
                if (index < 0) continue
                if (!TrackLocallyBatchPolicy.runnable(row)) continue
                TrackLocallyBatchRunner.rowStarted(batchId, row.manga.id)
                val result = try {
                    when (val target = row.target) {
                        TrackLocallyTarget.Skip -> TrackLocallyResult.SKIPPED
                        TrackLocallyTarget.ChooseGroup -> TrackLocallyResult.NEEDS_GROUP
                        is TrackLocallyTarget.Group -> {
                            // Park only this row if a required manual status choice is dismissed.
                            val needsStatus = manualStatusNeeded(target.choice)
                            val status = if (needsStatus) requestStatus(row.manga) else null
                            if (needsStatus && status == null) {
                                TrackLocallyResult.NEEDS_STATUS
                            } else {
                                when (val joined = joinAction.value.saveChoice(row.manga, target.choice)) {
                                    GroupJoinResult.Rejected -> {
                                        refuse(index, target.choice.groupId)
                                        TrackLocallyResult.NEEDS_GROUP
                                    }
                                    GroupJoinResult.Unavailable -> {
                                        refreshNeeded = true
                                        updateRow(index, row.copy(target = TrackLocallyTarget.ChooseGroup, groupChanged = true))
                                        TrackLocallyResult.NEEDS_GROUP
                                    }
                                    is GroupJoinResult.Saved -> {
                                        refreshNeeded = true
                                        val saved = row.copy(
                                            target = TrackLocallyTarget.OnItsOwn,
                                            existingGroup = target.choice,
                                            matches = null,
                                            result = TrackLocallyResult.SETUP_INCOMPLETE,
                                            pendingSetup = PendingGroupTracking(joined, status),
                                            groupChanged = false,
                                        )
                                        updateRow(index, saved)
                                        finishSetup(index, saved)
                                        TrackLocallyBatchRunner.rowFinished(batchId, this)
                                        continue
                                    }
                                    is GroupJoinResult.Added -> error("A membership save cannot finish tracking setup")
                                }
                            }
                        }
                        TrackLocallyTarget.OnItsOwn -> {
                            refreshNeeded = true
                            trackStandalone(index, row)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    TrackLocallyResult.FAILED
                }
                mutableState.update { current ->
                    val currentIndex = current.rows.indexOfFirst { it.manga.id == row.manga.id }
                    if (currentIndex < 0) current else current.copy(rows = current.rows.toMutableList().also { rows -> rows[currentIndex] = rows[currentIndex].copy(result = result) })
                }
                TrackLocallyBatchRunner.rowFinished(batchId, this)
            }
            if (refreshNeeded) refreshBatch()
        } finally {
            mutableState.update { it.copy(running = false) }
        }
    }

    private fun skippedIds() = state.value.rows.filter(TrackLocallyBatchPolicy::skipped).mapTo(mutableSetOf()) { it.manga.id }

    private suspend fun trackStandalone(index: Int, row: TrackLocallyRow): TrackLocallyResult {
        val manga = row.manga
        val pending = row.pendingStart ?: run {
            val existingWork = localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url)
            if (row.keepSeparate && existingWork != null) {
                val kept = joinAction.value.keepOnItsOwn(manga, sourcePreferences)
                if (kept) updateRow(index, row.copy(trackedBeforeBatch = true))
                return if (kept) {
                    TrackLocallyResult.TRACKED
                } else {
                    TrackLocallyResult.FAILED
                }
            }
            val manual = !sourcePreferences.automaticLocalTrackingStatusInferenceEnabled().get()
            val selected = if (row.keepSeparate && manual) requestStatus(manga) ?: return TrackLocallyResult.NEEDS_STATUS else null
            if (row.keepSeparate && !joinAction.value.keepOnItsOwn(manga, sourcePreferences)) return TrackLocallyResult.FAILED
            if (existingWork != null) {
                updateRow(index, row.copy(trackedBeforeBatch = true))
                return TrackLocallyResult.TRACKED
            }
            val status = selected ?: requestStatus(manga) ?: return TrackLocallyResult.NEEDS_STATUS
            StartLocalTracking.PendingStart(status).also {
                updateRow(index, row.copy(result = TrackLocallyResult.SETUP_INCOMPLETE, pendingStart = it))
            }
        }
        val completed = try {
            pending.newLinks.exclude(skippedIds())
            startLocalTracking.value.resumeStart(manga, pending)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return TrackLocallyResult.SETUP_INCOMPLETE
        }
        if (!completed) {
            invalidateSetup(index, row.copy(pendingStart = null))
            return TrackLocallyResult.NEEDS_GROUP
        }
        updateRow(index, row.copy(pendingStart = null))
        return TrackLocallyResult.TRACKED
    }

    private suspend fun finishSetup(index: Int, row: TrackLocallyRow) {
        val pending = requireNotNull(row.pendingSetup)
        mutableState.update { it.copy(finishingSetup = row.manga.id) }
        try {
            pending.localSetup.newLinks.exclude(skippedIds())
            pending.localSetup.newLinks.watch(row.manga, localTrackerRepository, sourcePreferences)
            when (val joined = joinAction.value.resume(pending.saved, forLocalTracking = true)) {
                GroupJoinResult.Unavailable, GroupJoinResult.Rejected -> {
                    invalidateSetup(index, row)
                    return
                }
                is GroupJoinResult.Added -> if (!joined.sharingComplete) return
                is GroupJoinResult.Saved -> error("Retry must use the saved membership")
            }

            val start = startLocalTracking.value
            val isCurrent: suspend () -> Boolean = { joinAction.value.isCurrentLocked(pending.saved) }
            var result = start.completeBatchSetup(row.manga, pending.status, pending.localSetup, isCurrent)
            if (result == StartLocalTracking.BatchSetupResult.NEEDS_STATUS) {
                val status = requestStatus(row.manga) ?: return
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
    }

    private fun invalidateSetup(index: Int, row: TrackLocallyRow) {
        updateRow(
            index,
            row.copy(
                pendingSetup = null,
                existingGroup = null,
                target = TrackLocallyTarget.ChooseGroup,
                result = TrackLocallyResult.NEEDS_GROUP,
                groupChanged = true,
                keepSeparate = false,
            ),
        )
    }

    fun retrySetup(index: Int) {
        val current = state.value
        val row = current.rows.getOrNull(index) ?: return
        if (row.pendingSetup == null && row.pendingStart == null) return
        if (current.busy || current.refreshingGroups || visitingMangaId != null) return
        mutableState.update { it.copy(running = true) }
        screenModelScope.launch {
            try {
                if (row.pendingStart != null) {
                    val result = trackStandalone(index, row)
                    val latest = state.value.rows[index]
                    updateRow(index, latest.copy(result = result))
                } else {
                    finishSetup(index, row)
                }
                refreshBatch()
            } finally {
                mutableState.update { it.copy(running = false) }
            }
        }
    }

    // KMK v0.9.0 -->
    private var groupEditIds = 0L

    private fun regroupable(mangaId: Long): TrackLocallyRow? {
        val current = state.value
        val row = current.rows.firstOrNull { it.manga.id == mangaId } ?: return null
        if (visitingMangaId != null || current.refreshingGroups || !TrackLocallyBatchPolicy.canRegroup(row, current.busy)) return null
        return row
    }

    /** Opens the group picker with the other groups this manga can move to. */
    fun prepareMove(mangaId: Long) {
        val row = regroupable(mangaId) ?: return
        mutableState.update { it.copy(preparingOtherVersions = true) }
        screenModelScope.launch {
            val matches = try {
                finder.value.session()?.findForMove(row.manga)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            mutableState.update { state ->
                state.copy(
                    preparingOtherVersions = false,
                    // nothing is preselected: the user is choosing where it belongs
                    moving = matches?.let { MoveRequest(mangaId, it.copy(preselected = null)) },
                    groupEdit = if (matches == null) groupEditOf(GroupEditKind.FAILED, row.manga.title) else state.groupEdit,
                )
            }
        }
    }

    fun cancelMove() {
        mutableState.update { it.copy(moving = null) }
    }

    /** Moves the manga to [destination], or takes it out of its group when [destination] is null. Saved at once, with Undo. */
    fun moveTo(mangaId: Long, destination: GroupChoice?) {
        mutableState.update { it.copy(moving = null) }
        val row = regroupable(mangaId) ?: return
        val from = row.existingGroup ?: return
        mutableState.update { it.copy(running = true) }
        screenModelScope.launch {
            try {
                val result = try {
                    if (destination == null) {
                        groupWrites.value.ungroupMember(row.manga.source, row.manga.url, expectedGroupId = from.groupId)
                    } else {
                        groupWrites.value.moveMember(row.manga.source, row.manga.url, destination.groupId)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    LinkGroupMutationResult(false)
                }
                val tracked = row.result == TrackLocallyResult.TRACKED || row.result == TrackLocallyResult.ADDED
                val edit = when {
                    result.conflicts.isNotEmpty() -> groupEditOf(GroupEditKind.CONFLICT, row.manga.title)
                    !result.succeeded && result.stale -> groupEditOf(GroupEditKind.CHANGED, row.manga.title)
                    !result.succeeded -> groupEditOf(GroupEditKind.FAILED, row.manga.title)
                    destination != null -> groupEditOf(GroupEditKind.MOVED, row.manga.title, destination.label, result.undoEntryId)
                    tracked -> groupEditOf(GroupEditKind.REMOVED, row.manga.title, from.label, result.undoEntryId)
                    else -> groupEditOf(GroupEditKind.REMOVED_UNTRACKED, row.manga.title, from.label, result.undoEntryId)
                }
                mutableState.update { it.copy(groupEdit = edit) }
                refreshBatch()
            } finally {
                mutableState.update { it.copy(running = false) }
            }
        }
    }

    fun undoGroupEdit(edit: GroupEdit) {
        val entryId = edit.undoEntryId ?: return
        mutableState.update { it.copy(running = true, groupEdit = null) }
        screenModelScope.launch {
            try {
                val result = try {
                    groupWrites.value.undo(entryId).result
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    exh.util.GroupUndoResult.FAILED
                }
                when (result) {
                    exh.util.GroupUndoResult.RESTORED -> Unit
                    exh.util.GroupUndoResult.MEMBERSHIP_RESTORED ->
                        mutableState.update { it.copy(groupEdit = groupEditOf(GroupEditKind.UNDO_PENDING, edit.title)) }
                    else -> mutableState.update { it.copy(groupEdit = groupEditOf(GroupEditKind.UNDO_FAILED, edit.title)) }
                }
                refreshBatch()
            } finally {
                mutableState.update { it.copy(running = false) }
            }
        }
    }

    fun groupEditShown(edit: GroupEdit) {
        mutableState.update { state -> state.copy(groupEdit = state.groupEdit?.takeUnless { it.id == edit.id }) }
    }

    private fun groupEditOf(kind: GroupEditKind, title: String, groupLabel: String? = null, undoEntryId: String? = null) =
        GroupEdit(++groupEditIds, kind, title, groupLabel, undoEntryId)
    // KMK <--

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
}

/** Track locally for several manga at once, laid out like the original Komikku migration list. */
class TrackLocallyBatchScreen(private val mangaIds: List<Long>) : Screen() {
    // The batch stays on the back stack while a child edits one title.
    @Transient
    private var batchModel: TrackLocallyBatchScreenModel? = null

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val model = remember {
            batchModel ?: TrackLocallyBatchRunner.model(mangaIds).also { batchModel = it }
        }
        val state by model.state.collectAsState()
        val visible = navigator.lastItem.key == key
        DisposableEffect(model, visible) {
            model.setScreenVisible(visible)
            onDispose { model.setScreenVisible(false) }
        }
        LaunchedEffect(model, navigator.lastItem.key) {
            if (navigator.lastItem.key == key) model.refreshAfterVisit()
        }
        val scope = rememberCoroutineScope()
        var picking by remember { mutableStateOf<Long?>(null) }
        var externalTracking by remember { mutableStateOf<Pair<Manga, Long?>?>(null) }
        val hideNames = exh.util.rememberEvaluationModeEnabled()
        // KMK: each row shows which trackers it is linked on
        val manager = remember { Injekt.get<eu.kanade.tachiyomi.data.track.TrackerManager>() }
        val sourceManager = remember { Injekt.get<SourceManager>() }
        val manualAccounts by remember(manager) {
            manager.loggedInTrackersFlow().map { trackers ->
                trackers.map { tracker -> tracker to tracker.signInRevision }
            }
        }.collectAsState(initial = emptyList())
        val manualTrackers = remember(manualAccounts) { manualAccounts.map { it.first } }
        val accounts = remember(manualAccounts) {
            val automaticTrackers = linkableTrackers(manager).toSet()
            manualAccounts.filter { it.first in automaticTrackers }
        }
        val trackers = remember(accounts) { accounts.map { it.first } }
        val allTracks by remember { Injekt.get<tachiyomi.domain.track.repository.TrackRepository>().getTracksAsFlow() }
            .collectAsState(initial = emptyList())
        val linkRun by TrackerAutoLinker.run.collectAsState()
        val tried by TrackerAutoLinker.tried.collectAsState()
        val linkTried = remember(tried, accounts) { TrackerAutoLinker.triedFor(trackers) }
        val ids = remember(state.rows) { TrackLocallyBatchPolicy.externalIds(state.rows) }
        val rowRun = linkRun?.takeIf { it.finished && it.matches(ids, trackers) }
        LaunchedEffect(rowRun, allTracks) {
            if (rowRun != null && (rowRun.reviewKeys.isNotEmpty() || rowRun.choiceKeys.isNotEmpty())) {
                TrackerAutoLinker.reconcileSaved(rowRun, allTracks)
            }
        }
        val trackerLinks = remember(allTracks, manualTrackers, state.rows) {
            trackerLinks(allTracks, state.rows.map { it.manga.id }, manualTrackers)
        }

        fun findOtherVersions(mangaId: Long) {
            scope.launch {
                val status = model.prepareOtherVersions(mangaId) ?: return@launch
                picking = null
                navigator.push(CrossExtensionMatchScreen.fromMode(mangaId, CrossExtensionMatchMode.LocalTracking(status)))
            }
        }

        // KMK v0.9.0: a group change is saved at once; its result and Undo show here
        val snackbar = remember { SnackbarHostState() }
        state.groupEdit?.let { edit ->
            val message = groupEditMessage(edit)
            val undo = stringResource(KMR.strings.link_group_management_undo)
            LaunchedEffect(edit.id) {
                val result = snackbar.showSnackbar(
                    message = message,
                    actionLabel = if (edit.undoEntryId != null) undo else null,
                    withDismissAction = true,
                    duration = if (edit.undoEntryId != null) SnackbarDuration.Long else SnackbarDuration.Short,
                )
                model.groupEditShown(edit)
                if (result == SnackbarResult.ActionPerformed) model.undoGroupEdit(edit)
            }
        }

        Scaffold(
            topBar = { scroll ->
                TrackLocallyBatchTopBar(
                    state,
                    key,
                    model::trackAll,
                    scroll,
                    currentState = { model.state.value },
                    batchRunId = TrackLocallyBatchRunner.runId(mangaIds),
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            LazyColumn(contentPadding = padding) {
                item(key = "batch-results-summary") { BatchResultsSummary(state.rows) }
                item(key = "tracker-links") {
                    TrackerLinksCard(
                        trackers = trackers,
                        links = trackerLinks,
                        mangaIds = ids,
                        tried = linkTried,
                        run = linkRun,
                        onLink = {
                            val latest = linkableTrackers(manager).map { it to it.signInRevision }
                            if (latest == accounts && ids == TrackLocallyBatchPolicy.externalIds(model.state.value.rows)) {
                                TrackerAutoLinker.start(ids)
                            }
                        },
                        onTryAgain = {
                            if (ids == TrackLocallyBatchPolicy.externalIds(model.state.value.rows)) TrackerAutoLinker.retry(ids)
                        },
                        onOpenSettings = { navigator.push(trackerSettingsScreen()) },
                        evaluationMode = hideNames,
                    )
                }
                // Rows join groups while tracking runs, and the model keeps their positions for the runner.
                // Show ungrouped rows first so each section heading appears once.
                val displayed = state.rows.withIndex().sortedBy { it.value.existingGroup != null }
                itemsIndexed(displayed, key = { _, entry -> entry.value.manga.id }) { position, entry ->
                    val index = entry.index
                    val row = entry.value
                    Column(Modifier.animateItem()) {
                        if (position == 0 || (displayed[position - 1].value.existingGroup == null) != (row.existingGroup == null)) {
                            Text(
                                text = androidStringResource(
                                    if (row.existingGroup == null) R.string.kmk_bulk_tracking_not_in_group else R.string.kmk_bulk_tracking_grouped,
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.fillMaxWidth()
                                    .semantics { heading() }
                                    .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
                            )
                        }
                        val rowBusy = state.busy || linkRun?.let { !it.finished && row.manga.id in it.ids } == true
                        val eligibleTrackers = key(manualAccounts, row.manga.id, row.manga.source) {
                            produceState(emptyList(), sourceManager) {
                                value = manualTrackers.eligibleLocalTrackers(row.manga.id, row.manga.source, sourceManager)
                            }.value
                        }
                        BatchRow(
                            row = row,
                            running = rowBusy,
                            sourceLabel = if (hideNames) exh.util.EvaluationModeFormatter.sourceLabel(row.manga.source) else row.sourceLabel,
                            onChooseGroup = { picking = row.manga.id },
                            onInclude = { model.includeSkipped(index) },
                            onFindOtherVersions = { findOtherVersions(row.manga.id) },
                            onSkip = { model.setTarget(index, TrackLocallyTarget.Skip) },
                            onChangeGroup = { model.prepareMove(row.manga.id) },
                            onRemoveFromGroup = { model.moveTo(row.manga.id, null) },
                            onExternalTracking = { trackerId -> externalTracking = row.manga to trackerId },
                            trackers = eligibleTrackers,
                            linkedTrackers = trackerLinks[row.manga.id].orEmpty(),
                            hideCovers = hideNames,
                            linkRun = rowRun,
                        ) {
                            BatchRecoveryActions(
                                row = row,
                                busy = rowBusy,
                                onFindGroup = { picking = row.manga.id },
                                onFindOtherVersions = { findOtherVersions(row.manga.id) },
                            )
                            BatchSetupStatus(
                                row = row,
                                finishing = state.finishingSetup == row.manga.id,
                                retryEnabled = !rowBusy && !state.refreshingGroups,
                                onRetry = { model.retrySetup(index) },
                                onTrack = { model.setTarget(index, TrackLocallyTarget.OnItsOwn) },
                                onSkip = { model.setTarget(index, TrackLocallyTarget.Skip) },
                            )
                        }
                    }
                }
            }
        }

        externalTracking?.let { (manga, trackerId) ->
            NavigatorAdaptiveSheet(
                screen = BatchExternalTrackingScreen(manga.id, manga.title, manga.source, trackerId),
                nestedDismissFraction = TRACKING_SHEET_DISMISS_FRACTION,
                enableSwipeDismiss = { it.lastItem is BatchExternalTrackingScreen },
                onDismissRequest = { externalTracking = null },
            )
        }

        picking?.let { mangaId ->
            val index = state.rows.indexOfFirst { it.manga.id == mangaId }
            val row = state.rows.getOrNull(index)
            val matches = row?.matches
            if (row == null || matches == null) {
                picking = null
            } else {
                GroupPickerDialog(
                    mangaTitle = row.manga.title,
                    manga = row.manga,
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
                    onOpenSettings = {
                        navigator.push(
                            exh.recs.settings.RecommendationDiagnosticsSettingsScreen(
                                anchor = "confirmed_tracked_version_local_tracking_propagation",
                            ),
                        )
                    },
                    visible = !state.busy,
                    chooseForBatch = true,
                    initiallyOnItsOwn = row.target == TrackLocallyTarget.OnItsOwn,
                    onReviewGroups = {
                        if (model.prepareGroupReview(row.manga.id)) {
                            picking = null
                            navigator.push(SameNameGroupsScreen(matches.exact.map { it.groupId }))
                        }
                    },
                )
            }
        }

        // KMK v0.9.0: the same picker, moving a manga that is already in a group
        state.moving?.let { request ->
            val row = state.rows.firstOrNull { it.manga.id == request.mangaId }
            if (row == null) {
                model.cancelMove()
            } else {
                GroupPickerDialog(
                    mangaTitle = row.manga.title,
                    manga = row.manga,
                    sourceLabel = if (hideNames) exh.util.EvaluationModeFormatter.sourceLabel(row.manga.source) else row.sourceLabel,
                    matches = request.matches,
                    onAddToGroup = { model.moveTo(request.mangaId, it) },
                    onTrackOnItsOwn = { model.moveTo(request.mangaId, null) },
                    onFindOtherVersions = null,
                    onDismiss = model::cancelMove,
                    moving = true,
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
    }
}

// KMK v0.9.0
@Composable
internal fun groupEditMessage(edit: TrackLocallyBatchScreenModel.GroupEdit): String = when (edit.kind) {
    TrackLocallyBatchScreenModel.GroupEditKind.MOVED -> stringResource(KMR.strings.track_locally_moved, edit.title, edit.groupLabel.orEmpty())
    TrackLocallyBatchScreenModel.GroupEditKind.REMOVED -> stringResource(KMR.strings.track_locally_removed, edit.title, edit.groupLabel.orEmpty())
    TrackLocallyBatchScreenModel.GroupEditKind.REMOVED_UNTRACKED ->
        stringResource(KMR.strings.track_locally_removed_untracked, edit.title, edit.groupLabel.orEmpty())
    TrackLocallyBatchScreenModel.GroupEditKind.CONFLICT -> stringResource(KMR.strings.track_locally_move_conflict, edit.title)
    TrackLocallyBatchScreenModel.GroupEditKind.CHANGED -> stringResource(KMR.strings.rec_match_group_changed)
    TrackLocallyBatchScreenModel.GroupEditKind.FAILED -> stringResource(KMR.strings.track_locally_move_failed, edit.title)
    TrackLocallyBatchScreenModel.GroupEditKind.UNDO_PENDING -> stringResource(KMR.strings.automatic_exact_name_group_join_undo_pending)
    TrackLocallyBatchScreenModel.GroupEditKind.UNDO_FAILED -> stringResource(KMR.strings.rated_manga_group_undo_failed)
}

@Composable
internal fun TrackLocallyBatchTopBar(
    state: TrackLocallyBatchScreenModel.State,
    screenKey: String,
    onTrackAll: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    currentState: () -> TrackLocallyBatchScreenModel.State = { state },
    batchRunId: String = TrackLocallyBatchRunner.runId(state.rows.map { it.manga.id }),
) {
    val navigator = LocalNavigator.currentOrThrow
    val processProgress by TrackLocallyBatchRunner.progress.collectAsState()
    var confirmLeave by remember { mutableStateOf(false) }
    val remaining = TrackLocallyBatchPolicy.remainingWork(state.rows)
    val trackable = TrackLocallyBatchPolicy.trackableCount(state.rows)
    val savedRows = state.rows.any { it.result == TrackLocallyResult.TRACKED || it.result == TrackLocallyResult.ADDED }
    val showDone = !state.matching && state.rows.isNotEmpty() && (remaining == 0 || (savedRows && trackable == 0))

    fun popBatch() {
        val latest = currentState()
        val processRunActive = processProgress?.let { it.runId == batchRunId && it.running } == true
        if (navigator.lastItem.key == screenKey && (!latest.busy || processRunActive)) navigator.pop()
    }

    val leave: () -> Unit = {
        val latest = currentState()
        val processRunActive = processProgress?.let { it.runId == batchRunId && it.running } == true
        if (processRunActive && navigator.lastItem.key == screenKey) {
            navigator.pop()
        } else if (!latest.busy && navigator.lastItem.key == screenKey) {
            if (TrackLocallyBatchPolicy.remainingWork(latest.rows) > 0) {
                confirmLeave = true
            } else {
                TrackLocallyBatchRunner.finished(batchRunId)
                popBatch()
            }
        }
    }
    BackHandler(enabled = navigator.lastItem.key == screenKey, onBack = leave)

    val canLeave = !state.busy || (processProgress?.runId == batchRunId && processProgress?.running == true)
    val title = stringResource(KMR.strings.track_locally_batch_title, state.rows.size)
    val action: @Composable () -> Unit = {
        if (showDone) {
            TextButton(onClick = leave, enabled = !state.busy) {
                Text(stringResource(KMR.strings.link_group_management_done))
            }
        } else {
            TextButton(onClick = onTrackAll, enabled = state.canTrack && (processProgress?.let { !it.running || it.runId == batchRunId } ?: true)) {
                val label = if (!state.matching && trackable in 1 until state.rows.size) {
                    pluralStringResource(KMR.plurals.track_locally_track_editions, trackable, trackable)
                } else {
                    stringResource(KMR.strings.track_locally_track_all)
                }
                Text(label)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        if (maxWidth < 360.dp || scale >= 1.3f) {
            Column {
                AppBar(
                    titleContent = {
                        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                    },
                    navigateUp = leave.takeIf { canLeave },
                    scrollBehavior = scrollBehavior,
                )
                Box(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.small), contentAlignment = Alignment.CenterEnd) {
                    action()
                }
            }
        } else {
            AppBar(
                title = title,
                navigateUp = leave.takeIf { canLeave },
                actions = { action() },
                scrollBehavior = scrollBehavior,
            )
        }
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(KMR.strings.track_locally_leave_title)) },
            text = {
                if (state.rows.any { it.pendingStart != null }) {
                    Text(androidStringResource(R.string.kmk_batch_tracking_leave_partial))
                } else if (state.rows.any { it.pendingSetup != null }) {
                    Text(androidStringResource(R.string.kmk_batch_tracking_leave_incomplete))
                } else {
                    Text(pluralStringResource(KMR.plurals.track_locally_leave_message, remaining, remaining))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        if (TrackLocallyBatchPolicy.remainingWork(currentState().rows) == 0) {
                            TrackLocallyBatchRunner.finished(batchRunId)
                        }
                        popBatch()
                    },
                    enabled = !state.busy,
                ) { Text(stringResource(KMR.strings.track_locally_leave)) }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(KMR.strings.track_locally_stay)) } },
        )
    }
}

@Composable
internal fun BatchSetupStatus(
    row: TrackLocallyRow,
    finishing: Boolean,
    retryEnabled: Boolean,
    onRetry: () -> Unit,
    onTrack: () -> Unit,
    onSkip: () -> Unit,
) {
    val status = when {
        finishing -> androidStringResource(R.string.kmk_batch_tracking_finishing_setup)
        row.pendingSetup != null -> stringResource(KMR.strings.track_locally_setup_incomplete)
        row.pendingStart != null -> androidStringResource(R.string.kmk_batch_tracking_start_incomplete)
        row.groupChanged -> androidStringResource(R.string.kmk_batch_tracking_group_changed)
        row.result == TrackLocallyResult.ADDED -> stringResource(KMR.strings.track_locally_state_added)
        else -> return
    }
    Column(Modifier.fillMaxWidth()) {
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
        if (row.pendingSetup != null || row.pendingStart != null) {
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
        } else if (TrackLocallyBatchPolicy.requiresRecoveryChoice(row)) {
            val enabled = TrackLocallyBatchPolicy.editable(row, running = !retryEnabled)
            TextButton(onClick = onTrack, enabled = enabled, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                val label = if (row.existingGroup == null) KMR.strings.group_picker_on_its_own else KMR.strings.track_locally
                Text(stringResource(label))
            }
            TextButton(onClick = onSkip, enabled = enabled, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(KMR.strings.track_locally_skip))
            }
        }
    }
}

@Composable
internal fun BatchResultsSummary(rows: List<TrackLocallyRow>) {
    var newlyTracked = 0
    var alreadyTracked = 0
    var added = 0
    var needsReview = 0
    for (row in rows) {
        if (TrackLocallyBatchPolicy.skipped(row)) continue
        when {
            row.trackingUnavailable -> needsReview++
            row.result == TrackLocallyResult.ADDED -> added++
            row.result == TrackLocallyResult.TRACKED && row.trackedBeforeBatch == true -> alreadyTracked++
            row.result == TrackLocallyResult.TRACKED -> newlyTracked++
            row.result != null -> needsReview++
        }
    }
    val complete = newlyTracked + alreadyTracked + added
    if (complete == 0 && needsReview == 0) return
    Column(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small)) {
        val headline = listOfNotNull(
            androidPluralStringResource(R.plurals.kmk_bulk_tracking_complete, complete, complete).takeIf { complete > 0 },
            androidPluralStringResource(R.plurals.kmk_bulk_tracking_needs_review, needsReview, needsReview).takeIf { needsReview > 0 },
        )
        val details = listOfNotNull(
            androidPluralStringResource(R.plurals.kmk_bulk_tracking_newly_tracked, newlyTracked, newlyTracked).takeIf { newlyTracked > 0 },
            androidPluralStringResource(R.plurals.kmk_bulk_tracking_already_tracked_count, alreadyTracked, alreadyTracked)
                .takeIf { alreadyTracked > 0 },
            androidPluralStringResource(R.plurals.kmk_bulk_tracking_added_to_groups, added, added).takeIf { added > 0 },
        )
        if (headline.isNotEmpty()) {
            Text(
                headline.joinToString(" · "),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (details.isNotEmpty()) {
            Text(
                details.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BatchRecoveryActions(
    row: TrackLocallyRow,
    busy: Boolean,
    onFindGroup: () -> Unit,
    onFindOtherVersions: () -> Unit,
) {
    if (!TrackLocallyBatchPolicy.canFindGroup(row, busy) && !TrackLocallyBatchPolicy.showOtherVersionsInline(row)) return
    // Small side padding lines the labels up with the destination text above them.
    val labelPadding = PaddingValues(horizontal = MaterialTheme.padding.extraSmall)
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        if (TrackLocallyBatchPolicy.canFindGroup(row, busy)) {
            TextButton(onClick = onFindGroup, modifier = Modifier.defaultMinSize(minHeight = 48.dp), contentPadding = labelPadding) {
                Text(androidStringResource(R.string.kmk_bulk_tracking_find_group))
            }
        }
        if (TrackLocallyBatchPolicy.showOtherVersionsInline(row)) {
            TextButton(
                onClick = onFindOtherVersions,
                enabled = TrackLocallyBatchPolicy.canFindOtherVersions(row, busy),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                contentPadding = labelPadding,
            ) {
                // It searches other sources and builds a group from the picks.
                Text(androidStringResource(R.string.kmk_bulk_tracking_create_group))
            }
        }
    }
}

/** Kept for the shared other-version component regression and sibling call sites. */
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

/** The destination label opens the same picker as the row menu. */
@Composable
internal fun BatchTargetLabel(
    title: String,
    canChooseGroup: Boolean,
    enabled: Boolean,
    actionLabel: String = stringResource(KMR.strings.track_locally_choose_group),
    onChooseGroup: () -> Unit,
) {
    if (canChooseGroup) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(enabled = enabled, onClickLabel = actionLabel, role = Role.Button, onClick = onChooseGroup),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = title,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    } else {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
internal fun BatchRow(
    row: TrackLocallyRow,
    running: Boolean,
    sourceLabel: String,
    onChooseGroup: () -> Unit,
    onInclude: () -> Unit,
    onFindOtherVersions: () -> Unit,
    onSkip: () -> Unit,
    // KMK v0.9.0: for a manga already in a group
    onChangeGroup: () -> Unit = {},
    onRemoveFromGroup: () -> Unit = {},
    onExternalTracking: ((Long?) -> Unit)? = null,
    trackers: List<eu.kanade.tachiyomi.data.track.Tracker> = emptyList(),
    linkedTrackers: Set<Long> = emptySet(),
    hideCovers: Boolean = false,
    linkRun: TrackerAutoLinker.Run? = null,
    // Group choices and setup results, shown with the destination and apart from the external trackers
    groupActions: @Composable () -> Unit = {},
) {
    val recoveryChoice = TrackLocallyBatchPolicy.requiresRecoveryChoice(row)
    val editable = TrackLocallyBatchPolicy.editable(row, running)
    val regroup = TrackLocallyBatchPolicy.canRegroup(row, running)
    val moveLabel = androidStringResource(R.string.manage_group_move_picker)
    val canChooseGroup = row.matches?.let { !recoveryChoice || it.all.any { group -> !group.rejected } } == true
    val edition: @Composable RowScope.() -> Unit = {
        if (!hideCovers) {
            MangaCover.Book(
                data = row.manga.asMangaCover(),
                modifier = Modifier.width(40.dp).height(56.dp).clearAndSetSemantics {},
            )
        }
        Column(Modifier.weight(1f).padding(horizontal = MaterialTheme.padding.small)) {
            Text(
                text = row.manga.title,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(sourceLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TrackerLinkTags(
                trackers,
                linkedTrackers,
                row.manga.id,
                row.manga.title,
                linkRun,
                enabled = !running,
                onTrackerClick = onExternalTracking,
            )
        }
    }
    val destination: @Composable RowScope.() -> Unit = {
        (row.target as? TrackLocallyTarget.Group)?.choice?.takeUnless { hideCovers }?.let { choice ->
            MangaCover.Book(
                data = choice.cover?.asMangaCover(),
                modifier = Modifier.padding(start = MaterialTheme.padding.small).width(40.dp).height(56.dp).clearAndSetSemantics {},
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
                    TrackLocallyTarget.ChooseGroup -> when {
                        recoveryChoice && row.existingGroup != null ->
                            stringResource(KMR.strings.track_locally_already_in, row.existingGroup.label) to null
                        recoveryChoice && !canChooseGroup -> null to null
                        else -> stringResource(KMR.strings.track_locally_choose_group) to null
                    }
                    TrackLocallyTarget.Skip -> stringResource(KMR.strings.track_locally_skip) to null
                    TrackLocallyTarget.OnItsOwn -> row.existingGroup?.let { group ->
                        stringResource(KMR.strings.track_locally_already_in, group.label) to
                            pluralStringResource(KMR.plurals.link_group_management_source_count, group.versionCount, group.versionCount)
                    } ?: (stringResource(KMR.strings.track_locally_on_its_own) to stringResource(KMR.strings.track_locally_no_group))
                }
                if (title != null) {
                    // KMK v0.9.0: "Already in" opens the picker to move the manga to another group or out of it
                    val inGroup = row.existingGroup != null && !recoveryChoice && row.target != TrackLocallyTarget.Skip
                    if (inGroup) {
                        BatchTargetLabel(
                            title = title,
                            canChooseGroup = true,
                            enabled = regroup,
                            actionLabel = moveLabel,
                            onChooseGroup = onChangeGroup,
                        )
                    } else {
                        BatchTargetLabel(
                            title = title,
                            canChooseGroup = canChooseGroup && row.existingGroup == null && row.target != TrackLocallyTarget.Skip,
                            enabled = editable,
                            onChooseGroup = onChooseGroup,
                        )
                    }
                }
                if ((row.target as? TrackLocallyTarget.Group)?.choice?.overlapMembers?.isNotEmpty() == true) {
                    Text(stringResource(KMR.strings.group_picker_combines_confirmed), style = MaterialTheme.typography.bodySmall)
                }
                detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val status = when {
                    row.result == TrackLocallyResult.SKIPPED -> stringResource(KMR.strings.track_locally_state_skipped)
                    row.target == TrackLocallyTarget.Skip -> null
                    row.trackingUnavailable -> androidStringResource(R.string.kmk_bulk_tracking_lookup_failed)
                    row.result == TrackLocallyResult.FAILED -> stringResource(KMR.strings.track_locally_state_failed)
                    row.result == TrackLocallyResult.NEEDS_STATUS -> androidStringResource(R.string.kmk_bulk_tracking_needs_status)
                    row.result == TrackLocallyResult.NEEDS_GROUP ->
                        if (recoveryChoice) null else stringResource(KMR.strings.track_locally_state_needs_group)
                    // BatchSetupStatus shows the group result or retry action below.
                    row.result == TrackLocallyResult.SETUP_INCOMPLETE || row.result == TrackLocallyResult.ADDED -> null
                    row.trackedBeforeBatch == true -> androidStringResource(R.string.kmk_bulk_tracking_already_tracked)
                    row.result == TrackLocallyResult.TRACKED -> androidStringResource(R.string.kmk_bulk_tracking_tracked)
                    row.trackedBeforeBatch == false -> androidStringResource(R.string.kmk_bulk_tracking_off)
                    else -> null
                }
                status?.let {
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
            groupActions()
        }
    }
    val arrow: @Composable () -> Unit = {
        Icon(
            Icons.AutoMirrored.Outlined.ArrowForward,
            contentDescription = null,
            // Level with the middle of a cover, so it stays put when the group side grows
            modifier = Modifier.padding(top = MaterialTheme.padding.medium),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoxWithConstraints(Modifier.weight(1f)) {
            if (maxWidth < 520.dp || LocalDensity.current.fontScale >= 1.5f) {
                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(MaterialTheme.padding.small)) {
                    Row(Modifier.fillMaxWidth(), content = edition)
                    Row(Modifier.fillMaxWidth()) {
                        arrow()
                        destination()
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth()) {
                    edition()
                    arrow()
                    destination()
                }
            }
        }
        var menu by remember { mutableStateOf(false) }
        Box(Modifier.align(Alignment.Top)) {
            IconButton(onClick = { menu = true }, enabled = editable || regroup || (!running && onExternalTracking != null)) {
                Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(KMR.strings.link_group_management_member_actions, row.manga.title))
            }
            DropdownMenu(expanded = menu && !running, onDismissRequest = { menu = false }) {
                if (regroup) {
                    DropdownMenuItem(text = { Text(moveLabel) }, onClick = {
                        menu = false
                        onChangeGroup()
                    })
                    DropdownMenuItem(text = { Text(stringResource(KMR.strings.rated_manga_action_remove_from_group)) }, onClick = {
                        menu = false
                        onRemoveFromGroup()
                    })
                }
                if (onExternalTracking != null && !running) {
                    DropdownMenuItem(
                        text = { Text(androidStringResource(R.string.kmk_bulk_external_tracking)) },
                        onClick = {
                            menu = false
                            onExternalTracking(null)
                        },
                    )
                }
                // When the row shows Find group and Create a group inline, the menu doesn't repeat them.
                val inlineGroupActions = TrackLocallyBatchPolicy.showOtherVersionsInline(row)
                val canCreateGroup = row.existingGroup == null && TrackLocallyBatchPolicy.canFindOtherVersions(row, running)
                if (!inlineGroupActions && canCreateGroup) {
                    DropdownMenuItem(text = { Text(androidStringResource(R.string.kmk_bulk_tracking_create_group)) }, onClick = {
                        menu = false
                        onFindOtherVersions()
                    })
                } else if (!inlineGroupActions && editable && canChooseGroup && (!recoveryChoice || row.existingGroup == null)) {
                    DropdownMenuItem(text = { Text(stringResource(KMR.strings.track_locally_choose_group)) }, onClick = {
                        menu = false
                        onChooseGroup()
                    })
                }
                if (editable) {
                    val skipped = row.target == TrackLocallyTarget.Skip
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (skipped) {
                                    androidStringResource(R.string.kmk_bulk_tracking_include)
                                } else {
                                    stringResource(KMR.strings.track_locally_skip)
                                },
                            )
                        },
                        onClick = {
                            menu = false
                            if (skipped) onInclude() else onSkip()
                        },
                    )
                }
            }
        }
    }
}
// KMK <--

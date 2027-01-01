package eu.kanade.tachiyomi.ui.manga.track

import android.app.Application
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.RecordLocalTrackedChapterProgress
import eu.kanade.domain.track.interactor.RefreshTracks
import eu.kanade.domain.track.model.LocalTrackingActionPolicy
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.manga.components.LocalTrackChapterDialog
import eu.kanade.presentation.manga.components.LocalTrackDetailsDialog
import eu.kanade.presentation.manga.components.LocalTrackDetailsFocus
import eu.kanade.presentation.manga.components.LocalTrackStatusDialog
import eu.kanade.presentation.manga.components.LocalTrackingVersion
import eu.kanade.presentation.manga.components.LocalTrackingVersionsDialog
import eu.kanade.presentation.track.EarlierTrackingValuesDialog
import eu.kanade.presentation.track.TrackChapterSelector
import eu.kanade.presentation.track.TrackDateSelector
import eu.kanade.presentation.track.TrackInfoDialogHome
import eu.kanade.presentation.track.TrackScoreSelector
import eu.kanade.presentation.track.TrackStatusSelector
import eu.kanade.presentation.track.TrackerSearch
import eu.kanade.presentation.track.TrackingSyncDialog
import eu.kanade.presentation.track.toLocalTrackingDate
import eu.kanade.presentation.track.toTrackerDateMillis
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.DeletableTracker
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.TrackerRegistrationResult
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.MetadataSource
import eu.kanade.tachiyomi.source.rethrowIfFatal
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.setting.SettingsScreen
import eu.kanade.tachiyomi.util.lang.convertEpochMillisZone
import eu.kanade.tachiyomi.util.lang.toLocalDate
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import exh.metadata.metadata.base.TrackerIdMetadata
import exh.recs.links.GroupJoinResult
import exh.recs.links.GroupUndoNotice
import exh.recs.links.PendingGroupTracking
import exh.recs.links.rememberOpenTrackedMangaGroup
import exh.recs.links.saveChoice
import exh.recs.links.suppressAutomaticExactNameJoin
import exh.recs.links.toGroupUndoNotice
import exh.recs.matching.ConfirmedGroupLocalTrackingPropagator
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.CrossExtensionMatchMode
import exh.recs.matching.CrossExtensionMatchScreen
import exh.recs.matching.GroupTrackingMembershipCoordinator
import exh.source.MERGED_SOURCE_ID
import exh.source.getMainSource
import exh.util.EvaluationModeFormatter
import exh.util.TrackWriteField
import exh.util.recordSuccessfulTrackWrite
import exh.util.recordSuccessfulTrackerBinding
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.QuerySanitizer.sanitize
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.interactor.GetFlatMetadataById
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMergedReferencesById
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.DeleteTrack
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.EarlierTrackingValue
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.EarlierTrackingValueRepository
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.LabeledCheckbox
import tachiyomi.presentation.core.components.material.AlertDialogContent
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

internal suspend fun <T> runTrackerSearch(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: Throwable) {
    rethrowIfFatal(e)
    Result.failure(e)
}

internal class TrackerSearchRequestGate {
    class Request internal constructor(
        val generation: Long,
        val query: String,
    )

    private var generation = 0L
    private var current: Request? = null

    fun begin(query: String): Request? {
        if (current?.query == query) return null
        return Request(++generation, query).also { current = it }
    }

    fun isCurrent(request: Request): Boolean = current == request

    fun finish(request: Request) {
        if (isCurrent(request)) current = null
    }
}

// KMK v0.9.0
internal data class GroupNotice(
    val groupLabel: String,
    val entryId: String,
    val undoResult: GroupUndoNotice? = null,
    val pendingSetup: PendingGroupTracking? = null,
    val sharingComplete: Boolean = false,
    val membershipChanged: Boolean = false,
)

data class TrackInfoDialogHomeScreen(
    private val mangaId: Long,
    private val mangaTitle: String,
    private val sourceId: Long,
    private val refreshOnOpen: Boolean = true,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val screenModel = rememberScreenModel { Model(mangaId, sourceId, refreshOnOpen = refreshOnOpen) }

        val dateFormat = remember { UiPreferences.dateFormat(Injekt.get<UiPreferences>().dateFormat.get()) }
        val state by screenModel.state.collectAsState()
        val firstTracker by screenModel.firstTracker.collectAsState()

        val localTitle = state.localTitle
        val localRowTitle = when {
            localTitle == null -> null
            localTitle.sharedVersions > 1 -> pluralStringResource(
                KMR.plurals.local_tracking_shared_work_title,
                localTitle.sharedVersions,
                localTitle.title,
                localTitle.sharedVersions,
            )
            localTitle.sourceName != null -> stringResource(
                KMR.strings.local_tracking_source_title,
                localTitle.title,
                if (rememberEvaluationModeEnabled()) EvaluationModeFormatter.sourceLabel(sourceId) else localTitle.sourceName,
            )
            else -> localTitle.title
        }

        // SY -->
        Column(modifier = Modifier.animateContentSize()) {
            if (state.isLoading) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp)
                        .windowInsetsPadding(WindowInsets.systemBars),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Text(
                        stringResource(MR.strings.loading),
                        fontSize = 14.sp,
                    )
                }
            }
            // SY <--
            else {
                // KMK v0.9.0
                state.groupNotice?.let { notice ->
                    exh.recs.links.GroupAddedNotice(
                        notice.groupLabel,
                        notice.undoResult,
                        enabled = !state.isLocalTrackingActionInProgress && !state.showGroupSetupStatusDialog,
                        onUndo = screenModel::undoGroupAdd,
                        setupIncomplete = notice.pendingSetup != null,
                        membershipChanged = notice.membershipChanged,
                        onRetrySetup = { screenModel.retryGroupSetup() },
                    )
                }
                TrackInfoDialogHome(
                    entries = TrackerEntry.build(state.trackItems, state.localWork, firstTracker),
                    firstTrackerId = firstTracker,
                    onShowFirstChange = screenModel::showFirst,
                    dateFormat = dateFormat,
                    onStatusClick = {
                        navigator.push(
                            TrackStatusSelectorScreen(
                                track = it.track!!,
                                serviceId = it.tracker.id,
                            ),
                        )
                    },
                    onChapterClick = {
                        navigator.push(
                            TrackChapterSelectorScreen(
                                track = it.track!!,
                                serviceId = it.tracker.id,
                            ),
                        )
                    },
                    onScoreClick = {
                        navigator.push(
                            TrackScoreSelectorScreen(
                                track = it.track!!,
                                serviceId = it.tracker.id,
                            ),
                        )
                    },
                    onStartDateEdit = {
                        navigator.push(
                            TrackDateSelectorScreen(
                                track = it.track!!,
                                serviceId = it.tracker.id,
                                start = true,
                            ),
                        )
                    },
                    onEndDateEdit = {
                        navigator.push(
                            TrackDateSelectorScreen(
                                track = it.track!!,
                                serviceId = it.tracker.id,
                                start = false,
                            ),
                        )
                    },
                    onNewSearch = {
                        if (it.tracker is EnhancedTracker) {
                            screenModel.registerEnhancedTracking(it)
                        } else {
                            // SY -->
                            screenModel.newSearch(navigator, it, mangaTitle)
                            // SY <--
                        }
                    },
                    onOpenInBrowser = { openTrackerInBrowser(context, it) },
                    onRemoved = {
                        navigator.push(
                            TrackerRemoveScreen(
                                mangaId = mangaId,
                                track = it.track!!,
                                serviceId = it.tracker.id,
                            ),
                        )
                    },
                    onCopyLink = { context.copyTrackerLink(it) },
                    onTogglePrivate = screenModel::togglePrivate,
                    onLocalClick = screenModel::openLocalTracking,
                    onLocalRemoveClick = (screenModel::requestLocalTrackingRemoval).takeUnless {
                        state.isLocalTrackingActionInProgress || state.groupNotice?.pendingSetup != null
                    },
                    onLocalTitleClick = screenModel::openLocalVersions,
                    onLocalDetailsClick = screenModel::openLocalDetailsDialog,
                    onLocalChapterClick = screenModel::openLocalChapterDialog,
                    onLocalReconcileClick = screenModel::openLocalReconciliationDialog,
                    onEarlierValuesClick = screenModel::openEarlierValues,
                    showLocalOtherVersions = sourceId != LocalSource.ID,
                    onLocalOtherVersionsClick = {
                        state.localWork?.status?.let { status ->
                            (navigator.parent ?: navigator).push(
                                CrossExtensionMatchScreen.fromMode(
                                    mangaId,
                                    CrossExtensionMatchMode.LocalTracking(status),
                                ),
                            )
                        }
                    },
                    onLocalSettingsClick = {
                        navigator.push(SettingsScreen(SettingsScreen.Destination.Tracking))
                    },
                    localDateFormat = dateFormat,
                    localTitle = localRowTitle,
                    onMangaGroupClick = if (state.localWork != null && sourceId != LocalSource.ID) {
                        rememberOpenTrackedMangaGroup(mangaId, navigator.parent ?: navigator)
                    } else {
                        null
                    },
                )
            }
        }
        // KMK v0.8.21-fix2: Local's own dialog lives inside this sheet, entirely independent of the
        // external-tracker rows above -- opening/closing it never touches trackItems state.
        // KMK v0.9.0 -->
        state.groupPicker?.let { matches ->
            exh.recs.links.GroupPickerDialog(
                mangaTitle = mangaTitle,
                manga = state.groupPickerManga,
                sourceLabel = if (exh.util.rememberEvaluationModeEnabled()) {
                    exh.util.EvaluationModeFormatter.sourceLabel(sourceId)
                } else {
                    state.groupPickerSource
                },
                matches = matches,
                onAddToGroup = screenModel::addToGroup,
                onTrackOnItsOwn = screenModel::trackOnItsOwn,
                onFindOtherVersions = screenModel::findOtherVersionsFromPicker,
                onDismiss = screenModel::dismissGroupPicker,
                // KMK: Same navigator as the sheet's own Tracking settings link, so Back returns to this sheet
                onOpenSettings = {
                    navigator.push(
                        exh.recs.settings.RecommendationDiagnosticsSettingsScreen(
                            anchor = "confirmed_tracked_version_local_tracking_propagation",
                        ),
                    )
                },
                onReviewGroups = {
                    screenModel.dismissGroupPicker()
                    (navigator.parent ?: navigator).push(exh.recs.links.SameNameGroupsScreen(matches.exact.map { it.groupId }))
                },
            )
        }
        if (state.showUnavailableGroupDialog && !state.isLocalTrackingActionInProgress) {
            AlertDialog(
                onDismissRequest = screenModel::dismissGroupPicker,
                title = { Text(stringResource(KMR.strings.track_locally)) },
                text = { Text(stringResource(KMR.strings.track_locally_group_unavailable)) },
                confirmButton = {
                    TextButton(onClick = screenModel::trackOnItsOwn) {
                        Text(stringResource(KMR.strings.group_picker_on_its_own))
                    }
                },
                dismissButton = {
                    TextButton(onClick = screenModel::dismissGroupPicker) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }
        androidx.compose.runtime.LaunchedEffect(state.openOtherVersions) {
            state.openOtherVersions?.let { status ->
                screenModel.otherVersionsOpened()
                (navigator.parent ?: navigator).push(CrossExtensionMatchScreen.fromMode(mangaId, CrossExtensionMatchMode.LocalTracking(status)))
            }
        }
        // KMK <--
        if (state.showGroupSetupStatusDialog && !state.isLocalTrackingActionInProgress) {
            LocalTrackStatusDialog(
                currentStatus = null,
                onStatusSelected = { screenModel.retryGroupSetup(it) },
                onRemove = {},
                onDismissRequest = screenModel::dismissLocalStatusDialog,
            )
        } else if (state.showLocalStatusDialog) {
            LocalTrackStatusDialog(
                currentStatus = state.localWork?.status.takeUnless { state.choosingStandaloneStatus },
                onStatusSelected = screenModel::setLocalTrackingStatus,
                onRemove = screenModel::requestLocalTrackingRemoval,
                onDismissRequest = screenModel::dismissLocalStatusDialog,
            )
        }
        if (state.localRemovalWorkId != null) {
            LocalTrackingRemovalDialog(
                inProgress = state.isLocalTrackingActionInProgress,
                onConfirm = screenModel::removeLocalTracking,
                onDismiss = screenModel::dismissLocalTrackingRemoval,
            )
        }
        if (state.showLocalDetailsDialog && state.localWork != null) {
            LocalTrackDetailsDialog(
                work = state.localWork!!,
                dateFormat = dateFormat,
                focus = state.localDetailsFocus,
                onSave = screenModel::saveLocalDetails,
                onDismissRequest = screenModel::dismissLocalDetailsDialog,
            )
        }
        if (state.showLocalChapterDialog && state.localWork != null) {
            LocalTrackChapterDialog(
                currentChapter = state.localWork!!.lastChapterNumber,
                onSave = screenModel::saveLocalChapterProgress,
                onDismissRequest = screenModel::dismissLocalChapterDialog,
            )
        }
        if (state.showLocalVersionsDialog) {
            LocalTrackingVersionsDialog(
                versions = state.localVersions,
                workTitle = localTitle?.alternateWorkTitle,
                onVersionClick = { versionId ->
                    screenModel.dismissLocalVersionsDialog()
                    // KMK v0.8.24: open the version as a normal page in the app's navigator. Pushed into this sheet's own
                    // navigator it rendered inside the 460 dp sheet dialog with cramped, hard-to-read text.
                    (navigator.parent ?: navigator).push(MangaScreen(versionId, true))
                },
                onProgressSharingChange = screenModel::setLocalVersionProgressSharing,
                onDismissRequest = screenModel::dismissLocalVersionsDialog,
            )
        }
        if (state.showLocalReconciliationDialog && state.localWork != null) {
            TrackingSyncDialog(
                work = state.localWork!!,
                entries = state.trackItems,
                dateFormat = dateFormat,
                choices = state.syncChoices,
                failed = state.syncFailed,
                inProgress = state.isLocalTrackingActionInProgress,
                onChoose = screenModel::chooseSyncValue,
                skipped = state.syncSkipped,
                onSkip = screenModel::skipSyncField,
                onUpdate = screenModel::syncWithTrackers,
                onDismissRequest = screenModel::dismissLocalReconciliationDialog,
            )
        }
        if (state.showEarlierValues) {
            EarlierTrackingValuesDialog(
                values = state.earlierValues?.let { EarlierTrackingValuePolicy.restorable(it, state.localWork, state.trackItems) },
                entries = state.trackItems,
                dateFormat = dateFormat,
                inProgress = state.isLocalTrackingActionInProgress,
                onRestore = screenModel::restoreEarlierValue,
                onDismissRequest = screenModel::dismissEarlierValues,
            )
        }
    }

    /**
     * Opens registered tracker url in browser
     */
    private fun openTrackerInBrowser(context: Context, trackItem: TrackItem) {
        val url = trackItem.track?.remoteUrl ?: return
        if (url.isNotBlank()) {
            context.openInBrowser(url)
        }
    }

    private fun Context.copyTrackerLink(trackItem: TrackItem) {
        val url = trackItem.track?.remoteUrl ?: return
        if (url.isNotBlank()) {
            copyToClipboard(url, url)
        }
    }

    internal class Model(
        private val mangaId: Long,
        private val sourceId: Long,
        private val getTracks: GetTracks = Injekt.get(),
        // SY -->
        private val trackerManager: TrackerManager = Injekt.get(),
        private val trackPreferences: TrackPreferences = Injekt.get(),
        // SY <--
        // KMK -->
        private val sourceManager: SourceManager = Injekt.get(),
        // KMK v0.8.21-fix2: Local now lives in this same screen model instead of MangaScreenModel --
        // see TrackerEntry's doc for why it is a peer entry here rather than a separate manga-detail
        // action.
        private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
        private val getHistory: GetHistory = Injekt.get(),
        private val getChapter: GetChapter = Injekt.get(),
        private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
        private val sourcePreferences: SourcePreferences = Injekt.get(),
        private val confirmedMangaGroupTargets: ConfirmedMangaGroupTargets = Injekt.get(),
        private val confirmedGroupLocalTrackingPropagator: ConfirmedGroupLocalTrackingPropagator =
            ConfirmedGroupLocalTrackingPropagator(localTrackerRepository),
        private val recordLocalTrackedChapterProgress: RecordLocalTrackedChapterProgress = Injekt.get(),
        // KMK v0.9.0
        private val startLocalTracking: StartLocalTracking = StartLocalTracking(),
        private val groupMatchFinder: Lazy<exh.recs.links.GroupMatchFinder> = lazy { exh.recs.links.GroupMatchFinder() },
        private val groupJoinAction: Lazy<exh.recs.links.GroupJoinAction> = lazy { exh.recs.links.GroupJoinAction() },
        private val application: Application = Injekt.get(),
        private val getMangaById: GetManga = Injekt.get(),
        private val refreshTracks: Lazy<RefreshTracks> = lazy { Injekt.get() },
        private val refreshOnOpen: Boolean = true,
        private val earlierTrackingValues: Lazy<EarlierTrackingValueRepository> = lazy { Injekt.get() },
        // KMK <--
    ) : StateScreenModel<Model.State>(State()) {
        // KMK -->
        private val getFlatMetadataById: GetFlatMetadataById by injectLazy()
        private val getMergedReferencesById: GetMergedReferencesById by injectLazy()
        // KMK <--

        init {
            if (refreshOnOpen) {
                screenModelScope.launch { refreshTrackers() }
            }

            screenModelScope.launch {
                getTracks.subscribe(mangaId)
                    .catch { logcat(LogPriority.ERROR) { "Tracker list loading failed" } }
                    .distinctUntilChanged()
                    .map { it.toLocalTrackItems(mangaId, sourceId, trackerManager, sourceManager) }
                    .collectLatest { trackItems -> mutableState.update { it.copy(trackItems = trackItems) } }
            }

            // KMK v0.8.21-fix2 -->
            screenModelScope.launch {
                val manga = getMangaById.await(mangaId) ?: return@launch
                combine(
                    localTrackerRepository.observeWorkIdBySourceUrl(manga.source, manga.url),
                    localTrackerRepository.getAllWorksAsFlow(),
                ) { workId, works ->
                    val work = resolveLocalWork(manga, works, workId)
                    work to work?.let { resolveLocalTitle(manga, it) }
                }
                    .distinctUntilChanged()
                    .collectLatest { (work, title) ->
                        mutableState.update { it.copy(localWork = work, localTitle = title) }
                    }
            }
            // KMK <--
        }

        // KMK v0.8.21-fix2 -->
        private suspend fun resolveLocalWork(
            manga: Manga,
            works: List<LocalTrackedWork>? = null,
            exactWorkId: String? = null,
        ): LocalTrackedWork? {
            val exactWork = (exactWorkId ?: localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url))
                ?.let { id -> works?.firstOrNull { it.id == id } ?: localTrackerRepository.getWork(id) }
            if (exactWork != null || manga.source == LocalSource.ID) return exactWork
            if (!sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()) return null
            if (localTrackerRepository.isLocalTrackingExcluded(manga.source, manga.url)) return null
            val candidateIds = confirmedMangaGroupTargets.await(manga)
                .filterNot { it.source == LocalSource.ID }
                .mapNotNull { target -> localTrackerRepository.getWorkIdBySourceUrl(target.source, target.url) }
                .distinct()
            return candidateIds
                .mapNotNull { id -> works?.firstOrNull { it.id == id } ?: localTrackerRepository.getWork(id) }
                .minWithOrNull(compareBy<LocalTrackedWork> { it.createdAt }.thenBy { it.id })
        }

        private suspend fun refreshLocalTrackedWork() {
            val manga = getMangaById.await(mangaId) ?: return
            val work = resolveLocalWork(manga)
            val title = work?.let { resolveLocalTitle(manga, it) }
            mutableState.update { it.copy(localWork = work, localTitle = title) }
        }

        private suspend fun resolveLocalTitle(manga: Manga, work: LocalTrackedWork): LocalTrackingTitle {
            val sources = try {
                localTrackerRepository.getSources(work.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "Local tracking title scope load failed: ${e.message}" }
                return LocalTrackingTitle(work.title)
            }
            return localTrackingTitle(work.title, manga.title, manga.source, manga.url, sources) {
                sourceManager.getOrStub(manga.source).name
            }
        }

        internal val firstTracker = trackPreferences.firstShownTracker().stateIn(screenModelScope)

        fun showFirst(item: TrackItem, first: Boolean) {
            trackPreferences.firstShownTracker().set(if (first) item.tracker.id else 0L)
        }

        fun openLocalStatusDialog() {
            mutableState.update { it.copy(showLocalStatusDialog = true) }
        }

        /** Creates local tracking from reading facts; later taps remain explicit status edits. */
        fun openLocalTracking() {
            if (state.value.isLocalTrackingActionInProgress) return
            if (state.value.groupNotice?.pendingSetup != null) {
                retryGroupSetup()
                return
            }
            screenModelScope.launch {
                try {
                    val manga = getMangaById.await(mangaId) ?: return@launch
                    if (state.value.localWork != null) {
                        openLocalStatusDialog()
                        return@launch
                    }
                    // KMK v0.9.0: a manga that is not in a group yet is first offered the groups with its name or a close one;
                    // with none, it is tracked on its own straight away
                    val matches = try {
                        groupMatchFinder.value.find(manga)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN, e) { "KMK tracking: could not look for groups" }
                        null
                    }
                    if (matches != null && matches.hasSuggestions) {
                        mutableState.update {
                            it.copy(groupPicker = matches, groupPickerManga = manga, groupPickerSource = sourceManager.get(manga.source)?.name)
                        }
                        return@launch
                    }
                    beginLocalTracking()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR) { "Local tracking status inference failed" }
                    withUIContext {
                        application.toast(application.stringResource(MR.strings.unknown_error))
                    }
                }
            }
        }

        // KMK v0.9.0 -->
        /** Track locally as it always worked: the status from what was read, or the status dialog when that is turned off. */
        private suspend fun beginLocalTracking() {
            val manga = getMangaById.await(mangaId) ?: return
            if (!sourcePreferences.automaticLocalTrackingStatusInferenceEnabled().get()) {
                openLocalStatusDialog()
                return
            }
            setLocalTrackingStatus(startLocalTracking.inferStatus(manga))
        }

        fun dismissGroupPicker() {
            mutableState.update { it.copy(groupPicker = null, groupPickerManga = null, showUnavailableGroupDialog = false) }
        }

        fun trackOnItsOwn() {
            dismissGroupPicker()
            if (!sourcePreferences.automaticLocalTrackingStatusInferenceEnabled().get()) {
                mutableState.update { it.copy(showLocalStatusDialog = true, choosingStandaloneStatus = true) }
                return
            }
            screenModelScope.launch {
                val manga = getMangaById.await(mangaId) ?: return@launch
                if (groupJoinAction.value.keepOnItsOwn(manga, sourcePreferences)) {
                    beginLocalTracking()
                } else {
                    withUIContext { application.toast(application.stringResource(MR.strings.unknown_error)) }
                }
            }
        }

        /** Adds the manga to [choice] and gives it the group's tracking; starts tracking when the group is not tracked yet. */
        fun addToGroup(choice: exh.recs.links.GroupChoice) {
            val current = state.value
            if (current.isLocalTrackingActionInProgress || current.groupNotice?.pendingSetup != null) return
            val shown = current.groupPicker
            dismissGroupPicker()
            runLocalTrackingAction {
                val manga = getMangaById.await(mangaId) ?: return@runLocalTrackingAction
                val join = groupJoinAction.value.saveChoice(manga, choice)
                if (join == GroupJoinResult.Unavailable) {
                    recoverUnavailableGroupChoice(manga)
                    return@runLocalTrackingAction
                }
                if (join == GroupJoinResult.Rejected) {
                    // refused (most often a title the user marked Not the same manga): show the picker again with the reason
                    if (shown != null) {
                        mutableState.update {
                            it.copy(groupPicker = exh.recs.links.GroupMatches.markRejected(shown, choice.groupId), groupPickerManga = manga)
                        }
                    }
                    return@runLocalTrackingAction
                }
                val saved = join as GroupJoinResult.Saved
                val notice = GroupNotice(choice.label, saved.entryId, pendingSetup = PendingGroupTracking(saved, null))
                mutableState.update { it.copy(groupNotice = notice) }
                finishGroupSetup(manga, notice)
            }
        }

        private suspend fun recoverUnavailableGroupChoice(manga: Manga) {
            val session = groupMatchFinder.value.session()
            val fresh = session?.find(manga)?.takeIf { it.hasSuggestions }
            mutableState.update {
                it.copy(
                    groupPicker = fresh,
                    groupPickerManga = manga.takeIf { fresh != null },
                    showUnavailableGroupDialog = fresh == null && session?.groupOf(manga) == null,
                )
            }
        }

        fun retryGroupSetup(status: LocalTrackedWorkStatus? = null) {
            val current = state.value
            val notice = current.groupNotice ?: return
            val pending = notice.pendingSetup ?: return
            if (current.showGroupSetupStatusDialog != (status != null)) return
            runLocalTrackingAction {
                val retry = if (status == null) notice else notice.copy(pendingSetup = pending.copy(status = status))
                mutableState.update { it.copy(groupNotice = retry, showGroupSetupStatusDialog = false) }
                finishGroupSetup(getMangaById.await(mangaId), retry)
            }
        }

        private suspend fun finishGroupSetup(manga: Manga?, notice: GroupNotice) {
            val pending = requireNotNull(notice.pendingSetup)
            val action = groupJoinAction.value
            fun membershipChanged() {
                mutableState.update { it.copy(groupNotice = notice.copy(pendingSetup = null, membershipChanged = true)) }
            }

            if (manga == null || manga.source != pending.saved.link.source || manga.url != pending.saved.link.url) {
                membershipChanged()
                return
            }

            var current = notice
            try {
                val isCurrent: suspend () -> Boolean = { action.isCurrentLocked(pending.saved) }
                if (!current.sharingComplete) {
                    pending.localSetup.newLinks.watch(manga, localTrackerRepository, sourcePreferences)
                    when (val joined = action.resume(pending.saved, forLocalTracking = true)) {
                        GroupJoinResult.Unavailable, GroupJoinResult.Rejected -> {
                            membershipChanged()
                            return
                        }
                        is GroupJoinResult.Added -> if (!joined.sharingComplete) return
                        is GroupJoinResult.Saved -> error("Setup must use the saved membership")
                    }
                    // Sharing can attach an existing work. Only check this before starting local setup,
                    // since a partial setup can also leave a work attached.
                    val alreadyTracked = GroupTrackingMembershipCoordinator.withMembershipLock {
                        if (!isCurrent()) return@withMembershipLock null
                        localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url) != null
                    }
                    when (alreadyTracked) {
                        null -> {
                            membershipChanged()
                            return
                        }
                        true -> {
                            startLocalTracking.publishNewLinks(pending.localSetup)
                            mutableState.update { it.copy(groupNotice = current.copy(pendingSetup = null)) }
                            return
                        }
                        false -> Unit
                    }
                    current = current.copy(sharingComplete = true)
                    mutableState.update { it.copy(groupNotice = current) }
                }

                var result = startLocalTracking.completeBatchSetup(manga, pending.status, pending.localSetup, isCurrent)
                if (result == StartLocalTracking.BatchSetupResult.NEEDS_STATUS &&
                    sourcePreferences.automaticLocalTrackingStatusInferenceEnabled().get()
                ) {
                    val status = startLocalTracking.inferStatus(manga)
                    current = current.copy(pendingSetup = pending.copy(status = status))
                    mutableState.update { it.copy(groupNotice = current) }
                    result = startLocalTracking.completeBatchSetup(manga, status, pending.localSetup, isCurrent)
                }
                when (result) {
                    StartLocalTracking.BatchSetupResult.COMPLETE ->
                        mutableState.update { it.copy(groupNotice = current.copy(pendingSetup = null)) }
                    StartLocalTracking.BatchSetupResult.MEMBERSHIP_CHANGED -> membershipChanged()
                    StartLocalTracking.BatchSetupResult.NEEDS_STATUS ->
                        mutableState.update { it.copy(showGroupSetupStatusDialog = true) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                logcat(LogPriority.WARN) { "Group tracking setup incomplete" }
            }
        }

        fun undoGroupAdd() {
            val current = state.value
            val notice = current.groupNotice ?: return
            if (current.showGroupSetupStatusDialog) return
            if (notice.undoResult != null && notice.undoResult != GroupUndoNotice.PENDING) return
            runLocalTrackingAction {
                val outcome = groupJoinAction.value.undo(notice.entryId) { keys ->
                    sourcePreferences.suppressAutomaticExactNameJoin(keys)
                }
                val result = outcome.result.toGroupUndoNotice(notice.undoResult == GroupUndoNotice.PENDING)
                mutableState.update {
                    if (it.groupNotice?.entryId != notice.entryId) {
                        it
                    } else {
                        it.copy(
                            groupNotice = if (result == GroupUndoNotice.RESTORED) {
                                null
                            } else {
                                notice.copy(
                                    undoResult = result,
                                    pendingSetup = null,
                                )
                            },
                        )
                    }
                }
            }
        }

        /** Find other versions from the picker: Track other versions with the status the manga would start with. */
        fun findOtherVersionsFromPicker() {
            dismissGroupPicker()
            if (!sourcePreferences.automaticLocalTrackingStatusInferenceEnabled().get()) {
                mutableState.update { it.copy(showLocalStatusDialog = true, choosingOtherVersionsStatus = true) }
                return
            }
            screenModelScope.launch {
                val manga = getMangaById.await(mangaId) ?: return@launch
                val status = startLocalTracking.inferStatus(manga)
                mutableState.update { it.copy(openOtherVersions = status) }
            }
        }

        fun otherVersionsOpened() {
            mutableState.update { it.copy(openOtherVersions = null) }
        }
        // KMK <--

        fun dismissLocalStatusDialog() {
            mutableState.update {
                it.copy(
                    showLocalStatusDialog = false,
                    showGroupSetupStatusDialog = false,
                    choosingOtherVersionsStatus = false,
                    choosingStandaloneStatus = false,
                )
            }
        }

        fun openLocalDetailsDialog(focus: LocalTrackDetailsFocus) {
            if (state.value.localWork != null) {
                mutableState.update { it.copy(showLocalDetailsDialog = true, localDetailsFocus = focus) }
            }
        }

        fun openLocalVersions() {
            val work = state.value.localWork ?: return
            mutableState.update { it.copy(showLocalVersionsDialog = true, localVersions = null) }
            screenModelScope.launch {
                try {
                    val versions = localTrackerRepository.getSources(work.id)
                        .confirmedTrackingSources()
                        .map { source ->
                            val manga = getMangaById.await(source.url, source.source)
                            LocalTrackingVersion(
                                title = manga?.title ?: source.title,
                                sourceName = sourceManager.getOrStub(source.source).name,
                                mangaId = manga?.id,
                                source = source.source,
                                url = source.url,
                                sharesReadingProgress = !source.inheritanceOptedOut,
                                manga = manga,
                            )
                        }
                    // The dialog may have been dismissed or its work replaced while a source is
                    // resolving. Publishing only the result of the still-current request avoids
                    // stale linked-version state leaking into a later refresh/navigation pass.
                    if (state.value.localWork?.id == work.id && state.value.showLocalVersionsDialog) {
                        mutableState.update { it.copy(localVersions = versions) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.WARN) { "Local tracking versions load failed: ${e.message}" }
                    if (state.value.localWork?.id == work.id && state.value.showLocalVersionsDialog) {
                        mutableState.update { it.copy(localVersions = null, showLocalVersionsDialog = false) }
                    }
                }
            }
        }

        fun dismissLocalVersionsDialog() {
            mutableState.update { it.copy(showLocalVersionsDialog = false) }
        }

        fun setLocalVersionProgressSharing(version: LocalTrackingVersion, enabled: Boolean) {
            runLocalTrackingAction {
                val work = state.value.localWork ?: return@runLocalTrackingAction
                localTrackerRepository.setInheritanceOptedOut(
                    workId = work.id,
                    source = version.source,
                    url = version.url,
                    optedOut = !enabled,
                    updatedAt = System.currentTimeMillis(),
                )
                mutableState.update { current ->
                    current.copy(
                        localVersions = current.localVersions?.map { item ->
                            if (item.source == version.source && item.url == version.url) {
                                item.copy(sharesReadingProgress = enabled)
                            } else {
                                item
                            }
                        },
                    )
                }
            }
        }

        fun openLocalChapterDialog() {
            if (state.value.localWork != null) mutableState.update { it.copy(showLocalChapterDialog = true) }
        }

        fun dismissLocalChapterDialog() {
            mutableState.update { it.copy(showLocalChapterDialog = false) }
        }

        fun saveLocalChapterProgress(chapterNumber: Double?) {
            mutableState.update { it.copy(showLocalChapterDialog = false) }
            runLocalTrackingAction {
                val manga = getMangaById.await(mangaId) ?: return@runLocalTrackingAction
                val work = resolveLocalWork(manga) ?: return@runLocalTrackingAction
                val now = System.currentTimeMillis()
                val matchingChapter = chapterNumber?.let { number ->
                    getChaptersByMangaId.await(manga.id)
                        .filter { it.isRecognizedNumber && it.chapterNumber == number }
                        .singleOrNull()
                }
                if (localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url) == null) {
                    localTrackerRepository.upsertSource(
                        LocalTrackedWorkSource(
                            workId = work.id,
                            source = manga.source,
                            url = manga.url,
                            title = manga.title,
                            confidence = 100,
                            confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                            createdAt = work.createdAt,
                            updatedAt = now,
                        ),
                    )
                }
                localTrackerRepository.getSources(work.id).forEach { source ->
                    localTrackerRepository.deleteSourceProgress(work.id, source.source, source.url)
                }
                matchingChapter?.let { chapter ->
                    localTrackerRepository.upsertSourceProgress(
                        LocalTrackedWorkSourceProgress(
                            workId = work.id,
                            source = manga.source,
                            url = manga.url,
                            chapterNumber = chapter.chapterNumber,
                            chapterUrl = chapter.url,
                            chapterLabel = chapter.name,
                            progressAt = now,
                            updatedAt = now,
                        ),
                    )
                }
                val completed = manga.status == SManga.COMPLETED.toLong() && matchingChapter != null &&
                    matchingChapter.chapterNumber >= getChaptersByMangaId.await(manga.id)
                        .filter { it.isRecognizedNumber }
                        .maxOfOrNull { it.chapterNumber } ?: Double.POSITIVE_INFINITY
                val nextStatus = LocalTrackingManualProgressPolicy.resolveStatus(
                    existingStatus = work.status,
                    chapterNumber = chapterNumber,
                    completedAtFinalChapter = completed,
                )
                val updated = work.copy(
                    status = nextStatus,
                    lastChapterSource = chapterNumber?.let { manga.source },
                    lastChapterNumber = chapterNumber,
                    lastChapterUrl = matchingChapter?.url,
                    lastChapterLabel = LocalTrackingManualProgressPolicy.chapterLabel(chapterNumber, matchingChapter?.name),
                    lastProgressAt = chapterNumber?.let { now },
                    startDate = LocalTrackingActionPolicy.startDateForStatus(nextStatus, now, work),
                    finishDate = work.finishDate.takeIf { nextStatus == LocalTrackedWorkStatus.COMPLETED }
                        ?: now.takeIf { nextStatus == LocalTrackedWorkStatus.COMPLETED },
                    updatedAt = now,
                )
                localTrackerRepository.upsertWork(updated)
                sendLocalEdit(work, updated)
            }
        }

        fun dismissLocalDetailsDialog() {
            mutableState.update { it.copy(showLocalDetailsDialog = false) }
        }

        fun openLocalReconciliationDialog() {
            if (state.value.localWork != null && state.value.trackItems.any { it.track != null }) {
                mutableState.update {
                    it.copy(
                        showLocalReconciliationDialog = true,
                        syncChoices = emptyMap(),
                        syncSkipped = emptySet(),
                        syncFailed = emptySet(),
                        syncSignIns = it.signIns(),
                    )
                }
                screenModelScope.launch {
                    val work = state.value.localWork ?: return@launch
                    val cleared = try {
                        TrackingSyncPolicy.clearedHere(work, earlierTrackingValues.value.getForManga(mangaId, work.id))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        logcat(LogPriority.WARN) { "Could not check which details were cleared" }
                        return@launch
                    }
                    mutableState.update { it.copy(syncSkipped = it.syncSkipped + cleared) }
                }
            }
        }

        fun dismissLocalReconciliationDialog() {
            mutableState.update { it.copy(showLocalReconciliationDialog = false) }
        }

        fun chooseSyncValue(field: TrackWriteField, value: TrackingSyncPolicy.Value?) {
            mutableState.update { it.copy(syncChoices = if (value == null) it.syncChoices - field else it.syncChoices + (field to value)) }
        }

        fun skipSyncField(field: TrackWriteField, skip: Boolean) {
            mutableState.update { it.copy(syncSkipped = if (skip) it.syncSkipped + field else it.syncSkipped - field) }
        }

        /** Writes what the sync dialog shows. What couldn't be written stays there, still chosen, to try again. */
        fun syncWithTrackers() {
            val shown = state.value
            val work = shown.localWork ?: return
            val differences = TrackingSyncPolicy.differences(work, shown.trackItems)
            val plan = TrackingSyncPolicy.plan(work, shown.trackItems, differences, shown.syncChoices, shown.syncSkipped)
            if (plan.isEmpty || plan.datesReversed) return
            runLocalTrackingAction {
                // Changed since it was shown, so the dialog shows the new differences instead
                if (localTrackerRepository.getWork(work.id) != work) return@runLocalTrackingAction
                // Chosen while looking at another account
                val signIns = shown.signIns()
                if (signIns != shown.syncSignIns) {
                    refreshTrackers()
                    mutableState.update { it.copy(syncSignIns = signIns, syncChoices = emptyMap()) }
                    return@runLocalTrackingAction
                }
                if (plan.changesLocal) localTrackerRepository.upsertWork(plan.local.copy(updatedAt = System.currentTimeMillis()))
                val outbound = TrackingSyncPolicy.outbound(work, differences, shown.syncChoices)
                val failed = plan.trackers.filter { (id, fields) ->
                    val item = shown.trackItems.first { it.tracker.id == id }
                    sendFields(item, outbound, item.track!!, fields, confirmed = true).isNotEmpty()
                }.keys
                if (failed.isNotEmpty()) refreshTrackers()
                mutableState.update { it.copy(syncFailed = failed, showLocalReconciliationDialog = failed.isNotEmpty()) }
                if (failed.isEmpty()) withUIContext { application.toast(KMR.strings.tracking_sync_done) }
            }
        }

        fun openEarlierValues() {
            mutableState.update { it.copy(showEarlierValues = true, earlierValues = null) }
            screenModelScope.launch { loadEarlierValues() }
        }

        fun dismissEarlierValues() {
            mutableState.update { it.copy(showEarlierValues = false) }
        }

        private suspend fun loadEarlierValues() {
            val values = try {
                earlierTrackingValues.value.getForManga(mangaId, state.value.localWork?.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                logcat(LogPriority.ERROR) { "Could not load the earlier tracking values" }
                withUIContext { application.toast(MR.strings.unknown_error) }
                dismissEarlierValues()
                return
            }
            mutableState.update { it.copy(earlierValues = values) }
        }

        /** Puts a replaced value back. The value it replaces joins the list, so this can be undone the same way. */
        fun restoreEarlierValue(earlier: EarlierTrackingValue) {
            runLocalTrackingAction {
                val restored = if (earlier.trackerId == null) restoreLocalValue(earlier) else restoreTrackerValue(earlier)
                if (restored) {
                    refreshLocalTrackedWork()
                    withUIContext { application.toast(KMR.strings.earlier_values_restored) }
                }
                loadEarlierValues()
            }
        }

        private suspend fun restoreLocalValue(earlier: EarlierTrackingValue): Boolean {
            val work = state.value.localWork?.let { localTrackerRepository.getWork(it.id) } ?: return false
            val updated = EarlierTrackingValuePolicy.restored(work, earlier)?.copy(updatedAt = System.currentTimeMillis()) ?: return false
            val start = updated.startDate
            val finish = updated.finishDate
            if (start != null && finish != null && start > finish) {
                withUIContext { application.toast(KMR.strings.local_tracking_date_order_error) }
                return false
            }
            localTrackerRepository.upsertWork(updated)
            sendLocalEdit(work, updated)
            return true
        }

        private suspend fun restoreTrackerValue(earlier: EarlierTrackingValue): Boolean {
            val item = state.value.trackItems.firstOrNull { it.tracker.id == earlier.trackerId } ?: return false
            val track = item.track?.takeIf { it.remoteId == earlier.remoteId } ?: return false
            val tracker = item.tracker
            val signIn = tracker.signInRevision
            val field = EarlierTrackingValuePolicy.writeField(earlier.field)
            return withTrackedWrite(
                tracker = tracker,
                track = track,
                field = field,
                sourcePreferences = sourcePreferences,
                previousStatus = track.status.takeIf { field == TrackWriteField.STATUS },
                previousScore = if (field == TrackWriteField.SCORE) tracker.displayScore(track) else null,
                previousChapterProgress = track.lastChapterRead.toInt().takeIf { field == TrackWriteField.CHAPTER_PROGRESS },
                previousStartDate = track.startDate.takeIf { field == TrackWriteField.START_DATE },
                previousFinishDate = track.finishDate.takeIf { field == TrackWriteField.FINISH_DATE },
            ) {
                val target = refreshForWrite(tracker, track, signIn)
                val current = checkNotNull(target.toDomainTrack(idRequired = false))
                // Different service statuses can map to the same local status.
                if (field == TrackWriteField.STATUS) check(track.status == current.status)
                check(TrackingSyncPolicy.trackerValue(field, item) == TrackingSyncPolicy.trackerValue(field, item.copy(track = current)))
                if (field == TrackWriteField.START_DATE) check(!target.start_date_partial)
                if (field == TrackWriteField.FINISH_DATE) check(!target.finish_date_partial)
                when (earlier.field) {
                    EarlierTrackingValue.Field.STATUS -> tracker.setRemoteStatusOnly(target, earlier.value.toDouble().toLong())
                    EarlierTrackingValue.Field.CHAPTER -> tracker.setRemoteLastChapterRead(target, earlier.value.toDouble().toInt())
                    EarlierTrackingValue.Field.SCORE ->
                        tracker.setRemoteScore(target, checkNotNull(EarlierTrackingValuePolicy.scoreOption(item, earlier.value.toDouble())))
                    EarlierTrackingValue.Field.START_DATE -> tracker.setRemoteStartDate(target, earlier.value.toLong())
                    EarlierTrackingValue.Field.FINISH_DATE -> tracker.setRemoteFinishDate(target, earlier.value.toLong())
                }
            }
        }

        private suspend fun sendLocalEdit(before: LocalTrackedWork, after: LocalTrackedWork) {
            if (!trackPreferences.sendLocalEditsToTrackers().get() || before.id != after.id) return
            val changes = changedLocalMetadata(before, after)
            if (changes.isEmpty()) return
            val links = getTracks.await(mangaId)
            for (item in state.value.trackItems) {
                if (!trackPreferences.sendLocalEditsToTrackers().get()) return
                val link = item.track ?: continue
                if (!item.tracker.isLoggedIn || item.tracker is EnhancedTracker) continue
                val current = links.singleOrNull { it.matchesTrackerLink(link) } ?: continue
                sendFields(item, after, current, changes)
            }
        }

        private suspend fun sendFields(
            item: TrackItem,
            work: LocalTrackedWork,
            external: Track,
            changes: Set<TrackWriteField>,
            confirmed: Boolean = false,
        ): Set<TrackWriteField> {
            val tracker = item.tracker
            val signIn = tracker.signInRevision

            suspend fun remoteForWrite(): eu.kanade.tachiyomi.data.database.models.Track {
                if (!confirmed) check(trackPreferences.sendLocalEditsToTrackers().get())
                val refreshed = refreshForWrite(tracker, external, signIn, needsLibraryId = !confirmed)
                if (!confirmed) check(trackPreferences.sendLocalEditsToTrackers().get())
                return refreshed
            }

            // The reader agreed to replace what was shown, not something newer
            if (confirmed) {
                val unchanged = try {
                    val current = checkNotNull(remoteForWrite().toDomainTrack(idRequired = false))
                    changes.all {
                        if (it == TrackWriteField.STATUS) {
                            external.status == current.status
                        } else {
                            TrackingSyncPolicy.trackerValue(it, item) == TrackingSyncPolicy.trackerValue(it, item.copy(track = current))
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (!unchanged) return changes
            }

            val outboundChapter = LocalTrackingReconciliationPolicy.exportChapter(work.lastChapterNumber)
            val outboundScore = LocalTrackingReconciliationPolicy.exportScore(tracker, work.score)
            val applicableFields = buildSet {
                LocalTrackingReconciliationPolicy.externalStatus(tracker, work.status)?.let { add(TrackWriteField.STATUS) }
                outboundChapter?.let { add(TrackWriteField.CHAPTER_PROGRESS) }
                outboundScore?.let { add(TrackWriteField.SCORE) }
                if (tracker.supportsReadingDates) {
                    // Dates left blank here never clear the tracker's dates.
                    work.startDate?.let { add(TrackWriteField.START_DATE) }
                    work.finishDate?.let { add(TrackWriteField.FINISH_DATE) }
                }
            }
            val fieldsToAttempt = changes.intersect(applicableFields)
            var attemptedFields = 0
            val failedFields = mutableSetOf<TrackWriteField>()
            LocalTrackingReconciliationPolicy.externalStatus(tracker, work.status)
                ?.takeIf { TrackWriteField.STATUS in fieldsToAttempt }
                ?.let { status ->
                    attemptedFields++
                    if (!withTrackedWrite(
                            tracker = tracker,
                            track = external,
                            field = TrackWriteField.STATUS,
                            sourcePreferences = sourcePreferences,
                            previousStatus = external.status,
                        ) {
                            val target = remoteForWrite()
                            tracker.setRemoteStatusOnly(target, status)
                        }
                    ) {
                        failedFields += TrackWriteField.STATUS
                    }
                }
            outboundChapter?.takeIf { TrackWriteField.CHAPTER_PROGRESS in fieldsToAttempt }?.let { chapterNumber ->
                val target = try {
                    remoteForWrite()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    attemptedFields++
                    failedFields += TrackWriteField.CHAPTER_PROGRESS
                    return@let
                }
                if (confirmed || target.last_chapter_read < chapterNumber) {
                    attemptedFields++
                    val sent = withTrackedWrite(
                        tracker = tracker,
                        track = external,
                        field = TrackWriteField.CHAPTER_PROGRESS,
                        sourcePreferences = sourcePreferences,
                        previousChapterProgress = target.last_chapter_read.toInt(),
                    ) {
                        tracker.setRemoteLastChapterRead(target, chapterNumber)
                    }
                    if (!sent) failedFields += TrackWriteField.CHAPTER_PROGRESS
                }
            }
            outboundScore
                ?.takeIf { TrackWriteField.SCORE in fieldsToAttempt }
                ?.let { score ->
                    attemptedFields++
                    if (!withTrackedWrite(
                            tracker = tracker,
                            track = external,
                            field = TrackWriteField.SCORE,
                            sourcePreferences = sourcePreferences,
                        ) {
                            tracker.setRemoteScore(remoteForWrite(), score)
                        }
                    ) {
                        failedFields += TrackWriteField.SCORE
                    }
                }
            if (tracker.supportsReadingDates) {
                work.startDate?.takeIf { TrackWriteField.START_DATE in fieldsToAttempt }?.let { startDate ->
                    attemptedFields++
                    if (!withTrackedWrite(
                            tracker = tracker,
                            track = external,
                            field = TrackWriteField.START_DATE,
                            sourcePreferences = sourcePreferences,
                            previousStartDate = external.startDate,
                        ) {
                            val target = remoteForWrite()
                            check(!target.start_date_partial)
                            tracker.setRemoteStartDate(target, startDate.toTrackerDateMillis())
                        }
                    ) {
                        failedFields += TrackWriteField.START_DATE
                    }
                }
                work.finishDate?.takeIf { TrackWriteField.FINISH_DATE in fieldsToAttempt }?.let { finishDate ->
                    attemptedFields++
                    if (!withTrackedWrite(
                            tracker = tracker,
                            track = external,
                            field = TrackWriteField.FINISH_DATE,
                            sourcePreferences = sourcePreferences,
                            previousFinishDate = external.finishDate,
                        ) {
                            val target = remoteForWrite()
                            check(!target.finish_date_partial)
                            tracker.setRemoteFinishDate(target, finishDate.toTrackerDateMillis())
                        }
                    ) {
                        failedFields += TrackWriteField.FINISH_DATE
                    }
                }
            }
            if (!confirmed && failedFields.isNotEmpty()) {
                withUIContext {
                    application.toast(
                        application.stringResource(KMR.strings.tracking_sync_partial, attemptedFields - failedFields.size, failedFields.size),
                    )
                }
            }
            return failedFields
        }

        // Services may submit the whole object. Never carry a failed setter into a later write.
        private suspend fun refreshForWrite(
            tracker: Tracker,
            external: Track,
            signIn: Long,
            needsLibraryId: Boolean = false,
        ): eu.kanade.tachiyomi.data.database.models.Track {
            val refreshed = checkNotNull(tracker.refreshExisting(external.toDbTrack()))
            val returned = checkNotNull(refreshed.toDomainTrack(idRequired = false))
            check(returned.remoteId == external.remoteId && returned.trackerId == tracker.id && returned.mangaId == mangaId)
            val savedId = external.libraryId?.takeIf { it > 0L }
            if (needsLibraryId && tracker.refreshConfirmsLibraryId) check(savedId != null)
            if (savedId != null && (tracker.refreshConfirmsLibraryId || (returned.libraryId ?: 0L) > 0L)) {
                check(returned.libraryId == savedId)
            }
            check(getTracks.await(mangaId).any { it.matchesTrackerLink(external) })
            check(tracker.isLoggedIn && tracker.signInRevision == signIn)
            return refreshed
        }

        fun saveLocalDetails(score: Double?, startDate: Long?, finishDate: Long?) {
            mutableState.update { it.copy(showLocalDetailsDialog = false) }
            runLocalTrackingAction {
                val work = state.value.localWork ?: return@runLocalTrackingAction
                val updated = work.copy(score = score, startDate = startDate, finishDate = finishDate, updatedAt = System.currentTimeMillis())
                localTrackerRepository.upsertWork(updated)
                sendLocalEdit(work, updated)
            }
        }

        /**
         * Fences every local-tracking write against duplicate taps -- same shared in-flight-flag
         * pattern already used by [MangaScreenModel][eu.kanade.tachiyomi.ui.manga.MangaScreenModel]'s
         * own local-tracking actions before this move.
         */
        private fun runLocalTrackingAction(block: suspend () -> Unit) {
            if (state.value.isLocalTrackingActionInProgress) return
            mutableState.update { it.copy(isLocalTrackingActionInProgress = true) }
            screenModelScope.launch {
                try {
                    block()
                    refreshLocalTrackedWork()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR) { "Local tracking action failed" }
                    withUIContext {
                        application.toast(application.stringResource(MR.strings.unknown_error))
                    }
                } finally {
                    mutableState.update { it.copy(isLocalTrackingActionInProgress = false) }
                }
            }
        }

        /** Applies a status from the local status dialog, creating the work on first use. */
        fun setLocalTrackingStatus(status: LocalTrackedWorkStatus) {
            if (state.value.choosingOtherVersionsStatus) {
                mutableState.update { it.copy(showLocalStatusDialog = false, choosingOtherVersionsStatus = false, openOtherVersions = status) }
                return
            }
            val standalone = state.value.choosingStandaloneStatus
            mutableState.update {
                it.copy(showLocalStatusDialog = false, choosingOtherVersionsStatus = false, choosingStandaloneStatus = false)
            }
            runLocalTrackingAction {
                val manga = getMangaById.await(mangaId) ?: return@runLocalTrackingAction
                if (standalone) check(groupJoinAction.value.keepOnItsOwn(manga, sourcePreferences))
                // KMK v0.9.0: creating the record is shared with the group picker and Track locally for several manga
                val before = resolveLocalWork(manga)
                startLocalTracking.start(manga, status)
                if (before != null) resolveLocalWork(manga)?.let { sendLocalEdit(before, it) }
            }
        }

        fun requestLocalTrackingRemoval() {
            val current = state.value
            if (current.isLocalTrackingActionInProgress || current.groupNotice?.pendingSetup != null) return
            val workId = current.localWork?.id ?: return
            dismissLocalStatusDialog()
            mutableState.update { it.copy(localRemovalWorkId = workId) }
        }

        fun dismissLocalTrackingRemoval() {
            if (state.value.isLocalTrackingActionInProgress) return
            mutableState.update { it.copy(localRemovalWorkId = null) }
        }

        fun removeLocalTracking() {
            val expectedWorkId = state.value.localRemovalWorkId ?: return
            runLocalTrackingAction {
                val manga = checkNotNull(getMangaById.await(mangaId))
                GroupTrackingMembershipCoordinator.withMembershipLock {
                    check(resolveLocalWork(manga)?.id == expectedWorkId)
                    check(localTrackerRepository.untrackSource(manga.source, manga.url, expectedWorkId))
                }
                mutableState.update { it.copy(localRemovalWorkId = null, localWork = null, localTitle = null) }
            }
        }
        // KMK <--

        // KMK -->
        private suspend fun getMangaForTracking(item: TrackItem): Manga? {
            if (sourceId != MERGED_SOURCE_ID) {
                return getMangaById.await(mangaId)
            }
            item.tracker as EnhancedTracker
            val references = getMergedReferencesById.await(mangaId)
            return references.distinctBy { it.mangaSourceId }.firstNotNullOfOrNull { ref ->
                sourceManager.get(ref.mangaSourceId)
                    ?.takeIf(item.tracker::accept)
                    ?.let { ref.mangaId?.let { mangaId -> getMangaById.await(mangaId) } }
            }
        }
        // KMK <--

        fun registerEnhancedTracking(item: TrackItem) {
            item.tracker as EnhancedTracker
            screenModelScope.launchNonCancellable {
                val manga = getMangaForTracking(item) ?: return@launchNonCancellable
                try {
                    val matchResult = item.tracker.match(manga) ?: throw Exception()
                    registerAndRecordTrackerBinding(
                        register = { item.tracker.register(matchResult, mangaId) },
                        record = {
                            recordSuccessfulTrackerBinding(
                                evaluationModeEnabled = Injekt.get<SourcePreferences>().evaluationMode().get(),
                                mangaId = mangaId,
                                trackerId = matchResult.tracker_id,
                                remoteId = matchResult.remote_id,
                            )
                        },
                        onReceiptFailure = {
                            logcat(LogPriority.ERROR) { "Tracker binding succeeded but its action-history receipt failed" }
                        },
                    )
                } catch (_: Exception) {
                    withUIContext { Injekt.get<Application>().toast(MR.strings.error_no_match) }
                }
            }
        }

        // SY -->
        fun newSearch(navigator: Navigator, item: TrackItem, mangaTitle: String) {
            screenModelScope.launchNonCancellable {
                if (trackPreferences.resolveUsingSourceMetadata.get()) {
                    // Check if the tracker id is contained in the metadata
                    val result = getTrackerIdFromMetadata(item.tracker.id)
                    if (result != null) {
                        mutableState.update { it.copy(isLoading = true) }

                        // Try to register tracking by id
                        val success = registerTrackingById(item.tracker.id, result)

                        mutableState.update { it.copy(isLoading = false) }

                        if (success) {
                            // Return on success
                            return@launchNonCancellable
                        }
                    }
                }

                // Open search screen
                navigator.push(
                    TrackerSearchScreen(
                        mangaId = mangaId,
                        initialQuery = item.track?.title ?: mangaTitle,
                        currentUrl = item.track?.remoteUrl,
                        serviceId = item.tracker.id,
                    ),
                )
            }
        }

        suspend fun getTrackerIdFromMetadata(trackerId: Long): String? {
            try {
                val metadataSource = sourceManager.get(sourceId)
                    ?.getMainSource<MetadataSource<*, *>>() ?: return null

                return getFlatMetadataById.await(mangaId)?.run {
                    // Use 'raise' to dynamically obtain the specific metadata type and then attempt to cast
                    raise(metadataSource.metaClass) as? TrackerIdMetadata
                }?.let { metadata ->
                    when (trackerId) {
                        trackerManager.aniList.id -> metadata.anilistId
                        trackerManager.kitsu.id -> metadata.kitsuId
                        trackerManager.myAnimeList.id -> metadata.myAnimeListId
                        trackerManager.mangaUpdates.id -> metadata.mangaUpdatesId
                        else -> null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR) { "Tracker metadata ID lookup failed" }
                return null
            }
        }

        suspend fun registerTrackingById(trackerId: Long, remoteId: String): Boolean {
            trackerManager.get(trackerId)?.let { tracker ->
                try {
                    tracker.searchById(remoteId)?.let { track ->
                        when (
                            registerAndRecordTrackerBinding(
                                register = { tracker.register(track, mangaId) },
                                record = {
                                    recordSuccessfulTrackerBinding(
                                        evaluationModeEnabled = Injekt.get<SourcePreferences>().evaluationMode().get(),
                                        mangaId = mangaId,
                                        trackerId = track.tracker_id,
                                        remoteId = track.remote_id,
                                    )
                                },
                                onReceiptFailure = {
                                    logcat(LogPriority.ERROR) { "Tracker binding succeeded but its action-history receipt failed" }
                                },
                            )
                        ) {
                            TrackerRegistrationResult.Linked,
                            TrackerRegistrationResult.RemoteAcceptedLocalSaveFailed,
                            -> return true
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    logcat(LogPriority.ERROR) { "Tracker bind-by-ID failed" }
                }
            }
            return false
        }
        // SY <--

        private suspend fun refreshTrackers() {
            refreshTracks.value.await(mangaId)
                .filter { it.first != null }
                .forEach { (track, e) ->
                    logcat(LogPriority.ERROR) { "Tracker refresh failed" }
                    withUIContext {
                        application.toast(
                            application.stringResource(
                                MR.strings.track_error,
                                track!!.name,
                                with(application) { e.formattedMessage },
                            ),
                        )
                    }
                }

            // Opening this sheet is also a refresh point. Reconcile the saved local progress
            // after tracker refresh so the chapter list and the Local Tracking value agree.
            var reconciled = false
            try {
                getMangaById.await(mangaId)?.let { recordLocalTrackedChapterProgress.synchronizeFor(it) }
                reconciled = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Local tracking progress reconciliation failed" }
            }
            if (reconciled) refreshLocalTrackedWork()
        }

        fun togglePrivate(item: TrackItem) {
            screenModelScope.launchNonCancellable {
                val track = item.track ?: return@launchNonCancellable
                withTrackedWrite(
                    tracker = item.tracker,
                    track = track,
                    field = TrackWriteField.PRIVATE,
                    previousPrivate = track.private,
                ) {
                    item.tracker.setRemotePrivate(track.toDbTrack(), !track.private)
                }
            }
        }

        @Immutable
        data class State(
            val trackItems: List<TrackItem> = emptyList(),
            // SY -->
            val isLoading: Boolean = false,
            // SY <--
            // KMK v0.8.21-fix2 -->
            val localWork: LocalTrackedWork? = null,
            val localTitle: LocalTrackingTitle? = null,
            val showLocalStatusDialog: Boolean = false,
            val localRemovalWorkId: String? = null,
            // KMK v0.9.0: Track locally with your groups
            val groupPicker: exh.recs.links.GroupMatches? = null,
            val groupPickerManga: Manga? = null,
            val groupPickerSource: String? = null,
            val showUnavailableGroupDialog: Boolean = false,
            val groupNotice: GroupNotice? = null,
            val showGroupSetupStatusDialog: Boolean = false,
            val choosingOtherVersionsStatus: Boolean = false,
            val choosingStandaloneStatus: Boolean = false,
            val openOtherVersions: LocalTrackedWorkStatus? = null,
            val showLocalDetailsDialog: Boolean = false,
            val localDetailsFocus: LocalTrackDetailsFocus = LocalTrackDetailsFocus.SCORE,
            val showLocalChapterDialog: Boolean = false,
            val showLocalVersionsDialog: Boolean = false,
            val localVersions: List<LocalTrackingVersion>? = null,
            val showLocalReconciliationDialog: Boolean = false,
            val isLocalTrackingActionInProgress: Boolean = false,
            val syncChoices: Map<TrackWriteField, TrackingSyncPolicy.Value> = emptyMap(),
            val syncSkipped: Set<TrackWriteField> = emptySet(),
            val syncFailed: Set<Long> = emptySet(),
            val syncSignIns: Map<Long, Long> = emptyMap(),
            val showEarlierValues: Boolean = false,
            val earlierValues: List<EarlierTrackingValue>? = null,
            // KMK <--
        ) {
            // KMK: changes when an account does
            fun signIns(): Map<Long, Long> = trackItems.associate { it.tracker.id to it.tracker.signInRevision }
        }
    }
}

@Composable
internal fun LocalTrackingRemovalDialog(
    inProgress: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val action = stringResource(KMR.strings.remove_local_tracking)
    AlertDialog(
        onDismissRequest = { if (!inProgress) onDismiss() },
        title = { Text(action) },
        text = {
            Text(androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.kmk_local_untrack_manga_confirmation))
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !inProgress) { Text(action) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !inProgress) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )
}

// KMK Universal Action History Recovery Plan 2026-08-01: the BaseTracker write path rethrows
// ordinary remote failures after preserving its existing log/toast behavior. This helper keeps the
// three user-initiated setter models consistent: a receipt is committed only after normal completion,
// and ordinary failures remain visible through the existing toast without escaping the dialog scope.
// `internal` (not
// `private`) so WithTrackedWriteTest can exercise this exact function directly with a local fake
// tracker write -- no other production code change, no real tracker account. [sourcePreferences] is
// now an explicit default-Injekt parameter (matching every other Injekt dependency's convention in
// this codebase) instead of an inline `Injekt.get()` call in the body -- Injekt's singleton caching
// is process-global, so an inline call could observe a `SourcePreferences` instance already cached
// by unrelated code earlier in the same test JVM; an explicit parameter lets a test substitute its
// own instance deterministically, the same way every other test in this codebase already does.
internal suspend fun withTrackedWrite(
    tracker: Tracker,
    track: Track,
    field: TrackWriteField,
    previousStatus: Long? = null,
    previousScore: String? = null,
    previousChapterProgress: Int? = null,
    previousStartDate: Long? = null,
    previousFinishDate: Long? = null,
    previousPrivate: Boolean? = null,
    sourcePreferences: SourcePreferences = Injekt.get(),
    write: suspend () -> Unit,
): Boolean {
    try {
        write()
        recordSuccessfulTrackWrite(
            evaluationModeEnabled = sourcePreferences.evaluationMode().get(),
            mangaId = track.mangaId,
            trackerId = tracker.id,
            field = field,
            previousStatus = previousStatus,
            previousScore = previousScore,
            previousChapterProgress = previousChapterProgress,
            previousStartDate = previousStartDate,
            previousFinishDate = previousFinishDate,
            previousPrivate = previousPrivate,
        )
        return true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // BaseTracker has already logged and surfaced the remote failure to the user.
        return false
    }
}

private data class TrackStatusSelectorScreen(
    private val track: Track,
    private val serviceId: Long,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            Model(
                track = track,
                tracker = Injekt.get<TrackerManager>().get(serviceId)!!,
            )
        }
        val state by screenModel.state.collectAsState()
        TrackStatusSelector(
            selection = state.selection,
            onSelectionChange = screenModel::setSelection,
            selections = remember { screenModel.getSelections() },
            onConfirm = {
                screenModel.setStatus()
                navigator.pop()
            },
            onDismissRequest = navigator::pop,
        )
    }

    private class Model(
        private val track: Track,
        private val tracker: Tracker,
    ) : StateScreenModel<Model.State>(State(track.status)) {

        fun getSelections(): Map<Long, StringResource?> {
            return tracker.getStatusList().associateWith { tracker.getStatus(it) }
        }

        fun setSelection(selection: Long) {
            mutableState.update { it.copy(selection = selection) }
        }

        fun setStatus() {
            screenModelScope.launchNonCancellable {
                withTrackedWrite(
                    tracker = tracker,
                    track = track,
                    field = TrackWriteField.STATUS,
                    previousStatus = track.status,
                ) {
                    tracker.setRemoteStatus(track.toDbTrack(), state.value.selection)
                }
            }
        }

        @Immutable
        data class State(
            val selection: Long,
        )
    }
}

private data class TrackChapterSelectorScreen(
    private val track: Track,
    private val serviceId: Long,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            Model(
                track = track,
                tracker = Injekt.get<TrackerManager>().get(serviceId)!!,
            )
        }
        val state by screenModel.state.collectAsState()

        TrackChapterSelector(
            selection = state.selection,
            onSelectionChange = screenModel::setSelection,
            range = remember { screenModel.getRange() },
            onConfirm = {
                screenModel.setChapter()
                navigator.pop()
            },
            onDismissRequest = navigator::pop,
        )
    }

    private class Model(
        private val track: Track,
        private val tracker: Tracker,
    ) : StateScreenModel<Model.State>(State(track.lastChapterRead.toInt())) {

        fun getRange(): Iterable<Int> {
            val endRange = if (track.totalChapters > 0) {
                track.totalChapters
            } else {
                10000
            }
            return 0..endRange.toInt()
        }

        fun setSelection(selection: Int) {
            mutableState.update { it.copy(selection = selection) }
        }

        fun setChapter() {
            screenModelScope.launchNonCancellable {
                withTrackedWrite(
                    tracker = tracker,
                    track = track,
                    field = TrackWriteField.CHAPTER_PROGRESS,
                    previousChapterProgress = track.lastChapterRead.toInt(),
                ) {
                    tracker.setRemoteLastChapterRead(track.toDbTrack(), state.value.selection)
                }
            }
        }

        @Immutable
        data class State(
            val selection: Int,
        )
    }
}

private data class TrackScoreSelectorScreen(
    private val track: Track,
    private val serviceId: Long,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            Model(
                track = track,
                tracker = Injekt.get<TrackerManager>().get(serviceId)!!,
            )
        }
        val state by screenModel.state.collectAsState()

        TrackScoreSelector(
            selection = state.selection,
            onSelectionChange = screenModel::setSelection,
            selections = remember { screenModel.getSelections() },
            onConfirm = {
                screenModel.setScore()
                navigator.pop()
            },
            onDismissRequest = navigator::pop,
        )
    }

    private class Model(
        private val track: Track,
        private val tracker: Tracker,
    ) : StateScreenModel<Model.State>(State(tracker.displayScore(track))) {

        fun getSelections(): ImmutableList<String> {
            return tracker.getScoreList()
        }

        fun setSelection(selection: String) {
            mutableState.update { it.copy(selection = selection) }
        }

        fun setScore() {
            screenModelScope.launchNonCancellable {
                withTrackedWrite(
                    tracker = tracker,
                    track = track,
                    field = TrackWriteField.SCORE,
                    previousScore = tracker.displayScore(track),
                ) {
                    tracker.setRemoteScore(track.toDbTrack(), state.value.selection)
                }
            }
        }

        @Immutable
        data class State(
            val selection: String,
        )
    }
}

private data class TrackDateSelectorScreen(
    private val track: Track,
    private val serviceId: Long,
    private val start: Boolean,
) : Screen() {

    @Transient
    private val selectableDates = object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long): Boolean {
            val targetDate = Instant.ofEpochMilli(utcTimeMillis).toLocalDate(ZoneOffset.UTC)

            // Disallow future dates
            if (targetDate > LocalDate.now()) return false

            return when {
                // Disallow setting start date after finish date
                start && track.finishDate > 0 -> {
                    val finishDate = track.finishDate.toLocalTrackingDate()
                    targetDate <= finishDate
                }
                // Disallow setting finish date before start date
                !start && track.startDate > 0 -> {
                    val startDate = track.startDate.toLocalTrackingDate()
                    startDate <= targetDate
                }
                else -> {
                    true
                }
            }
        }

        override fun isSelectableYear(year: Int): Boolean {
            // Disallow future years
            if (year > LocalDate.now().year) return false

            return when {
                // Disallow setting start year after finish year
                start && track.finishDate > 0 -> {
                    val finishDate = track.finishDate.toLocalTrackingDate()
                    year <= finishDate.year
                }
                // Disallow setting finish year before start year
                !start && track.startDate > 0 -> {
                    val startDate = track.startDate.toLocalTrackingDate()
                    startDate.year <= year
                }
                else -> {
                    true
                }
            }
        }
    }

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            Model(
                track = track,
                tracker = Injekt.get<TrackerManager>().get(serviceId)!!,
                start = start,
            )
        }

        val canRemove = if (start) {
            track.startDate > 0
        } else {
            track.finishDate > 0
        }
        TrackDateSelector(
            title = if (start) {
                stringResource(MR.strings.track_started_reading_date)
            } else {
                stringResource(MR.strings.track_finished_reading_date)
            },
            initialSelectedDateMillis = screenModel.initialSelection,
            selectableDates = selectableDates,
            onConfirm = {
                screenModel.setDate(it)
                navigator.pop()
            },
            onRemove = { screenModel.confirmRemoveDate(navigator) }.takeIf { canRemove },
            onDismissRequest = navigator::pop,
        )
    }

    private class Model(
        private val track: Track,
        private val tracker: Tracker,
        private val start: Boolean,
    ) : ScreenModel {

        // In UTC
        val initialSelection: Long
            get() {
                val millis = (if (start) track.startDate else track.finishDate)
                    .takeIf { it != 0L }
                    ?: Instant.now().toEpochMilli()
                return millis.convertEpochMillisZone(ZoneOffset.systemDefault(), ZoneOffset.UTC)
            }

        // In UTC
        fun setDate(millis: Long) {
            // Convert to local time
            val localMillis = millis.convertEpochMillisZone(ZoneOffset.UTC, ZoneOffset.systemDefault())
            screenModelScope.launchNonCancellable {
                withTrackedWrite(
                    tracker = tracker,
                    track = track,
                    field = if (start) TrackWriteField.START_DATE else TrackWriteField.FINISH_DATE,
                    previousStartDate = track.startDate.takeIf { start },
                    previousFinishDate = track.finishDate.takeIf { !start },
                ) {
                    if (start) {
                        tracker.setRemoteStartDate(track.toDbTrack(), localMillis)
                    } else {
                        tracker.setRemoteFinishDate(track.toDbTrack(), localMillis)
                    }
                }
            }
        }

        fun confirmRemoveDate(navigator: Navigator) {
            navigator.push(TrackDateRemoverScreen(track, tracker.id, start))
        }
    }
}

private data class TrackDateRemoverScreen(
    private val track: Track,
    private val serviceId: Long,
    private val start: Boolean,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            Model(
                track = track,
                tracker = Injekt.get<TrackerManager>().get(serviceId)!!,
                start = start,
            )
        }
        AlertDialogContent(
            modifier = Modifier.windowInsetsPadding(WindowInsets.systemBars),
            icon = {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                )
            },
            title = {
                Text(
                    text = stringResource(MR.strings.track_remove_date_conf_title),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                val serviceName = screenModel.getServiceName()
                Text(
                    text = if (start) {
                        stringResource(MR.strings.track_remove_start_date_conf_text, serviceName)
                    } else {
                        stringResource(MR.strings.track_remove_finish_date_conf_text, serviceName)
                    },
                )
            },
            buttons = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small, Alignment.End),
                ) {
                    TextButton(onClick = navigator::pop) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                    FilledTonalButton(
                        onClick = {
                            screenModel.removeDate()
                            navigator.popUntil { it is TrackInfoDialogHomeScreen }
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    ) {
                        Text(text = stringResource(MR.strings.action_remove))
                    }
                }
            },
        )
    }

    private class Model(
        private val track: Track,
        private val tracker: Tracker,
        private val start: Boolean,
    ) : ScreenModel {

        fun getServiceName() = tracker.name

        fun removeDate() {
            screenModelScope.launchNonCancellable {
                withTrackedWrite(
                    tracker = tracker,
                    track = track,
                    field = if (start) TrackWriteField.START_DATE else TrackWriteField.FINISH_DATE,
                    previousStartDate = track.startDate.takeIf { start },
                    previousFinishDate = track.finishDate.takeIf { !start },
                ) {
                    if (start) {
                        tracker.setRemoteStartDate(track.toDbTrack(), 0)
                    } else {
                        tracker.setRemoteFinishDate(track.toDbTrack(), 0)
                    }
                }
            }
        }
    }
}

data class TrackerSearchScreen(
    private val mangaId: Long,
    private val initialQuery: String,
    private val currentUrl: String?,
    private val serviceId: Long,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        val screenModel = rememberScreenModel {
            Model(
                mangaId = mangaId,
                currentUrl = currentUrl,
                initialQuery = initialQuery,
                tracker = Injekt.get<TrackerManager>().get(serviceId)!!,
            )
        }

        val state by screenModel.state.collectAsState()
        BackHandler(enabled = state.isRegistering) { }

        val textFieldState = rememberTextFieldState(initialQuery)
        TrackerSearch(
            state = textFieldState,
            trackerName = screenModel.trackerName,
            onDispatchQuery = { screenModel.trackingSearch(textFieldState.text.toString()) },
            queryResult = state.queryResult,
            selected = state.selected,
            onSelectedChange = screenModel::updateSelection,
            isRegistering = state.isRegistering,
            onConfirmSelection = f@{ private: Boolean ->
                val selected = state.selected ?: return@f
                if (!screenModel.beginRegistration()) return@f
                selected.private = private
                scope.launch {
                    try {
                        when (screenModel.registerTracking(selected)) {
                            TrackerRegistrationResult.Linked,
                            TrackerRegistrationResult.RemoteAcceptedLocalSaveFailed,
                            -> navigator.pop()
                            null -> if (!screenModel.trackerReportsRegistrationErrors) {
                                context.toast(MR.strings.unknown_error)
                            }
                        }
                    } finally {
                        screenModel.finishRegistration()
                    }
                }
            },
            onDismissRequest = { if (!state.isRegistering) navigator.pop() },
            supportsPrivateTracking = screenModel.supportsPrivateTracking,
        )
    }

    private class Model(
        private val mangaId: Long,
        private val currentUrl: String? = null,
        initialQuery: String,
        private val tracker: Tracker,
    ) : StateScreenModel<Model.State>(State()) {

        val supportsPrivateTracking = tracker.supportsPrivateTracking
        val trackerName = tracker.name
        val trackerReportsRegistrationErrors = tracker is BaseTracker

        private val searchRequestGate = TrackerSearchRequestGate()
        private val registrationRequestGate = TrackerRegistrationRequestGate()
        private var searchJob: Job? = null

        init {
            // Run search on first launch
            if (initialQuery.isNotBlank()) {
                trackingSearch(initialQuery)
            }
        }

        fun trackingSearch(query: String) {
            if (mutableState.value.isRegistering) return
            val request = searchRequestGate.begin(query.sanitize()) ?: return
            searchJob?.cancel()
            searchJob = screenModelScope.launch {
                // To show loading state
                mutableState.update { it.copy(queryResult = null, selected = null) }

                try {
                    val result = withIOContext {
                        runTrackerSearch { tracker.search(request.query) }
                    }
                    if (!searchRequestGate.isCurrent(request)) return@launch
                    if (mutableState.value.isRegistering) return@launch
                    mutableState.update { oldState ->
                        oldState.copy(
                            queryResult = result,
                            selected = result.getOrNull()?.find { it.tracking_url == currentUrl },
                        )
                    }
                } finally {
                    searchRequestGate.finish(request)
                }
            }
        }

        suspend fun registerTracking(item: TrackSearch): TrackerRegistrationResult? {
            return try {
                registerAndRecordTrackerBinding(
                    register = { tracker.register(item, mangaId) },
                    record = {
                        recordSuccessfulTrackerBinding(
                            evaluationModeEnabled = Injekt.get<SourcePreferences>().evaluationMode().get(),
                            mangaId = mangaId,
                            trackerId = item.tracker_id,
                            remoteId = item.remote_id,
                        )
                    },
                    onReceiptFailure = {
                        // The tracker link is already persisted. Do not turn journal failure into
                        // a retryable registration error that could create a duplicate entry.
                        logcat(LogPriority.ERROR) { "Tracker binding succeeded but its action-history receipt failed" }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "Tracker registration failed" }
                null
            }
        }

        fun updateSelection(selected: TrackSearch) {
            if (mutableState.value.isRegistering) return
            mutableState.update { it.copy(selected = selected) }
        }

        fun beginRegistration(): Boolean {
            if (!registrationRequestGate.tryBegin()) return false
            searchJob?.cancel()
            mutableState.update { it.copy(isRegistering = true) }
            return true
        }

        fun finishRegistration() {
            registrationRequestGate.finish()
            mutableState.update { it.copy(isRegistering = false) }
        }

        @Immutable
        data class State(
            val queryResult: Result<List<TrackSearch>>? = null,
            val selected: TrackSearch? = null,
            val isRegistering: Boolean = false,
        )
    }
}

private data class TrackerRemoveScreen(
    private val mangaId: Long,
    private val track: Track,
    private val serviceId: Long,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            Model(
                mangaId = mangaId,
                track = track,
                tracker = Injekt.get<TrackerManager>().get(serviceId)!!,
            )
        }
        val serviceName = screenModel.getName()
        var removeRemoteTrack by remember { mutableStateOf(false) }
        AlertDialogContent(
            modifier = Modifier.windowInsetsPadding(WindowInsets.systemBars),
            icon = {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                )
            },
            title = {
                Text(
                    text = stringResource(MR.strings.track_delete_title, serviceName),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    Text(
                        text = stringResource(MR.strings.track_delete_text, serviceName),
                    )

                    if (screenModel.isDeletable()) {
                        LabeledCheckbox(
                            label = stringResource(MR.strings.track_delete_remote_text, serviceName),
                            checked = removeRemoteTrack,
                            onCheckedChange = { removeRemoteTrack = it },
                        )
                    }
                }
            },
            buttons = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(
                        MaterialTheme.padding.small,
                        Alignment.End,
                    ),
                ) {
                    TextButton(onClick = navigator::pop) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                    FilledTonalButton(
                        onClick = {
                            screenModel.unregisterTracking(serviceId)
                            if (removeRemoteTrack) screenModel.deleteMangaFromService()
                            navigator.pop()
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    ) {
                        Text(text = stringResource(MR.strings.action_ok))
                    }
                }
            },
        )
    }

    private class Model(
        private val mangaId: Long,
        private val track: Track,
        private val tracker: Tracker,
        private val deleteTrack: DeleteTrack = Injekt.get(),
    ) : ScreenModel {

        fun getName() = tracker.name

        fun isDeletable() = tracker is DeletableTracker

        fun deleteMangaFromService() {
            screenModelScope.launchNonCancellable {
                deleteRemoteTrackerEntry(tracker as DeletableTracker, track) {
                    logcat(LogPriority.ERROR) { "Remote tracker deletion failed" }
                    withUIContext {
                        val app = Injekt.get<Application>()
                        app.toast(app.stringResource(KMR.strings.tracking_remote_remove_unconfirmed, tracker.name))
                    }
                }
            }
        }

        fun unregisterTracking(serviceId: Long) {
            screenModelScope.launchNonCancellable { deleteTrack.await(mangaId, serviceId) }
        }
    }
}

internal suspend fun deleteRemoteTrackerEntry(
    tracker: DeletableTracker,
    track: Track,
    onFailure: suspend () -> Unit,
) {
    try {
        tracker.delete(track)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        onFailure()
    }
}

internal fun Track.matchesTrackerLink(other: Track): Boolean =
    id == other.id && mangaId == other.mangaId && trackerId == other.trackerId &&
        remoteId == other.remoteId && libraryId == other.libraryId

internal fun changedLocalMetadata(before: LocalTrackedWork, after: LocalTrackedWork): Set<TrackWriteField> = buildSet {
    val chapter = LocalTrackingReconciliationPolicy.exportChapter(after.lastChapterNumber)
    if (chapter != null && chapter.toDouble() > (before.lastChapterNumber ?: 0.0)) add(TrackWriteField.CHAPTER_PROGRESS)
    if (before.status != after.status) add(TrackWriteField.STATUS)
    if (after.score != null && after.score != before.score) add(TrackWriteField.SCORE)
    if (after.startDate != null && after.startDate != before.startDate) add(TrackWriteField.START_DATE)
    if (after.finishDate != null && after.finishDate != before.finishDate) add(TrackWriteField.FINISH_DATE)
}

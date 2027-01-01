package eu.kanade.tachiyomi.ui.reader

import android.app.Application
import android.net.Uri
import androidx.annotation.ColorInt
import androidx.annotation.IntRange
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.chapter.interactor.PageBookmarks
import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.chapter.model.toDbChapter
import eu.kanade.domain.manga.interactor.SetMangaViewerFlags
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.manga.model.readerOrientation
import eu.kanade.domain.manga.model.readingMode
import eu.kanade.domain.source.interactor.GetIncognitoState
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.track.interactor.RecordLocalTrackedChapterProgress
import eu.kanade.domain.track.interactor.TrackChapter
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.manga.components.ChapterDownloadAction
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.data.database.models.toDomainChapter
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.saver.Image
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.saver.Location
import eu.kanade.tachiyomi.data.sync.SyncDataJob
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.MetadataSource
import eu.kanade.tachiyomi.source.online.all.MergedSource
import eu.kanade.tachiyomi.source.rethrowIfFatal
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderAheadChecker
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderAheadPolicy
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderAheadState
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderCandidateGateway
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderCandidateOrigin
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderCandidateRequest
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderCandidateRow
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderChapterDiscovery
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderChapterPolicy
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderCommandResult
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderContextActions
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderCoordinator
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderEntryRequest
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderFailureReason
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderLoadState
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderMangaCandidate
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderNotice
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderOpaqueToken
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderPhase
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderPresentation
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderPresentationPolicy
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderRecoveryReason
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderResolvingPurpose
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderResultPresentation
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderRoute
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderRouteResolver
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderRouteRole
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderRouteSwitcher
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderSession
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderSessionStore
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderStateCodec
import eu.kanade.tachiyomi.ui.reader.bridge.DefaultAlternateSourceReaderCandidateReads
import eu.kanade.tachiyomi.ui.reader.chapter.ReaderChapterItem
import eu.kanade.tachiyomi.ui.reader.loader.ArchiveReaderDegradation
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.loader.DownloadPageLoader
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.schedule.ReaderSchedule
import eu.kanade.tachiyomi.ui.reader.schedule.ReaderScheduleEntitlement
import eu.kanade.tachiyomi.ui.reader.schedule.ReaderScheduleMode
import eu.kanade.tachiyomi.ui.reader.schedule.ReaderSchedulePersistence
import eu.kanade.tachiyomi.ui.reader.schedule.ReaderScheduleResolver
import eu.kanade.tachiyomi.ui.reader.schedule.ReaderScheduleResult
import eu.kanade.tachiyomi.ui.reader.schedule.ReaderScheduleStore
import eu.kanade.tachiyomi.ui.reader.schedule.ReaderScheduleWindow
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.ui.reader.timer.ReaderTimerClock
import eu.kanade.tachiyomi.ui.reader.timer.ReaderTimerCoordinator
import eu.kanade.tachiyomi.ui.reader.timer.ReaderTimerGracePolicy
import eu.kanade.tachiyomi.ui.reader.timer.ReaderTimerPhase
import eu.kanade.tachiyomi.ui.reader.timer.ReaderTimerSession
import eu.kanade.tachiyomi.ui.reader.timer.ReaderTimerSessionStore
import eu.kanade.tachiyomi.ui.reader.timer.ReaderTimerStateCodec
import eu.kanade.tachiyomi.ui.reader.timer.ReaderTimerWarningPolicy
import eu.kanade.tachiyomi.ui.reader.timer.SystemReaderTimerClock
import eu.kanade.tachiyomi.ui.reader.timer.shouldCheckpointAfter
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerViewer
import eu.kanade.tachiyomi.ui.reader.viewer.pager.R2LPagerViewer
import eu.kanade.tachiyomi.util.chapter.filterDownloaded
import eu.kanade.tachiyomi.util.chapter.removeDuplicates
import eu.kanade.tachiyomi.util.editCover
import eu.kanade.tachiyomi.util.lang.byteSize
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.storage.DiskUtil.MAX_FILE_NAME_BYTES
import eu.kanade.tachiyomi.util.storage.cacheImageDir
import exh.metadata.metadata.RaisedSearchMetadata
import exh.ocr.OcrPageUnavailableException
import exh.ocr.OcrReaderTarget
import exh.ocr.OcrResultPageValidator
import exh.recs.bridge.AlternateSourceBridgeController
import exh.recs.matching.ConfirmedGroupLocalTrackingPropagator
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.recs.matching.CrossSourceIdentityDecisionController
import exh.recs.matching.SameMangaPreselectionMode
import exh.recs.matching.SameMangaPreselectionPolicy
import exh.source.MERGED_SOURCE_ID
import exh.source.getMainSource
import exh.source.isEhBasedManga
import exh.util.EvaluationModeFormatter
import exh.util.defaultReaderType
import exh.util.mangaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.preference.toggle
import tachiyomi.core.common.storage.UniFileTempFileManager
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.decoder.ImageDecoder
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.CategoryReadingMode
import tachiyomi.domain.category.model.readingModeFor
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.GetMergedChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.service.getChapterSort
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.history.interactor.GetNextChapters
import tachiyomi.domain.history.interactor.UpsertHistory
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetFlatMetadataById
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.manga.interactor.GetMergedMangaById
import tachiyomi.domain.manga.interactor.GetMergedReferencesById
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetAlternateSourceBridge
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.SetMangaTasteBatch
import tachiyomi.domain.taste.model.AlternateSourceBridgeKey
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import tachiyomi.i18n.MR
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.util.Date
import java.util.UUID

/**
 * Presenter used by the activity to perform background operations.
 */
private const val KEY_SCHEDULE_ENTITLEMENT = "reader_schedule_entitlement"

// KMK: The saved chapter can belong to an edition opened inside the reader, not the intent's manga.
private const val KEY_ROUTE_MANGA_ID = "reader_route_manga_id"

class ReaderViewModel @JvmOverloads constructor(
    private val savedState: SavedStateHandle,
    private val sourceManager: SourceManager = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val downloadProvider: DownloadProvider = Injekt.get(),
    private val tempFileManager: UniFileTempFileManager = Injekt.get(),
    private val imageSaver: ImageSaver = Injekt.get(),
    val readerPreferences: ReaderPreferences = Injekt.get(),
    private val basePreferences: BasePreferences = Injekt.get(),
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
    private val trackPreferences: TrackPreferences = Injekt.get(),
    private val trackChapter: TrackChapter = Injekt.get(),
    private val recordLocalTrackedChapterProgress: RecordLocalTrackedChapterProgress = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    private val getChapter: GetChapter = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
    private val getNextChapters: GetNextChapters = Injekt.get(),
    private val upsertHistory: UpsertHistory = Injekt.get(),
    private val updateChapter: UpdateChapter = Injekt.get(),
    private val setMangaViewerFlags: SetMangaViewerFlags = Injekt.get(),
    private val getIncognitoState: GetIncognitoState = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    // SY -->
    private val syncPreferences: SyncPreferences = Injekt.get(),
    private val uiPreferences: UiPreferences = Injekt.get(),
    private val getFlatMetadataById: GetFlatMetadataById = Injekt.get(),
    private val getMergedMangaById: GetMergedMangaById = Injekt.get(),
    private val getMergedReferencesById: GetMergedReferencesById = Injekt.get(),
    private val getMergedChaptersByMangaId: GetMergedChaptersByMangaId = Injekt.get(),
    // SY <--
    // KMK v0.8.4: test-only clock override for the reading timer; production always uses SystemReaderTimerClock
    private val readerTimerClockOverride: ReaderTimerClock? = null,
    // KMK v0.8.8: chapter-completion rating prompt — reuses the same exclusive-rating batch owner
    // and confirmed-group lookup as the detail and alternate-version rating surfaces.
    private val setMangaTasteBatch: SetMangaTasteBatch = Injekt.get(),
    private val getCrossSourceMangaLinks: tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks = Injekt.get(),
    private val crossSourceIdentityAuthorizationResolver: exh.recs.matching.CrossSourceIdentityAuthorizationResolver =
        exh.recs.matching.CrossSourceIdentityAuthorizationResolver(),
    private val sourcePreferencesForRatingPrompt: eu.kanade.domain.source.service.SourcePreferences = Injekt.get(),
    // KMK Confirmed Blocker Remediation Phase 2 2026-07-29: same build-before-write/commit-after-
    // success Evaluation Mode journal contract MangaScreenModel.setMangaTaste/clearMangaTaste use
    // (see exh.util.EvaluationModeJournalRecorder) -- the reader's own rating/Not-Interested prompt
    // previously bypassed the journal entirely, so its writes never appeared in Action History.
    private val getMangaTasteForRatingPrompt: tachiyomi.domain.taste.interactor.GetMangaTaste = Injekt.get(),
    private val confirmedMangaGroupTargets: ConfirmedMangaGroupTargets = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val confirmedGroupLocalTrackingPropagator: ConfirmedGroupLocalTrackingPropagator =
        ConfirmedGroupLocalTrackingPropagator(localTrackerRepository),
) : ViewModel() {

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    private val eventChannel = Channel<Event>()
    val eventFlow = eventChannel.receiveAsFlow()

    @Volatile
    private var activeRoute: ReaderRouteState? = null

    private val routeOwner = SerializedReaderRouteOwner(
        scope = viewModelScope,
        buildDispatcher = Dispatchers.IO,
        commitDispatcher = Dispatchers.Main.immediate,
        releaseCandidate = ReaderRouteState::release,
    )

    private val alternateSourceReaderSessionStore = AlternateSourceReaderSessionStore(
        get = { key -> savedState.get<Any>(key) },
        set = { key, value -> savedState[key] = value },
        remove = { key -> savedState.remove<Any>(key) },
    )
    private val alternateSourceReaderCoordinator = AlternateSourceReaderCoordinator(
        getBridge = Injekt.get<GetAlternateSourceBridge>(),
        routeResolver = AlternateSourceReaderRouteResolver(getManga, getChapter),
        getManga = { getManga },
        bridgeController = AlternateSourceBridgeController(),
        identityResolver = CrossSourceIdentityAuthorizationResolver(),
        identityController = CrossSourceIdentityDecisionController(),
        sessionStore = alternateSourceReaderSessionStore,
        routeSwitcher = AlternateSourceReaderRouteSwitcher(::switchReaderRoute),
    )
    val alternateSourceReaderState = alternateSourceReaderCoordinator.state

    private val alternateSourceReaderCandidateGateway = AlternateSourceReaderCandidateGateway(
        DefaultAlternateSourceReaderCandidateReads(
            getManga = getManga,
            getMangaByUrlAndSourceId = Injekt.get<GetMangaByUrlAndSourceId>(),
            getChapter = getChapter,
            getBridge = Injekt.get<GetAlternateSourceBridge>(),
            getLinks = getCrossSourceMangaLinks,
            getIdentityDecisions = Injekt.get<GetCrossSourceIdentityDecisions>(),
            identityResolver = crossSourceIdentityAuthorizationResolver,
            sourceManager = sourceManager,
            sourcePreferences = sourcePreferencesForRatingPrompt,
            networkToLocalManga = Injekt.get<NetworkToLocalManga>(),
            syncChaptersWithSource = Injekt.get<SyncChaptersWithSource>(),
            downloadManager = downloadManager,
            getChaptersByMangaId = getChaptersByMangaId,
            dispatcher = Dispatchers.IO,
            scope = viewModelScope,
        ),
    )
    private val mutableAlternateSourcePresentation = MutableStateFlow<AlternateSourceReaderPresentation>(
        AlternateSourceReaderPresentation.Hidden,
    )
    val alternateSourcePresentation: StateFlow<AlternateSourceReaderPresentation> =
        mutableAlternateSourcePresentation.asStateFlow()
    private val mutableAlternateSourceContextActions = MutableStateFlow(AlternateSourceReaderContextActions())
    val alternateSourceContextActions: StateFlow<AlternateSourceReaderContextActions> =
        mutableAlternateSourceContextActions.asStateFlow()
    private var alternateSourceCandidateJob: Job? = null
    private var alternateSourceCommandJob: Job? = null
    private var alternateSourceCandidateGeneration = 0L
    private var alternateSourceCommandGeneration = 0L
    private var lastAlternateSourceCandidateRequest: AlternateSourceReaderCandidateRequest? = null
    private val alternateSourceMangaTokens = mutableMapOf<AlternateSourceReaderOpaqueToken, AlternateSourceMangaSelection>()
    private val alternateSourceChapterTokens = mutableMapOf<AlternateSourceReaderOpaqueToken, AlternateSourceChapterSelection>()
    private var retainedAlternateSourceMangaSelection: AlternateSourceMangaSelection? = null
    private var retainedAlternateSourceSelection: AlternateSourceChapterSelection? = null
    private var alternateSourceConflictRetryUsed = false
    private var selectedAlternateSourceToken: AlternateSourceReaderOpaqueToken? = null

    private data class AlternateSourceMangaSelection(
        val request: AlternateSourceReaderCandidateRequest,
        val candidate: AlternateSourceReaderMangaCandidate,
        val returnBridgeKey: AlternateSourceBridgeKey? = null,
        val returnSessionId: String? = null,
        // KMK v0.8.25: chosen from the last chapter's Next row, so reading goes on with the chapter after the finished one. Kept
        // on the selection so a Retry keeps it.
        val continueAfterFinished: Boolean = false,
    )

    private data class AlternateSourceChapterSelection(
        val request: AlternateSourceReaderCandidateRequest,
        val candidate: AlternateSourceReaderMangaCandidate,
        val chapterUrl: String,
        val returnBridgeKey: AlternateSourceBridgeKey? = null,
        val returnSessionId: String? = null,
        val confirmProvisional: Boolean = false,
        // KMK v0.8.25: the chapter was picked by number for the Next row, so it never replaces a match the user saved
        val keepSavedMatch: Boolean = false,
        val page: Int? = null,
    )

    /**
     * The manga loaded in the reader. It can be null when instantiated for a short time.
     */
    val manga: Manga?
        get() = state.value.manga

    val currentChapter: Chapter?
        get() = state.value.currentChapter?.chapter?.toDomainChapter()

    /**
     * The chapter id of the currently loaded chapter. Used to restore from process kill.
     */
    private var chapterId = savedState.get<Long>("chapter_id") ?: -1L
        set(value) {
            savedState["chapter_id"] = value
            field = value
        }

    /**
     * The visible page index of the currently loaded chapter. Used to restore from process kill.
     */
    private var chapterPageIndex = savedState.get<Int>("page_index") ?: -1
        set(value) {
            savedState["page_index"] = value
            field = value
        }

    /** Clears the process-death checkpoint when the reader is deliberately replaced or closed. */
    fun clearSessionRecovery() {
        savedState.remove<Long>("chapter_id")
        savedState.remove<Int>("page_index")
        savedState.remove<Long>(KEY_ROUTE_MANGA_ID)
        chapterId = -1L
        chapterPageIndex = -1
    }

    private var timerSessionKey: String? = null
    private var lastTimerCheckpoint: ReaderTimerSession? = null
    private val hasSavedTimerState = savedState.contains(ReaderTimerStateCodec.KEY_PHASE)
    private var readerInForeground = false
    private var scheduleEvaluationJob: Job? = null

    // KMK v0.8.4 -->
    /**
     * Active-reading timer. Lifecycle-bound to this ViewModel (survives rotation the same way
     * [chapterId]/[chapterPageIndex] do), mirrored to a manga/chapter session store for normal
     * reader reopen, and persisted as individual primitive [SavedStateHandle] entries via
     * [ReaderTimerStateCodec] — never as a single Parcelable/Serializable object.
     * Counts only while [ReaderTimerSession.isActivelyCounting] AND the reader is foregrounded; see
     * `onReaderForeground`/`onReaderBackground`, called from ReaderActivity's lifecycle callbacks.
     */
    private val timerCoordinator = ReaderTimerCoordinator(
        scope = viewModelScope,
        clock = readerTimerClockOverride ?: SystemReaderTimerClock,
        initialSession = ReaderTimerStateCodec.decode(
            phase = savedState.get<String>(ReaderTimerStateCodec.KEY_PHASE),
            totalMs = savedState.get<Long>(ReaderTimerStateCodec.KEY_TOTAL_MS),
            elapsedMs = savedState.get<Long>(ReaderTimerStateCodec.KEY_ELAPSED_MS),
            warningMinutesCsv = savedState.get<String>(ReaderTimerStateCodec.KEY_WARNING_MINUTES),
            finishChapter = savedState.get<Boolean>(ReaderTimerStateCodec.KEY_FINISH_CHAPTER),
            allowExtra = savedState.get<Boolean>(ReaderTimerStateCodec.KEY_ALLOW_EXTRA),
            firedWarningsCsv = savedState.get<String>(ReaderTimerStateCodec.KEY_FIRED_WARNINGS),
            extraUsed = savedState.get<Boolean>(ReaderTimerStateCodec.KEY_EXTRA_USED),
            pausedFrom = savedState.get<String>(ReaderTimerStateCodec.KEY_PAUSED_FROM),
            pauseReason = savedState.get<String>(ReaderTimerStateCodec.KEY_PAUSE_REASON),
        ),
        onPersist = { session ->
            val encoded = ReaderTimerStateCodec.encode(session)
            savedState[ReaderTimerStateCodec.KEY_PHASE] = encoded.phase
            savedState[ReaderTimerStateCodec.KEY_TOTAL_MS] = encoded.totalMs
            savedState[ReaderTimerStateCodec.KEY_ELAPSED_MS] = encoded.elapsedMs
            savedState[ReaderTimerStateCodec.KEY_WARNING_MINUTES] = encoded.warningMinutesCsv
            savedState[ReaderTimerStateCodec.KEY_FINISH_CHAPTER] = encoded.finishChapter
            savedState[ReaderTimerStateCodec.KEY_ALLOW_EXTRA] = encoded.allowExtra
            savedState[ReaderTimerStateCodec.KEY_FIRED_WARNINGS] = encoded.firedWarningsCsv
            savedState[ReaderTimerStateCodec.KEY_EXTRA_USED] = encoded.extraUsed
            savedState[ReaderTimerStateCodec.KEY_PAUSED_FROM] = encoded.pausedFrom
            savedState[ReaderTimerStateCodec.KEY_PAUSE_REASON] = encoded.pauseReason
            timerSessionKey?.let { key ->
                if (session.shouldCheckpointAfter(lastTimerCheckpoint)) {
                    ReaderTimerSessionStore.put(key, session)
                    lastTimerCheckpoint = session
                }
            }
        },
    )
    val timerState: StateFlow<ReaderTimerSession> = timerCoordinator.state

    // KMK v0.8.4: set false immediately before a previous-chapter or manual dialog chapter change,
    // read (and reset to the natural-progression default) by the chapter-identity subscription
    // above. loadNextChapter() never sets this — an automatic forward transition is always natural.
    @Volatile
    private var pendingChapterChangeIsNatural = true

    fun startTimer(durationMs: Long, warningPolicy: ReaderTimerWarningPolicy, gracePolicy: ReaderTimerGracePolicy) {
        timerCoordinator.start(durationMs, warningPolicy, gracePolicy)
    }
    fun pauseTimer() = timerCoordinator.pause()
    fun resumeTimer() = timerCoordinator.resume()
    fun resetTimer() = timerCoordinator.reset()
    fun stopTimer() = timerCoordinator.stop()

    private fun setTimerSessionKey(mangaId: Long, chapterId: Long) {
        val key = "$mangaId:$chapterId"
        val previousKey = timerSessionKey
        if (previousKey == key) return
        timerSessionKey = key
        lastTimerCheckpoint = null
        val session = timerState.value
        if (previousKey == null && !hasSavedTimerState && session.phase == ReaderTimerPhase.IDLE) {
            ReaderTimerSessionStore.get(key)?.let(timerCoordinator::restore)
        } else if (session.phase != ReaderTimerPhase.IDLE) {
            ReaderTimerSessionStore.put(key, session, replacingKey = previousKey)
            lastTimerCheckpoint = session
        }
        // Asynchronous initialization can finish after the reader has already paused.
        if (readerInForeground) timerCoordinator.onReaderForeground()
    }

    /** Called from ReaderActivity.onResume. Idempotent. */
    fun onReaderForeground() {
        readerInForeground = true
        if (scheduleEvaluationJob?.isActive != true) {
            scheduleEvaluationJob = viewModelScope.launch {
                while (true) {
                    // Schedule windows are minute-granular. Recalculate against local time at each boundary.
                    delay(60_000L - Math.floorMod(System.currentTimeMillis(), 60_000L))
                    evaluateSchedule()
                }
            }
        }
        timerCoordinator.onReaderForeground()
        scheduleGraceCoordinator.onReaderForeground() // KMK v0.8.5
        state.value.viewerChapters
            ?.let { listOfNotNull(it.prevChapter, it.currChapter, it.nextChapter) }
            ?.forEach { it.pageLoader?.onReaderForeground() }
    }

    /** Called from ReaderActivity.onPause/onStop. Idempotent. */
    fun onReaderBackground() {
        readerInForeground = false
        scheduleEvaluationJob?.cancel()
        scheduleEvaluationJob = null
        timerCoordinator.onReaderBackground()
        scheduleGraceCoordinator.onReaderBackground() // KMK v0.8.5
        state.value.viewerChapters
            ?.let { listOfNotNull(it.prevChapter, it.currChapter, it.nextChapter) }
            ?.forEach { it.pageLoader?.onReaderBackground() }
    }
    // KMK <--

    // KMK v0.8.5 -->
    /**
     * Optional reading schedule enforcement. Deliberately a *second, independent* instance of the
     * same [ReaderTimerCoordinator]/[ReaderTimerReducer] used by the manual timer above — not a
     * schedule branch added to the reducer itself. When the schedule becomes RESTRICTED, this
     * coordinator starts directly in chapter grace using the timer reducer. The
     * session ends non-destructively at the next chapter boundary. Kept fully separate from the
     * manual timer's session/state so a schedule restriction can never stomp a user-started timer,
     * and vice versa. The coordinator is restored from the same primitive SavedStateHandle contract
     * as the manual timer, so an interrupted grace period is not silently discarded on recreation.
     */
    private val scheduleGraceCoordinator = ReaderTimerCoordinator(
        scope = viewModelScope,
        clock = readerTimerClockOverride ?: SystemReaderTimerClock,
        initialSession = restoreScheduleGraceState(),
        onPersist = ::persistScheduleGraceState,
    )
    val scheduleGraceState: StateFlow<ReaderTimerSession> = scheduleGraceCoordinator.state

    // KMK v0.8.7-fix1 -->
    /**
     * This reader session's [ReaderScheduleEntitlement]. Owned directly by this ViewModel instance
     * (not the coordinator or a persisted preference) so it survives rotation/recreation exactly the
     * way this ViewModel itself does, but is never reused across a genuinely new reader session (a
     * new manga, or the same manga reopened after fully leaving the reader, always gets a fresh
     * `ReaderViewModel` and therefore starts back at [ReaderScheduleEntitlement.NotStarted]).
     *
     * Replaces the old, buggy `restricted && coordinator.state.value.phase == IDLE` check — see
     * [ReaderScheduleEntitlement]'s class doc for the confirmed defect this fixes.
     */
    @Volatile
    private var scheduleEntitlement: ReaderScheduleEntitlement = savedState
        .get<String>(KEY_SCHEDULE_ENTITLEMENT)
        ?.let { runCatching { ReaderScheduleEntitlement.valueOf(it) }.getOrNull() }
        ?: ReaderScheduleEntitlement.NotStarted

    private fun scheduleGraceKey(timerKey: String): String =
        timerKey.replace("reader_timer_", "reader_schedule_grace_")

    private fun restoreScheduleGraceState(): ReaderTimerSession = ReaderTimerStateCodec.decode(
        phase = savedState.get<String>(scheduleGraceKey(ReaderTimerStateCodec.KEY_PHASE)),
        totalMs = savedState.get<Long>(scheduleGraceKey(ReaderTimerStateCodec.KEY_TOTAL_MS)),
        elapsedMs = savedState.get<Long>(scheduleGraceKey(ReaderTimerStateCodec.KEY_ELAPSED_MS)),
        warningMinutesCsv = savedState.get<String>(scheduleGraceKey(ReaderTimerStateCodec.KEY_WARNING_MINUTES)),
        finishChapter = savedState.get<Boolean>(scheduleGraceKey(ReaderTimerStateCodec.KEY_FINISH_CHAPTER)),
        allowExtra = savedState.get<Boolean>(scheduleGraceKey(ReaderTimerStateCodec.KEY_ALLOW_EXTRA)),
        firedWarningsCsv = savedState.get<String>(scheduleGraceKey(ReaderTimerStateCodec.KEY_FIRED_WARNINGS)),
        extraUsed = savedState.get<Boolean>(scheduleGraceKey(ReaderTimerStateCodec.KEY_EXTRA_USED)),
        pausedFrom = savedState.get<String>(scheduleGraceKey(ReaderTimerStateCodec.KEY_PAUSED_FROM)),
        pauseReason = savedState.get<String>(scheduleGraceKey(ReaderTimerStateCodec.KEY_PAUSE_REASON)),
    )

    private fun persistScheduleGraceState(session: ReaderTimerSession) {
        val encoded = ReaderTimerStateCodec.encode(session)
        savedState[scheduleGraceKey(ReaderTimerStateCodec.KEY_PHASE)] = encoded.phase
        savedState[scheduleGraceKey(ReaderTimerStateCodec.KEY_TOTAL_MS)] = encoded.totalMs
        savedState[scheduleGraceKey(ReaderTimerStateCodec.KEY_ELAPSED_MS)] = encoded.elapsedMs
        savedState[scheduleGraceKey(ReaderTimerStateCodec.KEY_WARNING_MINUTES)] = encoded.warningMinutesCsv
        savedState[scheduleGraceKey(ReaderTimerStateCodec.KEY_FINISH_CHAPTER)] = encoded.finishChapter
        savedState[scheduleGraceKey(ReaderTimerStateCodec.KEY_ALLOW_EXTRA)] = encoded.allowExtra
        savedState[scheduleGraceKey(ReaderTimerStateCodec.KEY_FIRED_WARNINGS)] = encoded.firedWarningsCsv
        savedState[scheduleGraceKey(ReaderTimerStateCodec.KEY_EXTRA_USED)] = encoded.extraUsed
        savedState[scheduleGraceKey(ReaderTimerStateCodec.KEY_PAUSED_FROM)] = encoded.pausedFrom
        savedState[scheduleGraceKey(ReaderTimerStateCodec.KEY_PAUSE_REASON)] = encoded.pauseReason
    }

    private val mutableIsReadingBlockedBySchedule = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** True when this reader session must not display readable chapter content — see [ReaderScheduleEntitlement.blocksReading]. */
    val isReadingBlockedBySchedule: StateFlow<Boolean> = mutableIsReadingBlockedBySchedule.asStateFlow()

    /**
     * Re-evaluates the reading schedule against the current local time. Call from
     * ReaderActivity.onCreate/onResume and whenever the schedule settings change.
     *
     * Idempotent: calling this repeatedly (rotation, background/foreground, resume) with an
     * unchanged schedule result is a no-op on [scheduleEntitlement] beyond the pure transition table
     * in [ReaderScheduleEntitlement.next] already being stable for a repeated identical input, and
     * never starts a second grace timer (the underlying [scheduleGraceCoordinator] only ever starts
     * once per grace period — see its own idempotency guarantees).
     */
    fun evaluateSchedule() {
        val schedule = ReaderSchedule(
            enabled = readerPreferences.readingScheduleEnabled().get(),
            mode = ReaderScheduleStore.parseMode(readerPreferences.readingScheduleMode().get()),
            windows = ReaderScheduleStore.parseWindows(readerPreferences.readingScheduleWindows().get()),
        )
        val result = ReaderScheduleResolver.resolve(schedule, java.time.LocalDateTime.now())
        val graceConsumed = scheduleGraceCoordinator.state.value.phase == ReaderTimerPhase.EXPIRED
        val previousEntitlement = scheduleEntitlement
        val nextEntitlement = ReaderScheduleEntitlement.next(previousEntitlement, result, graceConsumed)
        scheduleEntitlement = nextEntitlement
        savedState[KEY_SCHEDULE_ENTITLEMENT] = nextEntitlement.name

        // KMK v0.8.7-fix1: only OpenedWhileAllowed -> RESTRICTED (a session that was already active
        // and allowed) may start the chapter-grace coordinator. A session that starts at
        // OpenedWhileRestricted never starts it — it is blocked immediately with no grace at all.
        if (
            nextEntitlement == ReaderScheduleEntitlement.CurrentChapterGrace &&
            scheduleGraceCoordinator.state.value.phase == ReaderTimerPhase.IDLE
        ) {
            scheduleGraceCoordinator.startChapterGrace()
        } else if (nextEntitlement == ReaderScheduleEntitlement.OpenedWhileAllowed && scheduleGraceCoordinator.state.value.phase != ReaderTimerPhase.IDLE) {
            // Schedule reverted to ALLOWED/DISABLED before grace ever started for this session (only
            // reachable from OpenedWhileAllowed -> OpenedWhileAllowed, i.e. never actually entered
            // grace) — reset defensively in case a prior evaluation left a stale coordinator state.
            scheduleGraceCoordinator.reset()
        }

        mutableIsReadingBlockedBySchedule.value = nextEntitlement.blocksReading
        if (nextEntitlement.blocksReading && !previousEntitlement.blocksReading) {
            dismissAlternateSourcePresentation()
        }
    }

    /**
     * The real enforcement gate — checked directly by every chapter-loading entry point
     * ([init], [loadAdjacent]), not just the visual overlay in `ReaderActivity`. The overlay alone
     * only *covers* already-loaded content; without this check a manual chapter-dialog selection or
     * a deep-link-triggered initial load could still load a new chapter underneath it.
     *
     * `ReaderActivity.onCreate` calls [evaluateSchedule] before [init], so [scheduleEntitlement] is
     * always resolved before this is ever consulted — never defaults to "not blocked" by omission.
     */
    private fun isChapterNavigationBlockedBySchedule(): Boolean = scheduleEntitlement.blocksReading

    // Call on main before publishing a different chapter. The attempted transition consumes grace,
    // so the loading chapter cannot become readable even if it was already preloaded.
    private fun canPublishChapterForSchedule(currentChapterId: Long?, nextChapterId: Long?): Boolean {
        evaluateSchedule()
        if (scheduleEntitlement == ReaderScheduleEntitlement.CurrentChapterGrace &&
            currentChapterId != null && nextChapterId != currentChapterId
        ) {
            scheduleGraceCoordinator.finishChapterGrace()
            evaluateSchedule()
        }
        return !isChapterNavigationBlockedBySchedule()
    }
    // KMK <--

    // KMK v0.8.8 -->
    /**
     * Dedup guard: the chapter id the completion prompt has already been shown (or evaluated and
     * intentionally not shown) for. `updateChapterProgress` can run more than once for the same
     * chapter/page (e.g. page-status recomposition), and process-restore/rotation replays the same
     * chapter identity — this ensures the prompt is offered at most once per genuine completion,
     * never twice for the same one.
     */
    @Volatile
    private var ratingPromptEvaluatedForChapterId: Long? = null

    // KMK v0.8.10: the prompt is deferred to reader-exit (see ChapterCompletionPromptReducer) —
    // this field replaces the old "set dialog immediately" behavior. Access is confined to the
    // main thread (maybeShowChapterCompletionRatingPrompt runs its state-touching tail via
    // withUIContext, and takePendingChapterCompletionRatingPromptForExit is only ever called from
    // ReaderActivity.finish(), itself always on the main thread), so no additional synchronization
    // is needed beyond @Volatile for cross-thread visibility.
    @Volatile
    private var chapterCompletionPromptState: ChapterCompletionPromptState = ChapterCompletionPromptState.None

    private suspend fun maybeShowChapterCompletionRatingPrompt(
        route: ReaderRouteState,
        readerChapter: ReaderChapter,
        pageIndex: Int,
        hasExtraPage: Boolean,
        isErrorPage: Boolean,
    ) {
        val chapterId = readerChapter.chapter.id ?: return
        if (ratingPromptEvaluatedForChapterId == chapterId) return
        ratingPromptEvaluatedForChapterId = chapterId

        // The prompt is optional and is owned by Recommendation Settings. Read the preference at
        // evaluation time so a settings change applies to a newly completed chapter immediately.
        if (!sourcePreferencesForRatingPrompt.chapterCompletionRatingPromptEnabled().get()) return

        // KMK v0.8.7-fix1: the prompt must never itself become a schedule-bypass vector — if this
        // session is currently blocked from reading, do not offer a rating prompt either. Reuses the
        // exact same gate every chapter-navigation entry point already checks, rather than adding a
        // second, possibly-divergent check.
        if (!canOfferAlternateSourceGapAction()) return

        val isGenuine = LatestChapterCompletionPolicy.isGenuineLatestChapterCompletion(
            pageIndex = pageIndex,
            lastPageIndex = readerChapter.pages?.lastIndex,
            hasExtraPage = hasExtraPage,
            hasNextChapter = route.viewerChapters?.nextChapter != null,
            isErrorPage = isErrorPage,
            currentChapterNumber = readerChapter.chapter.chapter_number,
            nextChapterNumber = route.viewerChapters?.nextChapter?.chapter?.chapter_number,
        )
        if (!isGenuine) return

        val mangaId = route.manga.id
        // Completion prompts are onboarding for unrated manga, not a reread-time rating editor.
        // Apply the same confirmed-group target resolution used by the rating action so a rating
        // saved on another confirmed version suppresses the prompt for this version too.
        val existingRatings = ratingTargets(route.manga).map { target ->
            getMangaTasteForRatingPrompt.await(target.source, target.url)?.rating?.let(MangaRating::fromValue)
        }
        if (!ChapterCompletionRatingPolicy.shouldShowPrompt(existingRatings)) return
        // KMK v0.8.10: record the pending completion only — do NOT interrupt the reader. The
        // dialog is shown later, when the reader is actually left (see
        // takePendingChapterCompletionRatingPromptForExit / ReaderActivity.finish()).
        withUIContext {
            chapterCompletionPromptState = ChapterCompletionPromptReducer.onGenuineCompletion(
                chapterCompletionPromptState,
                mangaId,
            )
        }
    }

    /**
     * Called by [ReaderActivity.finish] when the user is actually leaving the reader. Returns the
     * manga id to show the rating prompt for, or null if there is nothing pending (the caller
     * should proceed with a normal, immediate finish). Consuming is destructive: a second call in
     * the same lifecycle always returns null, so the prompt is offered at most once per genuine
     * completion, exactly like before this change — only the *timing* moved from mid-read to exit.
     */
    fun takePendingChapterCompletionRatingPromptForExit(): Long? {
        val (mangaId, next) = ChapterCompletionPromptReducer.takeOnExit(chapterCompletionPromptState)
        chapterCompletionPromptState = next
        return mangaId
    }

    /** Shows the rating prompt dialog now. Only ever called right after [takePendingChapterCompletionRatingPromptForExit] returns non-null. */
    fun showChapterCompletionRatingPromptNow(mangaId: Long) {
        mutableState.update { it.copy(dialog = Dialog.ChapterCompletionRating(mangaId)) }
    }

    /**
     * Fences a chapter-completion prompt action against duplicate taps and stale-dismiss races.
     * Returns true and synchronously marks the dialog `isProcessing` if this call may proceed;
     * returns false if an action for the same [mangaId] is already in flight (the caller must
     * then no-op). Every action must resolve through [resolveChapterCompletionPromptAction]
     * (success or failure) so the fence never gets stuck.
     */
    private fun beginChapterCompletionPromptAction(mangaId: Long): Boolean {
        var began = false
        mutableState.update { current ->
            if (ChapterCompletionRatingActionGate.canBegin(current.dialog, mangaId)) {
                began = true
                current.copy(dialog = (current.dialog as Dialog.ChapterCompletionRating).copy(isProcessing = true))
            } else {
                current
            }
        }
        return began
    }

    /**
     * Applies [onStillPending] only if the prompt for [mangaId] is still the exact dialog this
     * action started against (not dismissed, not superseded) -- otherwise the write already
     * happened and is preserved, but the now-stale dialog transition is dropped so a dismissed
     * or already-advanced prompt can never be resurrected by a delayed callback.
     */
    private fun resolveChapterCompletionPromptAction(mangaId: Long, onStillPending: () -> Dialog?) {
        mutableState.update { current ->
            if (ChapterCompletionRatingActionGate.isStillPending(current.dialog, mangaId)) {
                current.copy(dialog = onStillPending())
            } else {
                current
            }
        }
    }

    /** Commits [rating] via the same exclusive-rating mutation MangaScreenModel/LovedMangaScreenModel already use — no parallel rating path. */
    fun rateFromChapterCompletionPrompt(mangaId: Long, rating: MangaRating) {
        if (!beginChapterCompletionPromptAction(mangaId)) return
        val currentManga = manga
        viewModelScope.launchNonCancellable {
            if (currentManga != null && currentManga.id == mangaId) {
                // KMK v0.8.21-fix3: R1 correction -- Not Interested is a real MangaRating value;
                // this prompt still only ever offers Love/Like/Dislike, but the journal/write path
                // below is the same single-store rating change every other rating uses now, no
                // second legacy-preference write to keep in sync.
                val targets = ratingTargets(currentManga)
                val decision = ChapterCompletionRatingPolicy.decide(
                    existingRatings = targets.map { target ->
                        getMangaTasteForRatingPrompt.await(target.source, target.url)?.rating?.let(MangaRating::fromValue)
                    },
                    selectedRating = rating,
                    followUpEnabled = sourcePreferencesForRatingPrompt.chapterCompletionRatingOtherVersionsPromptEnabled().get(),
                )
                if (decision == ChapterCompletionRatingPolicy.Decision.NO_OP_ALREADY_RATED) {
                    withUIContext { resolveChapterCompletionPromptAction(mangaId) { null } }
                    return@launchNonCancellable
                }
                try {
                    setMangaTasteBatch.awaitWithUndo(
                        targets,
                        rating,
                        exh.util.EvaluationModeJournalRecorder.recordRatingWrites(rating, targets.size),
                    )
                    if (rating != MangaRating.NOT_INTERESTED) {
                        confirmedGroupLocalTrackingPropagator.ensureTrackedForRating(targets)
                    }
                    propagateConfirmedLocalTracking(currentManga)
                } catch (e: Throwable) {
                    rethrowIfFatal(e)
                    resolveChapterCompletionPromptAction(mangaId) { Dialog.ChapterCompletionRating(mangaId, isProcessing = false) }
                    eventChannel.send(Event.ChapterCompletionActionFailed)
                    return@launchNonCancellable
                }
                // KMK v0.8.8: reusing the same GetCrossSourceMangaLinks lookup LovedMangaScreenModel
                // already relies on for hasConfirmedGroup, not a new duplicate check.
                // KMK v0.8.17-fix1: step 2 is now always offered after a successful rating -- a
                // confirmed group only changes which honest wording ReaderActivity shows (see
                // Dialog.ChapterCompletionRatingGroupOffer). Previously, no confirmed group meant no
                // offer at all, even though the same CrossExtensionMatchScreen route can search live
                // for other versions regardless of whether a group is already confirmed.
                if (decision != ChapterCompletionRatingPolicy.Decision.APPLY_WITH_FOLLOW_UP) {
                    withUIContext { resolveChapterCompletionPromptAction(mangaId) { null } }
                    return@launchNonCancellable
                }
                val groupLink = getCrossSourceMangaLinks.awaitBySourceUrl(currentManga.source, currentManga.url)
                val hasConfirmedGroup = groupLink?.let { link ->
                    getCrossSourceMangaLinks.awaitByGroupId(link.groupId).any { member ->
                        (member.source != currentManga.source || member.url != currentManga.url) &&
                            crossSourceIdentityAuthorizationResolver.isConfirmed(
                                currentManga.source,
                                currentManga.url,
                                member.source,
                                member.url,
                            )
                    }
                } == true
                withUIContext {
                    resolveChapterCompletionPromptAction(mangaId) {
                        Dialog.ChapterCompletionRatingGroupOffer(mangaId, rating.value, hasConfirmedGroup)
                    }
                }
            } else {
                withUIContext { mutableState.update { it.copy(dialog = null) } }
            }
        }
    }

    private suspend fun ratingTargets(manga: Manga): List<Manga> = if (
        sourcePreferencesForRatingPrompt.confirmedTrackedVersionRatingPropagationEnabled().get()
    ) {
        confirmedMangaGroupTargets.await(manga)
    } else {
        listOf(manga)
    }

    private suspend fun propagateConfirmedLocalTracking(manga: Manga) {
        if (!sourcePreferencesForRatingPrompt.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()) return
        confirmedGroupLocalTrackingPropagator.propagateIfAnyTracked(confirmedMangaGroupTargets.await(manga))
    }

    // KMK v0.8.21-fix3: R1 correction -- this previously wrote ONLY to the legacy
    // seenRecommendationMangaKeys preference and never touched MangaTaste at all, a genuine
    // dangling writer the corrected architecture cannot allow (manga-detail state trusts
    // MangaTaste.rating exclusively). Now routes through the same setMangaTasteInteractor/
    // buildRatingChange path every other rating action uses, with
    // MangaRating.NOT_INTERESTED.value as the target rating.
    fun markNotInterestedFromChapterCompletionPrompt(mangaId: Long) {
        if (!beginChapterCompletionPromptAction(mangaId)) return
        val currentManga = manga
        viewModelScope.launchNonCancellable {
            if (currentManga != null && currentManga.id == mangaId) {
                try {
                    val targets = ratingTargets(currentManga)
                    val decision = ChapterCompletionRatingPolicy.decide(
                        existingRatings = targets.map { target ->
                            getMangaTasteForRatingPrompt.await(target.source, target.url)?.rating?.let(MangaRating::fromValue)
                        },
                        selectedRating = MangaRating.NOT_INTERESTED,
                        followUpEnabled = sourcePreferencesForRatingPrompt.chapterCompletionRatingOtherVersionsPromptEnabled().get(),
                    )
                    if (decision == ChapterCompletionRatingPolicy.Decision.NO_OP_ALREADY_RATED) {
                        withUIContext { resolveChapterCompletionPromptAction(mangaId) { null } }
                        return@launchNonCancellable
                    }
                    setMangaTasteBatch.awaitWithUndo(
                        targets,
                        MangaRating.NOT_INTERESTED,
                        exh.util.EvaluationModeJournalRecorder.recordRatingWrites(MangaRating.NOT_INTERESTED, targets.size),
                    )
                    propagateConfirmedLocalTracking(currentManga)
                    if (decision == ChapterCompletionRatingPolicy.Decision.APPLY_WITH_FOLLOW_UP) {
                        val groupLink = getCrossSourceMangaLinks.awaitBySourceUrl(currentManga.source, currentManga.url)
                        val hasConfirmedGroup = groupLink?.let { link ->
                            getCrossSourceMangaLinks.awaitByGroupId(link.groupId).any { member ->
                                (member.source != currentManga.source || member.url != currentManga.url) &&
                                    crossSourceIdentityAuthorizationResolver.isConfirmed(
                                        currentManga.source,
                                        currentManga.url,
                                        member.source,
                                        member.url,
                                    )
                            }
                        } == true
                        withUIContext {
                            resolveChapterCompletionPromptAction(mangaId) {
                                Dialog.ChapterCompletionRatingGroupOffer(
                                    mangaId,
                                    MangaRating.NOT_INTERESTED.value,
                                    hasConfirmedGroup,
                                )
                            }
                        }
                    } else {
                        withUIContext { resolveChapterCompletionPromptAction(mangaId) { null } }
                    }
                } catch (e: Throwable) {
                    // Rethrows CancellationException and genuine fatal VM errors; only a
                    // recoverable, non-fatal failure reaches the truthful-error path below.
                    rethrowIfFatal(e)
                    resolveChapterCompletionPromptAction(mangaId) { Dialog.ChapterCompletionRating(mangaId, isProcessing = false) }
                    eventChannel.send(Event.ChapterCompletionActionFailed)
                }
            } else {
                withUIContext { mutableState.update { it.copy(dialog = null) } }
            }
        }
    }

    /** Dismisses the prompt (either step) without rating. Retains any rating already committed in step 1 — this only ever clears the dialog, never undoes a prior successful setMangaTasteInteractor.await(...) call. */
    fun dismissChapterCompletionPrompt() {
        mutableState.update { it.copy(dialog = null) }
    }
    // KMK <--

    // KMK -->
    fun handleDownloadAction(chapter: Chapter, action: ChapterDownloadAction) {
        when (action) {
            ChapterDownloadAction.START -> downloadChapter(chapter)
            ChapterDownloadAction.START_NOW -> downloadManager.startDownloadNow(chapter.id)
            ChapterDownloadAction.CANCEL -> cancelDownload(chapter.id)
            ChapterDownloadAction.DELETE -> deleteChapter(chapter)
        }
    }

    /**
     * @param chapter the chapter to download.
     */
    private fun downloadChapter(chapter: Chapter) {
        viewModelScope.launch {
            val manga = manga?.let {
                if (it.source == MERGED_SOURCE_ID) {
                    state.value.mergedManga?.get(chapter.mangaId) ?: return@launch
                } else {
                    it
                }
            } ?: return@launch
            downloadManager.downloadChapters(manga, listOf(chapter))
            downloadManager.startDownloads()
        }
    }

    private fun cancelDownload(chapterId: Long) {
        viewModelScope.launch {
            val activeDownload = downloadManager.getQueuedDownloadOrNull(chapterId) ?: return@launch
            downloadManager.cancelQueuedDownloads(listOf(activeDownload))
            // TODO: updateDownloadState(activeDownload.apply { status = Download.State.NOT_DOWNLOADED })
        }
    }

    private fun deleteChapter(chapter: Chapter) {
        viewModelScope.launchNonCancellable {
            try {
                val manga = if (manga?.source == MERGED_SOURCE_ID) {
                    state.value.mergedManga?.get(chapter.mangaId) ?: return@launchNonCancellable
                } else {
                    manga ?: return@launchNonCancellable
                }
                val source = sourceManager.get(manga.source) ?: return@launchNonCancellable
                downloadManager.deleteChapters(
                    listOf(chapter),
                    manga,
                    source,
                    ignoreCategoryExclusion = true,
                )
//                // KMK -->
//                if (source.isLocal()) {
//                    // TODO: Refresh chapters state for Local source
//                    fetchChaptersFromSource()
//                }
//                // KMK <--
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e)
            }
        }
    }
    // KMK <--

    /**
     * The time the chapter was started reading
     */
    private var chapterReadStartTime: Long? = null

    private val unfilteredChapterList: List<Chapter>
        get() = activeRoute?.unfilteredChapterList.orEmpty()

    /**
     * Chapter list for the active manga. It's retrieved lazily and should be accessed for the first
     * time in a background thread to avoid blocking the UI.
     */
    private val chapterList: List<ReaderChapter>
        get() = activeRoute?.chapterList.orEmpty()

    val incognitoMode: Boolean
        get() = activeRoute?.incognitoMode ?: false

    // KMK v0.8.25: per-series reader presets
    // Created only when a series is opened, and a missing preference store only means no preset, never a crash.
    private val readerPresetsHolder = lazy<exh.reader.presets.ReaderPresets?> {
        try {
            exh.reader.presets.ReaderPresets()
        } catch (e: Exception) {
            null
        }
    }
    private val downloadAheadAmount = downloadPreferences.autoDownloadWhileReading.get()

    // KMK: groupId is null while the two sources aren't grouped yet; Use as main then asks "Treat these as the same manga?"
    internal data class MainSourceChoice(val groupId: String?, val session: ReaderMainPair)

    internal data class SameMangaPrompt(
        val choice: MainSourceChoice,
        val originTitle: String,
        val originSource: String,
        val targetTitle: String,
        val targetSource: String,
    )

    private val mutableSameMangaPrompt = MutableStateFlow<SameMangaPrompt?>(null)
    internal val sameMangaPrompt = mutableSameMangaPrompt.asStateFlow()

    private val groupPrimaries by lazy { Injekt.get<tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary>() }
    private val mutableMainSourceGroup = MutableStateFlow<MainSourceChoice?>(null)
    internal val mainSourceGroup = mutableMainSourceGroup.asStateFlow()
    private var mainSourceLookup: Job? = null
    internal var finishAfterMainSave = false
    internal var savingMainSource = false
        private set
    private var chosenMainId: Long? = null

    internal fun takeMainForExit(): Long? {
        val chosen = chosenMainId ?: return null
        chosenMainId = null
        return chosen.takeIf { mainSourceSession()?.targetId == it }
    }

    init {
        alternateSourceReaderState
            .onEach { machineState ->
                refreshMainSourceAction()
                val retainFailedEntryChoice = machineState.phase == AlternateSourceReaderPhase.DEGRADED &&
                    machineState.failureReason == AlternateSourceReaderFailureReason.ROUTE_UNAVAILABLE &&
                    retainedAlternateSourceSelection != null
                if (
                    machineState.session == null && machineState.phase != AlternateSourceReaderPhase.RESOLVING_ENTRY &&
                    !retainFailedEntryChoice
                ) {
                    clearAlternateSourceSelectionTokens()
                }
            }
            .launchIn(viewModelScope)

        // To save state
        state.map { it.viewerChapters?.currChapter }
            .distinctUntilChanged()
            .filterNotNull()
            // SY -->
            .drop(1) // allow the loader to set the first page and chapter id
            // SY <-
            .onEach { currentChapter ->
                if (chapterPageIndex >= 0) {
                    // Restore from SavedState
                    currentChapter.requestedPage = chapterPageIndex
                } else if (!currentChapter.chapter.read) {
                    currentChapter.requestedPage = currentChapter.chapter.last_page_read
                }
                if (!incognitoMode) chapterId = currentChapter.chapter.id!!
                setTimerSessionKey(state.value.manga?.id ?: return@onEach, chapterId)
                // KMK v0.8.4: every real chapter-identity change feeds the reading timer's
                // chapter-grace boundary detection. Only an automatic forward "next chapter"
                // transition (pendingChapterChangeIsNatural) may consume the one-extra-chapter
                // allowance — previous-chapter navigation and manual ChapterListDialog selection
                // still end/reset grace but must never grant the extra (see loadNextChapter/
                // loadPreviousChapter/loadNewChapterFromDialog, which set this flag before calling
                // loadAdjacent()).
                val isNatural = pendingChapterChangeIsNatural
                pendingChapterChangeIsNatural = true // reset to the safe default for the next change
                timerCoordinator.onChapterChanged(chapterId.toString(), isNatural)
            }
            .launchIn(viewModelScope)

        // SY -->
        state.mapLatest { it.ehAutoscrollFreq }
            .distinctUntilChanged()
            .drop(1)
            .onEach { text ->
                val parsed = text.toDoubleOrNull()

                if (parsed == null || parsed <= 0 || parsed > 9999) {
                    readerPreferences.autoscrollInterval.set(-1f)
                    mutableState.update { it.copy(isAutoScrollEnabled = false) }
                } else {
                    readerPreferences.autoscrollInterval.set(parsed.toFloat())
                    mutableState.update { it.copy(isAutoScrollEnabled = true) }
                }
            }
            .launchIn(viewModelScope)
        // SY <--
    }

    override fun onCleared() {
        if (readerPresetsHolder.isInitialized()) readerPresetsHolder.value?.endSession()
        alternateSourceCandidateGeneration++
        alternateSourceCommandGeneration++
        alternateSourceCandidateJob?.cancel()
        alternateSourceReaderCandidateGateway.cancelLiveSearch()
        alternateSourceCommandJob?.cancel()
        clearAlternateSourceSelectionTokens()
        alternateSourceReaderCoordinator.dismiss()
        routeOwner.close()
        val route = activeRoute
        activeRoute = null
        route?.release()
        // KMK v0.8.7-fix1: reader close/destroy clears this session's schedule entitlement. Since a
        // new reader always gets a brand-new ReaderViewModel instance (starting at NotStarted), this
        // is mostly documentation of intent rather than something a later call can observe — but it
        // guarantees this instance can never be reused to grant a second allowance if some future
        // caller path were to hold a reference to it past onCleared.
        scheduleEntitlement = ReaderScheduleEntitlement.Closed
    }

    private val downloadCleanupLock = Mutex()

    // KMK -->
    private val finishedDownloadRemoval = Mutex()

    @Volatile
    private var finishedDownloadRemovalRequested = false

    /** A finished chapter was kept because its pages may be on screen; page turns retry until it's gone. */
    @Volatile
    private var finishedDownloadKeptOnScreen = false

    private val finishedDownloadRetryScheduled = java.util.concurrent.atomic.AtomicBoolean(false)
    private val finishedDownloadRetryWanted = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Entries a pass couldn't settle, with when; retried at most every [unsettledDownloadRetryIntervalMs]. */
    private val unsettledFinishedDownloads = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    private fun unsettledRetryDue(id: Long, now: Long): Boolean =
        unsettledFinishedDownloads[id]?.let { now - it >= unsettledDownloadRetryIntervalMs } ?: true

    @androidx.annotation.VisibleForTesting
    internal var unsettledDownloadRetryIntervalMs = 10_000L

    /** Route replacements under way; a removal pass deletes nothing meanwhile, since they may open the same files. */
    private val routesBeingBuilt = java.util.concurrent.atomic.AtomicInteger(0)

    /** The removal pass now deleting downloads, if any; a route being built waits for it. */
    @Volatile
    private var downloadRemovalInProgress: CompletableDeferred<Unit>? = null
    // KMK <--

    // KMK -->
    /**
     * Page saves run off Main and can finish out of order. Each page that will be saved gets a number on Main,
     * and the latest one per chapter id is kept with its page. Only the latest may move the saved page; a
     * delayed completion saves the latest page instead of its own. Saves are serialized by [progressSaveLock].
     */
    private data class PageSelection(val serial: Long, val pageIndex: Int)
    private val pageSelectionSerial = java.util.concurrent.atomic.AtomicLong()
    private val latestPageSelection = java.util.concurrent.ConcurrentHashMap<Long, PageSelection>()
    private val progressSaveLock = Mutex()
    // KMK <--

    @Volatile
    private var downloadCleanupRequested = false

    @Volatile
    private var closingReadRoute: ReaderRouteState? = null

    fun onActivityFinish(previewRequested: Boolean = false) {
        // A failed preview launch can finish before its route commits. Conversely, a failed
        // ordinary launch can leave a preview route active.
        val preview = previewRequested ||
            (activeRoute?.preview ?: (savedState.get<Boolean>(ReaderActivity.EXTRA_PREVIEW) == true))
        if (!preview) {
            activeRoute?.let { closingReadRoute = it }
            downloadCleanupRequested = true
        }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    if (!preview) downloadCleanupLock.withLock { downloadManager.deletePendingChapters() }
                } finally {
                    tempFileManager.deleteTempFiles()
                }
            }
        }
    }

    /**
     * Whether this presenter is initialized yet.
     */
    fun needsInit(): Boolean {
        return activeRoute == null
    }

    /**
     * Initializes this presenter with the given [mangaId] and [initialChapterId]. This method will
     * fetch the manga from the database and initialize the initial chapter.
     */
    suspend fun init(
        mangaId: Long,
        initialChapterId: Long,
        page: Int?,
        ocrTarget: OcrReaderTarget? = null,
        preview: Boolean = false,
        comparisonOriginId: Long? = null,
    ): Result<Boolean> {
        if (!needsInit()) return Result.success(true)
        val recoveryId = savedState.get<Long>(KEY_ROUTE_MANGA_ID) ?: mangaId
        val recoveryAllowed = !preview && chapterId >= 0 &&
            !getIncognitoState.await(getManga.await(recoveryId)?.source)
        val requestedChapterId = chapterId.takeUnless { it == -1L || !recoveryAllowed } ?: initialChapterId
        // Incognito/preview routes must never consume or create a recovery checkpoint. Resolve
        // the source-specific setting from the explicitly requested manga before restoring.
        val restoredPage = chapterPageIndex.takeIf {
            chapterId >= 0 && recoveryAllowed
        }
        // KMK -->
        val restoredMangaId = savedState.get<Long>(KEY_ROUTE_MANGA_ID)
            ?.takeIf { chapterId >= 0 && recoveryAllowed && it != mangaId }
        var replacement = replaceReaderRoute(
            restoredMangaId ?: mangaId,
            requestedChapterId,
            page,
            restoredPage,
            preview = preview,
            // The OCR target names one page; after moving on, restore the saved chapter without it.
            ocrTarget = ocrTarget?.takeIf { restoredMangaId == null && it.chapterId == requestedChapterId },
            requireExactChapter = restoredMangaId != null || comparisonOriginId != null,
            comparisonOriginId = comparisonOriginId.takeIf { restoredMangaId == null },
        )
        if (replacement is ReaderRouteReplacementResult.Failed &&
            (restoredMangaId != null || requestedChapterId != initialChapterId)
        ) {
            // The restored edition or chapter cannot reopen; reopen what the intent asked for.
            replacement = replaceReaderRoute(
                mangaId,
                initialChapterId,
                page,
                preview = preview,
                ocrTarget = ocrTarget,
                requireExactChapter = comparisonOriginId != null,
                comparisonOriginId = comparisonOriginId,
            )
        }
        // KMK <--
        return when (replacement) {
            is ReaderRouteReplacementResult.Applied -> {
                restoreAlternateSourceReaderSession()
                Result.success(true)
            }
            is ReaderRouteReplacementResult.Failed -> {
                if (replacement.cause is ReaderMangaUnavailableException) {
                    Result.success(false)
                } else {
                    Result.failure(replacement.cause)
                }
            }
            ReaderRouteReplacementResult.Stale,
            ReaderRouteReplacementResult.Closed,
            ReaderRouteReplacementResult.GenerationExhausted,
            -> Result.success(false)
        }
    }

    /** Replaces the active route when Android delivers a new reader intent to this activity. */
    suspend fun openFromIntent(
        mangaId: Long,
        chapterId: Long,
        page: Int?,
        preview: Boolean = false,
        ocrTarget: OcrReaderTarget? = null,
        comparisonOriginId: Long? = null,
    ): Result<Boolean> {
        return when (
            val replacement = replaceReaderRoute(
                mangaId,
                chapterId,
                page,
                preview = preview,
                ocrTarget = ocrTarget,
                requireExactChapter = comparisonOriginId != null,
                comparisonOriginId = comparisonOriginId,
            )
        ) {
            is ReaderRouteReplacementResult.Applied -> {
                restoreAlternateSourceReaderSession()
                Result.success(true)
            }
            is ReaderRouteReplacementResult.Failed -> {
                if (replacement.cause is ReaderMangaUnavailableException) {
                    Result.success(false)
                } else {
                    Result.failure(replacement.cause)
                }
            }
            ReaderRouteReplacementResult.Stale,
            ReaderRouteReplacementResult.Closed,
            ReaderRouteReplacementResult.GenerationExhausted,
            -> Result.success(false)
        }
    }

    private suspend fun replaceReaderRoute(
        mangaId: Long,
        requestedChapterId: Long,
        page: Int?,
        restoredPage: Int? = null,
        preview: Boolean = savedState.get<Boolean>(ReaderActivity.EXTRA_PREVIEW) == true,
        ocrTarget: OcrReaderTarget? = null,
        checkAlternatePage: Boolean = false,
        requireExactChapter: Boolean = false,
        comparisonOriginId: Long? = null,
        canCommit: () -> Boolean = { true },
    ): ReaderRouteReplacementResult {
        // KMK: counted until the new route is committed or discarded; see removeFinishedDownloadsOnce.
        routesBeingBuilt.incrementAndGet()
        try {
            return replaceReaderRouteNow(
                mangaId, requestedChapterId, page, restoredPage, preview, ocrTarget, checkAlternatePage,
                requireExactChapter, comparisonOriginId, canCommit,
            )
        } finally {
            routesBeingBuilt.decrementAndGet()
        }
    }

    private suspend fun replaceReaderRouteNow(
        mangaId: Long,
        requestedChapterId: Long,
        page: Int?,
        restoredPage: Int?,
        preview: Boolean,
        ocrTarget: OcrReaderTarget?,
        checkAlternatePage: Boolean,
        requireExactChapter: Boolean,
        comparisonOriginId: Long?,
        canCommit: () -> Boolean,
    ): ReaderRouteReplacementResult {
        var presetValues: Map<String, String> = emptyMap()
        return routeOwner.replace(
            build = { generation ->
                val candidate = buildReaderRoute(
                    mangaId,
                    requestedChapterId,
                    page,
                    generation,
                    restoredPage,
                    preview,
                    ocrTarget,
                    requireExactChapter,
                )
                try {
                    // KMK: keep the comparison local to the winning route. It is not a chapter bridge.
                    if (comparisonOriginId != null && !preview && comparisonOriginId != mangaId) {
                        candidate.comparison = ReaderMainPair.fromComparison(
                            getManga.await(comparisonOriginId),
                            candidate.manga,
                            generation,
                            preview,
                        )
                    }
                    if ((checkAlternatePage || comparisonOriginId != null) && candidate.selectedChapterId == requestedChapterId) {
                        candidate.viewerChapters?.currChapter?.let { chapter ->
                            // A changed page list must not turn a stale preview position into chapter completion.
                            chapter.requestedPage = ReaderInitialChapterPolicy.resolveAlternatePage(
                                chapter.requestedPage,
                                chapter.pages.orEmpty().size,
                            )
                        }
                    }
                    presetValues = readerPresetsHolder.value?.valuesFor(candidate.manga).orEmpty()
                    candidate
                } catch (e: Throwable) {
                    candidate.release()
                    throw e
                }
            },
            commit = { candidate, generation ->
                if (!canCommit()) throw CancellationException("Reader selection no longer current")
                val previous = activeRoute
                if (previous != null &&
                    !canPublishChapterForSchedule(previous.viewerChapters?.currChapter?.chapter?.id, candidate.selectedChapterId)
                ) {
                    throw CancellationException("Reading schedule blocks the new reader route")
                }
                // Only the winning generation may change global settings, before the viewer observes the new route.
                readerPresetsHolder.value?.applyValues(presetValues)
                commitReaderRoute(candidate, generation)
                savedState[ReaderActivity.EXTRA_PREVIEW] = preview
                if (candidate.incognitoMode) {
                    clearSessionRecovery()
                } else {
                    savedState[KEY_ROUTE_MANGA_ID] = candidate.manga.id
                }
            },
        )
    }

    private suspend fun switchReaderRoute(route: AlternateSourceReaderRoute): Int? =
        when (
            val result = replaceReaderRoute(
                route.mangaId,
                route.chapterId,
                route.pageIndex,
                checkAlternatePage = route.role == AlternateSourceReaderRouteRole.ALTERNATE,
                requireExactChapter = true,
            )
        ) {
            is ReaderRouteReplacementResult.Applied ->
                activeRoute
                    ?.takeIf { it.generation == result.generation }
                    ?.let { current ->
                        if (route.role == AlternateSourceReaderRouteRole.ALTERNATE && current.selectedChapterId == route.chapterId) {
                            current.viewerChapters?.currChapter?.requestedPage ?: route.pageIndex
                        } else {
                            route.pageIndex
                        }
                    }
            is ReaderRouteReplacementResult.Failed,
            ReaderRouteReplacementResult.Stale,
            ReaderRouteReplacementResult.Closed,
            ReaderRouteReplacementResult.GenerationExhausted,
            -> null
        }

    private suspend fun buildReaderRoute(
        mangaId: Long,
        requestedChapterId: Long,
        page: Int?,
        generation: Long,
        restoredPage: Int? = null,
        preview: Boolean,
        ocrTarget: OcrReaderTarget?,
        requireExactChapter: Boolean,
    ): ReaderRouteState {
        // KMK: its chapters are new objects a removal pass can't see, so it waits for one deleting now. A pass
        // that starts deleting later sees this build counted (replaceReaderRoute) and skips.
        downloadRemovalInProgress?.await()
        return buildReaderRouteNow(
            mangaId,
            requestedChapterId,
            page,
            generation,
            restoredPage,
            preview,
            ocrTarget,
            requireExactChapter,
        )
    }

    private suspend fun buildReaderRouteNow(
        mangaId: Long,
        requestedChapterId: Long,
        page: Int?,
        generation: Long,
        restoredPage: Int?,
        preview: Boolean,
        ocrTarget: OcrReaderTarget?,
        requireExactChapter: Boolean,
    ): ReaderRouteState {
        val manga = getManga.await(mangaId) ?: if (ocrTarget != null) {
            throw OcrPageUnavailableException()
        } else {
            throw ReaderMangaUnavailableException()
        }
        sourceManager.awaitInitialization()
        val source = sourceManager.getOrStub(manga.source)
        val metadataSource = source.getMainSource<MetadataSource<*, *>>()
        val metadata = metadataSource?.let { getFlatMetadataById.await(mangaId)?.raise(it.metaClass) }
        val mergedReferences = if (source is MergedSource) {
            getMergedReferencesById.await(manga.id)
        } else {
            emptyList()
        }
        val mergedManga = if (source is MergedSource) {
            getMergedMangaById.await(manga.id).associateBy { it.id }
        } else {
            null
        }
        val unfilteredChapters = if (manga.source == MERGED_SOURCE_ID) {
            getMergedChaptersByMangaId.await(manga.id, dedupe = false, applyFilter = false)
        } else {
            getChaptersByMangaId.await(manga.id, applyFilter = false)
        }
        suspend fun loadFilteredChapters(): List<Chapter> =
            if (manga.source == MERGED_SOURCE_ID) {
                getMergedChaptersByMangaId.await(manga.id, applyFilter = true)
            } else {
                getChaptersByMangaId.await(manga.id, applyFilter = true)
            }
        if (ocrTarget != null && ocrTarget.chapterId != requestedChapterId) throw OcrPageUnavailableException()
        val ocrValidator = ocrTarget?.let { OcrResultPageValidator(Injekt.get<Application>()) }
        val availableChapters = if (ocrTarget != null && ocrValidator != null) {
            ocrValidator.filteredReaderChapters(manga.id, ocrTarget, ::loadFilteredChapters)
        } else {
            loadFilteredChapters()
        }
        val selectedChapter = ReaderInitialChapterPolicy.selectChapter(
            visible = availableChapters,
            unfiltered = if (ocrTarget == null) unfilteredChapters else emptyList(),
            requestedId = requestedChapterId,
            requireExact = requireExactChapter || ocrTarget != null,
        ) ?: if (ocrTarget != null) throw OcrPageUnavailableException() else throw NoSuchElementException("Requested chapter unavailable for reader")
        val chapters = if (selectedChapter in availableChapters) availableChapters else availableChapters + selectedChapter
        if (selectedChapter.id != requestedChapterId) {
            logcat(LogPriority.WARN) { "Reader launch chapter was unavailable; using the first ordered chapter" }
        }

        fun isChapterDownloaded(chapter: Chapter): Boolean {
            val chapterManga = mergedManga?.get(chapter.mangaId) ?: manga
            return downloadManager.isChapterDownloaded(
                chapterName = chapter.name,
                chapterScanlator = chapter.scanlator,
                chapterUrl = chapter.url,
                mangaTitle = chapterManga.ogTitle,
                sourceId = chapterManga.source,
                mangaId = chapterManga.id,
            )
        }

        // KMK: Read the two preferences once per route, rather than twice per chapter.
        val skipRead = readerPreferences.skipRead.get()
        val skipFiltered = readerPreferences.skipFiltered.get()
        val chaptersForReader = if (skipRead || skipFiltered) {
            val filteredChapters = chapters.filterNot {
                when {
                    skipRead && it.read -> true
                    skipFiltered -> {
                        (manga.unreadFilterRaw == Manga.CHAPTER_SHOW_READ && !it.read) ||
                            (manga.unreadFilterRaw == Manga.CHAPTER_SHOW_UNREAD && it.read) ||
                            (
                                manga.downloadedFilterRaw == Manga.CHAPTER_SHOW_DOWNLOADED &&
                                    !isChapterDownloaded(it)
                                ) ||
                            (
                                manga.downloadedFilterRaw == Manga.CHAPTER_SHOW_NOT_DOWNLOADED &&
                                    isChapterDownloaded(it)
                                ) ||
                            (manga.bookmarkedFilterRaw == Manga.CHAPTER_SHOW_BOOKMARKED && !it.bookmark) ||
                            (manga.bookmarkedFilterRaw == Manga.CHAPTER_SHOW_NOT_BOOKMARKED && it.bookmark)
                    }
                    else -> false
                }
            }
            if (filteredChapters.any { it.id == selectedChapter.id }) {
                filteredChapters
            } else {
                filteredChapters + selectedChapter
            }
        } else {
            chapters
        }
        val readerChapters = chaptersForReader
            .sortedWith(getChapterSort(manga, sortDescending = false))
            .run {
                if (readerPreferences.skipDupe.get()) removeDuplicates(selectedChapter) else this
            }
            .run {
                if (basePreferences.downloadedOnly.get()) filterDownloaded(manga, mergedManga) else this
            }
            .map { it.toDbChapter() }
            .map(::ReaderChapter)
        val selectedReaderChapter = readerChapters.firstOrNull { it.chapter.id == selectedChapter.id }
            ?: if (ocrTarget?.chapterId == selectedChapter.id) {
                throw OcrPageUnavailableException()
            } else {
                throw NoSuchElementException("Selected chapter unavailable after reader filtering")
            }
        val archiveDegradations = mutableListOf<ArchiveReaderDegradation>()
        val route = ReaderRouteState(
            generation = generation,
            manga = manga,
            metadata = metadata,
            mergedManga = mergedManga,
            unfilteredChapterList = unfilteredChapters,
            chapterList = readerChapters,
            loader = ChapterLoader(
                context = Injekt.get<Application>(),
                downloadManager = downloadManager,
                downloadProvider = downloadProvider,
                manga = manga,
                source = source,
                sourceManager = sourceManager,
                readerPrefs = readerPreferences,
                mergedReferences = mergedReferences,
                mergedManga = mergedManga,
                ocrPageLoader = ocrTarget?.let { target ->
                    { chapter ->
                        if (chapter.chapter.id == target.chapterId) {
                            val domainChapter = chapter.chapter.toDomainChapter() ?: throw OcrPageUnavailableException()
                            checkNotNull(ocrValidator).pageLoader(manga, domainChapter, target)
                        } else {
                            null
                        }
                    }
                },
                onArchiveDegraded = { degradation ->
                    if (activeRoute?.generation == generation) {
                        eventChannel.trySend(Event.ArchiveReaderDegraded(degradation))
                    } else {
                        archiveDegradations += degradation
                    }
                },
            ),
            // KMK v0.8.25: a preview from Best Version is read like incognito: nothing is recorded
            incognitoMode = preview || getIncognitoState.await(manga.source),
            preview = preview,
            categoryReadingMode = libraryPreferences.readingModeFor(getCategories.await(manga.id)),
            selectedChapterId = selectedChapter.id,
            dateRelativeTime = uiPreferences.relativeTime.get(),
            autoScrollFrequency = readerPreferences.autoscrollInterval.get(),
            archiveDegradations = archiveDegradations,
            restoreQueuedDownload = { downloadManager.addDownloadsToStartOfQueue(listOf(it)) },
        )
        try {
            if (!isChapterNavigationBlockedBySchedule()) {
                val initialPage = ReaderInitialChapterPolicy.resolvePage(
                    requestedChapterId,
                    selectedChapter.id,
                    page,
                    restoredPage,
                )
                route.viewerChapters = prepareViewerChapters(route, selectedReaderChapter, initialPage)
            }
            return route
        } catch (e: Throwable) {
            route.release()
            throw e
        }
    }

    private fun commitReaderRoute(candidate: ReaderRouteState, generation: Long) {
        check(candidate.generation == generation)
        check(!candidate.isReleased())
        invalidateAlternateSourceCandidateStateForRouteChange()
        val previousRoute = activeRoute
        if (!candidate.preview) {
            candidate.pendingDownload = candidate.viewerChapters?.currChapter?.let(::cancelQueuedDownloads)
        }
        activeRoute = candidate
        refreshMainSourceAction()
        if (!candidate.incognitoMode) chapterId = candidate.selectedChapterId
        // Publish the prepared chapter and its page together. The chapter observer also reads this index.
        if (!candidate.incognitoMode) chapterPageIndex = candidate.viewerChapters?.currChapter?.requestedPage ?: -1
        setTimerSessionKey(candidate.manga.id, candidate.selectedChapterId)
        val autoScrollFrequency = candidate.autoScrollFrequency
        mutableState.update {
            it.copy(
                manga = candidate.manga,
                categoryReadingMode = candidate.categoryReadingMode, // KMK
                viewerChapters = candidate.viewerChapters,
                bookmarked = candidate.viewerChapters?.currChapter?.chapter?.bookmark ?: false,
                meta = candidate.metadata,
                mergedManga = candidate.mergedManga,
                dateRelativeTime = candidate.dateRelativeTime,
                ehAutoscrollFreq = if (autoScrollFrequency == -1f) "" else autoScrollFrequency.toString(),
                isAutoScrollEnabled = autoScrollFrequency != -1f,
            )
        }
        candidate.archiveDegradations.forEach { eventChannel.trySend(Event.ArchiveReaderDegraded(it)) }
        previousRoute?.release()
    }

    private suspend fun prepareViewerChapters(
        route: ReaderRouteState,
        chapter: ReaderChapter,
        page: Int? = null,
    ): ViewerChapters {
        route.loader.loadChapter(chapter, page)
        // KMK: a load can end without loading the chapter when a newer load took it over. That's not a
        // success, so the open chapter and page stay.
        if (chapter.state !is ReaderChapter.State.Loaded) throw ChapterNotLoadedException()
        val chapterPosition = route.chapterList.indexOf(chapter)
        check(chapterPosition >= 0) { "Chapter does not belong to reader route" }
        return ViewerChapters(
            chapter,
            route.chapterList.getOrNull(chapterPosition - 1),
            route.chapterList.getOrNull(chapterPosition + 1),
        ).also(ViewerChapters::ref)
    }

    private class ReaderMangaUnavailableException : Exception()

    // KMK
    private class ChapterNotLoadedException : Exception("chapter load was taken over by a newer load")

    fun openAlternateSourceChooser(
        precedingChapterId: Long,
        followingChapterId: Long?,
        includeLiveSearch: Boolean = false,
        explicitRetry: Boolean = false,
        // KMK v0.8.25: the Next row of a version that is ahead reads straight from that version
        readNextFromKey: String? = null,
        // KMK v0.8.25: choosing a version from the Next row's list also reads straight on, without a chapter picker
        continueAfterFinished: Boolean = false,
    ) = loadAlternateSourceChooser(
        precedingChapterId,
        followingChapterId,
        includeLiveSearch,
        explicitRetry,
        readNextFromKey,
        continueAfterFinished,
    )

    private fun loadAlternateSourceChooser(
        precedingChapterId: Long,
        followingChapterId: Long?,
        includeLiveSearch: Boolean = false,
        explicitRetry: Boolean = false,
        readNextFromKey: String? = null,
        continueAfterFinished: Boolean = false,
        refreshing: AlternateSourceReaderPresentation.ChoosingSource? = null,
    ) {
        if (isChapterNavigationBlockedBySchedule()) return
        pendingReadNextKey = readNextFromKey
        val request = currentAlternateSourceCandidateRequest(precedingChapterId, followingChapterId)
            ?: run {
                mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.RecoverableFailure(
                    AlternateSourceReaderRecoveryReason.ROUTE_CHANGED,
                    canRetry = false,
                    invalidateTokens = true,
                )
                clearAlternateSourceSelectionTokens()
                return
            }
        lastAlternateSourceCandidateRequest = request
        pendingContinuation = continueAfterFinished
        // Installation refreshes saved editions locally. Tokens belong to the old chooser generation.
        val previous = refreshing?.content as? AlternateSourceReaderLoadState.Content
        val selectedKey = refreshing?.selectedToken?.let { alternateSourceMangaTokens[it]?.candidate }
            ?.let { AlternateSourceReaderAheadChecker.keyOf(it) }
        val live = previous?.items.orEmpty().mapNotNull { alternateSourceMangaTokens[it.token]?.candidate }
            .filter { it.origin == AlternateSourceReaderCandidateOrigin.LIVE_SEARCH }
        launchAlternateSourceCandidateWork {
            clearAlternateSourceSelectionTokens(keepRequest = true)
            mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.ChoosingSource(
                AlternateSourceReaderLoadState.Loading,
            )
            val discovery = alternateSourceReaderCandidateGateway.discover(
                request,
                includeLiveSearch,
                explicitRetry,
                // Only a reader request may search. Background end checks and stale Next rows stay local.
                searchIfEmpty = refreshing == null && followingChapterId == null && !continueAfterFinished && readNextFromKey == null,
            )
            currentCoroutineContext().ensureActive()
            val candidates = if (live.isEmpty()) {
                discovery.candidates
            } else {
                val retained = live.filter { sourceManager.get(it.manga.source) != null }
                (discovery.candidates + retained).distinctBy { AlternateSourceReaderAheadChecker.keyOf(it) }
                    .sortedBy { it.availability }
            }
            val rows = candidates.map { candidate ->
                val token = newAlternateSourceToken()
                alternateSourceMangaTokens[token] = AlternateSourceMangaSelection(
                    request,
                    candidate,
                    continueAfterFinished = continueAfterFinished || readNextFromKey != null,
                )
                candidate.toPresentationRow(token)
            }
            // KMK v0.8.25 -->
            readNextFromKey?.let { key ->
                alternateSourceMangaTokens.entries
                    .firstOrNull { AlternateSourceReaderAheadChecker.keyOf(it.value.candidate) == key }
                    ?.key
            }?.let { token ->
                selectAlternateSourceCandidate(token, explicitUserRetry = explicitRetry, fromDiscovery = true)
                return@launchAlternateSourceCandidateWork
            }
            if (continueAfterFinished) {
                showContinuationList(request, precedingChapterId)
                return@launchAlternateSourceCandidateWork
            }
            // KMK <--
            val content = when {
                rows.isNotEmpty() -> AlternateSourceReaderLoadState.Content(
                    items = rows,
                    hasPartialFailure = discovery.incomplete || previous?.hasPartialFailure == true,
                )
                discovery.incomplete -> AlternateSourceReaderLoadState.Failed(
                    AlternateSourceReaderRecoveryReason.FAILED,
                )
                else -> AlternateSourceReaderLoadState.Empty
            }
            val originManga = getManga.await(request.primaryRoute.mangaId)
            currentCoroutineContext().ensureActive()
            val preselectionMode = SameMangaPreselectionMode.resolve(
                sourcePreferencesForRatingPrompt.sameMangaMatchPreselectionMode().get(),
                sourcePreferencesForRatingPrompt.sameMangaMatchPreselectResults().get(),
            )
            selectedAlternateSourceToken = candidates
                .firstOrNull { candidate ->
                    if (selectedKey != null) return@firstOrNull AlternateSourceReaderAheadChecker.keyOf(candidate) == selectedKey
                    if (refreshing != null) return@firstOrNull false
                    originManga?.let { origin ->
                        SameMangaPreselectionPolicy.shouldSelect(
                            preselectionMode,
                            origin,
                            candidate.manga,
                        )
                    } == true
                }
                ?.let { candidate ->
                    alternateSourceMangaTokens.entries.firstOrNull { it.value.candidate == candidate }?.key
                }
            mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.ChoosingSource(
                content = content,
                selectedToken = selectedAlternateSourceToken,
                searchedInstalledSources = discovery.searchedInstalledSources || refreshing?.searchedInstalledSources == true,
                missingSources = AlternateSourceReaderPresentationPolicy.missingSourceNames(
                    discovery.missing,
                    sourcePreferencesForRatingPrompt.evaluationMode().get(),
                    EvaluationModeFormatter::sourceLabel,
                ),
                currentSourceLabel = originManga?.let { origin ->
                    if (sourcePreferencesForRatingPrompt.evaluationMode().get()) {
                        EvaluationModeFormatter.sourceLabel(origin.source)
                    } else {
                        sourceManager.get(origin.source)?.name
                    }
                },
            )
            reopenWhenInstalled(request, discovery.missing.mapTo(mutableSetOf()) { it.record.source })
            // KMK v0.8.25: at the end of a series the rows appear at once and each version's latest chapter fills in when it
            // is known. Mid-series nothing extra is asked of the sources.
            if (followingChapterId == null) {
                val generation = alternateSourceCandidateGeneration
                viewModelScope.launch { showLatestChapterOnRows(request, generation) }
            }
        }
    }

    private var missingSourceJob: Job? = null

    /** The open chooser picks up an extension installed meanwhile. This watches the installed list and asks no source. */
    private fun reopenWhenInstalled(request: AlternateSourceReaderCandidateRequest, missing: Set<Long>) {
        missingSourceJob?.cancel()
        if (missing.isEmpty()) return
        val generation = alternateSourceCandidateGeneration
        missingSourceJob = viewModelScope.launch {
            sourceManager.sources.first { sources -> sources.any { it.id in missing } }
            val open = alternateSourcePresentation.value as? AlternateSourceReaderPresentation.ChoosingSource
            if (open == null || open.continuation || generation != alternateSourceCandidateGeneration) return@launch
            loadAlternateSourceChooser(request.precedingPrimaryChapterId, request.followingPrimaryChapterId, refreshing = open)
        }
    }

    /** The chapter reached on the source being left, so the next source opens there even when the original is behind. */
    private var chapterReached: Float? = null
    private var chooseSourceAfterReturn = false

    fun openAlternateSourceChooserForCurrentChapter() {
        if (alternateSourceReaderState.value.session?.currentRoute?.role == AlternateSourceReaderRouteRole.ALTERNATE) {
            // Sources are matched against the original, so this goes back to it first and then shows the list.
            chapterReached = activeRoute?.viewerChapters?.currChapter?.chapter?.chapter_number?.takeIf { it.isFinite() && it >= 0f }
            chooseSourceAfterReturn = true
            returnToOriginal()
            return
        }
        chapterReached = null
        openSourceList()
    }

    private fun openSourceList() {
        val route = activeRoute ?: return
        val current = route.viewerChapters?.currChapter ?: return
        openAlternateSourceChooser(
            precedingChapterId = current.chapter.id ?: return,
            followingChapterId = route.chapterList
                .getOrNull(route.chapterList.indexOf(current) + 1)
                ?.chapter
                ?.id,
            // At the end, search if there are no known alternatives. Mid-series search remains explicit.
            includeLiveSearch = false,
        )
    }

    fun canOfferAlternateSourceChooser(): Boolean =
        !isChapterNavigationBlockedBySchedule() &&
            (
                alternateSourceReaderState.value.phase == AlternateSourceReaderPhase.PRIMARY ||
                    alternateSourceContextActions.value.returnToPrimary
                ) &&
            activeRoute?.viewerChapters?.currChapter?.chapter?.id != null

    fun searchAlternateSourceCandidates() {
        val request = lastAlternateSourceCandidateRequest ?: return
        openAlternateSourceChooser(
            request.precedingPrimaryChapterId,
            request.followingPrimaryChapterId,
            includeLiveSearch = true,
        )
    }

    fun acceptAlternateSourceSearchResult(mangaId: Long, chapterUrl: String? = null, page: Int? = null) {
        val route = activeRoute
        if (route != null && route.manga.id == mangaId && !chapterUrl.isNullOrBlank()) {
            val chooserRequest = lastAlternateSourceCandidateRequest ?: return
            val startingChapter = route.viewerChapters?.currChapter
            fun selectionIsCurrent() =
                activeRoute === route && route.viewerChapters?.currChapter === startingChapter &&
                    lastAlternateSourceCandidateRequest === chooserRequest &&
                    !isChapterNavigationBlockedBySchedule()

            launchAlternateSourceCandidateWork {
                val chapter = checkNotNull(getChapter.await(chapterUrl, mangaId))
                if (!selectionIsCurrent()) return@launchAlternateSourceCandidateWork
                try {
                    updateHistory(route)
                    if (!selectionIsCurrent()) return@launchAlternateSourceCandidateWork
                    val replacement = replaceReaderRoute(
                        mangaId,
                        chapter.id,
                        page,
                        checkAlternatePage = true,
                        requireExactChapter = true,
                        canCommit = ::selectionIsCurrent,
                    )
                    if (replacement is ReaderRouteReplacementResult.Failed && selectionIsCurrent()) {
                        mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.RecoverableFailure(
                            AlternateSourceReaderRecoveryReason.FAILED,
                            canRetry = false,
                            invalidateTokens = false,
                        )
                    }
                } finally {
                    if (activeRoute?.manga?.id == mangaId && chapterReadStartTime == null) restartReadTimer()
                }
            }
            return
        }
        val request = lastAlternateSourceCandidateRequest ?: return
        launchAlternateSourceCandidateWork {
            val manga = getManga.await(mangaId)
            val candidate = manga?.let {
                alternateSourceReaderCandidateGateway.candidateFromSelectedManga(request, it)
            }
            val current = alternateSourcePresentation.value as? AlternateSourceReaderPresentation.ChoosingSource
            if (current == null) return@launchAlternateSourceCandidateWork
            if (candidate == null) {
                mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.RecoverableFailure(
                    AlternateSourceReaderRecoveryReason.FAILED,
                    canRetry = true,
                    invalidateTokens = false,
                )
                return@launchAlternateSourceCandidateWork
            }
            if (!chapterUrl.isNullOrBlank()) {
                val selection = AlternateSourceChapterSelection(
                    request = request,
                    candidate = candidate,
                    chapterUrl = chapterUrl,
                    page = page,
                    confirmProvisional = true,
                    keepSavedMatch = current.continuation,
                )
                retainedAlternateSourceSelection = selection
                runAlternateSourceSelection(selection)
                return@launchAlternateSourceCandidateWork
            }
            val existing = (current.content as? AlternateSourceReaderLoadState.Content)?.items.orEmpty()
            val existingToken = alternateSourceMangaTokens.entries.firstOrNull { entry ->
                val selection = entry.value
                selection.candidate.manga.source == candidate.manga.source &&
                    selection.candidate.manga.url == candidate.manga.url &&
                    existing.any { row -> row.token == entry.key }
            }?.key
            if (existingToken != null) {
                selectedAlternateSourceToken = existingToken
                mutableAlternateSourcePresentation.value = current.copy(selectedToken = existingToken)
                return@launchAlternateSourceCandidateWork
            }
            val token = newAlternateSourceToken()
            alternateSourceMangaTokens[token] = AlternateSourceMangaSelection(request, candidate)
            val hadPartialFailure = (current.content as? AlternateSourceReaderLoadState.Content)?.hasPartialFailure == true
            mutableAlternateSourcePresentation.value = current.copy(
                content = AlternateSourceReaderLoadState.Content(
                    items = existing + candidate.toPresentationRow(token),
                    hasPartialFailure = hadPartialFailure,
                ),
                selectedToken = token,
            )
            selectedAlternateSourceToken = token
        }
    }

    fun toggleAlternateSourceCandidate(token: AlternateSourceReaderOpaqueToken) {
        if (token !in alternateSourceMangaTokens) return
        selectedAlternateSourceToken = token
        val current = alternateSourcePresentation.value as? AlternateSourceReaderPresentation.ChoosingSource ?: return
        mutableAlternateSourcePresentation.value = current.copy(selectedToken = token)
    }

    private var sourceListBeforeChoice: AlternateSourceReaderPresentation.ChoosingSource? = null

    fun confirmAlternateSourceCandidate() {
        val token = selectedAlternateSourceToken ?: return
        sourceListBeforeChoice = alternateSourcePresentation.value as? AlternateSourceReaderPresentation.ChoosingSource
        selectAlternateSourceCandidate(token)
    }

    private fun selectAlternateSourceCandidate(
        token: AlternateSourceReaderOpaqueToken,
        explicitUserRetry: Boolean = false,
        fromDiscovery: Boolean = false,
    ) {
        if (explicitUserRetry && !fromDiscovery && alternateSourceCandidateJob?.isCompleted == false) return
        val selection = alternateSourceMangaTokens[token] ?: return
        retainedAlternateSourceMangaSelection = selection
        launchAlternateSourceCandidateWork {
            if (explicitUserRetry) {
                val request = selection.request
                val current = currentAlternateSourceCandidateRequest(
                    request.precedingPrimaryChapterId,
                    request.followingPrimaryChapterId,
                )
                if (current?.primaryRoute?.copy(pageIndex = 0) != request.primaryRoute.copy(pageIndex = 0)) {
                    mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.RecoverableFailure(
                        AlternateSourceReaderRecoveryReason.ROUTE_CHANGED,
                        canRetry = false,
                        invalidateTokens = true,
                    )
                    clearAlternateSourceSelectionTokens()
                    return@launchAlternateSourceCandidateWork
                }
            }
            alternateSourceChapterTokens.clear()
            retainedAlternateSourceSelection = null
            // KMK v0.8.25: continuing from the Next row never shows a chapter picker, not even while it loads
            mutableAlternateSourcePresentation.value = if (selection.continueAfterFinished) {
                AlternateSourceReaderPresentation.Resolving(AlternateSourceReaderResolvingPurpose.ENTRY)
            } else {
                AlternateSourceReaderPresentation.ChoosingChapter(
                    sourceToken = token,
                    content = AlternateSourceReaderLoadState.Loading,
                )
            }
            val discovery = alternateSourceReaderCandidateGateway.chapters(
                selection.candidate,
                explicitRetry = explicitUserRetry,
            )
            if (selection.returnBridgeKey != null && chooseSourceAfterReturn &&
                discovery !is AlternateSourceReaderChapterDiscovery.Available
            ) {
                // The original isn't answering, which is a good reason to choose another source: go back to where it was left.
                launchAlternateSourceCommand(AlternateSourceReaderResolvingPurpose.ENTRY, explicitUserCommand = true) {
                    alternateSourceReaderCoordinator.manualReturn(preferContinuation = false)
                }
                return@launchAlternateSourceCandidateWork
            }
            if (selection.continueAfterFinished && discovery !is AlternateSourceReaderChapterDiscovery.Available) {
                // the reader's own messages, each with Retry; never the chapter picker
                when (discovery) {
                    AlternateSourceReaderChapterDiscovery.Empty -> nextChapterGone()
                    else -> mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.RecoverableFailure(
                        if (discovery == AlternateSourceReaderChapterDiscovery.SourceUnavailable) {
                            AlternateSourceReaderRecoveryReason.SOURCE_NOT_INSTALLED
                        } else {
                            AlternateSourceReaderRecoveryReason.SOURCE_NOT_RESPONDING
                        },
                        canRetry = true,
                        invalidateTokens = false,
                    )
                }
                return@launchAlternateSourceCandidateWork
            }
            var recommendedToken: AlternateSourceReaderOpaqueToken? = null
            val content = when (discovery) {
                is AlternateSourceReaderChapterDiscovery.Available -> {
                    val originChapter = getChapter.await(selection.request.precedingPrimaryChapterId)
                        ?: throw IllegalStateException("Reading chapter unavailable")
                    val reached = chapterReached.takeIf { selection.returnBridgeKey == null }
                    val originNumber = reached ?: originChapter.chapterNumber.toFloat()
                    // KMK v0.8.25: at the end of a series, continuing means the chapter after the one just finished,
                    // not the same chapter again from another source.
                    val continuesAfterFinished = selection.request.followingPrimaryChapterId == null &&
                        selection.returnBridgeKey == null && reached == null
                    val nextAfterFinished = AlternateSourceReaderAheadPolicy
                        .nextChapterAfter(discovery.chapters, originNumber)
                        .takeIf { continuesAfterFinished }
                    val readNextNow = selection.continueAfterFinished && nextAfterFinished != null
                    pendingReadNextKey = null
                    if (selection.continueAfterFinished && nextAfterFinished == null) {
                        // The answer that showed the Next row is out of date: say so, never offer the chapter just finished.
                        nextChapterGone()
                        return@launchAlternateSourceCandidateWork
                    }
                    val recommended = nextAfterFinished
                        ?: AlternateSourceReaderChapterPolicy.recommendedChapter(discovery.chapters, originNumber)
                    if (readNextNow) {
                        val nextSelection = AlternateSourceChapterSelection(
                            selection.request,
                            selection.candidate,
                            requireNotNull(nextAfterFinished).url,
                            selection.returnBridgeKey,
                            selection.returnSessionId,
                            keepSavedMatch = true,
                        )
                        // Keep the choice: when the two sources are not yet confirmed as the same manga, or a saved match still
                        // needs confirming, the confirmation dialogs act on this selection and then read on.
                        retainedAlternateSourceSelection = nextSelection
                        runAlternateSourceSelection(nextSelection)
                        return@launchAlternateSourceCandidateWork
                    }
                    if (selection.returnBridgeKey != null &&
                        originNumber.isFinite() && originNumber >= 0f &&
                        // On the way to another source, the closest chapter is enough.
                        (chooseSourceAfterReturn || discovery.chapters.count { it.chapterNumber == originNumber } == 1) &&
                        recommended != null
                    ) {
                        runAlternateSourceSelection(
                            AlternateSourceChapterSelection(
                                selection.request,
                                selection.candidate,
                                recommended.url,
                                selection.returnBridgeKey,
                                selection.returnSessionId,
                            ),
                        )
                        return@launchAlternateSourceCandidateWork
                    }
                    val rows = discovery.chapters.map { chapter ->
                        val chapterToken = newAlternateSourceToken()
                        alternateSourceChapterTokens[chapterToken] = AlternateSourceChapterSelection(
                            request = selection.request,
                            candidate = selection.candidate,
                            chapterUrl = chapter.url,
                            returnBridgeKey = selection.returnBridgeKey,
                            returnSessionId = selection.returnSessionId,
                        )
                        if (chapter == recommended && recommendedToken == null) {
                            recommendedToken = chapterToken
                        }
                        AlternateSourceReaderPresentationPolicy.chapterCandidateRow(
                            token = chapterToken,
                            name = chapter.name,
                            chapterNumber = chapter.chapterNumber,
                            scanlator = chapter.scanlator,
                        )
                    }
                    AlternateSourceReaderLoadState.Content(rows, hasPartialFailure = false)
                }
                AlternateSourceReaderChapterDiscovery.Empty -> AlternateSourceReaderLoadState.Empty
                AlternateSourceReaderChapterDiscovery.SourceUnavailable -> AlternateSourceReaderLoadState.Failed(
                    AlternateSourceReaderRecoveryReason.SOURCE_NOT_INSTALLED,
                )
                AlternateSourceReaderChapterDiscovery.Failed -> AlternateSourceReaderLoadState.Failed(
                    AlternateSourceReaderRecoveryReason.SOURCE_NOT_RESPONDING,
                )
            }
            retainedAlternateSourceSelection = recommendedToken?.let(alternateSourceChapterTokens::get)
            mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.ChoosingChapter(
                token,
                content,
                selectedToken = recommendedToken,
            )
        }
    }

    fun selectAlternateSourceChapter(token: AlternateSourceReaderOpaqueToken) {
        val selection = alternateSourceChapterTokens[token] ?: return
        retainedAlternateSourceSelection = selection
        alternateSourceConflictRetryUsed = false
        val current = alternateSourcePresentation.value as? AlternateSourceReaderPresentation.ChoosingChapter ?: return
        mutableAlternateSourcePresentation.value = current.copy(selectedToken = token)
    }

    fun confirmAlternateSourceChapterSelection() {
        val selection = retainedAlternateSourceSelection ?: return
        val confirmedSelection = selection.copy(confirmProvisional = true)
        retainedAlternateSourceSelection = confirmedSelection
        runAlternateSourceSelection(confirmedSelection)
    }

    fun confirmAlternateSourcePairSelection() {
        val selection = retainedAlternateSourceSelection ?: return
        launchAlternateSourceCommand(AlternateSourceReaderResolvingPurpose.ENTRY, explicitUserCommand = true) {
            val result = alternateSourceReaderCoordinator.confirmPair(selection.bridgeKey()) { originId, targetId ->
                withUIContext {
                    val request = selection.request
                    val current = currentAlternateSourceCandidateRequest(
                        request.precedingPrimaryChapterId,
                        request.followingPrimaryChapterId,
                    )
                    retainedAlternateSourceSelection === selection &&
                        originId == request.primaryRoute.mangaId && targetId == selection.candidate.manga.id &&
                        current?.primaryRoute?.copy(pageIndex = 0) == request.primaryRoute.copy(pageIndex = 0)
                }
            }
            if (result == AlternateSourceReaderCommandResult.PairConfirmed) {
                selectAlternateSourceChapter(selection)
            } else {
                result
            }
        }
    }

    fun confirmProvisionalAlternateSourceSelection() {
        val selection = retainedAlternateSourceSelection ?: return
        launchAlternateSourceCommand(AlternateSourceReaderResolvingPurpose.ENTRY, explicitUserCommand = true) {
            enterAlternateSourceBridge(
                bridgeKey = selection.bridgeKey(),
                precedingChapterId = selection.request.precedingPrimaryChapterId,
                followingChapterId = selection.request.followingPrimaryChapterId,
                confirmProvisional = true,
            )
        }
    }

    private data class CorrectionTarget(val route: ReaderRouteState, val sessionId: String, val chapterId: Long)

    private var correctionRetry: CorrectionTarget? = null

    private fun currentCorrectionTarget(): CorrectionTarget? {
        val route = activeRoute ?: return null
        val session = alternateSourceReaderState.value.session ?: return null
        val chapterId = route.viewerChapters?.currChapter?.chapter?.id ?: return null
        return CorrectionTarget(route, session.sessionId, chapterId)
    }

    fun correctAlternateSourceMapping() {
        val target = currentCorrectionTarget() ?: return
        retryCorrection(target)
    }

    private fun retryCorrection(target: CorrectionTarget) {
        launchAlternateSourceCommand(AlternateSourceReaderResolvingPurpose.CORRECTION, explicitUserCommand = true) {
            correctionRetry = target
            if (currentCorrectionTarget() == target) {
                correctAlternateSourceBridge()
            } else {
                AlternateSourceReaderCommandResult.Stale
            }
        }
    }

    fun requestSkipAlternateSourceChapter() {
        if (!alternateSourceContextActions.value.skipChapter) return
        mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.ConfirmSkip
    }

    fun confirmSkipAlternateSourceChapter() {
        launchAlternateSourceCommand(AlternateSourceReaderResolvingPurpose.CORRECTION, explicitUserCommand = true) {
            skipCurrentAlternateSourceChapter()
        }
    }

    fun requestReturnToPrimarySource() {
        chapterReached = null
        chooseSourceAfterReturn = false
        returnToOriginal()
    }

    private fun returnToOriginal() {
        if (isChapterNavigationBlockedBySchedule()) return
        val session = alternateSourceReaderState.value.session ?: return
        val current = activeRoute?.viewerChapters?.currChapter?.chapter?.id ?: return
        val request = currentAlternateSourceCandidateRequest(current, null) ?: return
        launchAlternateSourceCandidateWork {
            val target = if (session.currentRoute.role == AlternateSourceReaderRouteRole.PRIMARY) {
                Injekt.get<GetMangaByUrlAndSourceId>().await(
                    session.bridgeKey.alternate.url,
                    session.bridgeKey.alternate.source,
                )
            } else {
                getManga.await(session.primaryResumeRoute.mangaId)
            } ?: throw IllegalStateException("Source manga unavailable")
            val candidate = AlternateSourceReaderMangaCandidate(
                manga = target,
                sourceLabel = sourceManager.get(target.source)?.name,
                origin = eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderCandidateOrigin.CURRENT_BRIDGE,
                requiresPairConfirmation = false,
            )
            val token = newAlternateSourceToken()
            alternateSourceMangaTokens[token] = AlternateSourceMangaSelection(request, candidate, session.bridgeKey, session.sessionId)
            selectAlternateSourceCandidate(token)
        }
    }

    private fun currentComparison(): ReaderMainPair? {
        val route = activeRoute ?: return null
        val state = alternateSourceReaderState.value
        if (route.preview || state.phase != AlternateSourceReaderPhase.PRIMARY || state.session != null) return null
        return route.comparison?.takeIf { it.generation == route.generation && it.targetId == route.manga.id }
    }

    internal fun returnToLibraryAfterComparison(chosen: Long?, migrateFrom: Long?): Boolean {
        val pair = currentComparison() ?: return false
        return migrateFrom == null && (pair.targetId == chosen || pair.targetId in mutableAddedToLibraryHere.value)
    }

    private fun mainSourceSession(): ReaderMainPair? {
        val route = activeRoute ?: return null
        val session = AlternateSourceReaderPresentationPolicy.mainSourceSession(
            alternateSourceReaderState.value,
            route.manga.id,
            route.preview,
        )
        return if (session != null) ReaderMainPair.fromAlternate(session, route.generation) else currentComparison()
    }

    private suspend fun confirmedMainGroup(session: ReaderMainPair): String? {
        val origin = session.bridgeKey.primary
        val target = session.bridgeKey.alternate
        val group = getCrossSourceMangaLinks.awaitBySourceUrl(origin.source, origin.url)?.groupId ?: return null
        if (getCrossSourceMangaLinks.awaitBySourceUrl(target.source, target.url)?.groupId != group) return null
        if (!crossSourceIdentityAuthorizationResolver.isConfirmed(origin.source, origin.url, target.source, target.url)) return null
        return group
    }

    private fun refreshMainSourceAction() {
        val actions = AlternateSourceReaderPresentationPolicy.contextActions(alternateSourceReaderState.value)
        mutableAlternateSourceContextActions.value = if (currentComparison() != null) actions.copy(addToLibrary = true) else actions
        mainSourceLookup?.cancel()
        mutableMainSourceGroup.value = null
        if (savingMainSource) return
        val session = mainSourceSession() ?: return
        mainSourceLookup = viewModelScope.launch {
            try {
                val group = confirmedMainGroup(session)
                if (group == null) {
                    currentCoroutineContext().ensureActive()
                    if (mainSourceSession() == session) mutableMainSourceGroup.value = MainSourceChoice(null, session)
                    return@launch
                }
                val stored = groupPrimaries.awaitByGroupId(group)
                val target = session.bridgeKey.alternate
                if (stored?.source == target.source && stored.url == target.url) return@launch
                currentCoroutineContext().ensureActive()
                if (mainSourceSession() == session) mutableMainSourceGroup.value = MainSourceChoice(group, session)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Reading remains available when membership cannot be verified.
            }
        }
    }

    // KMK: Use as main from the top bar. A source that isn't grouped yet asks first.
    internal fun requestUseAsMain(choice: MainSourceChoice) {
        if (choice.groupId != null) {
            useAlternateAsMain(choice)
            return
        }
        if (savingMainSource || mutableMainSourceGroup.value != choice || mainSourceSession() != choice.session) return
        viewModelScope.launch {
            val session = choice.session
            val origin = getManga.await(session.originId) ?: return@launch
            val target = getManga.await(session.targetId) ?: return@launch
            fun label(source: Long) = if (sourcePreferencesForRatingPrompt.evaluationMode().get()) {
                EvaluationModeFormatter.sourceLabel(source)
            } else {
                sourceManager.getOrStub(source).name
            }
            if (mainSourceSession() != session) return@launch
            mutableSameMangaPrompt.value = SameMangaPrompt(choice, origin.title, label(origin.source), target.title, label(target.source))
        }
    }

    internal fun dismissSameMangaPrompt() {
        mutableSameMangaPrompt.value = null
    }

    /** Groups the two sources as one manga, then makes this one the main source. */
    internal fun confirmSameMangaAndUseAsMain() {
        val prompt = mutableSameMangaPrompt.value ?: return
        mutableSameMangaPrompt.value = null
        val session = prompt.choice.session
        if (savingMainSource || mainSourceSession() != session) return
        runMainSourceSave(session) {
            val result = alternateSourceReaderCoordinator.confirmPair(session.bridgeKey) { originId, targetId ->
                withUIContext {
                    mainSourceSession() == session && originId == session.originId &&
                        targetId == session.targetId
                }
            }
            if (result == AlternateSourceReaderCommandResult.PairConfirmed) confirmedMainGroup(session) else null
        }
    }

    private fun useAlternateAsMain(choice: MainSourceChoice) {
        val (group, session) = choice
        if (group == null) return
        if (savingMainSource || mutableMainSourceGroup.value != choice || mainSourceSession() != session) return
        runMainSourceSave(session) { group }
    }

    private fun runMainSourceSave(session: ReaderMainPair, resolveGroup: suspend () -> String?) {
        savingMainSource = true
        mutableMainSourceGroup.value = null
        val target = session.bridgeKey.alternate
        var undoEntryId: String? = null
        var addedMangaId: Long? = null
        viewModelScope.launch {
            val result = try {
                saveReaderMainSource(
                    savePrimary = {
                        val group = resolveGroup()
                        group != null && mainSourceSession() == session &&
                            exh.recs.links.saveGroupMainSource(
                                group,
                                target.source,
                                target.url,
                                getCrossSourceMangaLinks,
                                groupPrimaries,
                                Injekt.get(),
                                sourcePreferencesForRatingPrompt,
                            ) { confirmedMainGroup(session) == group && mainSourceSession() == session }
                                .also { undoEntryId = it.undoEntryId }
                                .succeeded
                    },
                    updateLibrary = {
                        updateLibraryForNewMain(session) { addedMangaId = it }.also { libraryReady ->
                            if (libraryReady) chosenMainId = session.targetId
                        }
                    },
                )
            } finally {
                savingMainSource = false
                refreshMainSourceAction()
            }
            val undo = undoEntryId?.takeIf { result != ReaderMainSourceSaveResult.FAILED }
                ?.let { ReaderMainSourceUndo(it, addedMangaId) }
            eventChannel.send(Event.MainSourceSaved(result, undo))
        }
    }

    /** Brings back the previous main source and takes back a library add made by the same tap. */
    internal fun undoUseAsMain(undo: ReaderMainSourceUndo) {
        if (savingMainSource) return
        savingMainSource = true
        mainSourceLookup?.cancel()
        mutableMainSourceGroup.value = null
        viewModelScope.launch {
            val result = try {
                // Leaving the reader must not stop between the main source and the library.
                withContext(NonCancellable) {
                    undoReaderMainSource(
                        restoreMain = {
                            exh.recs.matching.GroupTrackingLifecycle().undo(
                                undo.entryId,
                                exh.util.GroupUndoService(),
                                exh.recs.matching.GroupJoinConfirmations(),
                            )
                        },
                        restoreLibrary = {
                            chosenMainId = null
                            migrateFromForExit = null
                            removeFromLibraryAfterUndo(undo.addedMangaId)
                        },
                    )
                }
            } finally {
                savingMainSource = false
                refreshMainSourceAction()
            }
            eventChannel.send(Event.MainSourceUndone(result, undo))
        }
    }

    private suspend fun removeFromLibraryAfterUndo(mangaId: Long?): Boolean {
        // A tap on the heart since then is a separate choice, so that title stays.
        if (mangaId == null || mangaId in mutableAddedToLibraryHere.value) return true
        return getManga.await(mangaId)?.favorite != true || updateManga.awaitUpdateFavorite(mangaId, false)
    }

    // When the old entry is in the library, leaving the reader offers Migrate / Copy.
    private var migrateFromForExit: Long? = null

    internal fun takeMigrateFromForExit(): Long? = migrateFromForExit.also { migrateFromForExit = null }

    private suspend fun updateLibraryForNewMain(session: ReaderMainPair, onAdded: (Long) -> Unit): Boolean {
        migrateFromForExit = null
        val target = getManga.await(session.targetId) ?: return false
        val origin = getManga.await(session.originId)
        if (origin?.favorite == true && origin.id != target.id) {
            migrateFromForExit = origin.id
            return true
        }
        if (target.favorite) return true
        return updateManga.awaitUpdateFavorite(target.id, true).also { added -> if (added) onAdded(target.id) }
    }

    private val pendingLibraryAdds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    // KMK: titles added from this reader. The heart stays on them so a second tap can undo a mistaken add.
    private val mutableAddedToLibraryHere = MutableStateFlow<Set<Long>>(emptySet())
    val addedToLibraryHere: StateFlow<Set<Long>> = mutableAddedToLibraryHere.asStateFlow()

    fun addCurrentMangaToLibrary() {
        val currentManga = manga ?: return
        if (currentComparison()?.targetId != currentManga.id) {
            val alternateState = alternateSourceReaderState.value
            if (alternateState.phase != AlternateSourceReaderPhase.ALTERNATE &&
                alternateState.phase != AlternateSourceReaderPhase.DEGRADED
            ) {
                return
            }
            val session = alternateState.session ?: return
            if (session.currentRoute.role != AlternateSourceReaderRouteRole.ALTERNATE ||
                session.currentRoute.mangaId != currentManga.id
            ) {
                return
            }
        }
        val id = currentManga.id
        if (currentManga.favorite || !pendingLibraryAdds.add(id)) return
        viewModelScope.launchNonCancellable {
            val saved = try {
                val added = updateManga.awaitUpdateFavorite(id, true)
                if (added) {
                    // Use the stored row, including its date added. A different route may already be open.
                    val stored = try {
                        getManga.await(id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null // The write succeeded even if the updated row could not be read.
                    }
                    mutableAddedToLibraryHere.update { it + id }
                    if (stored?.favorite == true) {
                        mutableState.update { state ->
                            val current = state.manga
                            if (current?.id == id) {
                                state.copy(manga = current.copy(favorite = stored.favorite, dateAdded = stored.dateAdded))
                            } else {
                                state
                            }
                        }
                    }
                }
                added
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            } finally {
                pendingLibraryAdds.remove(id)
            }
            viewModelScope.launch {
                if (manga?.id == id) eventChannel.send(Event.LibraryAddResult(saved))
            }
        }
    }

    /** Undoes [addCurrentMangaToLibrary] for a title added from this reader. */
    fun removeCurrentMangaFromLibrary() {
        val currentManga = manga ?: return
        val id = currentManga.id
        if (!currentManga.favorite || id !in mutableAddedToLibraryHere.value || !pendingLibraryAdds.add(id)) return
        viewModelScope.launchNonCancellable {
            val removed = try {
                updateManga.awaitUpdateFavorite(id, false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            } finally {
                pendingLibraryAdds.remove(id)
            }
            if (removed) {
                mutableAddedToLibraryHere.update { it - id }
                mutableState.update { state ->
                    val current = state.manga
                    if (current?.id == id) state.copy(manga = current.copy(favorite = false, dateAdded = 0L)) else state
                }
            }
            viewModelScope.launch {
                if (manga?.id == id) eventChannel.send(Event.LibraryRemoveResult(removed))
            }
        }
    }

    fun dismissAlternateSourcePresentation() {
        // Ignore a late result from the confirmation the user just closed.
        if (retainedAlternateSourceSelection != null) alternateSourceCommandGeneration++
        alternateSourceCandidateGeneration++
        alternateSourceCandidateJob?.cancel()
        alternateSourceCandidateJob = null
        alternateSourceReaderCandidateGateway.cancelLiveSearch()
        mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.Hidden
        clearAlternateSourceSelectionTokens()
        chooseSourceAfterReturn = false
        chapterReached = null
        sourceListBeforeChoice = null
    }

    fun retryAlternateSourcePresentation() {
        correctionRetry?.let {
            retryCorrection(it)
            return
        }
        retainedAlternateSourceSelection?.let {
            runAlternateSourceSelection(it, explicitUserRetry = true)
            return
        }
        retainedAlternateSourceMangaSelection?.let { selection ->
            alternateSourceMangaTokens.entries
                .firstOrNull { it.value == selection }
                ?.key
                ?.let {
                    selectAlternateSourceCandidate(it, explicitUserRetry = true)
                    return
                }
        }
        val request = lastAlternateSourceCandidateRequest ?: return
        openAlternateSourceChooser(
            request.precedingPrimaryChapterId,
            request.followingPrimaryChapterId,
            includeLiveSearch = !pendingContinuation,
            explicitRetry = true,
            readNextFromKey = pendingReadNextKey,
            continueAfterFinished = pendingContinuation,
        )
    }

    fun acknowledgeAlternateSourceUncertainAlignment() {
        viewModelScope.launch {
            alternateSourceReaderCoordinator.acknowledgeUncertainAlignmentNotice()
        }
    }

    private fun runAlternateSourceSelection(
        selection: AlternateSourceChapterSelection,
        explicitUserRetry: Boolean = false,
    ) {
        launchAlternateSourceCommand(AlternateSourceReaderResolvingPurpose.ENTRY, explicitUserCommand = true) {
            selectAlternateSourceChapter(selection, explicitUserRetry)
        }
    }

    private suspend fun selectAlternateSourceChapter(
        selection: AlternateSourceChapterSelection,
        explicitUserRetry: Boolean = false,
    ): AlternateSourceReaderCommandResult {
        val onAdmittedRoute: (suspend (AlternateSourceReaderRoute) -> Unit)? = if (explicitUserRetry) {
            { route -> alternateSourceReaderCandidateGateway.prepareManualRetry(route.record.source) }
        } else {
            null
        }
        return if (selection.returnBridgeKey != null) {
            val request = selection.request
            val current = currentAlternateSourceCandidateRequest(request.precedingPrimaryChapterId, null)
            if (current?.primaryRoute?.copy(pageIndex = 0) != request.primaryRoute.copy(pageIndex = 0)) {
                AlternateSourceReaderCommandResult.Stale
            } else {
                val sessionId = selection.returnSessionId ?: return AlternateSourceReaderCommandResult.Invalid
                alternateSourceReaderCoordinator.manualReturnToChapter(
                    selection.returnBridgeKey,
                    sessionId,
                    request.primaryRoute.chapterUrl,
                    selection.chapterUrl,
                    onAdmittedRoute = onAdmittedRoute,
                )
            }
        } else {
            val request = alternateSourceEntryRequest(
                selection.bridgeKey(),
                selection.request.precedingPrimaryChapterId,
                selection.request.followingPrimaryChapterId,
            ) ?: return AlternateSourceReaderCommandResult.Invalid
            alternateSourceReaderCoordinator.select(
                request,
                selection.chapterUrl,
                confirmProvisional = selection.confirmProvisional,
                onAdmittedRoute = onAdmittedRoute,
                replaceSavedMatch = !selection.keepSavedMatch,
                selectedPage = selection.page,
            )
        }
    }

    private fun launchAlternateSourceCandidateWork(block: suspend () -> Unit) {
        val generation = ++alternateSourceCandidateGeneration
        val previous = alternateSourceCandidateJob
        previous?.cancel()
        alternateSourceCandidateJob = viewModelScope.launch {
            if (generation != alternateSourceCandidateGeneration) return@launch
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == alternateSourceCandidateGeneration) {
                    mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.RecoverableFailure(
                        AlternateSourceReaderRecoveryReason.FAILED,
                        canRetry = true,
                        invalidateTokens = false,
                    )
                }
            }
        }
    }

    private fun launchAlternateSourceCommand(
        purpose: AlternateSourceReaderResolvingPurpose,
        explicitUserCommand: Boolean,
        block: suspend () -> AlternateSourceReaderCommandResult,
    ) {
        if (alternateSourceCommandJob?.isActive == true) return
        val generation = ++alternateSourceCommandGeneration
        alternateSourceCommandJob = viewModelScope.launch {
            if (generation != alternateSourceCommandGeneration) return@launch
            mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.Resolving(purpose)
            val result = block()
            if (generation == alternateSourceCommandGeneration) {
                applyAlternateSourceCommandResult(result, explicitUserCommand)
            }
        }
    }

    private suspend fun applyAlternateSourceCommandResult(
        result: AlternateSourceReaderCommandResult,
        explicitUserCommand: Boolean,
    ) {
        when (val mapped = AlternateSourceReaderPresentationPolicy.result(result, explicitUserCommand)) {
            AlternateSourceReaderResultPresentation.Silent -> Unit
            is AlternateSourceReaderResultPresentation.ConfirmPair -> {
                val token = retainedAlternateSourceSelection?.let { newAlternateSourceToken() } ?: return
                mutableAlternateSourcePresentation.value = confirmPairPresentation(token)
            }
            is AlternateSourceReaderResultPresentation.ConfirmProvisional -> {
                val token = retainedAlternateSourceSelection?.let { newAlternateSourceToken() } ?: return
                mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.ConfirmProvisional(token)
            }
            is AlternateSourceReaderResultPresentation.Completed -> {
                mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.Hidden
                val chooseNext = chooseSourceAfterReturn && result == AlternateSourceReaderCommandResult.Returned
                chooseSourceAfterReturn = false
                if (chooseNext) {
                    clearAlternateSourceSelectionTokens()
                    openSourceList()
                    return
                }
                if (result !is AlternateSourceReaderCommandResult.PairConfirmed) chapterReached = null
                mapped.notice?.let { eventChannel.send(Event.AlternateSourceNotice(it)) }
                if (
                    result is AlternateSourceReaderCommandResult.Entered &&
                    alternateSourceReaderCoordinator.hasUnacknowledgedUncertainAlignment()
                ) {
                    eventChannel.send(Event.AlternateSourceNotice(AlternateSourceReaderNotice.UNCERTAIN_ALIGNMENT))
                }
                if (result !is AlternateSourceReaderCommandResult.PairConfirmed) {
                    clearAlternateSourceSelectionTokens()
                }
            }
            is AlternateSourceReaderResultPresentation.Recoverable -> {
                if (mapped.invalidateTokens) {
                    clearAlternateSourceSelectionTokens(keepRequest = true)
                } else if (
                    result is AlternateSourceReaderCommandResult.Conflict &&
                    retainedAlternateSourceSelection != null
                ) {
                    if (alternateSourceConflictRetryUsed) {
                        // One replay is enough to recover from a transient bridge race. If the
                        // same choice still conflicts, require a fresh mapping decision.
                        clearAlternateSourceSelectionTokens(keepRequest = true)
                    } else {
                        alternateSourceConflictRetryUsed = true
                    }
                }
                mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.RecoverableFailure(
                    mapped.reason,
                    mapped.canRetry && (correctionRetry?.let { !mapped.invalidateTokens && it == currentCorrectionTarget() } ?: true),
                    mapped.invalidateTokens,
                )
            }
        }
    }

    private suspend fun confirmPairPresentation(token: AlternateSourceReaderOpaqueToken): AlternateSourceReaderPresentation {
        val selection = retainedAlternateSourceSelection
        val origin = selection?.let { getManga.await(it.request.primaryRoute.mangaId) }
        val evaluation = sourcePreferencesForRatingPrompt.evaluationMode().get()
        fun version(manga: Manga) = AlternateSourceReaderPresentation.Version(
            manga = manga,
            sourceName = if (evaluation) EvaluationModeFormatter.sourceLabel(manga.source) else sourceManager.getOrStub(manga.source).name,
        )
        return AlternateSourceReaderPresentation.ConfirmPair(
            token,
            reading = origin?.let(::version),
            chosen = selection?.candidate?.manga?.let(::version),
        )
    }

    /** "No" to the same-manga question: back to the list it was chosen from. */
    fun chooseDifferentAlternateSource() {
        val list = sourceListBeforeChoice
        val request = lastAlternateSourceCandidateRequest
        if (request == null) return dismissAlternateSourcePresentation()
        if (list == null || list.selectedToken !in alternateSourceMangaTokens) {
            openAlternateSourceChooser(request.precedingPrimaryChapterId, request.followingPrimaryChapterId)
            return
        }
        alternateSourceCommandGeneration++
        alternateSourceChapterTokens.clear()
        retainedAlternateSourceMangaSelection = null
        retainedAlternateSourceSelection = null
        selectedAlternateSourceToken = null
        val cleared = list.copy(selectedToken = null)
        mutableAlternateSourcePresentation.value = cleared
        if (list.missingSources.isNotEmpty() && !list.continuation) {
            // While the chapter picker was open its installation watcher could no longer update the list.
            loadAlternateSourceChooser(
                request.precedingPrimaryChapterId,
                request.followingPrimaryChapterId,
                refreshing = cleared,
            )
        }
    }

    private fun currentAlternateSourceCandidateRequest(
        precedingChapterId: Long,
        followingChapterId: Long?,
    ): AlternateSourceReaderCandidateRequest? {
        val route = activeRoute ?: return null
        if (route.isReleased()) return null
        val preceding = route.chapterList.singleOrNull { it.chapter.id == precedingChapterId } ?: return null
        val following = followingChapterId?.let { id ->
            route.chapterList.singleOrNull { it.chapter.id == id } ?: return null
        }
        if (route.viewerChapters?.currChapter !== preceding) return null
        val precedingOwner = ownerManga(route, preceding) ?: return null
        val followingOwner = following?.let { ownerManga(route, it) } ?: precedingOwner
        if (following != null &&
            (
                precedingOwner.id != followingOwner.id ||
                    precedingOwner.source != followingOwner.source ||
                    precedingOwner.url != followingOwner.url
                )
        ) {
            return null
        }
        val primaryRoute = AlternateSourceReaderRoute(
            role = AlternateSourceReaderRouteRole.PRIMARY,
            record = tachiyomi.domain.taste.model.CrossSourceRecordKey(precedingOwner.source, precedingOwner.url),
            mangaId = precedingOwner.id,
            chapterUrl = preceding.chapter.url,
            chapterId = preceding.chapter.id ?: return null,
            pageIndex = chapterPageIndex.coerceAtLeast(0),
        )
        return AlternateSourceReaderCandidateRequest(primaryRoute, precedingChapterId, followingChapterId)
    }

    private fun AlternateSourceReaderMangaCandidate.toPresentationRow(
        token: AlternateSourceReaderOpaqueToken,
    ): AlternateSourceReaderCandidateRow = AlternateSourceReaderPresentationPolicy.mangaCandidateRow(
        token = token,
        title = manga.title,
        sourceLabel = sourceLabel,
        evaluationSourceLabel = EvaluationModeFormatter.sourceLabel(manga.source),
        evaluationModeEnabled = sourcePreferencesForRatingPrompt.evaluationMode().get(),
        availability = availability,
    )

    private fun AlternateSourceChapterSelection.bridgeKey() = AlternateSourceBridgeKey(
        primary = request.primaryRoute.record,
        alternate = tachiyomi.domain.taste.model.CrossSourceRecordKey(candidate.manga.source, candidate.manga.url),
    )

    private fun newAlternateSourceToken() = AlternateSourceReaderOpaqueToken(UUID.randomUUID().toString())

    private fun clearAlternateSourceSelectionTokens(keepRequest: Boolean = false) {
        alternateSourceMangaTokens.clear()
        alternateSourceChapterTokens.clear()
        retainedAlternateSourceMangaSelection = null
        retainedAlternateSourceSelection = null
        alternateSourceConflictRetryUsed = false
        selectedAlternateSourceToken = null
        if (!keepRequest) {
            correctionRetry = null
            lastAlternateSourceCandidateRequest = null
            pendingReadNextKey = null
            pendingContinuation = false
        }
    }

    fun canOfferAlternateSourceGapAction(): Boolean {
        val machineState = alternateSourceReaderState.value
        return !isChapterNavigationBlockedBySchedule() &&
            machineState.phase == AlternateSourceReaderPhase.PRIMARY &&
            machineState.session == null
    }

    // KMK v0.8.25 -->
    private val aheadChecker = AlternateSourceReaderAheadChecker(
        discover = { alternateSourceReaderCandidateGateway.discover(it, includeLiveSearch = false) },
        chapters = { alternateSourceReaderCandidateGateway.chaptersWithoutSaving(it) },
    )
    private val mutableLinkedVersionsAhead = MutableStateFlow<AlternateSourceReaderAheadState?>(null)

    /** What the linked versions have after the chapter that was just finished; null until known. */
    val linkedVersionsAhead: StateFlow<AlternateSourceReaderAheadState?> = mutableLinkedVersionsAhead.asStateFlow()
    private var aheadCheckJob: Job? = null
    private var pendingReadNextKey: String? = null
    private var pendingContinuation = false

    /**
     * Called when the last chapter's end screen is built. Asks the confirmed linked versions in the background, so the answer is
     * ready when the end is reached. While saving data it waits until the chooser is opened instead.
     */
    fun checkLinkedVersionsAhead(finishedChapterId: Long) {
        if (!canOfferAlternateSourceGapAction() || !readerPreferences.alternateSourceOfferAtEnd().get()) return
        val savingData = try {
            exh.recs.ForYouDataSavingPolicy.isActiveNow(
                Injekt.get<Application>(),
                sourcePreferencesForRatingPrompt.recommendationDataSaving().get(),
            )
        } catch (_: Exception) {
            false
        }
        if (savingData) return
        if (mutableLinkedVersionsAhead.value?.finishedChapterId == finishedChapterId) return
        if (aheadCheckJob?.isActive == true) return
        val request = currentAlternateSourceCandidateRequest(finishedChapterId, null) ?: return
        aheadCheckJob = viewModelScope.launch {
            val number = getChapter.await(finishedChapterId)?.chapterNumber?.toFloat() ?: return@launch
            val report = aheadChecker.check(request, number)
            mutableLinkedVersionsAhead.value = AlternateSourceReaderAheadState(finishedChapterId, report)
        }
    }

    /** The source name shown on the Next row, hidden the same way as in the chooser when names are hidden. */
    fun linkedVersionLabel(candidate: AlternateSourceReaderMangaCandidate): String? =
        if (sourcePreferencesForRatingPrompt.evaluationMode().get()) {
            EvaluationModeFormatter.sourceLabel(candidate.manga.source)
        } else {
            candidate.sourceLabel
        }

    /** The Next row of a version that is ahead: one version reads from it directly, several open the list. */
    fun openLinkedVersionsAhead(finishedChapterId: Long, onlyVersionKey: String?) {
        openAlternateSourceChooser(
            finishedChapterId,
            null,
            readNextFromKey = onlyVersionKey,
            continueAfterFinished = true,
        )
    }

    /** The list the Next row opens when several versions are ahead: only those, each with its next and latest chapter. */
    private suspend fun showContinuationList(request: AlternateSourceReaderCandidateRequest, finishedChapterId: Long) {
        val report = mutableLinkedVersionsAhead.value
            ?.takeIf { it.finishedChapterId == finishedChapterId }
            ?.report
            ?: aheadChecker.check(
                request,
                getChapter.await(finishedChapterId)?.chapterNumber?.toFloat() ?: return nextChapterGone(),
            )
        currentCoroutineContext().ensureActive()
        val ahead = report.aheadByKey
        val rows = alternateSourceMangaTokens.entries
            .mapNotNull { (token, selection) ->
                ahead[AlternateSourceReaderAheadChecker.keyOf(selection.candidate)]?.let { Triple(token, selection, it) }
            }
            .sortedWith(compareByDescending<Triple<*, *, AlternateSourceReaderAheadPolicy.Ahead>> { it.third.latestChapter })
            .map { (token, selection, version) ->
                selection.candidate.toPresentationRow(token).copy(
                    latestChapter = version.latestChapter,
                    chaptersAhead = version.chaptersAhead,
                )
            }
        if (rows.isEmpty()) {
            nextChapterGone()
            return
        }
        val origin = getManga.await(request.primaryRoute.mangaId)
        mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.ChoosingSource(
            content = AlternateSourceReaderLoadState.Content(rows, hasPartialFailure = false),
            currentSourceLabel = origin?.let {
                if (sourcePreferencesForRatingPrompt.evaluationMode().get()) {
                    EvaluationModeFormatter.sourceLabel(it.source)
                } else {
                    sourceManager.get(it.source)?.name
                }
            },
            continuation = true,
            comparisonChapterNumber = report.aheadByKey.values.minOfOrNull { it.nextChapter }?.toDouble(),
        )
    }

    /** The next chapter that was offered is gone: explain, offer Retry, and drop the answer so the end screen asks again. */
    private fun nextChapterGone() {
        mutableLinkedVersionsAhead.value = null
        aheadChecker.clear()
        mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.RecoverableFailure(
            AlternateSourceReaderRecoveryReason.NEXT_CHAPTER_GONE,
            canRetry = true,
            invalidateTokens = false,
        )
    }

    private suspend fun showLatestChapterOnRows(request: AlternateSourceReaderCandidateRequest, generation: Long) {
        val number = getChapter.await(request.precedingPrimaryChapterId)?.chapterNumber?.toFloat() ?: return
        if (generation != alternateSourceCandidateGeneration) return
        val chooser = alternateSourcePresentation.value as? AlternateSourceReaderPresentation.ChoosingSource ?: return
        val visible = chooser.content as? AlternateSourceReaderLoadState.Content ?: return
        val candidates = visible.items.mapNotNull { alternateSourceMangaTokens[it.token]?.candidate }
        mutableAlternateSourcePresentation.value = chooser.copy(checkingLater = true)
        val report = aheadChecker.checkVisible(number, candidates, visible.hasPartialFailure || chooser.missingSources.isNotEmpty())
        if (generation != alternateSourceCandidateGeneration) return
        val current = alternateSourcePresentation.value as? AlternateSourceReaderPresentation.ChoosingSource ?: return
        val content = current.content as? AlternateSourceReaderLoadState.Content ?: return
        val keyByToken = alternateSourceMangaTokens.mapValues { AlternateSourceReaderAheadChecker.keyOf(it.value.candidate) }
        val labelled = content.items.map { row ->
            val key = keyByToken[row.token] ?: return@map row
            val latest = report.latestByKey[key] ?: return@map row
            row.copy(latestChapter = latest, chaptersAhead = report.aheadByKey[key]?.chaptersAhead ?: 0)
        }
        val ordered = AlternateSourceReaderAheadPolicy.orderAheadFirst(
            labelled,
            report.aheadByKey.keys.toList(),
        ) { keyByToken[it.token].orEmpty() }
        mutableAlternateSourcePresentation.value = current.copy(
            content = content.copy(items = ordered),
            checkingLater = false,
            laterCoverage = report.coverage,
        )
    }
    // KMK <--

    private fun invalidateAlternateSourceCandidateStateForRouteChange() {
        // KMK v0.8.25: an answer about the old route must not be shown on the new one
        aheadCheckJob?.cancel()
        aheadCheckJob = null
        mutableLinkedVersionsAhead.value = null
        alternateSourceCandidateGeneration++
        alternateSourceCandidateJob?.cancel()
        alternateSourceCandidateJob = null
        alternateSourceReaderCandidateGateway.cancelLiveSearch()
        clearAlternateSourceSelectionTokens()
        if (mutableAlternateSourcePresentation.value !is AlternateSourceReaderPresentation.Resolving) {
            mutableAlternateSourcePresentation.value = AlternateSourceReaderPresentation.Hidden
        }
    }

    suspend fun enterAlternateSourceBridge(
        bridgeKey: AlternateSourceBridgeKey,
        precedingChapterId: Long,
        followingChapterId: Long?,
        confirmProvisional: Boolean = false,
    ): AlternateSourceReaderCommandResult {
        val request = alternateSourceEntryRequest(bridgeKey, precedingChapterId, followingChapterId)
            ?: return AlternateSourceReaderCommandResult.Invalid
        return alternateSourceReaderCoordinator.enter(request, confirmProvisional)
    }

    suspend fun selectAlternateSourceChapter(
        bridgeKey: AlternateSourceBridgeKey,
        precedingChapterId: Long,
        followingChapterId: Long?,
        alternateChapterUrl: String,
    ): AlternateSourceReaderCommandResult {
        val request = alternateSourceEntryRequest(bridgeKey, precedingChapterId, followingChapterId)
            ?: return AlternateSourceReaderCommandResult.Invalid
        return alternateSourceReaderCoordinator.select(request, alternateChapterUrl)
    }

    suspend fun correctAlternateSourceBridge(): AlternateSourceReaderCommandResult {
        val route = currentAlternateSourceRoute() ?: return AlternateSourceReaderCommandResult.NoSession
        return alternateSourceReaderCoordinator.correct(route)
    }

    suspend fun skipCurrentAlternateSourceChapter(): AlternateSourceReaderCommandResult {
        val route = currentAlternateSourceRoute() ?: return AlternateSourceReaderCommandResult.NoSession
        return alternateSourceReaderCoordinator.skip(route)
    }

    suspend fun returnToPrimarySource(
        preferContinuation: Boolean = true,
    ): AlternateSourceReaderCommandResult = alternateSourceReaderCoordinator.manualReturn(preferContinuation)

    fun dismissAlternateSourceSession() = alternateSourceReaderCoordinator.dismiss()

    private suspend fun restoreAlternateSourceReaderSession() {
        val session = when (val decoded = alternateSourceReaderSessionStore.read()) {
            is AlternateSourceReaderStateCodec.DecodeResult.Valid -> decoded.session
            AlternateSourceReaderStateCodec.DecodeResult.Invalid -> {
                if (alternateSourceReaderSessionStore.hasStoredState()) {
                    alternateSourceReaderCoordinator.dismiss()
                }
                return
            }
        }
        val route = activeRoute ?: run {
            alternateSourceReaderCoordinator.dismiss()
            return
        }
        val chapter = route.viewerChapters?.currChapter ?: run {
            alternateSourceReaderCoordinator.dismiss()
            return
        }
        val exactRoute = exactBridgeRoute(
            route = route,
            chapter = chapter,
            bridgeKey = session.bridgeKey,
            role = AlternateSourceReaderRouteRole.ALTERNATE,
            pageIndex = chapterPageIndex.coerceAtLeast(0),
        ) ?: run {
            alternateSourceReaderCoordinator.dismiss()
            return
        }
        alternateSourceReaderCoordinator.restore(exactRoute)
    }

    private fun alternateSourceEntryRequest(
        bridgeKey: AlternateSourceBridgeKey,
        precedingChapterId: Long,
        followingChapterId: Long?,
    ): AlternateSourceReaderEntryRequest? {
        val route = activeRoute ?: return null
        if (route.isReleased()) return null
        val preceding = route.chapterList.singleOrNull { it.chapter.id == precedingChapterId } ?: return null
        val following = followingChapterId?.let { id ->
            route.chapterList.singleOrNull { it.chapter.id == id } ?: return null
        }
        if (route.viewerChapters?.currChapter !== preceding) return null
        val primaryRoute = exactBridgeRoute(
            route = route,
            chapter = preceding,
            bridgeKey = bridgeKey,
            role = AlternateSourceReaderRouteRole.PRIMARY,
            pageIndex = chapterPageIndex.coerceAtLeast(0),
        ) ?: return null
        val followingOwner = following?.let { ownerManga(route, it) }
        if (followingOwner != null &&
            (
                followingOwner.source != bridgeKey.primary.source ||
                    followingOwner.url != bridgeKey.primary.url
                )
        ) {
            return null
        }
        return AlternateSourceReaderEntryRequest(
            bridgeKey = bridgeKey,
            primaryRoute = primaryRoute,
            precedingPrimaryChapterUrl = preceding.chapter.url,
            followingPrimaryChapterUrl = following?.chapter?.url,
        )
    }

    private fun currentAlternateSourceRoute(): AlternateSourceReaderRoute? {
        val session = alternateSourceReaderState.value.session ?: return null
        val route = activeRoute ?: return null
        val chapter = route.viewerChapters?.currChapter ?: return null
        return exactBridgeRoute(
            route = route,
            chapter = chapter,
            bridgeKey = session.bridgeKey,
            role = AlternateSourceReaderRouteRole.ALTERNATE,
            pageIndex = chapterPageIndex.coerceAtLeast(0),
        )
    }

    private fun exactBridgeRoute(
        route: ReaderRouteState,
        chapter: ReaderChapter,
        bridgeKey: AlternateSourceBridgeKey,
        role: AlternateSourceReaderRouteRole,
        pageIndex: Int,
    ): AlternateSourceReaderRoute? {
        val manga = ownerManga(route, chapter) ?: return null
        val record = when (role) {
            AlternateSourceReaderRouteRole.PRIMARY -> bridgeKey.primary
            AlternateSourceReaderRouteRole.ALTERNATE -> bridgeKey.alternate
        }
        if (manga.source != record.source || manga.url != record.url) return null
        val chapterId = chapter.chapter.id ?: return null
        return AlternateSourceReaderRoute(
            role = role,
            record = record,
            mangaId = manga.id,
            chapterUrl = chapter.chapter.url,
            chapterId = chapterId,
            pageIndex = pageIndex,
        ).takeIf { AlternateSourceReaderSession.isValidRoute(it, bridgeKey) }
    }

    private fun ownerManga(route: ReaderRouteState, chapter: ReaderChapter): Manga? =
        route.mergedManga?.get(chapter.chapter.manga_id)
            ?: route.manga.takeIf { it.id == chapter.chapter.manga_id }

    // SY -->
    fun getChapters(): List<ReaderChapterItem> {
        // KMK -->
        val manga = manga ?: return emptyList()
        val mangaList = state.value.mergedManga?.takeIf { it.isNotEmpty() } ?: mapOf(manga.id to manga)
        // KMK <--

        val currentChapter = getCurrentChapter()

        return chapterList.map {
            ReaderChapterItem(
                chapter = it.chapter.toDomainChapter()!!,
                // KMK -->
                manga = mangaList[it.chapter.manga_id] ?: manga,
                // KMK <--
                isCurrent = it.chapter.id == currentChapter?.chapter?.id,
                dateFormat = UiPreferences.dateFormat(uiPreferences.dateFormat.get()),
            )
        }
    }
    // SY <--

    /**
     * Loads the given [chapter] with this [loader] and updates the currently active chapters.
     * Callers must handle errors.
     */
    private suspend fun loadChapter(
        route: ReaderRouteState,
        chapter: ReaderChapter,
        // SY -->
        page: Int? = null,
        // SY <--
        // KMK: the last page selection before this visit; a finish after it counts (see ReaderRouteState).
        shownAfter: Long? = null,
    ): Boolean {
        // KMK: a finished chapter being opened again keeps its download; once it's shown, until Back.
        val id = chapter.chapter.id
        // Under the chapter's lock, as the viewer's release checks it: one or the other goes first.
        id?.let { synchronized(chapter) { route.beginOpening(it) } }
        try {
            return publishChapter(route, chapter, page, shownAfter)
        } finally {
            id?.let(route::endOpening)
        }
    }

    private suspend fun publishChapter(
        route: ReaderRouteState,
        chapter: ReaderChapter,
        page: Int?,
        shownAfter: Long?,
    ): Boolean {
        val newChapters = prepareViewerChapters(route, chapter, page)
        newChapters.openAtStart = shownAfter == null
        var transferred = false
        try {
            return withUIContext {
                if (activeRoute !== route || route.isReleased()) return@withUIContext false
                // KMK: a chapter released since it loaded isn't shown.
                if (newChapters.currChapter.state !is ReaderChapter.State.Loaded) return@withUIContext false
                val previousChapters = route.viewerChapters
                if (!canPublishChapterForSchedule(previousChapters?.currChapter?.chapter?.id, chapter.chapter.id)) {
                    return@withUIContext false
                }
                route.viewerChapters = newChapters
                // KMK: shown again, a finished chapter keeps its download (until Back) unless it's finished again.
                newChapters.currChapter.chapter.id?.let { route.chapterShown(it, shownAfter ?: pageSelectionSerial.get()) }
                if (!route.preview) route.pendingDownload = cancelQueuedDownloads(newChapters.currChapter)
                mutableState.update {
                    it.copy(
                        viewerChapters = newChapters,
                        bookmarked = newChapters.currChapter.chapter.bookmark,
                    )
                }
                transferred = true
                previousChapters?.unref()
                true
            }.also { published -> if (published) scheduleFinishedDownloadRemoval(route) }
        } finally {
            if (!transferred) newChapters.unref()
        }
    }

    /**
     * Called when the user changed to the given [chapter] when changing pages from the viewer.
     * It's used only to set this chapter as active.
     */
    private fun loadNewChapter(route: ReaderRouteState, chapter: ReaderChapter, shownAfter: Long? = null) {
        if (chapter !in route.chapterList || route.isReleased()) return

        if (!canPublishChapterForSchedule(route.viewerChapters?.currChapter?.chapter?.id, chapter.chapter.id)) return

        viewModelScope.launchIO {
            logcat { "Loading reader chapter" }

            updateHistory(route)
            restartReadTimer()

            try {
                loadChapter(route, chapter, shownAfter = shownAfter)
            } catch (e: Throwable) {
                if (e is CancellationException) {
                    throw e
                }
                logcat(LogPriority.ERROR, e)
            }
        }
    }

    fun loadNewChapterFromDialog(chapter: Chapter) {
        viewModelScope.launchIO {
            val route = activeRoute ?: return@launchIO
            val newChapter = route.chapterList.firstOrNull { it.chapter.id == chapter.id } ?: return@launchIO
            // KMK v0.8.4: manual selection must never consume the reading timer's one-extra-chapter allowance.
            pendingChapterChangeIsNatural = false
            loadAdjacent(route, newChapter)
        }
    }

    /**
     * Called when the user is going to load the prev/next chapter through the toolbar buttons.
     */
    private suspend fun loadAdjacent(chapter: ReaderChapter) {
        val route = activeRoute ?: return
        loadAdjacent(route, chapter)
    }

    // KMK -->
    // Back on the adjacent-chapter loading dialog cancels only that load; the open chapter stays.
    @Volatile
    private var adjacentLoadJob: Job? = null

    // One adjacent load at a time; Back releases it at once, even if the source ignores cancellation.
    private val adjacentRequest = java.util.concurrent.atomic.AtomicReference<Any?>(null)

    fun cancelAdjacentLoad() {
        adjacentRequest.set(null)
        adjacentLoadJob?.cancel()
        adjacentLoadJob = null
        mutableState.update { it.copy(isLoadingAdjacentChapter = false) }
    }
    // KMK <--

    /** KMK: Returns true only when the requested chapter was published to the viewer. */
    private suspend fun loadAdjacent(route: ReaderRouteState, chapter: ReaderChapter): Boolean {
        if (activeRoute !== route || route.isReleased()) return false
        // KMK: Ownership, job registration and the dialog change only on Main, the same thread as Back.
        return withUIContext {
            val request = Any()
            if (!adjacentRequest.compareAndSet(null, request)) return@withUIContext false
            try {
                loadAdjacentOwned(route, chapter, request)
            } finally {
                if (adjacentRequest.compareAndSet(request, null)) {
                    mutableState.update { it.copy(isLoadingAdjacentChapter = false) }
                }
            }
        }
    }

    private suspend fun loadAdjacentOwned(route: ReaderRouteState, chapter: ReaderChapter, request: Any): Boolean {
        // KMK <--
        val allowed = withUIContext {
            activeRoute === route &&
                canPublishChapterForSchedule(route.viewerChapters?.currChapter?.chapter?.id, chapter.chapter.id)
        }
        if (!allowed) return false

        logcat { "Loading adjacent reader chapter" }

        // KMK -->
        if (adjacentRequest.get() !== request) return false
        mutableState.update { it.copy(isLoadingAdjacentChapter = true) }
        var published = false
        var load: Job? = null
        // KMK <--
        try {
            // KMK: A child job so the dialog can cancel it; failures still rethrow here.
            coroutineScope {
                val job = launch(Dispatchers.IO) {
                    published = loadChapter(route, chapter)
                }
                load = job
                adjacentLoadJob = job
                job.join()
            }
        } catch (e: Throwable) {
            if (e is CancellationException) {
                throw e
            }
            logcat(LogPriority.ERROR, e)
        } finally {
            // KMK: The caller clears the loading flag only while this request still owns it.
            if (adjacentLoadJob === load) adjacentLoadJob = null
        }
        return published
    }

    /**
     * Called when the viewers decide it's a good time to preload a [chapter] and improve the UX so
     * that the user doesn't have to wait too long to continue reading.
     */
    // KMK: null outside tests.
    @androidx.annotation.VisibleForTesting
    internal var afterPreloadStateCheckForTest: (suspend () -> Unit)? = null

    suspend fun preload(chapter: ReaderChapter) {
        val route = activeRoute ?: return
        if (chapter !in route.chapterList || route.isReleased()) return
        if (chapter.state is ReaderChapter.State.Loaded || chapter.state == ReaderChapter.State.Loading) {
            return
        }

        /*
         * This code is likely deprecated since once `chapter.pageLoader` is initialized with [HttpPageLoader],
         * it would set `chapter.state` to `Loading` or `Loaded` and return early already.
         */
        if (chapter.pageLoader?.isLocal == false) {
            val manga = route.mergedManga?.get(chapter.chapter.manga_id) ?: route.manga
            val dbChapter = chapter.chapter
            val isDownloaded = downloadManager.isChapterDownloaded(
                dbChapter.name,
                dbChapter.scanlator,
                dbChapter.url,
                // SY -->
                manga.ogTitle,
                // SY <--
                manga.source,
                manga.id,
                skipCache = true,
            )
            if (isDownloaded) {
                // KMK: only a failed load is reset, under the chapter's lock, so a load that has just
                // published is never undone.
                synchronized(chapter) {
                    if (chapter.state is ReaderChapter.State.Error) chapter.state = ReaderChapter.State.Wait
                }
            }
        }

        if (chapter.state != ReaderChapter.State.Wait && chapter.state !is ReaderChapter.State.Error) {
            return
        }
        // KMK: test seam between the check above and the load's own check under the chapter lock.
        afterPreloadStateCheckForTest?.invoke()
        // KMK: a finished chapter's download is kept while it loads; the viewer decides once it's loaded.
        val id = chapter.chapter.id
        id?.let { synchronized(chapter) { route.beginOpening(it) } }
        try {
            preloadChapter(route, chapter)
        } finally {
            id?.let(route::endOpening)
        }
    }

    private suspend fun preloadChapter(route: ReaderRouteState, chapter: ReaderChapter) {
        try {
            logcat { "Preloading reader chapter" }
            // KMK: a background load never takes the chapter from the reader's own load.
            route.loader.loadChapter(chapter, background = true)
        } catch (e: Throwable) {
            if (e is CancellationException) {
                throw e
            }
            return
        }
        // KMK: nothing was preloaded when another load owns the chapter.
        if (chapter.state !is ReaderChapter.State.Loaded) return
        withUIContext {
            if (activeRoute === route && !route.isReleased()) {
                eventChannel.trySend(Event.ReloadViewerChapters)
            } else {
                // KMK: under the chapter's lock, like any other release.
                chapter.release()
            }
        }
    }

    fun onViewerLoaded(viewer: Viewer?) {
        mutableState.update {
            it.copy(viewer = viewer)
        }
    }

    /**
     * Called every time a page changes on the reader. Used to mark the flag of chapters being
     * read, update tracking services, enqueue downloaded chapter deletion, and updating the active chapter if this
     * [page]'s chapter is different from the currently active.
     */
    fun onPageSelected(page: ReaderPage, currentPageText: String /* SY --> */, hasExtraPage: Boolean /* SY <-- */) {
        // InsertPage doesn't change page progress
        if (page is InsertPage) {
            return
        }

        val route = activeRoute ?: return
        val selectedChapter = page.chapter
        if (selectedChapter !in route.chapterList || route.isReleased() || isChapterNavigationBlockedBySchedule()) return
        val previousChapter = route.viewerChapters?.currChapter
        if (previousChapter != selectedChapter &&
            !canPublishChapterForSchedule(previousChapter?.chapter?.id, selectedChapter.chapter.id)
        ) {
            return
        }

        alternateSourceReaderState.value.session?.let { session ->
            exactBridgeRoute(
                route = route,
                chapter = selectedChapter,
                bridgeKey = session.bridgeKey,
                role = session.currentRoute.role,
                pageIndex = page.index,
            )?.let { exactRoute ->
                viewModelScope.launch {
                    if (activeRoute === route && !route.isReleased()) {
                        alternateSourceReaderCoordinator.continueAlternate(exactRoute)
                    }
                }
            }
        }

        // SY -->
        mutableState.update { it.copy(currentPageText = currentPageText) }
        // SY <--

        val pages = selectedChapter.pages ?: return

        // KMK: the page's status is read once; loaders update it off Main.
        val pageLoaded = page.status !is Page.State.Error
        val chapterCompleted = pageLoaded &&
            (pages.lastIndex == page.index || (hasExtraPage && pages.lastIndex - 1 == page.index))
        // KMK -->
        // The page shown is recorded here, on Main and in order, so a delayed save of an earlier page can't
        // replace it.
        val selection = pageSelectionSerial.incrementAndGet()
        // A page that failed to load, or one read in incognito, saves nothing, so it never replaces an earlier
        // page's save.
        val pageSaves = pageLoaded && !route.incognitoMode
        if (pageSaves) selectedChapter.chapter.id?.let { latestPageSelection[it] = PageSelection(selection, page.index) }
        mutableState.update { it.copy(currentPage = page.index + 1) }
        selectedChapter.requestedPage = page.index
        if (pageSaves) chapterPageIndex = page.index
        // KMK <--
        // Capture completion while the pages are still loaded, even if Back is pressed immediately.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable + Dispatchers.IO) {
                updateChapterProgress(route, selectedChapter, page, hasExtraPage, chapterCompleted, selection, pageSaves)
            }
        }

        if (selectedChapter != getCurrentChapter()) {
            logcat { "Setting reader chapter as active" }
            // KMK: swiped into it, so this selection is part of the new visit.
            loadNewChapter(route, selectedChapter, shownAfter = selection - 1)
        }

        val inDownloadRange = page.number.toDouble() / pages.size > 0.25
        if (inDownloadRange) {
            downloadNextChapters(route)
        }

        eventChannel.trySend(Event.PageChanged)
        // KMK: a finished chapter kept because its pages were still on screen is retried as reading goes on.
        val now = System.currentTimeMillis()
        val passRunning = finishedDownloadRemoval.isLocked
        val retryDue = unsettledFinishedDownloads.keys.any { it in route.finishedDownloads && unsettledRetryDue(it, now) }
        // A page turn can arrive before the running pass has recorded a storage failure.
        if (finishedDownloadKeptOnScreen || retryDue || passRunning) {
            scheduleFinishedDownloadRemoval(route)
        }
    }

    private fun downloadNextChapters(route: ReaderRouteState) {
        if (route.preview || downloadAheadAmount == 0) return
        val manga = route.manga

        // KMK -->
        // Reading online can also preload ahead, for library entries. Those chapters are temporary (see
        // deletePreloadedChapterIfRead).
        val readingDownloaded = route.viewerChapters?.currChapter?.pageLoader is DownloadPageLoader
        val preloadOnline = !readingDownloaded && manga.favorite && downloadPreferences.preloadWhileReadingOnline.get()
        // KMK <--
        // Only download ahead if current + next chapter is already downloaded too to avoid jank
        if (/* KMK --> */ !readingDownloaded && !preloadOnline /* KMK <-- */) return
        val nextChapter = route.viewerChapters?.nextChapter?.chapter ?: return

        // KMK -->
        val mangas = route.mergedManga ?: mapOf(manga.id to manga)
        val nextChapterManga = mangas[nextChapter.manga_id] ?: return
        // KMK <--

        viewModelScope.launchIO {
            if (activeRoute !== route || route.isReleased()) return@launchIO
            val isNextChapterDownloaded = downloadManager.isChapterDownloaded(
                nextChapter.name,
                nextChapter.scanlator,
                nextChapter.url,
                // KMK -->
                nextChapterManga.ogTitle,
                nextChapterManga.source,
                nextChapterManga.id,
                // KMK <--
            )
            if (!isNextChapterDownloaded /* KMK --> */ && !preloadOnline /* KMK <-- */) return@launchIO

            val chaptersToDownload = getNextChapters.await(manga.id, nextChapter.id!!).run {
                if (readerPreferences.skipDupe.get()) {
                    removeDuplicates(nextChapter.toDomainChapter()!!)
                } else {
                    this
                }
            }.take(downloadAheadAmount)

            // KMK -->
            // Only chapters a preload adds are temporary; ones already saved or queued keep their status. The download
            // manager marks them as it queues them.
            chaptersToDownload.groupBy { it.mangaId }.forEach { (mangaId, chapters) ->
                val chapterManga = mangas[mangaId] ?: return@forEach
                downloadManager.downloadChapters(
                    chapterManga,
                    chapters,
                    preload = preloadOnline,
                    ahead = true,
                )
            }
            // KMK <--
        }
    }

    /**
     * Removes [currentChapter] from download queue
     * if setting is enabled and [currentChapter] is queued for download
     */
    private fun cancelQueuedDownloads(currentChapter: ReaderChapter): Download? {
        return downloadManager.getQueuedDownloadOrNull(currentChapter.chapter.id!!)?.also {
            downloadManager.cancelQueuedDownloads(listOf(it))
        }
    }

    /**
     * Determines if deleting option is enabled and nth to last chapter actually exists.
     * If both conditions are satisfied enqueues chapter for delete.
     *
     * This deletes chapters from reading list (filtered, unduplicated if any set).
     *
     * @param currentChapter current chapter, which is going to be marked as read.
     */
    private suspend fun deleteChapterIfNeeded(
        route: ReaderRouteState,
        currentChapter: ReaderChapter,
        // KMK: the page selection that finished it
        selection: Long? = null,
    ) {
        val removeAfterReadSlots = downloadPreferences.removeAfterReadSlots.get()
        if (removeAfterReadSlots == -1) return

        // If chapter is completely read, no need to download it.
        route.pendingDownload = null

        if (removeAfterReadSlots == 0) {
            enqueueDeleteReadChapters(route, currentChapter, removeOnceBehind = true, finishedAt = selection, slots = 0)
            return
        }

        val currentChapterPosition = route.chapterList.indexOf(currentChapter)
        route.chapterList.getOrNull(currentChapterPosition - removeAfterReadSlots)?.let { chapter ->
            enqueueDeleteReadChapters(route, chapter, slots = removeAfterReadSlots)
        }
    }

    // KMK -->
    /**
     * Deletes duplicate chapters when `removeAfterReadSlots` = "Last read chapter" (0).
     *
     * Ignore the case where `removeAfterReadSlots` > 0 while `skipDupe` = true as we don't know
     * where the chapters to be deleted are in the filtered [chapterList].
     *
     * For the case where `skipDupe` = false, chapters at should be deleted normally by [deleteChapterIfNeeded]
     * based on the `removeAfterReadSlots` offset while the user is reading sequentially.
     */
    private suspend fun deleteDupChapterIfNeeded(route: ReaderRouteState, chapterToDelete: ReaderChapter) {
        val removeAfterReadSlots = downloadPreferences.removeAfterReadSlots.get()
        if (removeAfterReadSlots != 0) return
        enqueueDeleteReadChapters(route, chapterToDelete, removeOnceBehind = true, slots = 0)
    }
    // KMK <--

    /**
     * Saves the chapter progress (last read page and whether it's read)
     * if incognito mode isn't on.
     */
    private suspend fun updateChapterProgress(
        route: ReaderRouteState,
        readerChapter: ReaderChapter,
        page: Page,
        // SY -->
        hasExtraPage: Boolean,
        // SY <--
        chapterCompleted: Boolean,
        // KMK -->
        selection: Long,
        pageSaves: Boolean,
        // KMK <--
    ) {
        val pageIndex = page.index
        val syncTriggerOpt = syncPreferences.getSyncTriggerOptions()
        val isSyncEnabled = syncPreferences.isSyncEnabled()

        val isCurrentRoute = activeRoute === route && !route.isReleased()
        // KMK: a reader closed with Back still saves its pages; a delayed earlier page is dropped below.
        if (!isCurrentRoute && closingReadRoute !== route) return
        // KMK: the shown page was recorded in onPageSelected.

        // KMK: whether the page saves was decided when it was selected.
        if (!route.incognitoMode && pageSaves) {
            val completionEntries = if (chapterCompleted) {
                exh.util.ChapterUndoRecorder.buildReadEntries(
                    sourcePreferencesForRatingPrompt,
                    listOf(readerChapter.chapter.toDomainChapter()!!),
                    newRead = true,
                )
            } else {
                emptyList()
            }

            if (chapterCompleted) {
                updateChapterProgressOnComplete(route, readerChapter)

                // SY -->
                // Check if syncing is enabled for chapter read:
                if (isSyncEnabled && syncTriggerOpt.syncOnChapterRead) {
                    SyncDataJob.startNow(Injekt.get<Application>())
                }
                // SY <--

                // KMK v0.8.8: chapter-completion rating prompt — only on genuine completion of the
                // LATEST available chapter, using the exact same last-page check above, never a
                // string comparison of chapter names/numbers. See maybeShowChapterCompletionRatingPrompt.
                maybeShowChapterCompletionRatingPrompt(route, readerChapter, pageIndex, hasExtraPage, page.status is Page.State.Error)
            }

            // KMK -->
            // Only the latest page selected in this chapter moves its saved page. A delayed save of an earlier
            // page is dropped, except that a completed chapter is still saved as read, with the latest page,
            // which may not have been saved itself if the reader closed first.
            val updated = progressSaveLock.withLock {
                val chapterId = readerChapter.chapter.id!!
                val latest = latestPageSelection[chapterId]
                val isLatest = latest == null || latest.serial == selection
                if (!isLatest && !chapterCompleted) return@withLock false
                readerChapter.chapter.last_page_read = if (isLatest) pageIndex else latest!!.pageIndex
                updateChapter.await(
                    ChapterUpdate(
                        id = chapterId,
                        // A page save only ever marks a chapter read. Another route's copy of this chapter
                        // may have been saved as read meanwhile, so unread is never written here.
                        read = true.takeIf { chapterCompleted },
                        lastPageRead = readerChapter.chapter.last_page_read.toLong(),
                    ),
                )
            }
            // KMK <--
            if (updated) {
                completionEntries.forEach(exh.util.ChapterUndoJournal::record)
                if (chapterCompleted && !route.preview) {
                    deleteChapterIfNeeded(route, readerChapter, selection)
                    // Taken as a preload by the download manager as it's queued, if still one then.
                    if (exh.download.TemporaryPreloads.isMarked(downloadPreferences, readerChapter.chapter.id!!)) {
                        enqueueDeleteReadChapters(route, readerChapter, temporary = true)
                    }
                }
            }

            // SY -->
            // Check if syncing is enabled for chapter open:
            if (isSyncEnabled && syncTriggerOpt.syncOnChapterOpen && readerChapter.chapter.last_page_read == 0) {
                SyncDataJob.startNow(Injekt.get<Application>())
            }
            // SY <--
        }
        if (chapterCompleted && activeRoute === route && !route.isReleased()) {
            val completedChapterUrl = readerChapter.chapter.url
            viewModelScope.launch {
                val result = alternateSourceReaderCoordinator.automaticReturn(completedChapterUrl)
                applyAlternateSourceCommandResult(result, explicitUserCommand = false)
            }
        }
    }

    private suspend fun updateChapterProgressOnComplete(route: ReaderRouteState, readerChapter: ReaderChapter) {
        readerChapter.chapter.read = true
        val localProgressManga = route.mergedManga?.get(readerChapter.chapter.manga_id) ?: route.manga
        runCatching {
            recordLocalTrackedChapterProgress.await(
                manga = localProgressManga,
                chapter = readerChapter.chapter.toDomainChapter() ?: return@runCatching,
            )
        }.onFailure { error ->
            logcat(LogPriority.WARN, error) { "Local tracker progress update failed" }
        }
        // SY -->
        if (route.manga.isEhBasedManga()) {
            val extraChapters = route.unfilteredChapterList
                .filter { it.sourceOrder > readerChapter.chapter.source_order }
            val chapterUpdates = extraChapters.map { chapter ->
                ChapterUpdate(id = chapter.id, read = true)
            }
            val undoEntries = exh.util.ChapterUndoRecorder.buildReadEntries(
                sourcePreferencesForRatingPrompt,
                extraChapters,
                newRead = true,
            )
            if (chapterUpdates.isNotEmpty() && updateChapter.awaitAll(chapterUpdates)) {
                undoEntries.forEach(exh.util.ChapterUndoJournal::record)
            }
        }
        // SY <--

        updateTrackChapterRead(route, readerChapter)

        val markDuplicateAsRead = libraryPreferences.markDuplicateReadChapterAsRead.get()
            .contains(LibraryPreferences.MARK_DUPLICATE_CHAPTER_READ_EXISTING)
        if (!markDuplicateAsRead) return

        val duplicateUnreadChapters = route.unfilteredChapterList
            .mapNotNull { chapter ->
                if (
                    !chapter.read &&
                    chapter.isRecognizedNumber &&
                    chapter.chapterNumber.toFloat() == readerChapter.chapter.chapter_number
                ) {
                    chapter
                } else {
                    null
                }
            }
        val duplicateUpdates = duplicateUnreadChapters.map { chapter ->
            ChapterUpdate(id = chapter.id, read = true)
        }
        val undoEntries = exh.util.ChapterUndoRecorder.buildReadEntries(
            sourcePreferencesForRatingPrompt,
            duplicateUnreadChapters,
            newRead = true,
        )
        if (duplicateUpdates.isNotEmpty() && updateChapter.awaitAll(duplicateUpdates)) {
            undoEntries.forEach(exh.util.ChapterUndoJournal::record)
            if (!route.preview) {
                duplicateUnreadChapters.forEach { deleteDupChapterIfNeeded(route, ReaderChapter(it.copy(read = true))) }
            }
        }
    }

    fun restartReadTimer() {
        chapterReadStartTime = Instant.now().toEpochMilli()
    }

    /**
     * Saves the chapter last read history if incognito mode isn't on.
     */
    suspend fun updateHistory() {
        activeRoute?.let { updateHistory(it) }
    }

    private suspend fun updateHistory(route: ReaderRouteState) {
        route.viewerChapters?.currChapter?.let { readerChapter ->
            if (route.incognitoMode) return@let

            val chapterId = readerChapter.chapter.id!!
            val endTime = Date()
            val sessionReadDuration = chapterReadStartTime?.let { endTime.time - it } ?: 0
            chapterReadStartTime = null

            upsertHistory.await(HistoryUpdate(chapterId, endTime, sessionReadDuration))
        }
    }

    /**
     * Called from the activity to load and set the next chapter as active.
     */
    suspend fun loadNextChapter(): Boolean {
        val route = activeRoute ?: return false
        val nextChapter = route.viewerChapters?.nextChapter ?: return false
        return loadAdjacent(route, nextChapter)
    }

    /**
     * Called from the activity to load and set the previous chapter as active.
     */
    suspend fun loadPreviousChapter(): Boolean {
        val route = activeRoute ?: return false
        val prevChapter = route.viewerChapters?.prevChapter ?: return false
        // KMK v0.8.4: going backward must never consume the reading timer's one-extra-chapter allowance.
        pendingChapterChangeIsNatural = false
        return loadAdjacent(route, prevChapter)
    }

    /**
     * Returns the currently active chapter.
     */
    private fun getCurrentChapter(): ReaderChapter? {
        return state.value.currentChapter
    }

    fun getSource() = manga?.source?.let { sourceManager.getOrStub(it) } as? HttpSource

    fun getChapterUrl(): String? {
        val sChapter = getCurrentChapter()?.chapter ?: return null
        val source = if (manga?.source == MERGED_SOURCE_ID) {
            state.value.mergedManga?.get(sChapter.manga_id)?.source?.let { sourceId ->
                sourceManager.getOrStub(sourceId) as? HttpSource
            }
        } else {
            getSource()
        } ?: return null

        return try {
            source.getChapterUrl(sChapter)
            // KMK -->
            // Throwable, not Exception: an Error from the extension (TODO(), a class missing from the app) would crash
            // the reader when sharing the chapter or opening it in WebView
        } catch (e: Throwable) {
            // KMK <--
            logcat(LogPriority.ERROR, e)
            null
        }
    }

    /**
     * Bookmarks the currently active chapter.
     */
    fun toggleChapterBookmark() {
        val chapter = getCurrentChapter()?.chapter ?: return
        val bookmarked = !chapter.bookmark

        viewModelScope.launchNonCancellable {
            val undoEntries = exh.util.ChapterUndoRecorder.buildBookmarkEntries(
                sourcePreferencesForRatingPrompt,
                listOf(chapter.toDomainChapter()!!),
                bookmarked,
            )
            val updated = updateChapter.await(
                ChapterUpdate(
                    id = chapter.id!!,
                    bookmark = bookmarked,
                ),
            )
            if (updated) {
                chapter.bookmark = bookmarked
                undoEntries.forEach { exh.util.ChapterUndoJournal.record(it) }
                mutableState.update {
                    it.copy(
                        bookmarked = bookmarked,
                    )
                }
            }
        }
    }

    // SY -->
    fun toggleBookmark(chapterId: Long, bookmarked: Boolean) {
        val chapter = chapterList.find { it.chapter.id == chapterId }?.chapter ?: return
        viewModelScope.launchNonCancellable {
            val undoEntries = exh.util.ChapterUndoRecorder.buildBookmarkEntries(
                sourcePreferencesForRatingPrompt,
                listOf(chapter.toDomainChapter()!!),
                bookmarked,
            )
            val updated = updateChapter.await(
                ChapterUpdate(
                    id = chapterId,
                    bookmark = bookmarked,
                ),
            )
            if (updated) {
                chapter.bookmark = bookmarked
                undoEntries.forEach { exh.util.ChapterUndoJournal.record(it) }
            }
        }
    }
    // SY <--

    /**
     * Returns the viewer position used by this manga or the default one.
     */
    fun getMangaReadingMode(resolveDefault: Boolean = true): Int {
        val default = readerPreferences.defaultReadingMode.get()
        val manga = manga ?: return default
        val readingMode = ReadingMode.fromPreference(manga.readingMode.toInt())
        // SY -->
        return when {
            // KMK -->
            resolveDefault && readingMode == ReadingMode.DEFAULT && state.value.categoryReadingMode != null ->
                state.value.categoryReadingMode?.flagValue ?: default
            // KMK <--
            resolveDefault && readingMode == ReadingMode.DEFAULT && readerPreferences.useAutoWebtoon.get() -> {
                manga.defaultReaderType(manga.mangaType(sourceName = sourceManager.get(manga.source)?.name))
                    ?: default
            }
            resolveDefault && readingMode == ReadingMode.DEFAULT -> default
            else -> manga.readingMode.toInt()
        }
        // SY <--
    }

    /**
     * Updates the viewer position for the open manga.
     */
    fun setMangaReadingMode(readingMode: ReadingMode) {
        // KMK -->
        updateViewerFlags(orientationChanged = false) { id ->
            setMangaViewerFlags.awaitSetReadingMode(id, readingMode.flagValue.toLong())
        }
        // KMK <--
    }

    /**
     * Returns the orientation type used by this manga or the default one.
     */
    fun getMangaOrientation(resolveDefault: Boolean = true): Int {
        val default = readerPreferences.defaultOrientationType.get()
        val orientation = ReaderOrientation.fromPreference(manga?.readerOrientation?.toInt())
        return when {
            resolveDefault && orientation == ReaderOrientation.DEFAULT -> default
            else -> manga?.readerOrientation?.toInt() ?: default
        }
    }

    /**
     * Updates the orientation type for the open manga.
     */
    fun setMangaOrientationType(orientation: ReaderOrientation) {
        // KMK -->
        updateViewerFlags(orientationChanged = true) { id ->
            setMangaViewerFlags.awaitSetOrientation(id, orientation.flagValue.toLong())
        }
    }

    // Both settings read and replace the same flags. Queue edits in tap order without blocking the UI.
    private val viewerFlagsLock = Mutex()

    private fun updateViewerFlags(orientationChanged: Boolean, save: suspend (Long) -> Unit) {
        val id = manga?.id ?: return
        val generation = activeRoute?.generation
        viewModelScope.launch {
            // Finish accepted writes in order even if the reader closes, but never keep the UI work alive.
            val updated = withContext(NonCancellable) {
                viewerFlagsLock.withLock {
                    withContext(Dispatchers.IO) {
                        save(id)
                        getManga.await(id)
                    }
                }
            } ?: return@launch
            currentCoroutineContext().ensureActive()
            if (manga?.id != id || activeRoute?.generation != generation) return@launch
            mutableState.update { current ->
                val active = current.manga
                if (active?.id == id) current.copy(manga = active.copy(viewerFlags = updated.viewerFlags)) else current
            }
            // Page selection owns requestedPage, even when history is disabled or a save is pending.
            val chapter = state.value.viewerChapters?.currChapter ?: return@launch
            if (orientationChanged) eventChannel.send(Event.SetOrientation(id, generation))
            if (manga?.id == id && activeRoute?.generation == generation && state.value.viewerChapters?.currChapter === chapter) {
                eventChannel.send(Event.ReloadViewerChapters)
            }
        }
    }

    fun currentOrientationFor(event: Event.SetOrientation): Int? =
        getMangaOrientation().takeIf { manga?.id == event.mangaId && activeRoute?.generation == event.generation }
    // KMK <--

    // SY -->
    fun toggleCropBorders(): Boolean {
        val readingMode = getMangaReadingMode()
        val isPagerType = ReadingMode.isPagerType(readingMode)
        val isWebtoon = ReadingMode.WEBTOON.flagValue == readingMode
        return if (isPagerType) {
            readerPreferences.cropBorders.toggle()
        } else if (isWebtoon) {
            readerPreferences.cropBordersWebtoon.toggle()
        } else {
            readerPreferences.cropBordersContinuousVertical.toggle()
        }
    }
    // SY <--

    /**
     * Generate a filename for the given [manga] and [page]
     */
    private fun generateFilename(
        manga: Manga,
        page: ReaderPage,
    ): String {
        val chapter = page.chapter.chapter
        val filenameSuffix = " - ${page.number}"
        return DiskUtil.buildValidFilename(
            "${manga.title} - ${chapter.name}",
            MAX_FILE_NAME_BYTES - filenameSuffix.byteSize(),
        ) + filenameSuffix
    }

    fun showMenus(visible: Boolean) {
        mutableState.update { it.copy(menuVisible = visible) }
    }

    // SY -->
    fun showEhUtils(visible: Boolean) {
        mutableState.update { it.copy(ehUtilsVisible = visible) }
    }

    fun setIndexChapterToShift(index: Long?) {
        mutableState.update { it.copy(indexChapterToShift = index) }
    }

    fun setIndexPageToShift(index: Int?) {
        mutableState.update { it.copy(indexPageToShift = index) }
    }

    fun openChapterListDialog() {
        mutableState.update { it.copy(dialog = Dialog.ChapterList) }
    }

    fun setDoublePages(doublePages: Boolean) {
        mutableState.update { it.copy(doublePages = doublePages) }
    }

    fun openAutoScrollHelpDialog() {
        mutableState.update { it.copy(dialog = Dialog.AutoScrollHelp) }
    }

    fun openBoostPageHelp() {
        mutableState.update { it.copy(dialog = Dialog.BoostPageHelp) }
    }

    fun openRetryAllHelp() {
        mutableState.update { it.copy(dialog = Dialog.RetryAllHelp) }
    }

    fun toggleAutoScroll(enabled: Boolean) {
        mutableState.update { it.copy(autoScroll = enabled) }
    }

    fun setAutoScrollFrequency(frequency: String) {
        mutableState.update { it.copy(ehAutoscrollFreq = frequency) }
    }
    // SY <--

    fun showLoadingDialog() {
        mutableState.update { it.copy(dialog = Dialog.Loading) }
    }

    fun openReadingModeSelectDialog() {
        mutableState.update { it.copy(dialog = Dialog.ReadingModeSelect) }
    }

    fun openOrientationModeSelectDialog() {
        mutableState.update { it.copy(dialog = Dialog.OrientationModeSelect) }
    }

    fun openPageDialog(page: ReaderPage/* SY --> */, extraPage: ReaderPage? = null/* SY <-- */) {
        mutableState.update { it.copy(dialog = Dialog.PageActions(page, extraPage)) }
    }

    // KMK -->
    private val pageBookmarks: PageBookmarks by lazy { Injekt.get() }

    fun bookmarkedPages(page: ReaderPage?): Flow<Set<Int>> =
        page?.chapter?.chapter?.id?.let(pageBookmarks::subscribeToChapter) ?: flowOf(emptySet())

    fun bookmarkPage(page: ReaderPage, bookmarked: Boolean) {
        val chapterId = page.chapter.chapter.id ?: return
        viewModelScope.launchNonCancellable { pageBookmarks.set(chapterId, page.index, bookmarked) }
    }
    // KMK <--

    fun openSettingsDialog() {
        mutableState.update { it.copy(dialog = Dialog.Settings) }
    }

    // KMK v0.8.4
    fun openReadingTimerDialog() {
        mutableState.update { it.copy(dialog = Dialog.ReadingTimer) }
    }

    // KMK v0.8.21-fix2: keep schedule configuration in the reader so the active chapter/session
    // remains intact when the user returns from the editor.
    fun openReadingScheduleDialog() {
        mutableState.update { it.copy(dialog = Dialog.ReadingSchedule) }
    }

    // Keep the timer workflow in the same reader context when schedule editing is cancelled or
    // saved. The reader dialog is a modal stack, not a separate navigation destination.
    fun returnToReadingTimerDialog() {
        mutableState.update { current ->
            if (current.dialog is Dialog.ReadingSchedule) {
                current.copy(dialog = Dialog.ReadingTimer)
            } else {
                current
            }
        }
    }

    fun saveReadingSchedule(mode: ReaderScheduleMode, windows: List<ReaderScheduleWindow>, enabled: Boolean?) {
        ReaderSchedulePersistence.save(
            readerPreferences = readerPreferences,
            newMode = mode,
            newWindows = windows,
            newEnabled = enabled,
        )
        evaluateSchedule()
    }

    fun closeDialog() {
        mutableState.update { it.copy(dialog = null) }
    }

    fun setBrightnessOverlayValue(value: Int) {
        mutableState.update { it.copy(brightnessOverlayValue = value) }
    }

    /**
     * Saves the image of the selected page on the pictures directory and notifies the UI of the result.
     * There's also a notification to allow sharing the image somewhere else or deleting it.
     */
    fun saveImage(useExtraPage: Boolean) {
        // SY -->
        val page = if (useExtraPage) {
            (state.value.dialog as? Dialog.PageActions)?.extraPage
        } else {
            (state.value.dialog as? Dialog.PageActions)?.page
        }
        // SY <--
        if (page?.status != Page.State.Ready) return
        val manga = manga ?: return

        val context = Injekt.get<Application>()
        val notifier = SaveImageNotifier(context)
        notifier.onClear()

        val filename = generateFilename(manga, page)

        // Pictures directory.
        val relativePath = if (readerPreferences.folderPerManga.get()) {
            DiskUtil.buildValidFilename(
                manga.title,
            )
        } else {
            ""
        }

        // Copy file in background.
        viewModelScope.launchNonCancellable {
            try {
                val uri = imageSaver.save(
                    image = Image.Page(
                        inputStream = page.stream!!,
                        name = filename,
                        location = Location.Pictures.create(relativePath),
                    ),
                )
                withUIContext {
                    notifier.onComplete(uri)
                    eventChannel.send(Event.SavedImage(SaveImageResult.Success(uri)))
                }
            } catch (e: Throwable) {
                rethrowIfFatal(e)
                notifier.onError(context.stringResource(MR.strings.unknown_error))
                eventChannel.send(Event.SavedImage(SaveImageResult.Error(e)))
            }
        }
    }

    // SY -->
    fun saveImages() {
        val (firstPage, secondPage) = (state.value.dialog as? Dialog.PageActions ?: return)
        val viewer = state.value.viewer as? PagerViewer ?: return
        val isLTR = (viewer !is R2LPagerViewer) xor (viewer.config.invertDoublePages)
        val bg = viewer.config.pageCanvasColor

        if (firstPage.status != Page.State.Ready) return
        if (secondPage?.status != Page.State.Ready) return

        val manga = manga ?: return

        val context = Injekt.get<Application>()
        val notifier = SaveImageNotifier(context)
        notifier.onClear()

        // Copy file in background.
        viewModelScope.launchNonCancellable {
            try {
                val uri = saveImages(
                    page1 = firstPage,
                    page2 = secondPage,
                    isLTR = isLTR,
                    bg = bg,
                    location = Location.Pictures.create(DiskUtil.buildValidFilename(manga.title)),
                    manga = manga,
                )
                eventChannel.send(Event.SavedImage(SaveImageResult.Success(uri)))
            } catch (e: Throwable) {
                rethrowIfFatal(e)
                notifier.onError(context.stringResource(MR.strings.unknown_error))
                eventChannel.send(Event.SavedImage(SaveImageResult.Error(e)))
            }
        }
    }

    private fun saveImages(
        page1: ReaderPage,
        page2: ReaderPage,
        isLTR: Boolean,
        @ColorInt bg: Int,
        location: Location,
        manga: Manga,
    ): Uri {
        val stream1 = page1.stream!!
        ImageUtil.findImageType(stream1) ?: throw Exception("Not an image")
        val stream2 = page2.stream!!
        ImageUtil.findImageType(stream2) ?: throw Exception("Not an image")
        val imageBitmap = ImageDecoder.newInstance(stream1())?.decode()!!
        val imageBitmap2 = ImageDecoder.newInstance(stream2())?.decode()!!

        val chapter = page1.chapter.chapter

        // Build destination file.
        val filenameSuffix = " - ${page1.number}-${page2.number}.jpg"
        val filename = DiskUtil.buildValidFilename(
            "${manga.title} - ${chapter.name}",
            MAX_FILE_NAME_BYTES - filenameSuffix.byteSize(),
        ) + filenameSuffix

        return imageSaver.save(
            image = Image.Page(
                inputStream = { ImageUtil.mergeBitmaps(imageBitmap, imageBitmap2, isLTR, 0, bg).inputStream() },
                name = filename,
                location = location,
            ),
        )
    }
    // SY <--

    /**
     * Shares the image of the selected page and notifies the UI with the path of the file to share.
     * The image must be first copied to the internal partition because there are many possible
     * formats it can come from, like a zipped chapter, in which case it's not possible to directly
     * get a path to the file and it has to be decompressed somewhere first. Only the last shared
     * image will be kept so it won't be taking lots of internal disk space.
     */
    fun shareImage(
        copyToClipboard: Boolean,
        // SY -->
        useExtraPage: Boolean,
        // SY <--
    ) {
        // SY -->
        val page = if (useExtraPage) {
            (state.value.dialog as? Dialog.PageActions)?.extraPage
        } else {
            (state.value.dialog as? Dialog.PageActions)?.page
        }
        // SY <--
        if (page?.status != Page.State.Ready) return
        val manga = manga ?: return

        val context = Injekt.get<Application>()
        val destDir = context.cacheImageDir

        val filename = generateFilename(manga, page)

        viewModelScope.launchNonCancellable {
            try {
                destDir.deleteRecursively()
                val uri = imageSaver.save(
                    image = Image.Page(
                        inputStream = page.stream!!,
                        name = filename,
                        location = Location.Cache,
                    ),
                )
                eventChannel.send(if (copyToClipboard) Event.CopyImage(uri) else Event.ShareImage(uri, page))
            } catch (e: Throwable) {
                rethrowIfFatal(e)
                logcat(LogPriority.ERROR, e)
                eventChannel.send(Event.ShareImageFailed)
            }
        }
    }

    // SY -->
    fun shareImages(copyToClipboard: Boolean) {
        val (firstPage, secondPage) = (state.value.dialog as? Dialog.PageActions ?: return)
        val viewer = state.value.viewer as? PagerViewer ?: return
        val isLTR = (viewer !is R2LPagerViewer) xor (viewer.config.invertDoublePages)
        val bg = viewer.config.pageCanvasColor

        if (firstPage.status != Page.State.Ready) return
        if (secondPage?.status != Page.State.Ready) return
        val manga = manga ?: return

        val context = Injekt.get<Application>()
        val destDir = context.cacheImageDir

        viewModelScope.launchNonCancellable {
            try {
                destDir.deleteRecursively()
                val uri = saveImages(
                    page1 = firstPage,
                    page2 = secondPage,
                    isLTR = isLTR,
                    bg = bg,
                    location = Location.Cache,
                    manga = manga,
                )
                eventChannel.send(if (copyToClipboard) Event.CopyImage(uri) else Event.ShareImage(uri, firstPage, secondPage))
            } catch (e: Throwable) {
                rethrowIfFatal(e)
                logcat(LogPriority.ERROR, e)
                eventChannel.send(Event.ShareImageFailed)
            }
        }
    }
    // SY <--

    /**
     * Sets the image of the selected page as cover and notifies the UI of the result.
     */
    fun setAsCover(useExtraPage: Boolean) {
        // SY -->
        val page = if (useExtraPage) {
            (state.value.dialog as? Dialog.PageActions)?.extraPage
        } else {
            (state.value.dialog as? Dialog.PageActions)?.page
        }
        // SY <--
        if (page?.status != Page.State.Ready) return
        val manga = manga ?: return
        val stream = page.stream ?: return

        viewModelScope.launchNonCancellable {
            val result = try {
                manga.editCover(Injekt.get(), stream())
                if (manga.isLocal() || manga.favorite) {
                    SetAsCoverResult.Success
                } else {
                    SetAsCoverResult.AddToLibraryFirst
                }
            } catch (_: Exception) {
                SetAsCoverResult.Error
            }
            eventChannel.send(Event.SetCoverResult(result))
        }
    }

    enum class SetAsCoverResult {
        Success,
        AddToLibraryFirst,
        Error,
    }

    sealed interface SaveImageResult {
        class Success(val uri: Uri) : SaveImageResult
        class Error(val error: Throwable) : SaveImageResult
    }

    /**
     * Starts the service that updates the last chapter read in sync services. This operation
     * will run in a background thread and errors are ignored.
     */
    private fun updateTrackChapterRead(route: ReaderRouteState, readerChapter: ReaderChapter) {
        if (route.incognitoMode) return
        if (!trackPreferences.autoUpdateTrack.get()) return

        val manga = route.manga
        val context = Injekt.get<Application>()

        viewModelScope.launchNonCancellable {
            trackChapter.await(context, manga.id, readerChapter.chapter.chapter_number.toDouble())
        }
    }

    /**
     * Enqueues this [chapter] to be deleted when [onActivityFinish] is called. The download
     * manager handles persisting it across process deaths.
     *
     * @param removeOnceBehind KMK: "Last read chapter" also removes it as soon as the reader has moved past it.
     * @param temporary KMK: a preload, removed after reading whatever the setting says.
     * @param slots KMK: the "remove after read" setting that chose it, kept with it in the queue.
     */
    private suspend fun enqueueDeleteReadChapters(
        route: ReaderRouteState,
        chapter: ReaderChapter,
        removeOnceBehind: Boolean = false,
        finishedAt: Long? = null,
        temporary: Boolean = false,
        slots: Int? = null,
    ) {
        if (!chapter.chapter.read) return
        val mergedManga = route.mergedManga
        // SY -->
        val manga = if (mergedManga.isNullOrEmpty()) {
            route.manga
        } else {
            mergedManga[chapter.chapter.manga_id]
        } ?: return
        // SY <--

        val completed = chapter.chapter.toDomainChapter() ?: return
        val queued = downloadCleanupLock.withLock {
            downloadManager.enqueueChaptersToDelete(listOf(completed), manga, temporary, slots).also {
                if (downloadCleanupRequested) downloadManager.deletePendingChapters()
            }
        }
        // Only what was actually queued: a bookmarked or excluded chapter keeps its pages in the viewer too.
        // Not a finish from before the chapter was shown again (a delayed save).
        if (removeOnceBehind && !route.preview && queued.isNotEmpty()) {
            val recorded = queued.count { route.recordFinished(it.id, finishedAt.takeIf { _ -> it.id == completed.id }) }
            if (recorded > 0) removeFinishedDownloads(allowRetry = true)
        }
    }

    // KMK -->
    /** The viewer stopped moving: a finished chapter kept while it moved may go now. */
    fun onViewerSettled() {
        val route = activeRoute ?: return
        if (finishedDownloadKeptOnScreen) scheduleFinishedDownloadRemoval(route)
    }

    private fun scheduleFinishedDownloadRemoval(route: ReaderRouteState) {
        if (route.preview || route.finishedDownloads.isEmpty()) return
        viewModelScope.launchIO { removeFinishedDownloads(allowRetry = true) }
    }

    /**
     * Removes the downloads of finished chapters the reader has moved past, one pass at a time. A pass asked
     * for while one runs is run after it.
     */
    private suspend fun removeFinishedDownloads(allowRetry: Boolean) {
        // Kept for whichever caller runs the pass.
        if (allowRetry) finishedDownloadRetryWanted.set(true)
        finishedDownloadRemovalRequested = true
        while (finishedDownloadRemovalRequested) {
            if (!finishedDownloadRemoval.tryLock()) return
            try {
                finishedDownloadRemovalRequested = false
                finishedDownloadKeptOnScreen = removeFinishedDownloadsOnce()
            } finally {
                finishedDownloadRemoval.unlock()
            }
        }
        // Once, shortly after, for a viewer that was still settling; later page turns retry too.
        if (finishedDownloadKeptOnScreen &&
            finishedDownloadRetryWanted.getAndSet(false) &&
            finishedDownloadRetryScheduled.compareAndSet(false, true)
        ) {
            viewModelScope.launchIO {
                delay(1_000)
                finishedDownloadRetryScheduled.set(false)
                removeFinishedDownloads(allowRetry = false)
            }
        }
    }

    /**
     * One pass. A chapter is behind the reader when it comes before the open chapter, or isn't in the reading
     * list at all (a duplicate removed with it). The viewer is asked about each one in the list, on Main where
     * chapters are published: one it may be showing, or a load holds or is opening, is kept for a later pass.
     * The others are released (the previous chapter's pages leave the viewer) and claimed, and a load of a
     * claimed chapter waits for its removal (see ChapterLoader). An entry that couldn't be settled (storage
     * unavailable, say) is retried at most every [unsettledDownloadRetryIntervalMs], on a page turn or chapter
     * change, and stays queued for Back.
     *
     * @return whether a chapter was kept because the viewer may be showing it, or a load held it.
     */
    private suspend fun removeFinishedDownloadsOnce(): Boolean {
        if (downloadPreferences.removeAfterReadSlots.get() != 0) return false
        val route = activeRoute ?: return false
        if (route.preview || route.finishedDownloads.isEmpty()) return false
        val removal = CompletableDeferred<Unit>()
        val ready = hashSetOf<Long>()
        var asked: List<ReaderChapter> = emptyList()
        var keptOnScreen = false
        try {
            val candidates = withUIContext {
                val viewer = route.viewerChapters
                if (activeRoute !== route || route.isReleased() || viewer == null) return@withUIContext null
                val currentIndex = route.chapterList.indexOf(viewer.currChapter)
                val now = System.currentTimeMillis()
                // An entry no longer recorded (opened again, or another edition's) isn't retried.
                unsettledFinishedDownloads.keys.retainAll(route.finishedDownloads)
                route.finishedDownloads.filter { unsettledRetryDue(it, now) }.mapNotNull { id ->
                    val index = route.chapterList.indexOfFirst { it.chapter.id == id }
                    if (index == -1) {
                        ready += id
                        null
                    } else {
                        route.chapterList[index].takeIf { index < currentIndex }
                    }
                }
            } ?: return false
            if (candidates.isNotEmpty()) {
                asked = candidates
                val claimed = releaseFromViewer(route, candidates, removal)
                claimed.mapNotNullTo(ready) { it.chapter.id }
                keptOnScreen = candidates.any { it !in claimed && it.chapter.id?.let(route.finishedDownloads::contains) == true }
            }
            if (ready.isNotEmpty()) {
                // Not cut short by leaving the reader: Back's own drain waits for it.
                val settled = withContext(NonCancellable) {
                    try {
                        downloadCleanupLock.withLock {
                            // Marked before routes are checked, and a route build counts itself before it looks:
                            // a build either waits for this deletion or makes it skip.
                            downloadRemovalInProgress = removal
                            try {
                                // Checked again here, and before each chapter: the setting or the edition may change.
                                val current = {
                                    downloadPreferences.removeAfterReadSlots.get() == 0 &&
                                        activeRoute === route && !route.isReleased()
                                }
                                when {
                                    !current() -> null
                                    // Tried again later: the new route may end up not replacing this one.
                                    routesBeingBuilt.get() != 0 -> emptySet()
                                    else -> downloadManager.deletePendingChapters(only = ready) {
                                        current() && routesBeingBuilt.get() == 0
                                    }
                                }
                            } finally {
                                downloadRemovalInProgress = null
                            }
                        }
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN, e) { "Could not remove a finished chapter's download" }
                        emptySet()
                    }
                }
                if (settled != null) {
                    route.finishedDownloads.removeAll(settled)
                    val now = System.currentTimeMillis()
                    ready.forEach { id ->
                        if (id in settled) unsettledFinishedDownloads.remove(id) else unsettledFinishedDownloads[id] = now
                    }
                }
            }
        } finally {
            // Completed first: the viewer then can't release a chapter for this pass any more.
            removal.complete(Unit)
            // Every chapter asked about: one the viewer released may not have been reported back (cancelled).
            asked.forEach { it.endDownloadRemoval(removal) }
        }
        return keptOnScreen
    }

    /**
     * Asks the viewer to drop the pages of [chapters]. Each it can't be showing, that's still behind the open
     * chapter, still recorded, not opening and unprotected, is released and claimed for [removal]. Returns those.
     */
    private suspend fun releaseFromViewer(
        route: ReaderRouteState,
        chapters: List<ReaderChapter>,
        removal: CompletableDeferred<Unit>,
    ): Set<ReaderChapter> {
        val keepBookmarked = !downloadPreferences.removeBookmarkedChapters.get()
        val done = CompletableDeferred<Set<ReaderChapter>>()
        val event = Event.RemoveFinishedChapters(
            chapters = chapters,
            remove = remove@{ chapter ->
                val viewer = route.viewerChapters
                val id = chapter.chapter.id ?: return@remove false
                if (activeRoute !== route || route.isReleased() || viewer == null) return@remove false
                // Still behind the open chapter: the reader may have jumped back past it meanwhile.
                if (route.chapterList.indexOf(chapter) >= route.chapterList.indexOf(viewer.currChapter)) {
                    return@remove false
                }
                if (id !in route.finishedDownloads) return@remove false
                // Bookmarked since it was finished.
                if (keepBookmarked && chapter.chapter.bookmark) {
                    route.finishedDownloads.remove(id)
                    return@remove false
                }
                // A load registered first keeps it; one registering after waits for the removal (ChapterLoader).
                synchronized(chapter) { !route.isOpening(id) && chapter.releaseForDownloadRemoval(removal) }
            },
            done = done,
        )
        return try {
            withTimeoutOrNull(5_000) {
                eventChannel.send(event)
                done.await()
            } ?: if (event.abandon()) emptySet() else done.await()
        } catch (e: CancellationException) {
            event.abandon()
            throw e
        }
    }
    // KMK <--

    @Immutable
    data class State(
        val manga: Manga? = null,
        val categoryReadingMode: CategoryReadingMode? = null, // KMK
        val viewerChapters: ViewerChapters? = null,
        val bookmarked: Boolean = false,
        val isLoadingAdjacentChapter: Boolean = false,
        val currentPage: Int = -1,

        /**
         * Viewer used to display the pages (pager, webtoon, ...).
         */
        val viewer: Viewer? = null,
        val dialog: Dialog? = null,
        val menuVisible: Boolean = false,
        @field:IntRange(from = -100, to = 100) val brightnessOverlayValue: Int = 0,

        // SY -->
        /** for display page number in double-page mode */
        val currentPageText: String = "",
        val meta: RaisedSearchMetadata? = null,
        val mergedManga: Map<Long, Manga>? = null,
        val ehUtilsVisible: Boolean = false,
        val lastShiftDoubleState: Boolean? = null,
        val indexPageToShift: Int? = null,
        val indexChapterToShift: Long? = null,
        val doublePages: Boolean = false,
        val dateRelativeTime: Boolean = true,
        val autoScroll: Boolean = false,
        val isAutoScrollEnabled: Boolean = false,
        val ehAutoscrollFreq: String = "",
        // SY <--
    ) {
        val currentChapter: ReaderChapter?
            get() = viewerChapters?.currChapter

        val totalPages: Int
            get() = currentChapter?.pages?.size ?: -1
    }

    sealed interface Dialog {
        data object Loading : Dialog
        data object Settings : Dialog
        data object ReadingModeSelect : Dialog
        data object OrientationModeSelect : Dialog

        // SY -->
        data object ChapterList : Dialog
        // SY <--

        data class PageActions(
            val page: ReaderPage,
            // SY -->
            val extraPage: ReaderPage? = null,
            // SY <--
        ) : Dialog

        // SY -->
        data object AutoScrollHelp : Dialog
        data object RetryAllHelp : Dialog
        data object BoostPageHelp : Dialog
        // SY <--

        // KMK v0.8.4
        data object ReadingTimer : Dialog
        data object ReadingSchedule : Dialog

        // KMK v0.8.8: chapter-completion rating prompt. mangaId only — never a screen or
        // match-mode object — matching this class's existing precedent (every other Dialog case is
        // either a primitive-only data class or a data object; none hold Parcelable-unsafe types
        // either, since Dialog is never routed through SavedStateHandle in this codebase).
        // isProcessing fences duplicate taps: true from the moment an action is dispatched until
        // its write resolves (success moves to the step-2 dialog; failure resets it to false so
        // retry is still offered on the same dialog instance).
        data class ChapterCompletionRating(val mangaId: Long, val isProcessing: Boolean = false) : Dialog

        // KMK v0.8.8: step 2 — offered after a rating was just committed. KMK v0.8.17-fix1: no
        // longer gated on a confirmed cross-source group already existing -- `hasConfirmedGroup`
        // now only picks which honest wording to show (see ReaderActivity), since
        // `CrossExtensionMatchScreen` performs its own live title search regardless of whether a
        // group is already confirmed, so there was no reason to withhold the offer entirely just
        // because no group happened to exist yet.
        data class ChapterCompletionRatingGroupOffer(val mangaId: Long, val ratingValue: Int, val hasConfirmedGroup: Boolean) : Dialog
    }

    sealed interface Event {
        data object ReloadViewerChapters : Event

        /**
         * KMK: drops the pages of each of [chapters] the viewer can't be showing, on Main. Answered once: a request
         * the reader stopped waiting for does nothing.
         */
        class RemoveFinishedChapters internal constructor(
            val chapters: List<ReaderChapter>,
            private val remove: (ReaderChapter) -> Boolean,
            internal val done: CompletableDeferred<Set<ReaderChapter>>,
        ) : Event {
            private val stage = java.util.concurrent.atomic.AtomicInteger(0)

            /**
             * Drops what [mayShow] rules out, then calls [redraw] if anything was dropped, before the reader goes on to
             * delete files. Returns whether anything was dropped.
             */
            fun run(mayShow: (ReaderChapter) -> Boolean, redraw: () -> Unit): Boolean {
                if (!stage.compareAndSet(0, 1)) return false
                val removed = hashSetOf<ReaderChapter>()
                try {
                    chapters.filterTo(removed) { !mayShow(it) && remove(it) }
                    if (removed.isNotEmpty()) redraw()
                } catch (e: Throwable) {
                    // The viewer may still hold their pages: nothing is deleted.
                    done.complete(emptySet())
                    throw e
                }
                done.complete(removed)
                return removed.isNotEmpty()
            }

            /** Called by the reader when it stops waiting; false if the viewer already took the request. */
            internal fun abandon(): Boolean = stage.compareAndSet(0, 2)
        }
        data object PageChanged : Event
        data class SetOrientation(val mangaId: Long, val generation: Long?) : Event
        data class SetCoverResult(val result: SetAsCoverResult) : Event

        data class SavedImage(val result: SaveImageResult) : Event
        data class ShareImage(
            val uri: Uri,
            val page: ReaderPage,
            // SY -->
            val secondPage: ReaderPage? = null,
            // SY <--
        ) : Event
        data class CopyImage(val uri: Uri) : Event

        data object ShareImageFailed : Event

        // KMK Confirmed Blocker Remediation follow-up Phase 2: sent when
        // markNotInterestedFromChapterCompletionPrompt's preference write fails (non-fatal,
        // non-cancellation) -- the prompt stays open rather than closing as if the action succeeded.
        data class MainSourceSaved(val result: ReaderMainSourceSaveResult, val undo: ReaderMainSourceUndo?) : Event
        data class MainSourceUndone(val result: ReaderMainSourceUndoResult, val undo: ReaderMainSourceUndo) : Event
        data class LibraryAddResult(val saved: Boolean) : Event
        data class LibraryRemoveResult(val removed: Boolean) : Event
        data object ChapterCompletionActionFailed : Event

        data class ArchiveReaderDegraded(val reason: ArchiveReaderDegradation) : Event
        data class AlternateSourceNotice(val notice: AlternateSourceReaderNotice) : Event
    }

    fun onMemoryPressure() {
        val chapters = state.value.viewerChapters ?: return
        listOfNotNull(chapters.prevChapter, chapters.currChapter, chapters.nextChapter)
            .forEach { it.pageLoader?.onMemoryPressure() }
    }
}

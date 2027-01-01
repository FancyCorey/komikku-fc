package eu.kanade.tachiyomi.ui.manga

import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.util.fastAny
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.palette.graphics.Palette
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import coil3.Image
import coil3.asDrawable
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import eu.kanade.core.preference.asState
import eu.kanade.core.util.addOrRemove
import eu.kanade.core.util.insertSeparators
import eu.kanade.domain.chapter.interactor.GetAvailableScanlators
import eu.kanade.domain.chapter.interactor.HiddenChapters
import eu.kanade.domain.chapter.interactor.PageBookmark
import eu.kanade.domain.chapter.interactor.PageBookmarks
import eu.kanade.domain.chapter.interactor.SetReadStatus
import eu.kanade.domain.manga.interactor.GetExcludedScanlators
import eu.kanade.domain.manga.interactor.GetPagePreviews
import eu.kanade.domain.manga.interactor.SetExcludedScanlators
import eu.kanade.domain.manga.interactor.SmartSearchMerge
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.manga.model.PagePreview
import eu.kanade.domain.manga.model.chaptersFiltered
import eu.kanade.domain.manga.model.downloadedFilter
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.domain.track.interactor.GetSequelsAndPrequels
import eu.kanade.domain.track.interactor.ReadAgain
import eu.kanade.domain.track.interactor.RecordLocalTrackedChapterProgress
import eu.kanade.domain.track.interactor.RefreshTracks
import eu.kanade.domain.track.interactor.RelatedStory
import eu.kanade.domain.track.interactor.TrackChapter
import eu.kanade.domain.track.model.AutoTrackState
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.manga.DownloadAction
import eu.kanade.presentation.manga.components.ChapterDownloadAction
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.coil.getBestColor
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadEnqueueResult
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.data.download.ScanlatorBranchPolicy
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.mdlist.MdList
import eu.kanade.tachiyomi.library.LibraryUpdateErrorMessageKey
import eu.kanade.tachiyomi.source.PagePreviewSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.getNameForMangaInfo
import eu.kanade.tachiyomi.source.getOrThrowSourceRuntimeException
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.MetadataSource
import eu.kanade.tachiyomi.source.online.all.MergedSource
import eu.kanade.tachiyomi.ui.manga.RelatedManga.Companion.isLoading
import eu.kanade.tachiyomi.ui.manga.RelatedManga.Companion.removeDuplicates
import eu.kanade.tachiyomi.ui.manga.RelatedManga.Companion.sorted
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.chapter.LastReadChapterTargetPolicy
import eu.kanade.tachiyomi.util.chapter.getNextUnread
import eu.kanade.tachiyomi.util.removeCovers
import eu.kanade.tachiyomi.util.system.getBitmapOrNull
import eu.kanade.tachiyomi.util.system.isOnline
import eu.kanade.tachiyomi.util.system.toast
import exh.debug.DebugToggles
import exh.eh.EHentaiUpdateHelper
import exh.log.xLogD
import exh.log.xLogE
import exh.md.utils.FollowStatus
import exh.metadata.metadata.RaisedSearchMetadata
import exh.metadata.metadata.base.FlatMetadata
import exh.recs.matching.ConfirmedGroupLocalTrackingPropagator
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.ConfirmedTrackedMangaTasteTargets
import exh.source.MERGED_SOURCE_ID
import exh.source.getMainSource
import exh.source.isEhBasedManga
import exh.source.mangaDexSourceIds
import exh.util.nullIfEmpty
import exh.util.trimOrNull
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapConcat
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import logcat.LogPriority
import mihon.domain.chapter.interactor.FilterChaptersForDownload
import mihon.domain.manga.model.toDomainManga
import mihon.domain.source.interactor.UpdateMangaFromRemote
import mihon.domain.source.models.RemoteMangaUpdate
import tachiyomi.core.common.i18n.pluralStringResource
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.interactor.DeleteChapters
import tachiyomi.domain.chapter.interactor.GetMergedChaptersByMangaId
import tachiyomi.domain.chapter.interactor.SetMangaDefaultChapterFlags
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterLinePreference
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.model.NoChaptersException
import tachiyomi.domain.chapter.repository.ChapterLinePreferenceRepository
import tachiyomi.domain.chapter.service.calculateChapterGap
import tachiyomi.domain.chapter.service.copiesFromOtherGroups
import tachiyomi.domain.chapter.service.countBetween
import tachiyomi.domain.chapter.service.getChapterSort
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.libraryUpdateError.interactor.DeleteLibraryUpdateErrors
import tachiyomi.domain.libraryUpdateError.interactor.InsertLibraryUpdateErrors
import tachiyomi.domain.libraryUpdateError.model.LibraryUpdateError
import tachiyomi.domain.libraryUpdateErrorMessage.interactor.InsertLibraryUpdateErrorMessages
import tachiyomi.domain.libraryUpdateErrorMessage.model.LibraryUpdateErrorMessage
import tachiyomi.domain.manga.interactor.DeleteMergeById
import tachiyomi.domain.manga.interactor.GetDuplicateLibraryManga
import tachiyomi.domain.manga.interactor.GetFlatMetadataById
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMangaWithChapters
import tachiyomi.domain.manga.interactor.GetMergedMangaById
import tachiyomi.domain.manga.interactor.GetMergedReferencesById
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.interactor.SetCustomMangaInfo
import tachiyomi.domain.manga.interactor.SetMangaChapterFlags
import tachiyomi.domain.manga.interactor.UpdateMergedSettings
import tachiyomi.domain.manga.model.CustomMangaInfo
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.manga.model.MergeMangaSettingsUpdate
import tachiyomi.domain.manga.model.MergedMangaReference
import tachiyomi.domain.manga.model.applyFilter
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.ClearMangaTaste
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.SetMangaTasteBatch
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.source.local.LocalSource
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import kotlin.math.floor
import androidx.compose.runtime.State as RuntimeState

class MangaScreenModel(
    private val context: Context,
    private val lifecycle: Lifecycle,
    private val mangaId: Long,
    // SY -->
    /** If it is opened from Source then it will auto expand the manga description */
    private val isFromSource: Boolean,
    private val smartSearched: Boolean,
    // SY <--
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val trackPreferences: TrackPreferences = Injekt.get(),
    private val readerPreferences: ReaderPreferences = Injekt.get(),
    private val uiPreferences: UiPreferences = Injekt.get(),
    // KMK -->
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val downloadProvider: DownloadProvider = Injekt.get(),
    // KMK <--
    private val trackerManager: TrackerManager = Injekt.get(),
    private val trackChapter: TrackChapter = Injekt.get(),
    private val recordLocalTrackedChapterProgress: RecordLocalTrackedChapterProgress = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val downloadCache: DownloadCache = Injekt.get(),
    private val getMangaAndChapters: GetMangaWithChapters = Injekt.get(),
    // SY -->
    private val sourceManager: SourceManager = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getMergedChaptersByMangaId: GetMergedChaptersByMangaId = Injekt.get(),
    private val getMergedMangaById: GetMergedMangaById = Injekt.get(),
    private val getMergedReferencesById: GetMergedReferencesById = Injekt.get(),
    // KMK -->
    private val smartSearchMerge: SmartSearchMerge = Injekt.get(),
    // KMK <--
    private val updateMergedSettings: UpdateMergedSettings = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val deleteMergeById: DeleteMergeById = Injekt.get(),
    private val getFlatMetadata: GetFlatMetadataById = Injekt.get(),
    private val getPagePreviews: GetPagePreviews = Injekt.get(),
    private val insertTrack: InsertTrack = Injekt.get(),
    private val setCustomMangaInfo: SetCustomMangaInfo = Injekt.get(),
    // SY <--
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga = Injekt.get(),
    private val getAvailableScanlators: GetAvailableScanlators = Injekt.get(),
    private val getExcludedScanlators: GetExcludedScanlators = Injekt.get(),
    private val setExcludedScanlators: SetExcludedScanlators = Injekt.get(),
    // KMK -->
    private val hiddenChapters: HiddenChapters = Injekt.get(),
    private val pageBookmarks: PageBookmarks = Injekt.get(),
    private val getSequelsAndPrequels: GetSequelsAndPrequels = Injekt.get(),
    private val readAgain: ReadAgain = Injekt.get(),
    // KMK <--
    private val setMangaChapterFlags: SetMangaChapterFlags = Injekt.get(),
    private val setMangaDefaultChapterFlags: SetMangaDefaultChapterFlags = Injekt.get(),
    private val setReadStatus: SetReadStatus = Injekt.get(),
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
    private val updateChapter: UpdateChapter = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    private val updateMangaFromRemote: UpdateMangaFromRemote = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val getTracks: GetTracks = Injekt.get(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val addTracks: AddTracks = Injekt.get(),
    private val setMangaCategories: SetMangaCategories = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val filterChaptersForDownload: FilterChaptersForDownload = Injekt.get(),
    val snackbarHostState: SnackbarHostState = SnackbarHostState(),
    // KMK -->
    private val deleteLibraryUpdateErrors: DeleteLibraryUpdateErrors = Injekt.get(),
    private val insertLibraryUpdateErrors: InsertLibraryUpdateErrors = Injekt.get(),
    private val insertLibraryUpdateErrorMessages: InsertLibraryUpdateErrorMessages = Injekt.get(),
    private val deleteChaptersFromDb: DeleteChapters = Injekt.get(),
    private val getMangaTaste: GetMangaTaste = Injekt.get(),
    private val setMangaTasteBatch: SetMangaTasteBatch = Injekt.get(),
    private val confirmedTrackedMangaTasteTargets: ConfirmedTrackedMangaTasteTargets = Injekt.get(),
    private val confirmedMangaGroupTargets: ConfirmedMangaGroupTargets = Injekt.get(),
    private val confirmedGroupLocalTrackingPropagator: ConfirmedGroupLocalTrackingPropagator =
        ConfirmedGroupLocalTrackingPropagator(localTrackerRepository),
    private val clearMangaTasteInteractor: ClearMangaTaste = Injekt.get(),
    private val chapterLinePreferenceRepository: ChapterLinePreferenceRepository = Injekt.get(),
    // KMK <--
    private val inspectExactEdition: Boolean = false,
) : StateScreenModel<MangaScreenModel.State>(State.Loading()) {

    private val relatedMangaFetchGate = RelatedMangaFetchGate()

    private val successState: State.Success?
        get() = state.value as? State.Success

    // KMK -->
    val useNewSourceNavigation by uiPreferences.useNewSourceNavigation.asState(screenModelScope)
    val themeCoverBased = uiPreferences.themeCoverBased.get()
    // KMK <--

    val manga: Manga?
        get() = successState?.manga

    val source: Source?
        get() = successState?.source

    private val isFavorited: Boolean
        get() = manga?.favorite ?: false

    private val allChapters: List<ChapterList.Item>?
        get() = successState?.chapters

    private val filteredChapters: List<ChapterList.Item>?
        get() = successState?.processedChapters

    val chapterSwipeStartAction = libraryPreferences.swipeToEndAction.get()
    val chapterSwipeEndAction = libraryPreferences.swipeToStartAction.get()
    private var autoTrackState = trackPreferences.autoUpdateTrackOnMarkRead.get()

    private val skipFiltered by readerPreferences.skipFiltered.asState(screenModelScope)

    val isUpdateIntervalEnabled =
        LibraryPreferences.MANGA_OUTSIDE_RELEASE_PERIOD in libraryPreferences.autoUpdateMangaRestrictions.get()

    private val selectedPositions: Array<Int> = arrayOf(-1, -1) // first and last selected index in list
    private val selectedChapterIds: HashSet<Long> = HashSet()

    internal var showTrackDialogAfterCategorySelection: Boolean = false

    internal val autoOpenTrack: Boolean
        get() = successState?.hasLoggedInTrackers == true && trackPreferences.trackOnAddingToLibrary.get()

    // EXH -->
    private val updateHelper: EHentaiUpdateHelper by injectLazy()

    val redirectFlow: MutableSharedFlow<EXHRedirect> = MutableSharedFlow()

    data class EXHRedirect(val mangaId: Long)
    // EXH <--

    // SY -->
    private data class CombineState(
        val manga: Manga,
        val chapters: List<Chapter>,
        val flatMetadata: FlatMetadata?,
        val mergedData: MergedMangaData? = null,
        val pagePreviewsState: PagePreviewState = PagePreviewState.Loading,
    ) {
        constructor(pair: Pair<Manga, List<Chapter>>, flatMetadata: FlatMetadata?) :
            this(pair.first, pair.second, flatMetadata)
    }
    // SY <--

    /**
     * Helper function to update the UI state only if it's currently in success state
     */
    private inline fun updateSuccessState(func: (State.Success) -> State.Success) {
        mutableState.update {
            when (it) {
                is State.Loading -> it
                is State.Success -> func(it).reuseChapterListFrom(it)
            }
        }
    }

    private fun observeDetails(isMerged: Boolean) {
        screenModelScope.launchIO {
            val details = getMangaAndChapters.subscribe(mangaId, applyFilter = true).distinctUntilChanged()
                // SY -->
                .combine(
                    if (isMerged) {
                        getMergedChaptersByMangaId.subscribe(mangaId, true, applyFilter = true).distinctUntilChanged()
                    } else {
                        flowOf(emptyList<Chapter>())
                    },
                ) { (manga, chapters), mergedChapters ->
                    if (manga.source == MERGED_SOURCE_ID) {
                        manga to mergedChapters
                    } else {
                        manga to chapters
                    }
                }
                .onEach { (manga, chapters) ->
                    if (!inspectExactEdition && chapters.isNotEmpty() &&
                        manga.isEhBasedManga() &&
                        DebugToggles.ENABLE_EXH_ROOT_REDIRECT.enabled
                    ) {
                        // Check for gallery in library and accept manga with lowest id
                        // Find chapters sharing same root
                        launchIO {
                            try {
                                val (acceptedChain) = updateHelper.findAcceptedRootAndDiscardOthers(manga.source, chapters)
                                // Redirect if we are not the accepted root
                                if (manga.id != acceptedChain.manga.id && acceptedChain.manga.favorite) {
                                    // Update if any of our chapters are not in accepted manga's chapters
                                    xLogD("Accepted manga root found")
                                    redirectFlow.emit(
                                        EXHRedirect(acceptedChain.manga.id),
                                    )
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                logcat(LogPriority.ERROR) { "Accepted chapter-chain loading failed" }
                            }
                        }
                    }
                }
                .combine(
                    getFlatMetadata.subscribe(mangaId)
                        .distinctUntilChanged(),
                ) { pair, flatMetadata ->
                    CombineState(pair, flatMetadata)
                }
                .combine(
                    if (isMerged) {
                        combine(
                            getMergedMangaById.subscribe(mangaId)
                                .distinctUntilChanged(),
                            getMergedReferencesById.subscribe(mangaId)
                                .distinctUntilChanged(),
                        ) { manga, references ->
                            if (manga.isNotEmpty()) {
                                MergedMangaData(
                                    references,
                                    manga.associateBy { it.id },
                                    references.map { it.mangaSourceId }.distinct()
                                        .map { sourceManager.getOrStub(it) },
                                )
                            } else {
                                null
                            }
                        }
                    } else {
                        flowOf<MergedMangaData?>(null)
                    },
                ) { state, mergedData ->
                    state.copy(mergedData = mergedData)
                }
                .shareIn(this, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), replay = 1)

            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    downloadProvider.observeSharedLegacyDownloads(
                        details.map { (manga, chapters, _, mergedData) ->
                            DownloadProvider.DetailDownloads(manga, chapters, mergedData?.manga.orEmpty())
                        },
                        sourceManager,
                    )
                }
                // KMK -->
                // Files may have been added or removed while this page wasn't open.
                launch { recheckDownloads(byHand = false) }
                // KMK <--
                details
                    .combine(downloadCache.chapterStatusChanges) { state, _ -> state }
                    .combine(downloadManager.queueState) { state, _ -> state }
                    // SY <--
                    .collectLatest { (manga, chapters /* SY --> */, flatMetadata, mergedData /* SY <-- */) ->
                        // The initial snapshot already builds chapter items. Keep the latest update
                        // without doing a second set of download lookups while still loading.
                        if (successState == null) state.filterIsInstance<State.Success>().first()
                        val chapterItems = chapters.toChapterListItems(manga /* SY --> */, mergedData /* SY <-- */)
                        updateSuccessState {
                            it.copy(
                                manga = manga,
                                chapters = it.reconcileChapterSelection(chapterItems),
                                // SY -->
                                meta = raiseMetadata(flatMetadata, it.source),
                                mergedData = mergedData,
                                // SY <--
                            )
                        }
                    }
            }
        }
    }

    init {
        screenModelScope.launchIO {
            getExcludedScanlators.subscribe(mangaId)
                .flowWithLifecycle(lifecycle)
                .distinctUntilChanged()
                .collectLatest { excludedScanlators ->
                    updateSuccessState {
                        it.copy(excludedScanlators = excludedScanlators.toImmutableSet())
                    }
                }
        }

        // KMK -->
        screenModelScope.launchIO {
            pageBookmarks.subscribe(mangaId)
                .flowWithLifecycle(lifecycle)
                .distinctUntilChanged()
                .collectLatest { pages -> updateSuccessState { it.copy(bookmarkedPages = pages.toImmutableList()) } }
        }
        screenModelScope.launchIO {
            // Migrating and restoring can bring the choice along without the chapters it applies to
            hiddenChapters.refreshCopies(mangaId)
            hiddenChapters.subscribe(mangaId)
                .flowWithLifecycle(lifecycle)
                .distinctUntilChanged()
                .collectLatest { hidden -> updateSuccessState { it.copy(hiddenChapters = hidden.toImmutableList()) } }
        }
        // KMK <--

        screenModelScope.launchIO {
            state
                .map { (it as? State.Success)?.manga }
                .distinctUntilChangedBy { it?.source }
                .flatMapConcat { manga ->
                    if (manga == null || manga.source == MERGED_SOURCE_ID) {
                        flowOf(null)
                    } else {
                        chapterLinePreferenceRepository.get(manga.id, manga.source)
                    }
                }
                .flowWithLifecycle(lifecycle)
                .distinctUntilChanged()
                .collectLatest { preference ->
                    updateSuccessState { it.copy(chapterLinePreference = preference) }
                }
        }

        screenModelScope.launchIO {
            getAvailableScanlators.subscribe(mangaId)
                .flowWithLifecycle(lifecycle)
                .distinctUntilChanged()
                // SY -->
                .combine(
                    state.map { (it as? State.Success)?.manga }
                        .distinctUntilChangedBy { it?.source }
                        .flatMapConcat {
                            if (it?.source == MERGED_SOURCE_ID) {
                                getAvailableScanlators.subscribeMerge(mangaId)
                            } else {
                                flowOf(emptySet())
                            }
                        },
                ) { mangaScanlators, mergeScanlators ->
                    mangaScanlators + mergeScanlators
                } // SY <--
                .collectLatest { availableScanlators ->
                    updateSuccessState {
                        it.copy(availableScanlators = availableScanlators.toImmutableSet())
                    }
                }
        }

        observeDownloads()

        screenModelScope.launchIO {
            val manga = try {
                getMangaAndChapters.awaitManga(mangaId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.value = State.Loading(failed = true)
                return@launchIO
            }
            mutableState.value = State.Loading(manga.title, manga)
            // KMK: ordinary cached chapters are independent of extension startup. Merged and
            // gallery sources still need the registered source to resolve edition identity.
            val cached = if (!sourceManager.isSourceMapReady.value && manga.initialized && manga.source != MERGED_SOURCE_ID && !manga.isEhBasedManga()) {
                getMangaAndChapters.awaitChapters(mangaId, applyFilter = true)
            } else {
                null
            }
            val readyAtLoad = awaitMangaSources(sourceManager.isSourceMapReady, !cached.isNullOrEmpty())

            // SY -->
            val mergedData = if (manga.source == MERGED_SOURCE_ID) {
                getMergedReferencesById.await(mangaId).takeIf { it.isNotEmpty() }?.let { references ->
                    MergedMangaData(
                        references,
                        getMergedMangaById.await(mangaId).associateBy { it.id },
                        references.map { it.mangaSourceId }.distinct()
                            .map { sourceManager.getOrStub(it) },
                    )
                }
            } else {
                null
            }
            val chapters = if (manga.source == MERGED_SOURCE_ID) {
                getMergedChaptersByMangaId.await(mangaId, applyFilter = true)
            } else {
                cached?.takeIf { it.isNotEmpty() || !readyAtLoad } ?: getMangaAndChapters.awaitChapters(mangaId, applyFilter = true)
            }
                .toChapterListItems(manga, mergedData)
            val meta = getFlatMetadata.await(mangaId)
            // SY <--

            if (!manga.favorite) {
                setMangaDefaultChapterFlags.await(manga)
            }

            // Gallery sources may follow a different edition on refresh. Show this saved edition on inspection.
            val refreshOnOpen = !inspectExactEdition || !manga.isEhBasedManga()
            val needRefreshInfo = refreshOnOpen && !manga.initialized
            val needRefreshChapter = refreshOnOpen && chapters.isEmpty()
            // KMK -->
            // Read by stable source+url identity — survives cross-device restore and different navigation paths
            // KMK v0.8.21-fix2: AUG-02 redesign -- Not Interested is now a real MangaRating.NOT_INTERESTED
            // value on this same taste row, not a separate seenRecommendationMangaKeys lookup. See
            // NotInterestedRatingMigration and State.Success.isNotInterested's computed-property doc.
            val initialMangaTaste = getMangaTaste.await(manga.source, manga.url)
            // KMK <--
            // KMK <--

            // Show what we have earlier
            mutableState.update {
                // SY -->
                val source = sourceManager.getOrStub(manga.source)
                // SY <--
                State.Success(
                    manga = manga,
                    source = source,
                    isFromSource = isFromSource,
                    chapters = chapters,
                    // SY -->
                    availableScanlators = if (manga.source == MERGED_SOURCE_ID) {
                        getAvailableScanlators.awaitMerge(mangaId)
                    } else {
                        getAvailableScanlators.await(mangaId)
                    }.toImmutableSet(),
                    // SY <--
                    excludedScanlators = getExcludedScanlators.await(mangaId).toImmutableSet(),
                    isRefreshingData = readyAtLoad && (needRefreshInfo || needRefreshChapter),
                    dialog = null,
                    hideMissingChapters = libraryPreferences.hideMissingChapters.get(),
                    // SY -->
                    showRecommendationsInOverflow = uiPreferences.recommendsInOverflow.get(),
                    showMergeInOverflow = uiPreferences.mergeInOverflow.get(),
                    showMergeWithAnother = smartSearched,
                    mergedData = mergedData,
                    meta = raiseMetadata(meta, source),
                    pagePreviewsState = if (source.getMainSource() is PagePreviewSource) {
                        PagePreviewState.Loading
                    } else {
                        PagePreviewState.Unused
                    },
                    alwaysShowReadingProgress =
                    readerPreferences.preserveReadingPosition.get() && manga.isEhBasedManga(),
                    previewsRowCount = uiPreferences.previewsRowCount.get(),
                    // SY <--
                    // KMK -->
                    mangaTaste = initialMangaTaste,
                    chapterLinePreference = if (manga.source == MERGED_SOURCE_ID) {
                        null
                    } else {
                        chapterLinePreferenceRepository.getOnce(manga.id, manga.source)
                    },
                    // KMK <--
                    // KMK <--
                )
            }

            // KMK -->
            // Subscribe by stable source+url so reopening the manga always shows the saved rating
            screenModelScope.launchIO {
                getMangaTaste.subscribe(manga.source, manga.url).collect { taste ->
                    updateSuccessState { it.copy(mangaTaste = taste) }
                }
            }
            // KMK <--

            // Register observers only once the first local snapshot is visible.
            observeDetails(manga.source == MERGED_SOURCE_ID)
            val initialSource = successState?.source
            if (initialSource != null && initialSource.getMainSource() is PagePreviewSource) {
                getPagePreviews(manga, initialSource)
            }
            observeTrackers()
            // KMK -->
            screenModelScope.launchIO {
                getTracks.subscribe(manga.id)
                    .map { tracks -> tracks.firstOrNull { it.trackerId == trackerManager.aniList.id }?.remoteId }
                    .distinctUntilChanged()
                    .catch { logcat(LogPriority.ERROR) { "Manga tracker stream failed" } }
                    .collectLatest {
                        val stories = getSequelsAndPrequels.await(manga.id).toImmutableList()
                        updateSuccessState { it.copy(relatedStories = stories) }
                    }
            }
            // KMK <--

            if (!readyAtLoad) {
                sourceManager.isSourceMapReady.first { it }
                val registered = sourceManager.getOrStub(manga.source)
                val loadPreview = registered.getMainSource() is PagePreviewSource &&
                    initialSource?.getMainSource() !is PagePreviewSource
                updateSuccessState {
                    it.copy(
                        source = registered,
                        meta = raiseMetadata(meta, registered),
                        pagePreviewsState = if (loadPreview) PagePreviewState.Loading else it.pagePreviewsState,
                    )
                }
                if (loadPreview) getPagePreviews(manga, registered)
            }

            // Fetch info-chapters when needed
            if (screenModelScope.isActive) {
                // KMK -->
                if (needRefreshInfo || needRefreshChapter) {
                    // KMK <--
                    fetchAllFromSource(
                        manualFetch = false,
                        fetchDetails = needRefreshInfo,
                        fetchChapters = needRefreshChapter,
                    )
                }
                // KMK -->
                // Chapter rows must be loaded before tracker reconciliation. Otherwise a linked
                // source can report progress while its local chapter table is still empty, and
                // the replay has no chapter to mark read until a later refresh.
                syncTrackers()
                launch { fetchRelatedMangasFromSource() }
                // KMK <--
            }

            // Initial loading finished
            updateSuccessState { it.copy(isRefreshingData = false) }
        }
    }

    // KMK -->
    /**
     * Get the color of the manga cover by loading cover with ImageRequest directly from network.
     */
    fun setPaletteColor(model: Any) {
        if (model is ImageRequest && model.defined.sizeResolver != null) return

        val imageRequestBuilder = if (model is ImageRequest) {
            model.newBuilder()
        } else {
            ImageRequest.Builder(context).data(model)
        }
            .allowHardware(false)

        val generatePalette: (Image) -> Unit = { image ->
            val bitmap = image.asDrawable(context.resources).getBitmapOrNull()
            if (bitmap != null) {
                Palette.from(bitmap).generate {
                    screenModelScope.launchIO {
                        if (it == null) return@launchIO
                        val mangaCover = when (model) {
                            is Manga -> model.asMangaCover()
                            is MangaCover -> model
                            else -> return@launchIO
                        }
                        if (mangaCover.isMangaFavorite) {
                            it.dominantSwatch?.let { swatch ->
                                mangaCover.dominantCoverColors = swatch.rgb to swatch.titleTextColor
                            }
                        }
                        val vibrantColor = it.getBestColor() ?: return@launchIO
                        mangaCover.vibrantCoverColor = vibrantColor
                        updateSuccessState { state ->
                            state.copy(seedColor = Color(vibrantColor))
                        }
                    }
                }
            }
        }

        context.imageLoader.enqueue(
            imageRequestBuilder
                .target(
                    onSuccess = generatePalette,
                    onError = {
                        // TODO: handle error
                        // val file = coverCache.getCoverFile(manga!!)
                        // if (file.exists()) {
                        //     file.delete()
                        //     setPaletteColor()
                        // }
                    },
                )
                .build(),
        )
    }

    private suspend fun syncTrackers(manualRefresh: Boolean = false) {
        // KMK v0.8.24 network review: an automatic refresh on open is skipped offline and for a manga refreshed in the
        // last few minutes (TrackerOpenRefreshPolicy); a manual pull always refreshes.
        val autoSync = trackPreferences.autoSyncProgressFromTrackers.get()
        val localSync = trackPreferences.autoSyncLocalTrackingFromTrackers().get()
        if ((autoSync || localSync) && TrackerOpenRefreshPolicy.claim(mangaId, manualRefresh, online = isOnlineSafely())) {
            if (autoSync) {
                refreshTrackers(enhancedTrackersOnly = false)
            } else {
                refreshTrackers(enhancedTrackersOnly = false, uploadOnly = manualRefresh, localStatusOnly = true)
            }
        } else if (manualRefresh) {
            // A manual pull always uploads newer local progress; the setting only controls marking local chapters
            // from the remote record.
            refreshTrackers(enhancedTrackersOnly = false, uploadOnly = true)
        }
        // KMK --> v0.8.24: versions that were linked before local tracking started (or whose records split) join the
        // group's single local-tracking record when the manga is opened or refreshed, not only when it is rated.
        try {
            successState?.manga?.let { propagateConfirmedLocalTracking(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // KMK: the exception type only; its message can carry titles or addresses.
            logcat(LogPriority.WARN) { "Local tracking group consolidation failed (${e.javaClass.simpleName})" }
        }
        // KMK <--
        // Local replay also runs on load and when external tracker syncing is disabled.
        try {
            // KMK v0.8.25: this manga's record only; the whole library was replayed on every open before
            successState?.manga?.let { recordLocalTrackedChapterProgress.synchronizeFor(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // KMK: the exception type only; its message can carry titles or addresses.
            logcat(LogPriority.WARN) { "Local tracking progress reconciliation failed (${e.javaClass.simpleName})" }
        }
    }
    // KMK <--

    // KMK --> v0.8.24: a failed connectivity read never blocks a refresh
    private fun isOnlineSafely(): Boolean = try {
        context.isOnline()
    } catch (_: Exception) {
        true
    }
    // KMK <--

    // KMK -->
    private suspend fun recheckDownloads(byHand: Boolean) {
        val shown = state.filterIsInstance<State.Success>().first()
        val owners = shown.mergedData?.manga?.values ?: listOf(shown.manga)
        withIOContext { owners.forEach { downloadCache.recheckManga(it, byHand) } }
    }
    // KMK <--

    fun fetchAllFromSource(manualFetch: Boolean = true) {
        // KMK: on its own, so it also works offline or when the source fails
        if (manualFetch) screenModelScope.launch { recheckDownloads(byHand = true) }
        screenModelScope.launch {
            updateSuccessState { it.copy(isRefreshingData = true) }
            val refreshed = fetchAllFromSource(
                manualFetch = manualFetch,
                fetchDetails = true,
                fetchChapters = true,
            )
            // KMK -->
            // Await reconciliation after the source refresh so external progress can be mapped
            // onto the newly loaded chapter rows before the screen exposes the refreshed state.
            syncTrackers(manualRefresh = manualFetch)
            if (refreshed != null) {
                withIOContext {
                    successState?.source?.let { downloadManager.deleteLastReadDownloadAfterRefresh(refreshed.manga, it) }
                }
                if (manualFetch) downloadNewChapters(refreshed.newChapters)
            }
            // KMK <--
            updateSuccessState { it.copy(isRefreshingData = false) }
        }
    }

    private suspend fun fetchAllFromSource(
        manualFetch: Boolean,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): RemoteMangaUpdate? {
        val state = successState ?: return null
        return try {
            withIOContext {
                // KMK --> 1.14.0 reconciliation: getMangaDetails/getChapterList/awaitUpdateFromSource/
                // syncChaptersWithSource were replaced by the unified updateMangaFromRemote interactor
                // upstream, which already internally special-cases MergedSource via fetchChaptersAndSync.
                // KMK v0.8.10-fix7: this was a genuine hole -- only CancellationException and
                // Exception were caught below, no catch(Error) at all, so a raw NoClassDefFoundError
                // from .getOrThrow() would have escaped this manga-detail refresh uncaught.
                val update = updateMangaFromRemote(
                    source = state.source,
                    manga = state.manga,
                    fetchDetails = fetchDetails,
                    fetchChapters = fetchChapters,
                    manualFetch = manualFetch,
                )
                    .getOrThrowSourceRuntimeException()

                clearErrorFromDB(state.manga.id)
                // KMK <--

                update
            }
        } catch (_: CancellationException) {
            null
            // KMK -->
            // Throwable, not Exception: getOrThrow() rethrows an Error from the extension (TODO(), a class missing from
            // the app), which would crash the app instead of showing in the snackbar
        } catch (e: Throwable) {
            // KMK <--
            val message = if (e is NoChaptersException) {
                context.stringResource(MR.strings.no_chapters_error)
            } else {
                logcat(LogPriority.ERROR) { "Manga remote refresh failed" }
                with(context) { e.formattedMessage }
            }

            screenModelScope.launch {
                snackbarHostState.showSnackbar(message = message)
            }
            // KMK -->
            writeErrorToDB(state.manga to LibraryUpdateErrorMessageKey.Unknown)
            // KMK <--
            null
        }
    }

    // Manga info - start

    // KMK -->
    private suspend fun clearErrorFromDB(mangaId: Long) {
        deleteLibraryUpdateErrors.deleteMangaError(mangaIds = listOf(mangaId))
    }

    private suspend fun writeErrorToDB(error: Pair<Manga, LibraryUpdateErrorMessageKey>) {
        val errorMessageId = insertLibraryUpdateErrorMessages.insert(
            libraryUpdateErrorMessage = LibraryUpdateErrorMessage(-1L, error.second.storageValue),
        )

        insertLibraryUpdateErrors.upsert(
            LibraryUpdateError(id = -1L, mangaId = error.first.id, messageId = errorMessageId),
        )
    }
    // KMK <--

    // SY -->
    private fun raiseMetadata(flatMetadata: FlatMetadata?, source: Source): RaisedSearchMetadata? {
        return if (flatMetadata != null) {
            val metaClass = source.getMainSource<MetadataSource<*, *>>()?.metaClass
            if (metaClass != null) flatMetadata.raise(metaClass) else null
        } else {
            null
        }
    }

    fun updateMangaInfo(
        title: String?,
        author: String?,
        artist: String?,
        thumbnailUrl: String?,
        description: String?,
        tags: List<String>?,
        status: Long?,
    ) {
        val state = successState ?: return
        var manga = state.manga
        if (state.manga.isLocal()) {
            val newTitle = if (title.isNullOrBlank()) manga.url else title.trim()
            val newAuthor = author?.trimOrNull()
            val newArtist = artist?.trimOrNull()
            val newThumbnailUrl = thumbnailUrl?.trimOrNull()
            val newDesc = description?.trimOrNull()
            manga = manga.copy(
                ogTitle = newTitle,
                ogAuthor = author?.trimOrNull(),
                ogArtist = artist?.trimOrNull(),
                ogThumbnailUrl = thumbnailUrl?.trimOrNull(),
                ogDescription = description?.trimOrNull(),
                ogGenre = tags?.nullIfEmpty(),
                ogStatus = status ?: 0,
                lastUpdate = manga.lastUpdate + 1,
            )
            (sourceManager.get(LocalSource.ID) as LocalSource).updateMangaInfo(manga.toSManga())
            screenModelScope.launchNonCancellable {
                updateManga.await(
                    MangaUpdate(
                        manga.id,
                        title = newTitle,
                        author = newAuthor,
                        artist = newArtist,
                        thumbnailUrl = newThumbnailUrl,
                        description = newDesc,
                        genre = tags,
                        status = status,
                    ),
                )
            }
        } else {
            val genre = if (!tags.isNullOrEmpty() && tags != state.manga.ogGenre) {
                tags
            } else {
                null
            }
            setCustomMangaInfo.set(
                CustomMangaInfo(
                    state.manga.id,
                    title?.trimOrNull(),
                    author?.trimOrNull(),
                    artist?.trimOrNull(),
                    thumbnailUrl?.trimOrNull(),
                    description?.trimOrNull(),
                    genre,
                    status.takeUnless { it == state.manga.ogStatus },
                ),
            )
            manga = manga.copy(lastUpdate = manga.lastUpdate + 1)
        }

        updateSuccessState { successState ->
            successState.copy(manga = manga)
        }
    }

    // KMK -->
    @Composable
    fun getManga(initialManga: Manga): RuntimeState<Manga> {
        return produceState(initialValue = initialManga) {
            getManga.subscribe(initialManga.url, initialManga.source)
                .filterNotNull()
                .flowWithLifecycle(lifecycle)
                .collectLatest { manga ->
                    value = manga
                }
        }
    }

    suspend fun smartSearchMerge(manga: Manga, originalMangaId: Long): Manga {
        return smartSearchMerge.smartSearchMerge(manga, originalMangaId)
    }
    // KMK <--

    fun updateMergeSettings(mergedMangaReferences: List<MergedMangaReference>) {
        screenModelScope.launchNonCancellable {
            if (mergedMangaReferences.isNotEmpty()) {
                updateMergedSettings.awaitAll(
                    mergedMangaReferences.map {
                        MergeMangaSettingsUpdate(
                            id = it.id,
                            isInfoManga = it.isInfoManga,
                            getChapterUpdates = it.getChapterUpdates,
                            chapterPriority = it.chapterPriority,
                            downloadChapters = it.downloadChapters,
                            chapterSortMode = it.chapterSortMode,
                        )
                    },
                )
            }
        }
    }

    fun deleteMerge(reference: MergedMangaReference) {
        screenModelScope.launchNonCancellable {
            deleteMergeById.await(reference.id)
        }
    }
    // SY <--

    fun toggleFavorite() {
        toggleFavorite(
            onRemoved = {
                screenModelScope.launch {
                    if (!hasDownloads()) return@launch
                    val result = snackbarHostState.showSnackbar(
                        message = context.stringResource(MR.strings.delete_downloads_for_manga),
                        actionLabel = context.stringResource(MR.strings.action_delete),
                        withDismissAction = true,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        deleteDownloads()
                    }
                }
            },
        )
    }

    /**
     * Update favorite status of manga, (removes / adds) manga (to / from) library.
     */
    fun toggleFavorite(
        onRemoved: () -> Unit,
        checkDuplicate: Boolean = true,
    ) {
        val state = successState ?: return
        screenModelScope.launchIO {
            val manga = state.manga

            if (isFavorited) {
                // Remove from library
                // KMK Undo Expansion Phase 1: build the not-yet-committed favorite-flip entry from the
                // pre-write manga row, commit only after the write succeeds. Never journals the
                // following cover-removal -- that is a real external file effect, out of scope.
                val undoEntry = exh.util.LibraryUndoRecorder.buildFavoriteEntry(sourcePreferences, manga, false)
                if (updateManga.awaitUpdateFavorite(manga.id, false)) {
                    undoEntry?.let { exh.util.LibraryUndoJournal.record(it) }
                    // Remove covers and update last modified in db
                    if (manga.removeCovers() != manga) {
                        updateManga.awaitUpdateCoverLastModified(manga.id)
                    }
                    withUIContext { onRemoved() }
                }
            } else {
                // Add to library
                // First, check if duplicate exists if callback is provided
                if (checkDuplicate) {
                    val duplicates = getDuplicateLibraryManga(manga)

                    if (duplicates.isNotEmpty()) {
                        updateSuccessState { it.copy(dialog = Dialog.DuplicateManga(manga, duplicates)) }
                        return@launchIO
                    }
                }

                // Now check if user previously set categories, when available
                val categories = getCategories()
                val defaultCategoryId = libraryPreferences.defaultCategory.get().toLong()
                val defaultCategory = categories.find { it.id == defaultCategoryId }
                // KMK Undo Expansion Phase 1: build before either write, commit only after success.
                val addFavoriteUndoEntry = exh.util.LibraryUndoRecorder.buildFavoriteEntry(sourcePreferences, manga, true)
                when {
                    // Default category set
                    defaultCategory != null -> {
                        val result = updateManga.awaitUpdateFavorite(manga.id, true)
                        if (!result) return@launchIO
                        addFavoriteUndoEntry?.let { exh.util.LibraryUndoJournal.record(it) }
                        moveMangaToCategory(defaultCategory)
                    }

                    // Automatic 'Default' or no categories
                    defaultCategoryId == 0L || categories.isEmpty() -> {
                        val result = updateManga.awaitUpdateFavorite(manga.id, true)
                        if (!result) return@launchIO
                        addFavoriteUndoEntry?.let { exh.util.LibraryUndoJournal.record(it) }
                        moveMangaToCategory(null)
                    }

                    // Choose a category
                    else -> {
                        showTrackDialogAfterCategorySelection = true
                        showChangeCategoryDialog()
                    }
                }

                // Finally match with enhanced tracking when available
                addTracks.bindEnhancedTrackers(manga, state.source)
                if (autoOpenTrack && !showTrackDialogAfterCategorySelection) {
                    showTrackDialog()
                }
            }
        }
    }

    fun showChangeCategoryDialog() {
        val manga = successState?.manga ?: return
        screenModelScope.launch {
            val categories = getCategories()
            val selection = getMangaCategoryIds(manga)
            updateSuccessState { successState ->
                successState.copy(
                    dialog = Dialog.ChangeCategory(
                        manga = manga,
                        initialSelection = categories.mapAsCheckboxState { it.id in selection }.toImmutableList(),
                    ),
                )
            }
        }
    }

    fun showSetFetchIntervalDialog() {
        val manga = successState?.manga ?: return
        updateSuccessState {
            it.copy(dialog = Dialog.SetFetchInterval(manga))
        }
    }

    fun setFetchInterval(manga: Manga, interval: Int) {
        screenModelScope.launchIO {
            if (
                updateManga.awaitUpdateFetchInterval(
                    // Custom intervals are negative
                    manga.copy(fetchInterval = -interval),
                )
            ) {
                val updatedManga = mangaRepository.getMangaById(manga.id)
                updateSuccessState { it.copy(manga = updatedManga) }
            }
        }
    }

    /**
     * Returns true if the manga has any downloads.
     */
    private fun hasDownloads(): Boolean {
        val manga = successState?.manga ?: return false
        return downloadManager.getDownloadCount(manga) > 0
    }

    /**
     * Deletes all the downloads for the manga.
     */
    private fun deleteDownloads() {
        val state = successState ?: return
        // SY -->
        if (state.source is MergedSource) {
            val mergedManga = state.mergedData?.manga?.map { it.value to sourceManager.getOrStub(it.value.source) }
            mergedManga?.forEach { (manga, source) ->
                downloadManager.deleteManga(manga, source)
            }
        } else {
            /* SY <-- */ downloadManager.deleteManga(state.manga, state.source)
        }
    }

    /**
     * Opens manga folder with the system's file manager.
     */
    fun openMangaFolder(currentSource: Source?, currentManga: Manga?) {
        try {
            if (currentManga == null || currentSource == null || currentSource is StubSource) return

            val mangaDir = downloadProvider.findMangaDir(currentManga, currentSource) ?: return
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(mangaDir.uri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) { "Manga folder opening failed" }
            context.toast(with(context) { e.formattedMessage })
        }
    }

    /**
     * Get user categories.
     *
     * @return List of categories, not including the default category
     */
    suspend fun getCategories(): List<Category> {
        return getCategories.await().filterNot { it.isSystemCategory }
    }

    /**
     * Gets the category id's the manga is in, if the manga is not in a category, returns the default id.
     *
     * @param manga the manga to get categories from.
     * @return Array of category ids the manga is in, if none returns default id
     */
    private suspend fun getMangaCategoryIds(manga: Manga): List<Long> {
        return getCategories.await(manga.id)
            .map { it.id }
    }

    fun moveMangaToCategoriesAndAddToLibrary(manga: Manga, categories: List<Long>) {
        moveMangaToCategory(categories)
        if (manga.favorite) return

        screenModelScope.launchIO {
            updateManga.awaitUpdateFavorite(manga.id, true)
        }
    }

    /**
     * Move the given manga to categories.
     *
     * @param categories the selected categories.
     */
    private fun moveMangaToCategories(categories: List<Category>) {
        val categoryIds = categories.map { it.id }
        moveMangaToCategory(categoryIds)
    }

    private fun moveMangaToCategory(categoryIds: List<Long>) {
        screenModelScope.launchIO {
            // KMK Undo Expansion Phase 1: build before write, commit only after -- see
            // LibraryUndoRecorder.buildCategoriesEntry's build-before-write/commit-after-success contract.
            val previousCategoryIds = getCategories.await(mangaId).map { it.id }
            val undoEntry = exh.util.LibraryUndoRecorder.buildCategoriesEntry(sourcePreferences, mangaId, previousCategoryIds, categoryIds)
            setMangaCategories.await(mangaId, categoryIds)
            undoEntry?.let { exh.util.LibraryUndoJournal.record(it) }
        }
    }

    /**
     * Move the given manga to the category.
     *
     * @param category the selected category, or null for default category.
     */
    private fun moveMangaToCategory(category: Category?) {
        moveMangaToCategories(listOfNotNull(category))
    }

    // Manga info - end

    // Chapters list - start

    private fun observeDownloads() {
        // SY -->
        val isMergedSource = source is MergedSource
        val mergedIds = if (isMergedSource) successState?.mergedData?.manga?.keys.orEmpty() else emptySet()
        // SY <--
        screenModelScope.launchIO {
            downloadManager.statusFlow()
                .filter {
                    /* SY --> */ if (isMergedSource) {
                        it.manga.id in mergedIds
                    } else {
                        /* SY <-- */ it.manga.id ==
                            successState?.manga?.id
                    }
                }
                .catch { logcat(LogPriority.ERROR) { "Manga tracker observation failed" } }
                .flowWithLifecycle(lifecycle)
                .collect {
                    withUIContext {
                        updateDownloadState(it)
                    }
                }
        }

        screenModelScope.launchIO {
            downloadManager.progressFlow()
                .filter {
                    /* SY --> */ if (isMergedSource) {
                        it.manga.id in mergedIds
                    } else {
                        /* SY <-- */ it.manga.id ==
                            successState?.manga?.id
                    }
                }
                .catch { logcat(LogPriority.ERROR) { "Manga tracker state observation failed" } }
                .flowWithLifecycle(lifecycle)
                .collect {
                    withUIContext {
                        updateDownloadState(it)
                    }
                }
        }
    }

    // KMK: Progress usually repeats for the same chapter. Validate the hint after reorders.
    private var lastDownloadIndex = -1

    private fun updateDownloadState(download: Download) {
        updateSuccessState { successState ->
            val id = download.chapter.id
            val hint = lastDownloadIndex
            val modifiedIndex = if (successState.chapters.getOrNull(hint)?.id == id) {
                hint
            } else {
                successState.chapters.indexOfFirst { it.id == id }
            }
            if (modifiedIndex < 0) return@updateSuccessState successState
            lastDownloadIndex = modifiedIndex

            // KMK: Duplicate progress events should not copy or shift an entire chapter list.
            val row = successState.chapters[modifiedIndex]
            val status = download.status
            val progress = download.progress
            if (row.downloadState == status && row.downloadProgress == progress) return@updateSuccessState successState
            val newChapters = successState.chapters.toMutableList()
            newChapters[modifiedIndex] = row.copy(downloadState = status, downloadProgress = progress)
            successState.copy(chapters = newChapters)
        }
    }

    private suspend fun List<Chapter>.toChapterListItems(
        manga: Manga,
        // SY -->
        mergedData: MergedMangaData?,
        // SY <--
    ): List<ChapterList.Item> {
        val isLocal = manga.isLocal()
        // SY -->
        val isExhManga = manga.isEhBasedManga()
        // SY <--
        val queuedDownloads = if (isLocal || isEmpty()) emptyMap() else indexMangaChapterDownloads(downloadManager.queueState.value)
        val downloadedIds = downloadCache.downloadedChapterIds(
            DownloadProvider.DetailDownloads(manga, this, mergedData?.manga.orEmpty()),
            queuedDownloads.keys,
        )
        val mergedSources = mergedData?.sources?.takeIf { it.size > 2 }.orEmpty()
        val sourceNames = indexChapterSourceNames(mergedSources) { it.getNameForMangaInfo() }
        val previous = successState?.chapters
        return mapIndexed { index, chapter ->
            val activeDownload = queuedDownloads[chapter.id]

            // SY -->
            @Suppress("NAME_SHADOWING")
            val manga = mergedData?.manga?.get(chapter.mangaId) ?: manga
            // SY <--
            val downloadState = when {
                activeDownload != null -> activeDownload.status
                manga.isLocal() || chapter.id in downloadedIds -> Download.State.DOWNLOADED
                else -> Download.State.NOT_DOWNLOADED
            }

            previous?.getOrNull(index).reuseOrBuildChapterItem(
                chapter = chapter,
                downloadState = downloadState,
                downloadProgress = activeDownload?.progress ?: 0,
                selected = chapter.id in selectedChapterIds,
                // SY -->
                sourceName = sourceNames[manga.source]?.value,
                showScanlator = !isExhManga,
                // SY <--
            )
        }
    }

    // SY -->
    private fun getPagePreviews(manga: Manga, source: Source) {
        screenModelScope.launchIO {
            when (val result = getPagePreviews.await(manga, source, 1)) {
                is GetPagePreviews.Result.Error -> updateSuccessState {
                    it.copy(pagePreviewsState = PagePreviewState.Error(result.error))
                }
                is GetPagePreviews.Result.Success -> updateSuccessState {
                    it.copy(pagePreviewsState = PagePreviewState.Success(result.pagePreviews))
                }
                GetPagePreviews.Result.Unused -> updateSuccessState {
                    it.copy(pagePreviewsState = PagePreviewState.Unused)
                }
            }
        }
    }
    // SY <--

    // KMK -->
    /**
     * Set the fetching related mangas status.
     * @param state
     * - false: started & fetching
     * - true: finished
     */
    private fun setRelatedMangasFetchedStatus(state: Boolean) {
        updateSuccessState { it.copy(isRelatedMangasFetched = state) }
    }

    /**
     * Requests an list of related mangas from the source.
     */
    internal suspend fun fetchRelatedMangasFromSource(onDemand: Boolean = false, onFinish: (() -> Unit)? = null) {
        val expandRelatedMangas = uiPreferences.expandRelatedMangas.get()
        if ((!onDemand && !expandRelatedMangas) || manga?.source == MERGED_SOURCE_ID) return

        if (!relatedMangaFetchGate.tryEnter()) return

        fun exceptionHandler(e: Throwable) {
            if (e is CancellationException) return
            val kind = exh.recs.RecommendationErrorClassifier.classify(e)
            logcat(LogPriority.ERROR) { "Related manga unavailable ($kind)" }
            if (onDemand) {
                screenModelScope.launch {
                    snackbarHostState.showSnackbar(context.stringResource(exh.recs.recommendationErrorMessageRes(kind)))
                }
            }
        }

        try {
            val state = successState ?: return
            if (state.source is StubSource || !sourcePreferences.relatedMangas.get()) return
            setRelatedMangasFetchedStatus(false)
            currentCoroutineContext().ensureActive()
            state.source.getRelatedMangaList(state.manga.toSManga(), { e -> exceptionHandler(e) }) { pair, _ ->
                currentCoroutineContext().ensureActive()
                /* Push found related mangas into collection */
                val relatedManga = RelatedManga.Success.fromPair(pair) { mangaList ->
                    mangaList
                        .map { it.toDomainManga(state.source.id) }
                        .distinctBy { it.url }
                        .let { networkToLocalManga(manga = it, updateInfo = false) }
                }

                currentCoroutineContext().ensureActive()
                updateSuccessState { successState ->
                    val relatedMangaCollection =
                        successState.relatedMangaCollection
                            ?.toMutableStateList()
                            ?.apply { add(relatedManga) }
                            ?: listOf(relatedManga)
                    successState.copy(relatedMangaCollection = relatedMangaCollection)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            exceptionHandler(e)
        } finally {
            try {
                if (onFinish != null) {
                    onFinish()
                } else {
                    setRelatedMangasFetchedStatus(true)
                }
            } finally {
                relatedMangaFetchGate.exit()
            }
        }
    }
    // KMK <--

    /**
     * @throws IllegalStateException if the swipe action is [LibraryPreferences.ChapterSwipeAction.Disabled]
     */
    fun chapterSwipe(chapterItem: ChapterList.Item, swipeAction: LibraryPreferences.ChapterSwipeAction) {
        screenModelScope.launch {
            executeChapterSwipeAction(chapterItem, swipeAction)
        }
    }

    /**
     * @throws IllegalStateException if the swipe action is [LibraryPreferences.ChapterSwipeAction.Disabled]
     */
    private fun executeChapterSwipeAction(
        chapterItem: ChapterList.Item,
        swipeAction: LibraryPreferences.ChapterSwipeAction,
    ) {
        val chapter = chapterItem.chapter
        when (swipeAction) {
            LibraryPreferences.ChapterSwipeAction.ToggleRead -> {
                markChaptersRead(listOf(chapter), !chapter.read)
            }
            LibraryPreferences.ChapterSwipeAction.ToggleBookmark -> {
                bookmarkChapters(listOf(chapter), !chapter.bookmark)
            }
            LibraryPreferences.ChapterSwipeAction.Download -> {
                val downloadAction: ChapterDownloadAction = when (chapterItem.downloadState) {
                    Download.State.ERROR,
                    Download.State.NOT_DOWNLOADED,
                    -> ChapterDownloadAction.START_NOW
                    Download.State.QUEUE,
                    Download.State.DOWNLOADING,
                    -> ChapterDownloadAction.CANCEL
                    Download.State.DOWNLOADED -> ChapterDownloadAction.DELETE
                }
                runChapterDownloadActions(
                    items = listOf(chapterItem),
                    action = downloadAction,
                )
            }
            LibraryPreferences.ChapterSwipeAction.Disabled -> throw IllegalStateException()
        }
    }

    /**
     * Returns the next unread chapter or null if everything is read.
     */
    fun getNextUnreadChapter(): Chapter? {
        val successState = successState ?: return null
        return successState.chapters.getNextUnread(
            manga = successState.manga,
            skipDuplicateChapterNumbers = readerPreferences.skipDupe.get(),
            linePreference = successState.chapterLinePreference,
        )
    }

    /**
     * Resolves where "Jump to last read" should scroll, or `null` when nothing has been read yet (in
     * which case the caller must not offer the action).
     *
     * Reads only the already-loaded, already-filtered `successState.chapters` -- no database query, no
     * new state field, and no read-state mutation. See [LastReadChapterTargetPolicy] for the exact rule.
     */
    fun resolveLastReadChapterTarget(): LastReadChapterTargetPolicy.Target? {
        return successState?.chapterPresentation?.lastReadChapterTarget
    }

    /**
     * Re-locates a previously resolved target against the current list. Returns `null` when the chapter
     * is gone (refreshed away, deleted, or newly hidden by a filter), so the caller can decline to
     * scroll rather than jumping to a wrong position.
     */
    fun currentIndexOfChapter(chapterId: Long): Int? {
        val successState = successState ?: return null
        return LastReadChapterTargetPolicy.currentIndexOf(successState.chapterListItems, chapterId)
    }
    // KMK <--

    private fun sortNextDownloadChapters(chapters: List<Chapter>): List<Chapter> {
        val manga = successState?.manga ?: return emptyList()
        val chaptersSorted = chapters.sortedWith(getChapterSort(manga))
            // SY -->
            .let {
                if (manga.isEhBasedManga()) it.reversed() else it
            }
        // SY <--
        return if (manga.sortDescending()) chaptersSorted.reversed() else chaptersSorted
    }

    private suspend fun promptToAddDownloadedManga() {
        val successState = successState ?: return
        if (!isFavorited && !successState.hasPromptedToAddBefore) {
            updateSuccessState { state ->
                state.copy(hasPromptedToAddBefore = true)
            }
            val result = snackbarHostState.showSnackbar(
                message = context.stringResource(MR.strings.snack_add_to_library),
                actionLabel = context.stringResource(MR.strings.action_add),
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed && !isFavorited) {
                toggleFavorite()
            }
        }
    }

    fun runChapterDownloadActions(
        items: List<ChapterList.Item>,
        action: ChapterDownloadAction,
    ) {
        when (action) {
            ChapterDownloadAction.START -> {
                val retry = items.any { it.downloadState == Download.State.ERROR }
                screenModelScope.launchNonCancellable {
                    val admission = downloadChapters(items.map { it.chapter })
                    val message = if (retry && admission.queued == 0) {
                        context.getString(R.string.kmk_enqueue_retry_only)
                    } else {
                        admission.enqueueMessage(context)
                    }
                    snackbarHostState.showSnackbar(message)
                    if (admission.queued > 0 || retry) promptToAddDownloadedManga()
                }
                if (retry) downloadManager.startDownloads()
            }
            ChapterDownloadAction.START_NOW -> {
                val chapter = items.singleOrNull()?.chapter ?: return
                screenModelScope.launchNonCancellable {
                    downloadManager.startDownloadNow(chapter.id)
                    promptToAddDownloadedManga()
                }
            }
            ChapterDownloadAction.CANCEL -> {
                val chapterId = items.singleOrNull()?.id ?: return
                cancelDownload(chapterId)
            }
            ChapterDownloadAction.DELETE -> {
                deleteChapters(items.map { it.chapter })
            }
        }
    }

    fun runDownloadAction(action: DownloadAction) {
        // KMK v0.9.0 -->
        if (action == DownloadAction.FROM_ONE_SCANLATOR) {
            openDownloadFromScanlator()
            return
        }
        val bookmarked = action == DownloadAction.BOOKMARKED_CHAPTERS
        screenModelScope.launchIO {
            val chapterItems = if (skipFiltered) filteredChapters.orEmpty() else allChapters.orEmpty()
            val matching = chapterItems.filter { if (bookmarked) it.chapter.bookmark else !it.chapter.read }
            val notPresent = matching.filter { it.downloadState == Download.State.NOT_DOWNLOADED }.map { it.chapter }
            val candidates = if (bookmarked || action == DownloadAction.UNREAD_CHAPTERS) {
                notPresent
            } else {
                sortNextDownloadChapters(notPresent)
            }
            // with several scanlators, each chapter number once (Settings > Downloads)
            val deduplicated = if (!bookmarked && downloadPreferences.oneCopyPerChapter().get()) {
                oneCopyPerNumber(candidates) ?: return@launchIO
            } else {
                candidates
            }
            val chaptersToDownload = when (action) {
                DownloadAction.NEXT_1_CHAPTER -> deduplicated.take(1)
                DownloadAction.NEXT_5_CHAPTERS -> deduplicated.take(5)
                DownloadAction.NEXT_10_CHAPTERS -> deduplicated.take(10)
                DownloadAction.NEXT_25_CHAPTERS -> deduplicated.take(25)
                else -> deduplicated
            }
            val admission = if (chaptersToDownload.isNotEmpty()) {
                downloadChapters(chaptersToDownload)
            } else {
                DownloadEnqueueResult()
            }
            val emptyMessage = when {
                candidates.isNotEmpty() && deduplicated.isEmpty() -> R.string.kmk_enqueue_one_copy_empty
                matching.isNotEmpty() && notPresent.isEmpty() -> R.string.kmk_enqueue_duplicate_empty
                else -> R.string.kmk_enqueue_selection_empty
            }
            snackbarHostState.showSnackbar(admission.enqueueMessage(context, emptyMessage))
            if (admission.queued > 0) promptToAddDownloadedManga()
        }
        // KMK <--
    }

    // KMK v0.9.0 -->
    private suspend fun readAtByChapter(): Map<Long, Long> = try {
        Injekt.get<tachiyomi.domain.history.interactor.GetHistory>().await(mangaId)
            .associate { it.chapterId to (it.readAt?.time ?: 0L) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyMap()
    }

    private suspend fun oneCopyPerNumber(candidates: List<Chapter>): List<Chapter>? {
        if (candidates.isEmpty() || successState?.hasSeveralScanlatorBranches != true) return candidates
        val (all, present) = allBranchChapters() ?: return null
        if (all.isEmpty()) {
            snackbarHostState.showSnackbar(context.getString(R.string.kmk_enqueue_selection_empty))
            return null
        }
        val preferred = ScanlatorBranchPolicy.preferredBranch(all, readAtByChapter())
        return ScanlatorBranchPolicy.oneCopyPerNumber(candidates, all, present, preferred)
    }

    /** Coverage includes hidden chapters. Explicit branch downloads apply merge ordering within each branch. */
    private suspend fun allBranchChapters(
        forPicker: Boolean = false,
        reportReadFailure: Boolean = true,
    ): Pair<List<Chapter>, Set<Long>>? {
        val state = successState ?: return null
        val all = if (state.manga.source == MERGED_SOURCE_ID) {
            val chapters = getMergedChaptersByMangaId.await(mangaId, dedupe = false, applyFilter = false)
            val merged = state.mergedData ?: return null
            if (forPicker) {
                chapters.groupBy(ScanlatorBranchPolicy::branchName).values.flatMap {
                    getMergedChaptersByMangaId.dedupeChapterList(merged.references, it)
                }
            } else {
                chapters
            }
        } else {
            try {
                Injekt.get<tachiyomi.domain.chapter.interactor.GetChaptersByMangaId>().await(mangaId, applyFilter = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (reportReadFailure) snackbarHostState.showSnackbar(context.stringResource(MR.strings.unknown_error))
                return null
            }
        }
        val shown = state.chapters.associateBy { it.chapter.id }
        val hidden = all.filter { it.id !in shown }.toChapterListItems(state.manga, state.mergedData)
        val present = (shown.values.asSequence() + hidden.asSequence())
            .filter { it.downloadState != Download.State.NOT_DOWNLOADED }
            .map { it.chapter.id }
            .toSet()
        return all to present
    }

    private fun onlyShownBranch(): String? {
        val state = successState ?: return null
        return ScanlatorBranchPolicy.onlyShownBranch(state.availableScanlators, state.excludedScanlators)
    }

    private fun openDownloadFromScanlator() {
        screenModelScope.launchIO {
            val (all, present) = allBranchChapters(forPicker = true) ?: return@launchIO
            val preferred = ScanlatorBranchPolicy.preferredBranch(all, readAtByChapter())
            val branches = ScanlatorBranchPolicy.branches(all, present, preferred)
            if (branches.size < 2) return@launchIO
            val only = onlyShownBranch()
            updateSuccessState {
                it.copy(
                    dialog = Dialog.DownloadFromScanlator(
                        branches = branches,
                        preselected = (only ?: preferred)?.takeIf { name -> branches.any { b -> b.name == name } },
                        onlyBranch = only,
                    ),
                )
            }
        }
    }

    /**
     * Downloads [branch]'s chapters. [useOnly] shows only that scanlator from now on; unticking it while the manga showed only
     * one scanlator shows them all again.
     */
    fun downloadFromScanlator(branch: String, unreadOnly: Boolean, useOnly: Boolean) {
        val state = successState ?: return
        val dialog = state.dialog as? Dialog.DownloadFromScanlator ?: return
        if (dialog.submitting) return
        val submitting = dialog.copy(submitting = true, errorMessage = null)
        updateSuccessState { if (it.dialog === dialog) it.copy(dialog = submitting) else it }
        if (successState?.dialog !== submitting) return

        screenModelScope.launchIO {
            var completed = false
            var errorMessage: String? = null
            val settledChapterIds = dialog.settledChapterIds.toMutableSet()
            val message = try {
                val (all, present) = allBranchChapters(forPicker = true, reportReadFailure = false) ?: run {
                    errorMessage = context.getString(R.string.kmk_scanlator_download_failed)
                    return@launchIO
                }
                val branchChapters = all.filter { ScanlatorBranchPolicy.branchName(it) == branch }
                if (branchChapters.isEmpty()) {
                    errorMessage = context.getString(R.string.kmk_enqueue_selection_empty)
                    return@launchIO
                }
                val alreadyHandled = present + dialog.settledChapterIds
                val chapters = ScanlatorBranchPolicy
                    .chaptersOf(branch, all, alreadyHandled, unreadOnly)
                    .sortedWith(getChapterSort(state.manga, sortDescending = false))
                if (successState?.dialog !== submitting) return@launchIO
                val admission = if (chapters.isEmpty()) {
                    DownloadEnqueueResult()
                } else {
                    downloadChapters(chapters) { settledChapterIds.addAll(it) }
                }
                if (admission.unavailable > 0) {
                    val queueFeedback = admission.enqueueMessage(context)
                    errorMessage = if (admission.queued > 0) {
                        "$queueFeedback ${context.getString(R.string.kmk_scanlator_download_partial)}"
                    } else {
                        queueFeedback
                    }
                    return@launchIO
                }

                val wasOnly = dialog.onlyBranch
                val showAll = !useOnly && wasOnly != null
                val showOnly = useOnly && wasOnly != branch
                val latest = successState ?: return@launchIO
                if (latest.dialog !== submitting) return@launchIO
                when {
                    showOnly -> {
                        val others = ScanlatorBranchPolicy.excludeOtherBranches(
                            latest.availableScanlators,
                            latest.excludedScanlators,
                            branch,
                        )
                        setExcludedScanlators.await(mangaId, others)
                    }
                    showAll -> setExcludedScanlators.await(mangaId, emptySet())
                }
                hiddenChapters.refreshCopies(mangaId)

                val name = branch.ifBlank { context.stringResource(KMR.strings.download_from_scanlator_unnamed) }
                val expectedDownload = dialog.branches.any { it.name == branch && it.left(unreadOnly) > 0 }
                val skippedPresent = branchChapters.any { it.id in present && (!unreadOnly || !it.read) }
                val emptyMessage = if (skippedPresent) R.string.kmk_enqueue_duplicate_empty else R.string.kmk_enqueue_selection_empty
                val feedback = listOfNotNull(
                    admission.enqueueMessage(context, emptyMessage)
                        .takeIf { chapters.isNotEmpty() || expectedDownload || (!showAll && !showOnly) },
                    context.stringResource(KMR.strings.download_showing_only_scanlator, name).takeIf { showOnly },
                    context.stringResource(KMR.strings.download_showing_all_scanlators).takeIf { showAll },
                ).joinToString(" · ")
                completed = true
                feedback to admission.queued
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                errorMessage = context.getString(R.string.kmk_scanlator_download_failed)
                return@launchIO
            } finally {
                updateSuccessState {
                    if (it.dialog !== submitting) {
                        it
                    } else {
                        val retained = dialog.copy(errorMessage = errorMessage, settledChapterIds = settledChapterIds.toSet())
                        it.copy(dialog = if (completed) null else retained)
                    }
                }
            }
            val (feedback, queued) = message
            if (feedback.isNotEmpty()) snackbarHostState.showSnackbar(feedback)
            if (queued > 0) promptToAddDownloadedManga()
        }
    }
    // KMK <--

    private fun cancelDownload(chapterId: Long) {
        val activeDownload = downloadManager.getQueuedDownloadOrNull(chapterId) ?: return
        downloadManager.cancelQueuedDownloads(listOf(activeDownload))
        updateDownloadState(activeDownload.apply { status = Download.State.NOT_DOWNLOADED })
    }

    fun markPreviousChapterRead(pointer: Chapter) {
        val manga = successState?.manga ?: return
        val chapters = filteredChapters.orEmpty().map { it.chapter }
        val prevChapters = if (manga.sortDescending()) chapters.asReversed() else chapters
        val pointerPos = prevChapters.indexOf(pointer)
        if (pointerPos != -1) markChaptersRead(prevChapters.take(pointerPos), true)
    }

    // KMK -->
    fun askReadAgain() {
        val manga = successState?.manga ?: return
        screenModelScope.launchIO {
            val names = readAgain.trackers(manga).map { it.name }
            updateSuccessState { it.copy(dialog = Dialog.ReadAgain(names)) }
        }
    }

    private val readAgainLock = Mutex()

    fun readAgain() {
        val manga = successState?.manga ?: return
        screenModelScope.launchIO {
            if (!readAgainLock.tryLock()) return@launchIO
            try {
                while (true) {
                    val result = readAgain.await(manga)
                    if (result !is ReadAgain.Result.Incomplete) {
                        snackbarHostState.showSnackbar(context.stringResource(KMR.strings.read_again_done))
                        break
                    }
                    val message = if (result.failed.isEmpty()) {
                        context.stringResource(KMR.strings.read_again_local_failed)
                    } else {
                        context.stringResource(KMR.strings.read_again_failed, result.failed.joinToString())
                    }
                    val feedback = if (result.reset.isEmpty()) {
                        message
                    } else {
                        context.stringResource(KMR.strings.read_again_partial, result.reset.joinToString(), message)
                    }
                    val action = snackbarHostState.showSnackbar(
                        message = feedback,
                        actionLabel = context.stringResource(MR.strings.action_retry),
                        duration = SnackbarDuration.Long,
                    )
                    if (action != SnackbarResult.ActionPerformed) break
                }
            } finally {
                readAgainLock.unlock()
            }
        }
    }
    // KMK <--

    /**
     * Mark the selected chapter list as read/unread.
     * @param chapters the list of selected chapters.
     * @param read whether to mark chapters as read or unread.
     */
    fun markChaptersRead(chapters: List<Chapter>, read: Boolean) {
        toggleAllSelection(false)
        if (chapters.isEmpty()) return
        screenModelScope.launchIO {
            val canJournalReadState = !read || !downloadPreferences.removeAfterMarkedAsRead.get()
            val undoEntries = if (canJournalReadState) {
                exh.util.ChapterUndoRecorder.buildReadEntries(sourcePreferences, chapters, read)
            } else {
                emptyList()
            }
            val readResult = setReadStatus.await(
                read = read,
                chapters = chapters.toTypedArray(),
            )
            if (readResult is SetReadStatus.Result.Success) {
                undoEntries.forEach { exh.util.ChapterUndoJournal.record(it) }
            }

            if (!read || successState?.hasLoggedInTrackers == false || autoTrackState == AutoTrackState.NEVER) {
                return@launchIO
            }

            refreshTrackers()

            val tracks = getTracks.await(mangaId)
            val maxChapterNumber = chapters.maxOf { it.chapterNumber }
            val shouldPromptTrackingUpdate = tracks.any { track -> maxChapterNumber > track.lastChapterRead }

            if (!shouldPromptTrackingUpdate) return@launchIO
            if (autoTrackState == AutoTrackState.ALWAYS) {
                trackChapter.await(context, mangaId, maxChapterNumber)
                withUIContext {
                    context.toast(context.stringResource(MR.strings.trackers_updated_summary, maxChapterNumber.toInt()))
                }
                return@launchIO
            }

            val result = snackbarHostState.showSnackbar(
                message = context.stringResource(MR.strings.confirm_tracker_update, maxChapterNumber.toInt()),
                actionLabel = context.stringResource(MR.strings.action_ok),
                duration = SnackbarDuration.Short,
                withDismissAction = true,
            )

            if (result == SnackbarResult.ActionPerformed) {
                trackChapter.await(context, mangaId, maxChapterNumber)
            }
        }
    }

    private suspend fun refreshTrackers(
        // KMK -->
        enhancedTrackersOnly: Boolean = true,
        uploadOnly: Boolean = false,
        localStatusOnly: Boolean = false,
        // KMK <--
        refreshTracks: RefreshTracks = Injekt.get(),
    ) {
        // KMK -->
        refreshTracks.await(
            mangaId,
            enhancedTrackersOnly = enhancedTrackersOnly,
            uploadOnly = uploadOnly,
            localStatusOnly = localStatusOnly,
        )
            // KMK <--
            .filter { it.first != null }
            .forEach { (track, e) ->
                logcat(LogPriority.ERROR) { "Manga tracker refresh failed" }
                withUIContext {
                    context.toast(
                        context.stringResource(
                            MR.strings.track_error,
                            track!!.name,
                            with(context) { e.formattedMessage },
                        ),
                    )
                }
            }
    }

    /**
     * Downloads the given list of chapters with the manager.
     * @param chapters the list of chapters to download.
     */
    private fun downloadChapters(
        chapters: List<Chapter>,
        onSettled: ((List<Long>) -> Unit)? = null,
    ): DownloadEnqueueResult {
        // SY -->
        val state = successState ?: return DownloadEnqueueResult(requested = chapters.size, unavailable = chapters.size)
        val admission = if (state.source is MergedSource) {
            chapters.groupBy { it.mangaId }.entries.fold(DownloadEnqueueResult()) { total, (mangaId, entries) ->
                val manga = state.mergedData?.manga?.get(mangaId)
                total + if (manga == null) {
                    DownloadEnqueueResult(requested = entries.size, unavailable = entries.size)
                } else {
                    downloadManager.enqueueChapters(manga, entries, onSettled = onSettled)
                }
            }
        } else {
            // SY <--
            downloadManager.enqueueChapters(state.manga, chapters, onSettled = onSettled)
        }
        toggleAllSelection(false)
        return admission
    }

    /**
     * Bookmarks the given list of chapters.
     * @param chapters the list of chapters to bookmark.
     */
    fun bookmarkChapters(chapters: List<Chapter>, bookmarked: Boolean) {
        screenModelScope.launchIO {
            // KMK Undo Expansion Phase 2: build before write, commit only after -- per the shared
            // 500-chapter bound policy, an oversized batch still writes normally but is not journaled.
            val toUpdate = chapters.filterNot { it.bookmark == bookmarked }
            val undoEntries = exh.util.ChapterUndoRecorder.buildBookmarkEntries(sourcePreferences, toUpdate, bookmarked)
            if (updateChapter.awaitAll(toUpdate.map { ChapterUpdate(id = it.id, bookmark = bookmarked) })) {
                undoEntries.forEach { exh.util.ChapterUndoJournal.record(it) }
            }
        }
        toggleAllSelection(false)
    }

    /**
     * Deletes the given list of chapter.
     *
     * @param chapters the list of chapters to delete.
     */
    fun deleteChapters(chapters: List<Chapter>) {
        screenModelScope.launchNonCancellable {
            try {
                successState?.let { state ->
                    // KMK --?
                    if (state.source.id == MERGED_SOURCE_ID) {
                        chapters.groupBy { it.mangaId }.forEach { map ->
                            val manga = state.mergedData?.manga?.get(map.key) ?: return@forEach
                            val source = state.mergedData.sources.find { it.id != MERGED_SOURCE_ID && manga.source == it.id } ?: return@forEach
                            downloadManager.deleteChapters(
                                map.value,
                                manga,
                                source,
                                ignoreCategoryExclusion = true,
                            )
                            if (source.isLocal()) {
                                // Refresh chapters state for Local source
                                fetchAllFromSource(manualFetch = false, fetchDetails = false, fetchChapters = true)
                            }
                        }
                    } else {
                        // KMK <--
                        downloadManager.deleteChapters(
                            chapters,
                            state.manga,
                            state.source,
                            // KMK -->
                            ignoreCategoryExclusion = true,
                            // KMK <--
                        )
                        // KMK -->
                        if (state.source.isLocal()) {
                            // Refresh chapters state for Local source
                            fetchAllFromSource(manualFetch = false, fetchDetails = false, fetchChapters = true)
                        }
                        // KMK <--
                    }
                }
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR) { "Manga chapter deletion failed" }
            }
        }
    }

    // KMK -->
    fun clearManga(
        deleteDownload: Boolean,
        removeChapters: Boolean,
    ) {
        if (deleteDownload) {
            deleteDownloadedData()
        }
        if (removeChapters) {
            removeChaptersDatabase()
        }
    }

    private fun deleteDownloadedData() {
        screenModelScope.launchNonCancellable {
            try {
                successState?.let { state ->
                    if (state.source.id == MERGED_SOURCE_ID) {
                        state.mergedData?.manga
                            ?.forEach { (_, manga) ->
                                val source = state.mergedData.sources.find { it.id != MERGED_SOURCE_ID && manga.source == it.id } ?: return@forEach

                                downloadManager.deleteManga(
                                    manga = manga,
                                    source = source,
                                    removeQueued = true,
                                )
                                if (source.isLocal()) {
                                    // Refresh chapters state for Local source
                                    fetchAllFromSource(manualFetch = false, fetchDetails = false, fetchChapters = true)
                                }
                            }
                    } else {
                        downloadManager.deleteManga(
                            manga = state.manga,
                            source = state.source,
                            removeQueued = true,
                        )
                        if (state.source.isLocal()) {
                            // Refresh chapters state for Local source
                            fetchAllFromSource(manualFetch = false, fetchDetails = false, fetchChapters = true)
                        }
                    }
                }
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR) { "Manga downloaded-data deletion failed" }
            }
        }
    }

    private fun removeChaptersDatabase() {
        screenModelScope.launchNonCancellable {
            try {
                successState?.chapters?.let { chapters ->
                    deleteChaptersFromDb.await(chapters.map { it.id })
                }
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR) { "Manga chapter-record deletion failed" }
            }
        }
    }

    // KMK v0.8.20-fix1: journal-record this write for the local Action History, same
    // build-before-write/commit-after-success contract as the For You/Loved/Liked/Disliked routes
    // (exh.recs.BrowsePersonalRecommendationsScreenModel.rateSelected/clearSelectedRatings) -- see
    // exh.util.EvaluationModeJournalRecorder's shared ordinary-user contract. Developer-only
    // diagnostic details remain separately gated.
    // implements the "Not Interested ->
    // Love/Like/Dislike" transition -- selecting a rating while Not Interested is active clears the
    // Not Interested key atomically with the rating write, using a single journal entry so undo
    // restores both facts. See the private ledger's Batch E2 entry for the write-ordering decision
    // (Not Interested cleared first, since a real cross-store transaction is not achievable here).
    /**
     * Fences setMangaTaste/clearMangaTaste/markSeen/clearSeen against duplicate taps -- AUG-06:
     * these four rating-family actions share one detail-page surface with no dialog to scope a
     * per-action gate against (unlike the reader completion prompt's
     * ChapterCompletionRatingActionGate), so a single in-flight flag on [State.Success] is the
     * applicable pattern here.
     */
    private fun runTasteAction(block: suspend () -> Unit) {
        if (successState?.isTasteActionInProgress == true) return
        updateSuccessState { it.copy(isTasteActionInProgress = true) }
        screenModelScope.launchNonCancellable {
            try {
                block()
            } finally {
                updateSuccessState { it.copy(isTasteActionInProgress = false) }
            }
        }
    }

    // KMK v0.8.21-fix3: R1 correction -- Not Interested is a real MangaRating value now, so
    // setMangaTaste/clearMangaTaste are the ONLY taste-mutation entry points on this screen model.
    // The prior version dual-wrote a legacy seenRecommendationMangaKeys preference alongside
    // MangaTaste and special-cased the Not-Interested-to-rating transition; both are gone. There is
    // one row, one write, one owner -- a failed second write can no longer leave contradictory
    // state because there is no second write.
    fun setMangaTaste(rating: MangaRating) {
        val manga = successState?.manga ?: return
        runTasteAction {
            try {
                val targetMangas = if (sourcePreferences.confirmedTrackedVersionRatingPropagationEnabled().get()) {
                    confirmedTrackedMangaTasteTargets.await(manga)
                } else {
                    listOf(manga)
                }
                setMangaTasteBatch.awaitWithUndo(
                    targetMangas,
                    rating,
                    exh.util.EvaluationModeJournalRecorder.recordRatingWrites(rating, targetMangas.size),
                )
                if (rating != MangaRating.NOT_INTERESTED) {
                    confirmedGroupLocalTrackingPropagator.ensureTrackedForRating(targetMangas)
                }
                propagateConfirmedLocalTracking(manga)
            } catch (e: Throwable) {
                eu.kanade.tachiyomi.source.rethrowIfFatal(e)
                snackbarHostState.showSnackbar(message = context.stringResource(MR.strings.unknown_error))
            }
        }
    }

    /** Clears any of the four rating-family states (Love/Like/Dislike/Not Interested) through the same owner. */
    fun clearMangaTaste() {
        val manga = successState?.manga ?: return
        runTasteAction {
            val targetMangas = if (sourcePreferences.confirmedTrackedVersionRatingPropagationEnabled().get()) {
                confirmedTrackedMangaTasteTargets.await(manga)
            } else {
                listOf(manga)
            }
            val journalEntries = exh.util.EvaluationModeJournalRecorder.buildRatingChange(
                getMangaTaste,
                targetMangas,
                null,
                exh.util.EvaluationJournalActionType.CLEAR_RATING,
            )
            targetMangas.forEach { target ->
                clearMangaTasteInteractor.await(target.source, target.url)
            }
            exh.util.EvaluationModeJournalRecorder.commit(journalEntries)
            propagateConfirmedLocalTracking(manga)
        }
    }

    private suspend fun propagateConfirmedLocalTracking(manga: Manga) {
        if (!sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()) return
        confirmedGroupLocalTrackingPropagator.propagateIfAnyTracked(
            confirmedMangaGroupTargets.await(manga),
        )
    }
    // KMK <--
    // KMK <--

    private fun downloadNewChapters(chapters: List<Chapter>) {
        screenModelScope.launchNonCancellable {
            val manga = successState?.manga ?: return@launchNonCancellable
            val chaptersToDownload = filterChaptersForDownload.await(manga, chapters)

            if (chaptersToDownload.isNotEmpty() /* SY --> */ && !manga.isEhBasedManga() /* SY <-- */) {
                downloadChapters(chaptersToDownload)
            }
        }
    }

    /**
     * Sets the read filter and requests an UI update.
     * @param state whether to display only unread chapters or all chapters.
     */
    fun setUnreadFilter(state: TriState) {
        val manga = successState?.manga ?: return

        val flag = when (state) {
            TriState.DISABLED -> Manga.SHOW_ALL
            TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_UNREAD
            TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_READ
        }
        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetUnreadFilter(manga, flag)
        }
    }

    /**
     * Sets the download filter and requests an UI update.
     * @param state whether to display only downloaded chapters or all chapters.
     */
    fun setDownloadedFilter(state: TriState) {
        val manga = successState?.manga ?: return

        val flag = when (state) {
            TriState.DISABLED -> Manga.SHOW_ALL
            TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_DOWNLOADED
            TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_NOT_DOWNLOADED
        }

        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetDownloadedFilter(manga, flag)
        }
    }

    /**
     * Sets the bookmark filter and requests an UI update.
     * @param state whether to display only bookmarked chapters or all chapters.
     */
    fun setBookmarkedFilter(state: TriState) {
        val manga = successState?.manga ?: return

        val flag = when (state) {
            TriState.DISABLED -> Manga.SHOW_ALL
            TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_BOOKMARKED
            TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_NOT_BOOKMARKED
        }

        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetBookmarkFilter(manga, flag)
        }
    }

    /**
     * Sets the active display mode.
     * @param mode the mode to set.
     */
    fun setDisplayMode(mode: Long) {
        val manga = successState?.manga ?: return

        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetDisplayMode(manga, mode)
        }
    }

    /**
     * Sets the sorting method and requests an UI update.
     * @param sort the sorting mode.
     */
    fun setSorting(sort: Long) {
        val manga = successState?.manga ?: return

        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetSortingModeOrFlipOrder(manga, sort)
        }
    }

    fun setCurrentSettingsAsDefault(applyToExisting: Boolean) {
        val manga = successState?.manga ?: return
        screenModelScope.launchNonCancellable {
            libraryPreferences.setChapterSettingsDefault(manga)
            if (applyToExisting) {
                setMangaDefaultChapterFlags.awaitAll()
            }
            snackbarHostState.showSnackbar(message = context.stringResource(MR.strings.chapter_settings_updated))
        }
    }

    fun resetToDefaultSettings() {
        val manga = successState?.manga ?: return
        screenModelScope.launchNonCancellable {
            setMangaDefaultChapterFlags.await(manga)
        }
    }

    fun toggleSelection(
        item: ChapterList.Item,
        selected: Boolean,
        fromLongPress: Boolean = false,
    ) {
        updateSuccessState { successState ->
            // KMK -->
            val selectedIndex = successState.processedChapters.indexOfFirst { it.id == item.chapter.id }
            if (selectedIndex < 0) return@updateSuccessState successState
            val selectedItem = successState.processedChapters[selectedIndex]
            if (selectedItem.selected == selected) return@updateSuccessState successState
            // KMK <--

            val newChapters = successState.processedChapters.toMutableList().apply {
                val firstSelection = none { it.selected }
                // KMK -->
                // The list can change between two selections (reload, filter, sort), so read the first and last
                // selected index from it rather than trusting the ones stored at the last selection
                selectedPositions[0] = indexOfFirst { it.selected }
                selectedPositions[1] = indexOfLast { it.selected }
                // KMK <--
                set(selectedIndex, selectedItem.copy(selected = selected))
                selectedChapterIds.addOrRemove(item.id, selected)

                if (selected && fromLongPress) {
                    if (firstSelection) {
                        selectedPositions[0] = selectedIndex
                        selectedPositions[1] = selectedIndex
                    } else {
                        // Try to select the items in-between when possible
                        val range: IntRange
                        if (selectedIndex < selectedPositions[0]) {
                            range = selectedIndex + 1..<selectedPositions[0]
                            selectedPositions[0] = selectedIndex
                        } else if (selectedIndex > selectedPositions[1]) {
                            range = (selectedPositions[1] + 1)..<selectedIndex
                            selectedPositions[1] = selectedIndex
                        } else {
                            // Just select itself
                            range = IntRange.EMPTY
                        }

                        range.forEach {
                            val inBetweenItem = get(it)
                            if (!inBetweenItem.selected) {
                                selectedChapterIds.add(inBetweenItem.id)
                                set(it, inBetweenItem.copy(selected = true))
                            }
                        }
                    }
                } else if (!fromLongPress) {
                    if (!selected) {
                        if (selectedIndex == selectedPositions[0]) {
                            selectedPositions[0] = indexOfFirst { it.selected }
                        } else if (selectedIndex == selectedPositions[1]) {
                            selectedPositions[1] = indexOfLast { it.selected }
                        }
                    } else {
                        if (selectedIndex < selectedPositions[0]) {
                            selectedPositions[0] = selectedIndex
                        } else if (selectedIndex > selectedPositions[1]) {
                            selectedPositions[1] = selectedIndex
                        }
                    }
                }
            }
            successState.copy(chapters = newChapters)
        }
    }

    fun toggleAllSelection(selected: Boolean) {
        updateSuccessState { successState ->
            val newChapters = successState.chapters.map {
                selectedChapterIds.addOrRemove(it.id, selected)
                it.copy(selected = selected)
            }
            selectedPositions[0] = -1
            selectedPositions[1] = -1
            successState.copy(chapters = newChapters)
        }
    }

    fun selectChaptersByRead(read: Boolean) {
        updateSuccessState { successState ->
            val matchingIds = successState.processedChapters
                .filter { it.chapter.read == read }
                .mapTo(hashSetOf()) { it.id }
            selectedChapterIds.clear()
            selectedChapterIds.addAll(matchingIds)
            selectedPositions[0] = -1
            selectedPositions[1] = -1
            successState.copy(chapters = successState.chapters.map { it.copy(selected = it.id in matchingIds) })
        }
    }

    fun invertSelection() {
        updateSuccessState { successState ->
            val newChapters = successState.chapters.map {
                selectedChapterIds.addOrRemove(it.id, !it.selected)
                it.copy(selected = !it.selected)
            }
            selectedPositions[0] = -1
            selectedPositions[1] = -1
            successState.copy(chapters = newChapters)
        }
    }

    // Chapters list - end

    // Track sheet - start

    private fun observeTrackers() {
        val state = successState
        val manga = state?.manga ?: return

        screenModelScope.launchIO {
            combine(
                getTracks.subscribe(manga.id).catch { logcat(LogPriority.ERROR) { "Manga tracker stream failed" } },
                trackerManager.loggedInTrackersFlow(),
                localTrackerRepository.observeWorkIdBySourceUrl(manga.source, manga.url),
                this@MangaScreenModel.state.filterIsInstance<State.Success>().map { it.source }.distinctUntilChanged(),
            ) { mangaTracks, loggedInTrackers, localWorkId, registeredSource ->
                // Show only if the service supports this manga's source
                // KMK -->
                val supportedTrackers = registeredSource.let { source ->
                    val sources = if (source is MergedSource) {
                        state.mergedData?.sources ?: emptyList()
                    } else {
                        listOf(source)
                    }
                    loggedInTrackers.filter { (it as? EnhancedTracker)?.accept(sources) ?: true }
                }
                // KMK <--
                val supportedTrackerIds = supportedTrackers.map { it.id }.toHashSet()
                val supportedTrackerTracks = mangaTracks.filter { it.trackerId in supportedTrackerIds }
                Triple(
                    supportedTrackerTracks,
                    supportedTrackers,
                    hasLocalTracking(manga, localWorkId),
                )
            }
                // SY -->
                .map { (tracks, supportedTrackers, hasLocalTracking) ->
                    val supportedTrackerTracks = if (manga.source in mangaDexSourceIds ||
                        state.mergedData?.manga?.values.orEmpty().any {
                            it.source in mangaDexSourceIds
                        }
                    ) {
                        val mdTrack = supportedTrackers.firstOrNull { it is MdList }
                        when {
                            mdTrack == null -> {
                                tracks
                            }
                            // KMK: auto track MangaDex
                            mdTrack.id !in tracks.map { it.trackerId } -> {
                                createMdListTrack()?.let { tracks + it } ?: tracks
                            }
                            else -> tracks
                        }
                    } else {
                        tracks
                    }
                    Pair(
                        supportedTrackerTracks
                            .filter {
                                it.trackerId != trackerManager.mdList.id ||
                                    it.status != FollowStatus.UNFOLLOWED.long
                            }
                            .size + if (hasLocalTracking) 1 else 0,
                        supportedTrackers.isNotEmpty() || hasLocalTracking,
                    )
                }
                // SY <--
                .flowWithLifecycle(lifecycle)
                .distinctUntilChanged()
                .collectLatest { (trackingCount, hasLoggedInTrackers) ->
                    updateSuccessState {
                        it.copy(
                            trackingCount = trackingCount,
                            hasLoggedInTrackers = hasLoggedInTrackers,
                        )
                    }
                }
        }
    }

    /** Keeps the manga screen's local-tracking indicator aligned with confirmed sibling sources. */
    private suspend fun hasLocalTracking(manga: Manga, exactWorkId: String?): Boolean {
        if (exactWorkId != null) return true
        if (!sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()) return false
        if (localTrackerRepository.isLocalTrackingExcluded(manga.source, manga.url)) return false
        return localTrackerRepository.hasTrackedSibling(manga, confirmedMangaGroupTargets.await(manga))
    }

    // SY -->
    private suspend fun createMdListTrack(): Track? {
        try {
            val state = successState!!
            val mdManga = state.manga.takeIf { it.source in mangaDexSourceIds }
                ?: state.mergedData?.manga?.values?.find { it.source in mangaDexSourceIds }
                ?: throw IllegalArgumentException("Entry does not belong to MangaDex")
            val track = trackerManager.mdList.createInitialTracker(state.manga, mdManga)
                .toDomainTrack(false)
                ?: throw IllegalStateException("Could not create initial track")
            insertTrack.await(track)
            /* KMK -->
            return TrackItem(
                getTracks.await(mangaId).first { it.trackerId == trackerManager.mdList.id },
                 trackerManager.mdList,
             )
            KMK <-- */
            return getTracks.await(mangaId).first { it.trackerId == trackerManager.mdList.id }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            xLogE("Failed to create MangaDex track", e)
            return null
        }
    }
    // SY <--

    // Track sheet - end

    sealed interface Dialog {
        data class ChangeCategory(
            val manga: Manga,
            val initialSelection: ImmutableList<CheckboxState<Category>>,
        ) : Dialog
        data class DeleteChapters(val chapters: List<Chapter>) : Dialog
        data class DuplicateManga(val manga: Manga, val duplicates: List<MangaWithChapterCount>) : Dialog
        data class Migrate(val target: Manga, val current: Manga) : Dialog
        data class SetFetchInterval(val manga: Manga) : Dialog

        // SY -->
        data class EditMangaInfo(val manga: Manga) : Dialog
        data class EditMergedSettings(val mergedData: MergedMangaData) : Dialog
        // SY <--

        // KMK -->
        data object ClearManga : Dialog
        data class ReadAgain(val trackerNames: List<String>) : Dialog
        // KMK <--

        // KMK v0.9.0
        data class DownloadFromScanlator(
            val branches: List<ScanlatorBranchPolicy.Branch>,
            val preselected: String?,
            // the one scanlator the filter shows now, if any
            val onlyBranch: String? = null,
            val submitting: Boolean = false,
            val errorMessage: String? = null,
            val settledChapterIds: Set<Long> = emptySet(),
        ) : Dialog

        data object SettingsSheet : Dialog
        data object TrackSheet : Dialog
        data object FullCover : Dialog
    }

    fun dismissDialog() {
        updateSuccessState { it.copy(dialog = null) }
    }

    fun showDeleteChapterDialog(chapters: List<Chapter>) {
        updateSuccessState { it.copy(dialog = Dialog.DeleteChapters(chapters)) }
    }

    fun showSettingsDialog() {
        updateSuccessState { it.copy(dialog = Dialog.SettingsSheet) }
    }

    fun showTrackDialog() {
        updateSuccessState { it.copy(dialog = Dialog.TrackSheet) }
    }

    fun showCoverDialog() {
        updateSuccessState { it.copy(dialog = Dialog.FullCover) }
    }

    // KMK: after Use as main, offer the old library entry only while it's still in the library
    fun offerMigrationFrom(oldMangaId: Long) {
        if (oldMangaId == mangaId) return
        screenModelScope.launchIO {
            while (true) {
                val available = state.filterIsInstance<State.Success>().first { it.dialog == null }
                val old = getManga.await(oldMangaId)?.takeIf { it.favorite } ?: return@launchIO
                val offered = withUIContext {
                    val current = successState ?: return@withUIContext false
                    if (current.dialog != null || current.manga.id != available.manga.id) return@withUIContext false
                    mutableState.compareAndSet(current, current.copy(dialog = Dialog.Migrate(target = current.manga, current = old)))
                }
                if (offered) return@launchIO
            }
        }
    }

    fun showMigrateDialog(duplicate: Manga) {
        val manga = successState?.manga ?: return
        updateSuccessState { it.copy(dialog = Dialog.Migrate(target = manga, current = duplicate)) }
    }

    fun setExcludedScanlators(excludedScanlators: Set<String>) {
        screenModelScope.launchIO {
            setExcludedScanlators.await(mangaId, excludedScanlators)
            // KMK -->
            hiddenChapters.refreshCopies(mangaId)
            // KMK <--
        }
    }

    // KMK -->
    fun setShowOnce(once: Boolean) {
        val manga = successState?.manga ?: return
        screenModelScope.launchNonCancellable {
            setMangaChapterFlags.awaitSetShowOnce(manga, once)
            hiddenChapters.refreshCopies(manga.id)
        }
    }

    fun hideChapters(chapters: List<Chapter>) {
        toggleAllSelection(false)
        screenModelScope.launchNonCancellable {
            hiddenChapters.hide(chapters)
            val result = snackbarHostState.showSnackbar(
                message = context.pluralStringResource(KMR.plurals.chapters_hidden, chapters.size, chapters.size),
                actionLabel = context.stringResource(MR.strings.action_undo),
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) hiddenChapters.show(chapters)
        }
    }

    fun bookmarkPage(page: PageBookmark, bookmarked: Boolean) {
        screenModelScope.launchNonCancellable { pageBookmarks.set(page.chapterId, page.page, bookmarked) }
    }

    fun showHiddenChapters(chapters: List<Chapter>) {
        screenModelScope.launchNonCancellable { hiddenChapters.show(chapters) }
    }
    // KMK <--

    fun setChapterLinePreference(chapter: Chapter) {
        val manga = successState?.manga ?: return
        if (manga.source == MERGED_SOURCE_ID || chapter.mangaId != manga.id) return
        screenModelScope.launchIO {
            chapterLinePreferenceRepository.save(
                ChapterLinePreference(
                    mangaId = manga.id,
                    sourceId = manga.source,
                    preferredScanlator = chapter.scanlator,
                    anchorChapterUrl = chapter.url,
                    anchorChapterNumber = chapter.chapterNumber.takeIf { it.isFinite() },
                    confirmedAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            hiddenChapters.refreshCopies(manga.id)
        }
    }

    fun resetChapterLinePreference() {
        val manga = successState?.manga ?: return
        if (manga.source == MERGED_SOURCE_ID) return
        screenModelScope.launchIO {
            chapterLinePreferenceRepository.clear(manga.id, manga.source)
            hiddenChapters.refreshCopies(manga.id)
        }
    }

    // SY -->
    fun showEditMangaInfoDialog() {
        updateSuccessState { it.copy(dialog = Dialog.EditMangaInfo(it.manga)) }
    }

    fun showEditMergedSettingsDialog() {
        val mergedData = successState?.mergedData ?: return
        updateSuccessState { it.copy(dialog = Dialog.EditMergedSettings(mergedData)) }
    }
    // SY <--

    // KMK -->
    fun showClearMangaDialog() {
        updateSuccessState { it.copy(dialog = Dialog.ClearManga) }
    }

    // KMK v0.8.21-fix2: local-tracking action ownership moved to
    // eu.kanade.tachiyomi.ui.manga.track.TrackInfoDialog.kt's own screen model -- Local is now a
    // peer entry inside the Tracking dialog itself, not a separate manga-detail action, so this
    // screen model no longer needs to own local-tracking state or writes. See TrackerEntry's doc.
    // KMK <--

    sealed interface State {
        @Immutable
        data class Loading(
            val title: String? = null,
            // KMK: the saved row already has the cover, so the placeholder can show it.
            val manga: Manga? = null,
            val failed: Boolean = false,
        ) : State

        @Immutable
        data class Success(
            val manga: Manga,
            val source: Source,
            val isFromSource: Boolean,
            val chapters: List<ChapterList.Item>,
            val availableScanlators: ImmutableSet<String>,
            val excludedScanlators: ImmutableSet<String>,
            // KMK -->
            val hiddenChapters: ImmutableList<Chapter> = persistentListOf(),
            val bookmarkedPages: ImmutableList<PageBookmark> = persistentListOf(),
            // KMK <--
            val trackingCount: Int = 0,
            val relatedStories: ImmutableList<RelatedStory> = persistentListOf(), // KMK
            val hasLoggedInTrackers: Boolean = false,
            val isRefreshingData: Boolean = false,
            val dialog: Dialog? = null,
            val hasPromptedToAddBefore: Boolean = false,
            val hideMissingChapters: Boolean = false,

            // SY -->
            val meta: RaisedSearchMetadata?,
            val mergedData: MergedMangaData?,
            val showRecommendationsInOverflow: Boolean,
            val showMergeInOverflow: Boolean,
            val showMergeWithAnother: Boolean,
            val pagePreviewsState: PagePreviewState,
            val alwaysShowReadingProgress: Boolean,
            val previewsRowCount: Int,
            // SY <--
            // KMK -->
            /**
             * status of fetching related mangas
             * - null: not started
             * - false: started & fetching
             * - true: finished
             */
            val isRelatedMangasFetched: Boolean? = null,
            /**
             * a list of <keyword, related mangas>
             */
            val relatedMangaCollection: List<RelatedManga>? = null,
            val seedColor: Color? = manga.asMangaCover().vibrantCoverColor?.let { Color(it) },
            val mangaTaste: MangaTaste? = null,
            /** Fences duplicate taps across setMangaTaste/clearMangaTaste -- see AUG-06. */
            val isTasteActionInProgress: Boolean = false,
            val chapterLinePreference: ChapterLinePreference? = null,
            // KMK <--
            // KMK <--
        ) : State {
            // KMK -->
            /** Once every chapter is read. A server that keeps the progress itself would mark them as read again. */
            val canReadAgain by lazy {
                chapters.isNotEmpty() && chapters.all { it.chapter.read } &&
                    Injekt.get<TrackerManager>().trackers.none { it is EnhancedTracker && it.accept(source) }
            }
            // KMK <--

            // KMK -->
            // KMK v0.8.21-fix2: AUG-02 redesign -- computed from the same reactive mangaTaste row
            // (getMangaTaste.subscribe(...) keeps it live) instead of a separately-tracked boolean
            // sourced from seenRecommendationMangaKeys. There is exactly one rating-family state per
            // manga now, so this can never disagree with mangaTaste.
            val isNotInterested: Boolean
                get() = mangaTaste?.rating == tachiyomi.domain.taste.model.MangaRating.NOT_INTERESTED.value
            /**
             * a value of null will be treated as still loading, so if all searching were failed and won't update
             * 'relatedMangaCollection` then we should return empty list
             */
            val relatedMangasSorted = relatedMangaCollection
                ?.sorted(manga)
                ?.removeDuplicates(manga)
                ?.filter { it.isVisible() }
                ?.isLoading(isRelatedMangasFetched)
                ?: if (isRelatedMangasFetched == true) emptyList() else null
            // KMK <--

            private var chapterLists = MangaChapterLists(chapters, manga, hideMissingChapters, hiddenChapters.map { it.chapterNumber })

            internal fun reuseChapterListFrom(previous: Success): Success {
                // Compare the actual chapter snapshot to include selection, merged rows and download status.
                if (this !== previous &&
                    chapters === previous.chapters &&
                    manga.source == previous.manga.source &&
                    manga.chapterFlags == previous.manga.chapterFlags &&
                    hideMissingChapters == previous.hideMissingChapters &&
                    hiddenChapters == previous.hiddenChapters // KMK
                ) {
                    chapterLists = previous.chapterLists
                }
                return this
            }

            internal fun reconcileChapterSelection(rebuilt: List<ChapterList.Item>): List<ChapterList.Item> {
                if (!isAnySelected) {
                    if (chapters == rebuilt) return chapters
                    if (rebuilt.none { it.selected }) return rebuilt
                }

                // The observer builds rows before updating state. Selection in a published row is
                // newer than the rebuild's snapshot. Newly visible rows keep their tracked selection.
                val selectedById = chapters.associate { it.id to it.selected }
                return rebuilt.map { row ->
                    val selected = selectedById[row.id] ?: row.selected
                    if (selected == row.selected) row else row.copy(selected = selected)
                }
            }

            internal val chapterPresentation by lazy { chapterLists.forDownloadFilter(manga.downloadedFilter) }

            val processedChapters: List<ChapterList.Item>
                get() = chapterPresentation.processedChapters

            val chapterListItems: List<ChapterList>
                get() = chapterPresentation.chapterListItems

            val isAnySelected: Boolean
                get() = chapterLists.isAnySelected

            val hasSeveralScanlatorBranches: Boolean
                get() = ScanlatorBranchPolicy.hasSeveralBranchNames(availableScanlators)

            // KMK -->
            /** Some chapters come from several groups, or are already shown once. */
            val canShowOnce: Boolean by lazy {
                manga.source != MERGED_SOURCE_ID &&
                    (manga.showsEachChapterOnce || chapters.map { it.chapter }.copiesFromOtherGroups(null).isNotEmpty())
            }
            // KMK <--

            val scanlatorFilterActive: Boolean
                get() = excludedScanlators.intersect(availableScanlators).isNotEmpty()

            val filterActive: Boolean
                get() = scanlatorFilterActive || manga.chaptersFiltered()
        }
    }
}

// The observer already checked the origin. The badge needs existence only, never a canonical work ID.
internal suspend fun LocalTrackerRepository.hasTrackedSibling(origin: Manga, targets: List<Manga>): Boolean {
    return targets.any { target ->
        if (target.source == origin.source && target.url == origin.url) return@any false
        val id = getWorkIdBySourceUrl(target.source, target.url) ?: return@any false
        getWork(id) != null
    }
}

// Repeated detail and queue emissions often leave every row unchanged. Compare all rendered inputs.
internal fun ChapterList.Item?.reuseOrBuildChapterItem(
    chapter: Chapter,
    downloadState: Download.State,
    downloadProgress: Int,
    selected: Boolean,
    sourceName: String?,
    showScanlator: Boolean,
): ChapterList.Item {
    if (this != null && this.chapter == chapter && this.downloadState == downloadState &&
        this.downloadProgress == downloadProgress && this.selected == selected &&
        this.sourceName == sourceName && this.showScanlator == showScanlator
    ) {
        return this
    }
    return ChapterList.Item(chapter, downloadState, downloadProgress, selected, sourceName, showScanlator)
}

private class MangaChapterLists(
    private val chapters: List<ChapterList.Item>,
    private val manga: Manga,
    private val hideMissingChapters: Boolean,
    private val hiddenNumbers: List<Double>, // KMK
) {
    private var lastPresentation: ChapterPresentation? = null

    val isAnySelected by lazy { chapters.fastAny { it.selected } }

    @Synchronized
    fun forDownloadFilter(downloadedFilter: TriState): ChapterPresentation {
        return lastPresentation?.takeIf { it.downloadedFilter == downloadedFilter }
            ?: ChapterPresentation(chapters, manga, hideMissingChapters, downloadedFilter, hiddenNumbers).also { lastPresentation = it }
    }
}

internal class ChapterPresentation(
    chapters: List<ChapterList.Item>,
    private val manga: Manga,
    hideMissingChapters: Boolean,
    val downloadedFilter: TriState,
    private val hiddenNumbers: List<Double> = emptyList(), // KMK
) {
    val processedChapters by lazy {
        chapters.applyFilters().toList()
            // KMK -->
            // safe-guard some edge-cases where chapters are duplicated some how on a merged entry
            .distinctBy { it.id }
        // KMK <--
    }

    val chapterListItems by lazy {
        if (hideMissingChapters) {
            return@lazy processedChapters
        }

        // KMK -->
        // Source order and upload dates don't guarantee a direction for chapter numbers.
        // A restarted sequence has no reliable boundary for a missing-chapter label.
        var descending: Boolean? = null
        if (manga.sorting != Manga.CHAPTER_SORTING_NUMBER) {
            var previous = -1
            for (item in processedChapters) {
                val number = item.chapter.chapterNumber
                if (!number.isFinite() || number < 0) continue
                val current = number.toInt()
                if (previous >= 0 && current != previous) {
                    val falls = current < previous
                    if (descending != null && descending != falls) return@lazy processedChapters
                    descending = falls
                }
                previous = current
            }
        }
        val numbersDescend = descending ?: manga.sortDescending()
        // KMK <--
        processedChapters.insertSeparators { before, after ->
            val (lowerChapter, higherChapter) = if (numbersDescend) {
                after to before
            } else {
                before to after
            }
            if (higherChapter == null) return@insertSeparators null

            if (lowerChapter == null) {
                floor(higherChapter.chapter.chapterNumber)
                    .toInt()
                    .minus(1)
                    .coerceAtLeast(0)
            } else {
                calculateChapterGap(higherChapter.chapter, lowerChapter.chapter)
            }
                // KMK --> a chapter the user hid isn't missing
                .minus(
                    hiddenNumbers.countBetween(lowerChapter?.chapter?.chapterNumber ?: 0.0, higherChapter.chapter.chapterNumber),
                )
                // KMK <--
                .takeIf { it > 0 }
                ?.let { missingCount ->
                    ChapterList.MissingCount(
                        id = "${lowerChapter?.id}-${higherChapter.id}",
                        count = missingCount,
                    )
                }
        }
    }

    val lastReadChapterTarget by lazy {
        LastReadChapterTargetPolicy.resolve(chapterListItems, manga.sortDescending())
    }

    /**
     * Applies the view filters to the list of chapters obtained from the database.
     * @return an observable of the list of chapters filtered and sorted.
     */
    private fun List<ChapterList.Item>.applyFilters(): Sequence<ChapterList.Item> {
        val isLocalManga = manga.isLocal()
        val unreadFilter = manga.unreadFilter
        val bookmarkedFilter = manga.bookmarkedFilter
        val compareChapters by lazy(LazyThreadSafetyMode.NONE) { getChapterSort(manga) }
        return asSequence()
            .filter { (chapter) -> applyFilter(unreadFilter) { !chapter.read } }
            .filter { (chapter) -> applyFilter(bookmarkedFilter) { chapter.bookmark } }
            .filter { applyFilter(downloadedFilter) { it.isDownloaded || isLocalManga } }
            .sortedWith { (chapter1), (chapter2) -> compareChapters(chapter1, chapter2) }
    }
}

// KMK: labels depend on language and evaluation preferences. Reuse them only within this chapter snapshot.
internal fun indexChapterSourceNames(sources: List<Source>, label: (Source) -> String): Map<Long, Lazy<String>> {
    if (sources.isEmpty()) return emptyMap()
    return buildMap {
        for (source in sources) {
            getOrPut(source.id) { lazy(LazyThreadSafetyMode.NONE) { label(source) } }
        }
    }
}

internal fun indexMangaChapterDownloads(queue: List<Download>): Map<Long, Download> = buildMap {
    queue.forEach { download -> putIfAbsent(download.chapter.id, download) }
}

// SY -->
data class MergedMangaData(
    val references: List<MergedMangaReference>,
    val manga: Map<Long, Manga>,
    val sources: List<Source>,
)
// SY <--

@Immutable
sealed class ChapterList {
    @Immutable
    data class MissingCount(
        val id: String,
        val count: Int,
    ) : ChapterList()

    @Immutable
    data class Item(
        val chapter: Chapter,
        val downloadState: Download.State,
        val downloadProgress: Int,
        val selected: Boolean = false,
        // SY -->
        val sourceName: String?,
        val showScanlator: Boolean,
        // SY <--
    ) : ChapterList() {
        val id = chapter.id
        val isDownloaded = downloadState == Download.State.DOWNLOADED
    }
}

// SY -->
sealed interface PagePreviewState {
    data object Unused : PagePreviewState
    data object Loading : PagePreviewState
    data class Success(val pagePreviews: List<PagePreview>) : PagePreviewState
    data class Error(val error: Throwable) : PagePreviewState
}
// SY <--

// KMK -->
internal suspend fun awaitMangaSources(
    ready: kotlinx.coroutines.flow.StateFlow<Boolean>,
    hasCachedDetails: Boolean = false,
): Boolean = ready.value || (!hasCachedDetails && kotlinx.coroutines.withTimeoutOrNull(2_000L) { ready.first { it } } == true)

internal class RelatedMangaFetchGate {
    private val mutex = Mutex()

    fun tryEnter(): Boolean = mutex.tryLock()

    fun exit() {
        mutex.unlock()
    }
}

sealed interface RelatedManga {
    data object Loading : RelatedManga

    data class Success(
        val keyword: String,
        val mangaList: List<Manga>,
    ) : RelatedManga {
        val isEmpty: Boolean
            get() = mangaList.isEmpty()

        companion object {
            suspend fun fromPair(
                pair: Pair<String, List<SManga>>,
                toManga: suspend (mangaList: List<SManga>) -> List<Manga>,
            ) = Success(pair.first, toManga(pair.second))
        }
    }

    fun isVisible(): Boolean {
        return this is Loading || (this is Success && !this.isEmpty)
    }

    companion object {
        internal fun List<RelatedManga>.sorted(manga: Manga): List<RelatedManga> {
            val success = filterIsInstance<Success>()
            val loading = filterIsInstance<Loading>()
            val title = manga.title.lowercase()
            val ogTitle = manga.ogTitle.lowercase()
            return success.filter { it.keyword.isEmpty() } +
                success.filter { it.keyword.lowercase() == title } +
                success.filter { it.keyword.lowercase() == ogTitle && ogTitle != title } +
                success.filter { it.keyword.isNotEmpty() && it.keyword.lowercase() !in listOf(title, ogTitle) }
                    .sortedByDescending { it.keyword.length }
                    .sortedBy { it.mangaList.size } +
                loading
        }

        internal fun List<RelatedManga>.removeDuplicates(manga: Manga): List<RelatedManga> {
            val mangaIds = HashSet<Long>().apply { add(manga.id) }

            return map { relatedManga ->
                if (relatedManga is Success) {
                    Success(
                        relatedManga.keyword,
                        relatedManga.mangaList
                            .filter { mangaIds.add(it.id) },
                    )
                } else {
                    relatedManga
                }
            }
        }

        internal fun List<RelatedManga>.isLoading(isRelatedMangaFetched: Boolean?): List<RelatedManga> {
            return if (isRelatedMangaFetched == false) this + listOf(Loading) else this
        }
    }
}
// KMK <--

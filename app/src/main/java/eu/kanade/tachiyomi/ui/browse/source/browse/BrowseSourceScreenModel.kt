package eu.kanade.tachiyomi.ui.browse.source.browse

import android.app.Application
import android.content.res.Configuration
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.map
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import dev.icerock.moko.resources.StringResource
import eu.kanade.core.preference.asState
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.interactor.GetExhSavedSearch
import eu.kanade.domain.source.interactor.GetIncognitoState
import eu.kanade.domain.source.interactor.ToggleIncognito
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.presentation.util.ioCoroutineScope
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.DebugBrowseFixtureSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.getOrThrowSourceRuntimeException
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.online.MetadataSource
import eu.kanade.tachiyomi.source.online.all.MangaDex
import eu.kanade.tachiyomi.util.removeCovers
import eu.kanade.tachiyomi.util.system.toast
import exh.log.xLogE
import exh.metadata.metadata.RaisedSearchMetadata
import exh.recs.ForYouBrowseRestrictionContext
import exh.recs.ForYouBrowseRestrictions
import exh.recs.ForYouExclusionRead
import exh.recs.MangaTasteKey
import exh.recs.forYouExclusionReader
import exh.source.EH_PACKAGE
import exh.source.ExhPreferences
import exh.source.LOCAL_SOURCE_PACKAGE
import exh.source.getMainSource
import exh.source.isEhBasedSource
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import logcat.LogPriority
import mihon.domain.source.interactor.UpdateMangaFromRemote
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.interactor.SetMangaDefaultChapterFlags
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetDuplicateLibraryManga
import tachiyomi.domain.manga.interactor.GetFlatMetadataById
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.manga.model.toMangaUpdate
import tachiyomi.domain.source.interactor.DeleteSavedSearchById
import tachiyomi.domain.source.interactor.GetRemoteManga
import tachiyomi.domain.source.interactor.InsertSavedSearch
import tachiyomi.domain.source.model.EXHSavedSearch
import tachiyomi.domain.source.model.SavedSearch
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.repository.SourcePagingSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetChapterCountsByMangaIds
import tachiyomi.i18n.sy.SYMR
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import xyz.nulldev.ts.api.http.serializer.FilterSerializer
import java.time.Instant
import eu.kanade.tachiyomi.source.model.Filter as SourceModelFilter

// See
// BrowseSourceScreenModel.createSourcePagingSource for call site and rationale.
internal fun selectBrowseSourcePagingSource(
    isDebugBuild: Boolean,
    sourceId: Long,
    fixtureModeEnabled: Boolean,
    realPagingSourceProvider: () -> SourcePagingSource,
    fixturePagingSourceProvider: () -> SourcePagingSource,
): SourcePagingSource =
    if (shouldUseBrowseFixture(isDebugBuild, sourceId) && fixtureModeEnabled) {
        fixturePagingSourceProvider()
    } else {
        realPagingSourceProvider()
    }

internal fun shouldUseBrowseFixture(
    isDebugBuild: Boolean,
    sourceId: Long,
): Boolean = isDebugBuild && sourceId == DebugBrowseFixtureSource.ID

internal fun restoreBrowseSourceFilters(
    filters: FilterList,
    filtersJson: String,
    serializer: FilterSerializer,
): Boolean {
    val saved = runCatching { Json.decodeFromString<JsonArray>(filtersJson) }.getOrNull() ?: return false
    return serializer.deserializeIfCompatible(filters, saved)
}

internal fun resetBrowseSourceFilters(
    filters: FilterList,
    inheritedFiltersJson: String?,
    serializer: FilterSerializer,
): FilterList {
    inheritedFiltersJson?.let { restoreBrowseSourceFilters(filters, it, serializer) }
    return filters
}

internal fun restoreBrowseSourceVisitFilters(
    filters: FilterList,
    visitFiltersJson: String?,
    inheritedFiltersJson: String?,
    serializer: FilterSerializer,
): Boolean {
    if (visitFiltersJson != null && restoreBrowseSourceFilters(filters, visitFiltersJson, serializer)) {
        return true
    }
    return inheritedFiltersJson?.let { restoreBrowseSourceFilters(filters, it, serializer) } ?: false
}

// KMK -->
/**
 * Every loaded source can be browsed, including Local source, which is a plain [Source] rather than a
 * `CatalogueSource`. Only a [StubSource] (an extension that is still loading or not installed) cannot.
 */
internal fun isBrowsableSource(source: Source): Boolean = source !is StubSource

internal suspend fun SourceManager.awaitBrowsableSource(sourceId: Long): Source =
    get(sourceId)?.takeIf(::isBrowsableSource) ?: sources
        .mapNotNull { sources -> sources.firstOrNull { it.id == sourceId && isBrowsableSource(it) } }
        .first()
// KMK <--

open class BrowseSourceScreenModel(
    /* KMK --> */
    protected /* KMK <-- */ val sourceId: Long,
    listingQuery: String?,
    // SY -->
    private val filtersJson: String? = null,
    private val savedSearch: Long? = null,
    private val forYouRestrictionsJson: String? = null,
    private val visitFiltersJson: String? = null,
    // SY <--
    private val sourceManager: SourceManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val coverCache: CoverCache = Injekt.get(),
    private val getRemoteManga: GetRemoteManga = Injekt.get(),
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val setMangaCategories: SetMangaCategories = Injekt.get(),
    private val setMangaDefaultChapterFlags: SetMangaDefaultChapterFlags = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getChapterCounts: GetChapterCountsByMangaIds = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    private val addTracks: AddTracks = Injekt.get(),
    private val getIncognitoState: GetIncognitoState = Injekt.get(),
    // KMK -->
    private val toggleIncognito: ToggleIncognito = Injekt.get(),
    private val extensionManager: ExtensionManager = Injekt.get(),
    private val updateMangaFromRemote: UpdateMangaFromRemote = Injekt.get(),
    // KMK <--

    // SY -->
    exhPreferences: ExhPreferences = Injekt.get(),
    uiPreferences: UiPreferences = Injekt.get(),
    private val getFlatMetadataById: GetFlatMetadataById = Injekt.get(),
    private val deleteSavedSearchById: DeleteSavedSearchById = Injekt.get(),
    private val insertSavedSearch: InsertSavedSearch = Injekt.get(),
    private val getExhSavedSearch: GetExhSavedSearch = Injekt.get(),
    // SY <--
) : StateScreenModel<BrowseSourceScreenModel.State>(State(Listing.valueOf(listingQuery))) {

    var displayMode by sourcePreferences.sourceDisplayMode.asState(screenModelScope)

    // Keep the persisted debug fixture selector in the same state owner as the paging source.
    // The Browse route uses this value to select the matching rendered empty-state policy.
    val browseFixtureFailureMode by sourcePreferences.browseFixtureFailureMode().asState(screenModelScope)

    // The source can be rebound asynchronously when an extension or debug fixture becomes
    // available. Keep the visible Browse route in sync with that owner change so the error
    // surface evaluates the same source instance that created the paging request.
    var source by mutableStateOf(sourceManager.getOrStub(sourceId))
        private set
    internal var isResolvingSource by mutableStateOf(!isBrowsableSource(source))
        private set

    // KMK v0.8.10-fix4 -->
    /**
     * Confirmed live-device crash: `source.getFilterList()` was called directly, unguarded, from
     * this screen model's `init` block -- meaning opening *any* Browse source screen for a source
     * whose extension throws a [LinkageError] the first time a method lazily touches a missing
     * runtime dependency (confirmed: the installed Asura Scans extension, `NoClassDefFoundError:
     * okhttp3.zstd.Zstd`) crashed immediately on screen construction. `getFilterList()` is declared
     * directly on the base `Source` interface (not `CatalogueSource`-specific), so no cast is
     * needed here.
     *
     * Routes through the shared [SourceRuntime] boundary (not a local `catch(Error)` band-aid) per
     * the fix4 plan's explicit instruction. Falls back to an empty [FilterList] on any recoverable
     * source-runtime failure -- every call site already tolerated an empty/default filter list, so
     * this preserves existing behavior for the non-crash case exactly.
     */
    private fun safeFilterList(src: Source = source): FilterList {
        // SourceRuntime rethrows an Error such as TODO(). Building filters starts when the screen opens, so any
        // failure shows no filters instead of crashing the app.
        return try {
            SourceRuntime.runBlockingSourceCall(src, SourceRuntimeOperation.FilterList) {
                getFilterList()
            }.getOrThrow()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            logcat(LogPriority.WARN) { "Browse source filter loading failed" }
            FilterList()
        }
    }
    // KMK <--

    // SY -->
    val ehentaiBrowseDisplayMode by exhPreferences.enhancedEHentaiView.asState(screenModelScope)

    val startExpanded by uiPreferences.expandFilters.asState(screenModelScope)

    private val filterSerializer = FilterSerializer()
    private val forYouRestrictionContext = ForYouBrowseRestrictionContext
        .decode(forYouRestrictionsJson)
        .withLiveTasteExclusions()
    val hasInvalidForYouRestrictionContext: Boolean get() = forYouRestrictionContext.isInvalid
    private val exclusionReader = forYouRestrictionContext.restrictions?.let { forYouExclusionReader(sourcePreferences) }
    internal val forYouExclusionRead = exclusionReader?.updates?.stateIn(
        screenModelScope,
        SharingStarted.WhileSubscribed(),
        ForYouExclusionRead.Loading,
    )

    internal fun retryForYouExclusions() {
        exclusionReader?.retry()
    }
    // SY <--

    // KMK -->
    var incognitoMode = mutableStateOf(getIncognitoState.await(source.id))
    // KMK <--

    init {
        // KMK -->
        screenModelScope.launch {
            val startup = if (isResolvingSource) {
                launch {
                    try {
                        sourceManager.awaitInitialization()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN, e) { "Browse source discovery failed" }
                    }
                    isResolvingSource = false
                }
            } else {
                null
            }

            val source = this@BrowseSourceScreenModel.source.takeIf(::isBrowsableSource)
                ?: sourceManager.awaitBrowsableSource(sourceId)
            startup?.cancel()
            // KMK <--

            val (defaultFilters, searchFilters) = withIOContext {
                val filters = safeFilterList(source)
                val searchFilters = if (state.value.listing is Listing.Search) safeFilterList(source) else null
                filters to searchFilters
            }
            this@BrowseSourceScreenModel.source = source
            isResolvingSource = false
            mutableState.update {
                val listing = it.listing
                val search = listing as? Listing.Search
                it.copy(
                    listing = search?.copy(filters = searchFilters ?: defaultFilters) ?: listing,
                    filters = defaultFilters,
                    toolbarQuery = search?.query,
                )
            }

            // SY -->
            val savedSearchId = savedSearch
            val jsonFilters = filtersJson
            val filters = state.value.filters
            if (savedSearchId != null) {
                val savedSearch = getExhSavedSearch.awaitOne(savedSearchId) { filters }
                if (savedSearch != null) {
                    search(
                        query = savedSearch.query,
                        filters = savedSearch.filterList,
                        // KMK -->
                        savedSearchId = savedSearchId,
                        // KMK <--
                    )
                }
            } else if (visitFiltersJson != null || jsonFilters != null) {
                val filtersRestored = restoreBrowseSourceVisitFilters(
                    filters = filters,
                    visitFiltersJson = visitFiltersJson,
                    inheritedFiltersJson = jsonFilters,
                    serializer = filterSerializer,
                )
                // A recommendation can outlive a source extension's filter schema. Keep the
                // source browse route useful by searching with its current defaults when the
                // temporary handoff cannot be decoded.
                search(filters = if (filtersRestored) filters else safeFilterList(source))
            }

            getExhSavedSearch.subscribe(source.id) { safeFilterList(source) }
                .map { it.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, EXHSavedSearch::name)) }
                .onEach { savedSearches ->
                    mutableState.update { it.copy(savedSearches = savedSearches.toImmutableList()) }
                }
                .launchIn(screenModelScope)
            // SY <--

            // KMK-->
            getIncognitoState.subscribe(sourceId)
                .onEach {
                    if (!it) sourcePreferences.lastUsedSource.set(source.id)
                    incognitoMode.value = it
                }
                .launchIn(screenModelScope)
            // KMK <--
        }
    }

    // KMK -->
    fun toggleIncognitoMode() {
        val packageName = when {
            source is StubSource -> null
            source.isLocal() -> LOCAL_SOURCE_PACKAGE
            source.isEhBasedSource() -> EH_PACKAGE
            else -> extensionManager.getExtensionPackage(sourceId)
        }
        packageName?.let {
            toggleIncognito.await(it, !incognitoMode.value)
        }
    }
    // KMK <--

    /**
     * Flow of Pager flow tied to [State.listing]
     */
    private val hideInLibraryItems = sourcePreferences.hideInLibraryItems.get()
    val mangaPagerFlowFlow = state.map { it.listing }
        .distinctUntilChanged()
        .map { listing ->
            val pages = Pager(PagingConfig(pageSize = 25)) {
                // SY -->
                createSourcePagingSource(listing.query ?: "", listing.filters)
                // SY <--
            }.flow.map { pagingData ->
                pagingData
                    .filter { (manga, _) -> forYouRestrictionContext.allows(manga) }
                    .filter { (manga, _) -> allowsForYouChapterCount(manga) }
                    .map { (manga, metadata) ->
                        getManga.subscribe(manga.url, manga.source)
                            .map { it ?: manga }
                            // SY -->
                            .combineMetadata(metadata)
                            // SY <--
                            .stateIn(ioCoroutineScope)
                    }
                    .filter { !hideInLibraryItems || !it.value.first.favorite }
            }
                .cachedIn(ioCoroutineScope)
            val read = forYouExclusionRead
            if (read == null) {
                pages
            } else {
                pages.combine(read) { pagingData, exclusionRead ->
                    val exclusions = exclusionRead.keys
                    pagingData.filter { item ->
                        val manga = item.value.first
                        exclusions != null && MangaTasteKey(manga.source, manga.url) !in exclusions
                    }
                }
            }
        }
        .stateIn(ioCoroutineScope, SharingStarted.Lazily, emptyFlow())

    private suspend fun allowsForYouChapterCount(manga: Manga): Boolean {
        val minimum = forYouRestrictionContext.restrictions?.minimumKnownChapterCount ?: return true
        if (minimum <= 0) return true

        return try {
            val localManga = getManga.await(manga.url, manga.source) ?: return true
            val count = getChapterCounts.await(listOf(localManga.id))[localManga.id]
            forYouRestrictionContext.restrictions?.allows(manga, count) != false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "For You local chapter-count filter failed open" }
            true
        }
    }

    fun getColumnsPreference(orientation: Int): GridCells {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        val columns = if (isLandscape) {
            libraryPreferences.landscapeColumns
        } else {
            libraryPreferences.portraitColumns
        }.get()
        return if (columns == 0) GridCells.Adaptive(128.dp) else GridCells.Fixed(columns)
    }

    // SY -->
    open fun Flow<Manga>.combineMetadata(metadata: RaisedSearchMetadata?): Flow<Pair<Manga, RaisedSearchMetadata?>> {
        val metadataSource = source.getMainSource<MetadataSource<*, *>>()
        return flatMapLatest { manga ->
            if (metadataSource != null) {
                getFlatMetadataById.subscribe(manga.id)
                    .map { flatMetadata ->
                        manga to (flatMetadata?.raise(metadataSource.metaClass) ?: metadata)
                    }
            } else {
                flowOf(manga to null)
            }
        }
    }
    // SY <--

    fun resetFilters() {
        // KMK -->
        val source = source
        // KMK <--
        if (!isBrowsableSource(source)) return

        // KMK -->
        setFilters(
            resetBrowseSourceFilters(
                filters = safeFilterList(source),
                inheritedFiltersJson = filtersJson.takeIf { forYouRestrictionContext.restrictions != null },
                serializer = filterSerializer,
            ),
        )

        reloadSavedSearches()
        // KMK <--
    }

    fun setListing(listing: Listing) {
        mutableState.update { it.copy(listing = listing, toolbarQuery = null) }
    }

    fun setFilters(filters: FilterList) {
        if (!isBrowsableSource(source)) return

        mutableState.update {
            it.copy(
                filters = filters,
            )
        }
    }

    fun serializeVisitFilters(filters: FilterList = state.value.filters): String? = runCatching {
        filterSerializer.serialize(filters).ifEmpty { null }?.let { Json.encodeToString(it) }
    }.getOrNull()

    fun search(
        query: String? = null,
        filters: FilterList? = null,
        // KMK -->
        savedSearchId: Long? = null,
        // KMK <--
    ) {
        // KMK -->
        val source = source
        // KMK <--

        if (!isBrowsableSource(source)) return
        // SY -->
        if (filters != null && filters !== state.value.filters) {
            // KMK -->
            setFilters(filters)
            // KMK <--
        }
        // SY <--
        val input = state.value.listing as? Listing.Search
            ?: Listing.Search(query = null, filters = safeFilterList(source))

        mutableState.update {
            it.copy(
                listing = input.copy(
                    query = query ?: input.query,
                    filters = filters ?: input.filters,
                    // KMK -->
                    savedSearchId = savedSearchId,
                    // KMK <--
                ),
                toolbarQuery = query ?: input.query,
            )
        }
    }

    fun searchGenre(genreName: String) {
        // KMK -->
        val source = source
        // KMK <--

        if (!isBrowsableSource(source)) return

        val defaultFilters = safeFilterList(source)
        var genreExists = false

        filter@ for (sourceFilter in defaultFilters) {
            if (sourceFilter is SourceModelFilter.Group<*>) {
                for (filter in sourceFilter.state) {
                    if (filter is SourceModelFilter<*> && filter.name.equals(genreName, true)) {
                        when (filter) {
                            is SourceModelFilter.TriState -> filter.state = 1
                            is SourceModelFilter.CheckBox -> filter.state = true
                            else -> {}
                        }
                        genreExists = true
                        break@filter
                    }
                }
            } else if (sourceFilter is SourceModelFilter.Select<*>) {
                val index = sourceFilter.values.filterIsInstance<String>()
                    .indexOfFirst { it.equals(genreName, true) }

                if (index != -1) {
                    sourceFilter.state = index
                    genreExists = true
                    break
                }
            }
        }

        mutableState.update {
            val listing = if (genreExists) {
                Listing.Search(query = null, filters = defaultFilters)
            } else {
                Listing.Search(query = genreName, filters = defaultFilters)
            }
            it.copy(
                filters = defaultFilters,
                listing = listing,
                toolbarQuery = listing.query,
            )
        }
    }

    /**
     * Adds or removes a manga from the library.
     *
     * @param manga the manga to update.
     */
    fun changeMangaFavorite(manga: Manga) {
        screenModelScope.launch {
            var new = manga.copy(
                favorite = !manga.favorite,
                dateAdded = when (manga.favorite) {
                    true -> 0
                    false -> Instant.now().toEpochMilli()
                },
            )

            if (!new.favorite) {
                new = new.removeCovers(coverCache)
            } else {
                setMangaDefaultChapterFlags.await(manga)
                addTracks.bindEnhancedTrackers(manga, source)
            }

            updateManga.await(new.toMangaUpdate())
            // KMK -->
            val fetchMetadataOnAdd = libraryPreferences.fetchMetadataOnAdd.get()
            val fetchChaptersOnAdd = libraryPreferences.fetchChaptersOnAdd.get()
            if (new.favorite && (fetchMetadataOnAdd || fetchChaptersOnAdd)) {
                withIOContext {
                    try {
                        // Use `manga` instead of `new` so its title got updated with source's remote details
                        // KMK v0.8.10-fix7: this was a genuine hole -- there was no catch(Error) at
                        // all here, so a raw NoClassDefFoundError from .getOrThrow() would have
                        // escaped uncaught. getOrThrowSourceRuntimeException() converts a recoverable
                        // extension failure into an Exception so the existing catch(Exception) below
                        // actually catches it.
                        updateMangaFromRemote(
                            source = source,
                            manga = manga,
                            fetchDetails = fetchMetadataOnAdd,
                            fetchChapters = fetchChaptersOnAdd,
                        ).getOrThrowSourceRuntimeException()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        logcat(LogPriority.ERROR) { "Browse metadata update failed" }
                    }
                }
            }
            // KMK <--
        }
    }

    fun addFavorite(manga: Manga) {
        screenModelScope.launch {
            val categories = getCategories()
            val defaultCategoryId = libraryPreferences.defaultCategory.get()
            val defaultCategory = categories.find { it.id == defaultCategoryId.toLong() }

            when {
                // Default category set
                defaultCategory != null -> {
                    moveMangaToCategories(manga, defaultCategory)

                    changeMangaFavorite(manga)
                }

                // Automatic 'Default' or no categories
                defaultCategoryId == 0 || categories.isEmpty() -> {
                    moveMangaToCategories(manga)

                    changeMangaFavorite(manga)
                }

                // Choose a category
                else -> {
                    val preselectedIds = getCategories.await(manga.id).map { it.id }
                    setDialog(
                        Dialog.ChangeMangaCategory(
                            manga,
                            categories.mapAsCheckboxState { it.id in preselectedIds }.toImmutableList(),
                        ),
                    )
                }
            }
        }
    }

    // SY -->
    open fun createSourcePagingSource(query: String, filters: FilterList): SourcePagingSource {
        // Pure decision
        // extracted to selectBrowseSourcePagingSource so the debug/release gating is directly
        // unit-testable. BuildConfig.DEBUG folds to `false` for every non-debug build type, so this
        // is unreachable and dead-code-eliminable outside a debug build regardless of the
        // preference value.
        //
        // Corrective pass 2026-08-03: this previously read
        // SourcePreferences.evaluationFixtureFailureMode() -- the Source-Evaluation-named
        // preference -- which meant any non-off Source Evaluation debug mode silently also
        // activated this unrelated Browse failure fixture. Now reads the separate
        // SourcePreferences.browseFixtureFailureMode() opt-in via BrowseDebugFixtureMode so the two
        // debug-only fixture systems can never cross-activate each other.
        return selectBrowseSourcePagingSource(
            isDebugBuild = BuildConfig.DEBUG,
            sourceId = sourceId,
            fixtureModeEnabled = shouldUseBrowseFixture(
                isDebugBuild = BuildConfig.DEBUG,
                sourceId = sourceId,
            ) && sourcePreferences.browseFixtureFailureMode().get() ==
                BrowseDebugFixtureMode.SOURCE_UNAVAILABLE.prefValue,
            realPagingSourceProvider = { getRemoteManga(sourceId, query, filters) },
            fixturePagingSourceProvider = { BrowseDeterministicFixturePagingSource() },
        )
    }
    // SY <--

    /**
     * Get user categories.
     *
     * @return List of categories, not including the default category
     */
    suspend fun getCategories(): List<Category> {
        return getCategories.subscribe()
            .firstOrNull()
            ?.filterNot { it.isSystemCategory }
            .orEmpty()
    }

    suspend fun getDuplicateLibraryManga(manga: Manga): List<MangaWithChapterCount> {
        return getDuplicateLibraryManga.invoke(manga)
    }

    private fun moveMangaToCategories(manga: Manga, vararg categories: Category) {
        moveMangaToCategories(manga, categories.filter { it.id != 0L }.map { it.id })
    }

    fun moveMangaToCategories(manga: Manga, categoryIds: List<Long>) {
        screenModelScope.launchIO {
            val previousCategoryIds = getCategories.await(manga.id).map { it.id }
            val undoEntry = exh.util.LibraryUndoRecorder.buildCategoriesEntry(
                sourcePreferences = sourcePreferences,
                mangaId = manga.id,
                previousCategoryIds = previousCategoryIds,
                newCategoryIds = categoryIds,
            )
            if (setMangaCategories.await(
                    mangaId = manga.id,
                    categoryIds = categoryIds.toList(),
                )
            ) {
                undoEntry?.let { exh.util.LibraryUndoJournal.record(it) }
            }
        }
    }

    fun openFilterSheet() {
        setDialog(Dialog.Filter)
    }

    fun setDialog(dialog: Dialog?) {
        mutableState.update { it.copy(dialog = dialog) }
    }

    fun setToolbarQuery(query: String?) {
        mutableState.update { it.copy(toolbarQuery = query) }
    }

    sealed class Listing(open val query: String?, open val filters: FilterList) {
        data object Popular : Listing(query = GetRemoteManga.QUERY_POPULAR, filters = FilterList())
        data object Latest : Listing(query = GetRemoteManga.QUERY_LATEST, filters = FilterList())
        data class Search(
            override val query: String?,
            override val filters: FilterList,
            // KMK -->
            val savedSearchId: Long? = null,
            // KMK <--
        ) : Listing(query = query, filters = filters)

        companion object {
            fun valueOf(query: String?): Listing {
                return when (query) {
                    GetRemoteManga.QUERY_POPULAR -> Popular
                    GetRemoteManga.QUERY_LATEST -> Latest
                    else -> Search(query = query, filters = FilterList()) // filters are filled in later
                }
            }
        }
    }

    sealed interface Dialog {
        data object Filter : Dialog
        data class RemoveManga(val manga: Manga) : Dialog
        data class AddDuplicateManga(val manga: Manga, val duplicates: List<MangaWithChapterCount>) : Dialog
        data class ChangeMangaCategory(
            val manga: Manga,
            val initialSelection: ImmutableList<CheckboxState.State<Category>>,
        ) : Dialog
        data class Migrate(val target: Manga, val current: Manga) : Dialog

        // SY -->
        data class DeleteSavedSearch(val idToDelete: Long, val name: String) : Dialog
        data class EditSavedSearch(val id: Long, val name: String, val currentSavedSearches: ImmutableList<String>) : Dialog // KMK
        data class CreateSavedSearch(val currentSavedSearches: ImmutableList<String>) : Dialog
        // SY <--
    }

    @Immutable
    data class State(
        val listing: Listing,
        val filters: FilterList = FilterList(),
        val toolbarQuery: String? = null,
        val dialog: Dialog? = null,
        // SY -->
        val savedSearches: ImmutableList<EXHSavedSearch> = persistentListOf(),
        val filterable: Boolean = true,
        // SY <--
    ) {
        val isUserQuery get() = listing is Listing.Search && !listing.query.isNullOrEmpty()
    }

    // KMK -->
    private fun reloadSavedSearches() {
        screenModelScope.launchIO {
            getExhSavedSearch.await(source.id) { safeFilterList(source) }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, EXHSavedSearch::name))
                .let { savedSearches ->
                    mutableState.update { it.copy(savedSearches = savedSearches.toImmutableList()) }
                }
        }
    }
    // KMK <--

    // EXH -->
    /** Show a dialog to enter name for new saved search */
    fun onSaveSearch() {
        screenModelScope.launchIO {
            val names = state.value.savedSearches.map { it.name }.toImmutableList()
            mutableState.update { it.copy(dialog = Dialog.CreateSavedSearch(names)) }
        }
    }

    /** Open a saved search */
    fun onSavedSearch(
        // KMK -->
        loadedSearch: EXHSavedSearch,
        // KMK <--
        onToast: (StringResource) -> Unit,
    ) {
        // KMK -->
        resetFilters()
        // KMK <--
        screenModelScope.launchIO {
            // KMK -->
            val source = source
            // KMK <--
            if (!isBrowsableSource(source)) return@launchIO

            // KMK -->
            val search = getExhSavedSearch.awaitOne(loadedSearch.id) { safeFilterList(source) } ?: loadedSearch
            // KMK <--

            if (search.filterList == null && state.value.filters.isNotEmpty()) {
                withUIContext {
                    onToast(SYMR.strings.save_search_invalid)
                }
                return@launchIO
            }

            val allDefault = search.filterList != null && search.filterList == safeFilterList(source)
            setDialog(null)

            val filters = search.filterList
                ?.takeUnless { allDefault }
                ?: safeFilterList(source)

            mutableState.update {
                it.copy(
                    listing = Listing.Search(
                        query = search.query,
                        filters = filters,
                        // KMK -->
                        savedSearchId = search.id,
                        // KMK <--
                    ),
                    filters = filters,
                    toolbarQuery = search.query,
                )
            }
        }
    }

    /** Show dialog to delete saved search */
    fun onSavedSearchPress(search: EXHSavedSearch) {
        // KMK -->
        mutableState.update { state ->
            val names = state.savedSearches.map { it.name }.toImmutableList()
            state.copy(dialog = Dialog.EditSavedSearch(search.id, search.name, names))
        }
    }

    fun askDeleteSearch(savedSearchId: Long, name: String) {
        mutableState.update { it.copy(dialog = Dialog.DeleteSavedSearch(savedSearchId, name)) }
    }

    fun renameSearch(savedSearchId: Long, name: String) {
        screenModelScope.launchNonCancellable { insertSavedSearch.rename(savedSearchId, name) }
        // KMK <--
    }

    /** Save a search */
    fun saveSearch(
        name: String,
    ) {
        // KMK -->
        val source = source
        // KMK <--
        if (!isBrowsableSource(source)) return
        screenModelScope.launchNonCancellable {
            val query = state.value.toolbarQuery?.takeUnless {
                it.isBlank() || it == GetRemoteManga.QUERY_POPULAR || it == GetRemoteManga.QUERY_LATEST
            }?.trim()
            val filterList = state.value.filters.ifEmpty { safeFilterList(source) }
            // KMK -->
            val search = SavedSearch(
                id = -1,
                source = source.id,
                name = name.trim(),
                query = query,
                filtersJson = runCatching {
                    filterSerializer.serialize(filterList).ifEmpty { null }?.let { Json.encodeToString(it) }
                }.getOrNull(),
            )
            val sameName = state.value.savedSearches.find { it.name == search.name }
            if (sameName != null) {
                insertSavedSearch.replace(sameName.id, search)
            } else {
                insertSavedSearch.await(search)
            }
            // KMK <--
        }
    }

    fun deleteSearch(savedSearchId: Long) {
        screenModelScope.launchNonCancellable {
            deleteSavedSearchById.await(savedSearchId)
        }
    }

    fun onMangaDexRandom(onRandomFound: (String) -> Unit) {
        screenModelScope.launchIO {
            // KMK -->
            // Nothing caught a failure here (offline, an error from MangaDex, an Error from the extension), which
            // crashed the app
            val random = try {
                source.getMainSource<MangaDex>()?.fetchRandomMangaUrl()
            } catch (e: Throwable) {
                // Rethrows only this coroutine's own cancellation: a CancellationException from the extension (its
                // own timeout) is a failure like any other
                ensureActive()
                this@BrowseSourceScreenModel.xLogE("Failed to get a random title from ${source.name}", e)
                val context = Injekt.get<Application>()
                withUIContext { context.toast(with(context) { e.formattedMessage }) }
                null
            } ?: return@launchIO
            // KMK <--
            onRandomFound(random)
        }
    }
    // EXH <--
}

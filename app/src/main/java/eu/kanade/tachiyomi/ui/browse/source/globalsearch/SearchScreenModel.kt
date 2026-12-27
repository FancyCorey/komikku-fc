package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.util.ioCoroutineScope
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import exh.log.xLogE
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mihon.domain.manga.model.toDomainManga
import tachiyomi.core.common.preference.toggle
import tachiyomi.core.common.util.QuerySanitizer.sanitize
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

abstract class SearchScreenModel(
    initialState: State = State(),
    sourcePreferences: SourcePreferences = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val extensionManager: ExtensionManager = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val preferences: SourcePreferences = Injekt.get(),
    private val forceAllSources: Boolean = false,
) : StateScreenModel<SearchScreenModel.State>(initialState) {

    private val coroutineDispatcher = Dispatchers.IO.limitedParallelism(5)
    private var searchJob: Job? = null

    // KMK -->
    /** Override in subclasses to cap results per source. Null = uncapped (normal global search). */
    protected open val perSourceResultLimit: Int? = null

    /** Other names to search for along with [query], each on its own, so their results never mix. */
    protected open suspend fun otherNames(query: String): List<String> = emptyList()

    // Numbers the searches, so a batch from one that a newer search replaced is never written into its items
    private var lastSearchId = 0

    // The channel of the running search, whose results wait there for the next batch
    private var pendingResults: ReceiveChannel<Pair<Source, SearchItemResult>>? = null
    // KMK <--

    private val enabledLanguages = sourcePreferences.enabledLanguages.get()
    private val disabledSources = sourcePreferences.disabledSources.get()
    protected val pinnedSources = sourcePreferences.pinnedSources.get()

    // KMK -->
    // Sort keys are built once per source: building them on every comparison of every sort pinned
    // the CPU when hundreds of sources returned results
    private val pinnedSourceIds = pinnedSources.mapNotNullTo(HashSet()) { it.toLongOrNull() }
    // Parsed once too: getEnabledSources() runs on the main thread each time the search screen recomposes
    private val disabledSourceIds = disabledSources.mapNotNullTo(HashSet()) { it.toLongOrNull() }
    // Keyed by instance, not ID, so a source replaced by an extension update gets its new name
    private val sourceSortNames = ConcurrentHashMap<Source, String>()

    protected val Source.isPinned: Boolean
        get() = id in pinnedSourceIds

    private val Source.sortName: String
        get() = sourceSortNames.getOrPut(this) { "${name.lowercase()} ($lang)" }
    // KMK <--

    private var lastQuery: String? = null
    private var lastSourceFilter: SourceFilter? = null
    private var lastSourceCategory: String? = null // KMK

    protected var extensionFilter: String? = null

    open val sortComparator = { map: Map<Source, SearchItemResult> ->
        compareBy<Source>(
            { (map[it] as? SearchItemResult.Success)?.isEmpty ?: true },
            // KMK -->
            { !it.isPinned },
            { it.sortName },
            // toSortedMap() drops keys that compare equal, so sources sharing a name and language need a unique tie-breaker
            { it.id },
            // KMK <--
        )
    }

    init {
        screenModelScope.launch {
            preferences.globalSearchFilterState.changes().collectLatest { state ->
                mutableState.update { it.copy(onlyShowHasResults = state) }
            }
        }
        // KMK -->
        screenModelScope.launch {
            preferences.globalSearchPinnedState.changes().collectLatest { state ->
                mutableState.update {
                    it.copy(sourceFilter = if (forceAllSources) SourceFilter.All else state)
                }
            }
        }
        // KMK <--
    }

    @Composable
    fun getManga(initialManga: Manga): androidx.compose.runtime.State<Manga> {
        return produceState(initialValue = initialManga) {
            getManga.subscribe(initialManga.url, initialManga.source)
                .filterNotNull()
                .collectLatest { manga ->
                    value = manga
                }
        }
    }

    open fun getEnabledSources(): List<Source> {
        return sourceManager.getVisibleSources()
            // KMK -->
            .filter { it.lang in enabledLanguages && it.id !in disabledSourceIds }
            // KMK <--
            .sortedWith(
                compareBy(
                    // KMK -->
                    // Runs on the main thread each time the search screen recomposes, through hasPinnedSources()
                    { !it.isPinned },
                    { it.sortName },
                    // KMK <--
                ),
            )
    }

    // KMK -->
    open fun hasPinnedSources(): Boolean = getEnabledSources().any { it.isPinned }

    fun shouldPinnedSourcesHidden() {
        if (!hasPinnedSources()) {
            preferences.globalSearchPinnedState.set(SourceFilter.All)
        }
    }
    // KMK <--

    private fun getSelectedSources(): List<Source> {
        val enabledSources = getEnabledSources()

        val filter = extensionFilter
        if (filter.isNullOrEmpty()) {
            return enabledSources
        }

        // SY -->
        val filteredSourceIds = extensionManager.installedExtensionsFlow.value
            .filter { it.pkgName == filter }
            .flatMap { it.sources }
            .map { it.id }
        return enabledSources.filter { it.id in filteredSourceIds }
        // SY <--
    }

    fun updateSearchQuery(query: String?) {
        mutableState.update { it.copy(searchQuery = query) }
    }

    fun setSourceFilter(filter: SourceFilter) {
        // Update the local state before searching. The preference flow is asynchronous, so
        // searching immediately after only writing the preference can otherwise reuse the old
        // filter and return without issuing the requested source search.
        mutableState.update { it.copy(sourceCategory = null) } // KMK
        mutableState.update { it.copy(sourceFilter = if (forceAllSources) SourceFilter.All else filter) }
        preferences.globalSearchPinnedState.set(filter)
        search()
    }

    // KMK -->
    /** Searches only the sources in this source category. It isn't remembered: the next search starts as usual. */
    fun setSourceCategory(category: String) {
        mutableState.update { it.copy(sourceCategory = category) }
        search()
    }
    // KMK <--

    fun toggleFilterResults() {
        preferences.globalSearchFilterState.toggle()
    }

    fun search() {
        val query = state.value.searchQuery
        val sourceFilter = state.value.sourceFilter
        val sourceCategory = state.value.sourceCategory // KMK

        if (query.isNullOrBlank()) return

        val sameQuery = this.lastQuery == query
        if (sameQuery && this.lastSourceFilter == sourceFilter && lastSourceCategory == sourceCategory) return
        // KMK: a search the user runs gives sources that kept failing another chance
        eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry.releaseHeld()

        this.lastQuery = query
        this.lastSourceFilter = sourceFilter
        lastSourceCategory = sourceCategory // KMK

        searchJob?.cancel()
        // KMK -->
        val searchId = ++lastSearchId
        // Results the cancelled search had received but not yet added to the state. They are reused with the
        // rest when the query is the same, so switching the source filter doesn't fetch them again.
        val queuedResults = generateSequence { pendingResults?.tryReceive()?.getOrNull() }.toMap()
        val results = Channel<Pair<Source, SearchItemResult>>(Channel.UNLIMITED)
        pendingResults = results
        // KMK <--

        val sources = getSelectedSources()

        // Reuse previous results if possible
        if (sameQuery) {
            val existingResults = state.value.items /* KMK --> */ + queuedResults /* KMK <-- */
            updateItems(
                sources
                    .associateWith { existingResults[it] ?: SearchItemResult.Loading }
                    .toPersistentMap(),
                // KMK -->
                searchId,
                // KMK <--
            )
        } else {
            updateItems(
                sources
                    .associateWith { SearchItemResult.Loading }
                    .toPersistentMap(),
                // KMK -->
                searchId,
                // KMK <--
            )
        }

        searchJob = ioCoroutineScope.launch {
            // KMK -->
            // Sources hand their results to a single collector, which adds them to the state in batches
            launch { collectResults(results, searchId) }
            val otherNames = otherNames(query)
            mutableState.update { if (it.searchId == searchId) it.copy(alsoSearched = otherNames) else it }
            // KMK <--
            sources.map { source ->
                async {
                    if (state.value.items[source] !is SearchItemResult.Loading) {
                        return@async
                    }

                    // Isolate recoverable extension failures before publishing their result in a batch.
                    val result = try {
                        SourceRuntime.run(source, SourceRuntimeOperation.Search, coroutineDispatcher) {
                            getSearchManga(1, query.sanitize(), getFilterList())
                        }
                        // KMK -->
                        // SourceRuntime rethrows an Error such as TODO(), which would fail the whole search and
                        // crash the app. A cancelled search sends nothing, as before, but a CancellationException
                        // of the source's own (its withTimeout) only fails that source instead of the search.
                    } catch (e: Throwable) {
                        ensureActive()
                        // Only its message is shown, so log its stack trace.
                        this@SearchScreenModel.xLogE("Search failed in ${source.name} (${source.lang}, ${source.id})", e)
                        Result.failure(e)
                        // KMK <--
                    }

                    result.fold(
                        onSuccess = { page ->
                            val titles = page.mangas
                                .map { it.toDomainManga(source.id) }
                                .distinctBy { it.url }
                                .let { networkToLocalManga(it) }
                                // KMK -->
                                .let { list -> perSourceResultLimit?.let(list::take) ?: list }
                                .let { list -> (list + searchOtherNames(source, otherNames)).distinctBy { it.url } }
                            // KMK <--

                            if (isActive) {
                                results.send(source to SearchItemResult.Success(titles))
                            }
                        },
                        onFailure = { throwable ->
                            if (isActive) {
                                results.send(source to SearchItemResult.Error(throwable))
                            }
                        },
                    )
                }
            }
                .awaitAll()
            // KMK -->
            results.close()
            // KMK <--
        }
    }

    // KMK -->
    /** What [source] has under the [names]. A name that fails adds nothing: the results of the typed one still show. */
    private suspend fun searchOtherNames(source: Source, names: List<String>): List<Manga> = names.flatMap { name ->
        try {
            SourceRuntime.run(source, SourceRuntimeOperation.Search, coroutineDispatcher) {
                getSearchManga(1, name.sanitize(), getFilterList())
            }.getOrNull()?.mangas.orEmpty()
                .map { it.toDomainManga(source.id) }
                .distinctBy { it.url }
                .let { networkToLocalManga(it) }
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            this@SearchScreenModel.xLogE("Search under another name failed in ${source.name}", e)
            emptyList()
        }
    }
    // KMK <--

    private fun updateItems(
        items: Map<Source, SearchItemResult>,
        // KMK -->
        searchId: Int,
        // KMK <--
    ) {
        mutableState.update {
            it.copy(
                items = items
                    .toSortedMap(sortComparator(items))
                    .toPersistentMap(),
                // KMK -->
                searchId = searchId,
                // KMK <--
            )
        }
    }

    // KMK -->
    /**
     * Adds each search result from [results] to the state until the channel is closed. Results that
     * arrive together are sorted into the list at once, and the list changes at most once per
     * [RESULTS_BATCH_INTERVAL]. [searchId] is the search the results belong to.
     *
     * Adding and sorting each result in its own `mutableState.update` made hundreds of sources finishing
     * together retry the sort on every IO thread, pinning the CPU, and recomposed the list once per source.
     */
    private suspend fun collectResults(results: ReceiveChannel<Pair<Source, SearchItemResult>>, searchId: Int) {
        for ((source, result) in results) {
            val batch = mutableMapOf(source to result)
            while (true) {
                batch += results.tryReceive().getOrNull() ?: break
            }
            putItems(batch, searchId)
            delay(RESULTS_BATCH_INTERVAL)
        }
    }

    private fun putItems(results: Map<Source, SearchItemResult>, searchId: Int) {
        // Read the items inside update {} so a result is never lost to another update (mihonapp/mihon#4037).
        // The collector is the only writer of the items during a search, so the sort only runs again when
        // another part of the state (the query being typed, a filter) changes at the same moment.
        mutableState.update { currentState ->
            // A batch from a search that a newer one replaced is dropped instead of being mixed into its results.
            // Checking the state's search ID inside update {} holds even when the new search wrote items equal to
            // the ones this batch read, which leaves the compare-and-set nothing to conflict with.
            if (currentState.searchId != searchId) return@update currentState
            val newItems = currentState.items.putAll(results)
            currentState.copy(
                items = newItems
                    .toSortedMap(sortComparator(newItems))
                    .toPersistentMap(),
            )
        }
    }
    // KMK <--

    fun setMigrateDialog(currentId: Long, target: Manga) {
        screenModelScope.launchIO {
            val current = getManga.await(currentId) ?: return@launchIO
            mutableState.update { it.copy(dialog = Dialog.Migrate(target, current)) }
        }
    }

    fun clearDialog() {
        mutableState.update { it.copy(dialog = null) }
    }

    @Immutable
    data class State(
        val from: Manga? = null,
        val searchQuery: String? = null,
        val sourceFilter: SourceFilter = SourceFilter.PinnedOnly,
        val onlyShowHasResults: Boolean = false,
        val items: PersistentMap<Source, SearchItemResult> = persistentMapOf(),
        val dialog: Dialog? = null,
        // KMK -->
        // The search the items belong to
        val searchId: Int = 0,
        /** Set while only the sources of one source category are searched. */
        val sourceCategory: String? = null,
        /** The group's other names, searched along with the query. */
        val alsoSearched: List<String> = emptyList(),
        // KMK <--
    ) {
        val progress: Int = items.count { it.value !is SearchItemResult.Loading }
        val total: Int = items.size
        val filteredItems = items.filter { (_, result) -> result.isVisible(onlyShowHasResults) }
            .toImmutableMap()
    }

    sealed interface Dialog {
        data class Migrate(val target: Manga, val current: Manga) : Dialog
    }

    // KMK -->
    internal companion object {
        val RESULTS_BATCH_INTERVAL = 200.milliseconds
    }
    // KMK <--
}

enum class SourceFilter {
    All,
    PinnedOnly,
}

sealed interface SearchItemResult {
    data object Loading : SearchItemResult

    data class Error(
        val throwable: Throwable,
    ) : SearchItemResult

    data class Success(
        val result: List<Manga>,
    ) : SearchItemResult {
        val isEmpty: Boolean
            get() = result.isEmpty()
    }

    fun isVisible(onlyShowHasResults: Boolean): Boolean {
        return !onlyShowHasResults || (this is Success && !this.isEmpty)
    }
}

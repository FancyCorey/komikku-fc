package eu.kanade.tachiyomi.ui.history

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Immutable
import androidx.compose.ui.util.fastFilter
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.core.util.insertSeparators
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.presentation.history.HistoryUiModel
import eu.kanade.tachiyomi.util.lang.toLocalDate
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.core.common.utils.mutate
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryChoices
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.interactor.GetNextChapters
import tachiyomi.domain.history.interactor.RemoveHistory
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.history.service.HistoryPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetDuplicateLibraryManga
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.LocalDate

class HistoryScreenModel(
    private val addTracks: AddTracks = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga = Injekt.get(),
    private val getHistory: GetHistory = Injekt.get(),
    private val getChapter: GetChapter = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getNextChapters: GetNextChapters = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val removeHistory: RemoveHistory = Injekt.get(),
    private val setMangaCategories: SetMangaCategories = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    val snackbarHostState: SnackbarHostState = SnackbarHostState(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val sourcePreferences: eu.kanade.domain.source.service.SourcePreferences = Injekt.get(),
    // KMK -->
    private val historyPreferences: HistoryPreferences = Injekt.get(),
    // KMK <--
) : StateScreenModel<HistoryScreenModel.State>(State()) {

    private val _events: Channel<Event> = Channel(Channel.UNLIMITED)
    val events: Flow<Event> = _events.receiveAsFlow()

    // KMK -->
    // First and last selected index in list
    private val selectedPositions: Array<Int> = arrayOf(-1, -1)
    // KMK <--

    init {
        screenModelScope.launch {
            // KMK -->
            combine(
                // KMK <--
                state.map { it.searchQuery }
                    .distinctUntilChanged(),
                // KMK -->
                getHistoryItemPreferenceFlow()
                    .distinctUntilChanged(),
            ) { query, itemPreferences -> query to itemPreferences }
                .flatMapLatest { (query, pref) ->
                    flow {
                        // A long history takes a moment to read, so the page starts with the last reads.
                        if (state.value.isLoading && query.isNullOrEmpty() && !pref.isActive) {
                            recentHistory().takeIf { it.isNotEmpty() }?.let { emit(it) }
                        }
                        emitAll(subscribeHistory(query, pref))
                    }
                        // KMK <--
                        .distinctUntilChanged()
                        .catch { error ->
                            logcat(LogPriority.ERROR, error)
                            _events.send(Event.InternalError)
                        }
                        .flowOn(Dispatchers.IO)
                }
                .collect { newList ->
                    mutableState.update {
                        it.copy(
                            // KMK -->
                            isLoading = false,
                            list = newList.toImmutableList(),
                            // KMK <--
                        )
                    }
                }
        }

        // KMK -->
        getHistoryItemPreferenceFlow()
            .map { it.isActive }
            .distinctUntilChanged()
            .onEach {
                mutableState.update { state ->
                    state.copy(hasActiveFilters = it)
                }
            }
            .launchIn(screenModelScope)
        // KMK <--
    }

    suspend fun getNextChapter(): Chapter? {
        return withIOContext {
            // KMK -->
            // Resume the top entry of the history list with the current search query and filters, not the latest
            // history: that one ignores them, so it can be a manga the list hides. Without filters or search, both
            // are the same entry. Query the database instead of reading `state.list`, which lags behind a search or
            // filter change and never loads if the history query fails. If this query fails, fall back to the list
            // on screen, which a failed query leaves as it was.
            val latestHistory = subscribeHistory(state.value.searchQuery, getHistoryItemPreferenceFlow().first())
                .catch { error ->
                    logcat(LogPriority.ERROR, error)
                    emit(state.value.list)
                }
                .first()
                .firstOrNull()
                ?: return@withIOContext null
            getNextChapters.await(latestHistory.mangaId, latestHistory.chapterId, onlyUnread = false).firstOrNull()
            // KMK <--
        }
    }

    fun getNextChapterForManga(mangaId: Long, chapterId: Long) {
        screenModelScope.launchIO {
            sendNextChapterEvent(getNextChapters.await(mangaId, chapterId, onlyUnread = false))
        }
    }

    fun openHistoryChapter(chapterId: Long) {
        screenModelScope.launchIO {
            _events.send(Event.OpenChapter(getChapter.await(chapterId)))
        }
    }

    private suspend fun sendNextChapterEvent(chapters: List<Chapter>) {
        val chapter = chapters.firstOrNull()
        _events.send(Event.OpenChapter(chapter))
    }

    // KMK -->
    fun removeFromHistory(toDelete: List<HistoryWithRelations>) {
        clearHistory(Event.EntriesCleared) { removeHistory.await(toDelete.map { it.id }) }
    }

    fun removeAllFromHistory(toDelete: List<HistoryWithRelations>) {
        clearHistory(Event.MangaHistoryCleared) { removeHistory.awaitManga(toDelete.map { it.mangaId }.distinct()) }
    }

    fun removeAllHistory() {
        clearHistory(Event.HistoryCleared) { removeHistory.awaitAll() }
    }

    private fun clearHistory(success: Event, write: suspend () -> Boolean) {
        val selection = state.value.selection
        screenModelScope.launch {
            val cleared = try {
                withIOContext { write() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e)
                false
            }
            if (cleared) {
                // Keep any new selection made while the database was busy.
                mutableState.update { current ->
                    val remaining = current.selection - selection
                    current.copy(selection = remaining, selectionMode = remaining.isNotEmpty())
                }
            }
            _events.send(if (cleared) success else Event.HistoryClearFailed)
        }
    }
    // KMK <--

    fun updateSearchQuery(query: String?) {
        mutableState.update { it.copy(searchQuery = query) }
    }

    fun setDialog(dialog: Dialog?) {
        mutableState.update { it.copy(dialog = dialog) }
    }

    /**
     * Get user categories.
     *
     * @return List of categories, not including the default category
     */
    suspend fun getCategories(): List<Category> {
        return getCategories.await().filterNot { it.isSystemCategory }
    }

    private fun moveMangaToCategory(mangaId: Long, categories: Category?) {
        val categoryIds = listOfNotNull(categories).map { it.id }
        moveMangaToCategory(mangaId, categoryIds)
    }

    private fun moveMangaToCategory(mangaId: Long, categoryIds: List<Long>) {
        screenModelScope.launchIO {
            val previousCategoryIds = getCategories.await(mangaId).map { it.id }
            val undoEntry = exh.util.LibraryUndoRecorder.buildCategoriesEntry(
                sourcePreferences = sourcePreferences,
                mangaId = mangaId,
                previousCategoryIds = previousCategoryIds,
                newCategoryIds = categoryIds,
            )
            if (setMangaCategories.await(mangaId, categoryIds)) {
                undoEntry?.let { exh.util.LibraryUndoJournal.record(it) }
            }
        }
    }

    fun moveMangaToCategoriesAndAddToLibrary(manga: Manga, categories: List<Long>) {
        moveMangaToCategory(manga.id, categories)
        if (manga.favorite) return

        screenModelScope.launchIO {
            updateManga.awaitUpdateFavorite(manga.id, true)
        }
    }

    private suspend fun getMangaCategoryIds(manga: Manga): List<Long> {
        return getCategories.await(manga.id)
            .map { it.id }
    }

    fun addFavorite(mangaId: Long) {
        screenModelScope.launchIO {
            val manga = getManga.await(mangaId) ?: return@launchIO

            val duplicates = getDuplicateLibraryManga(manga)
            if (duplicates.isNotEmpty()) {
                mutableState.update { it.copy(dialog = Dialog.DuplicateManga(manga, duplicates)) }
                return@launchIO
            }

            addFavorite(manga)
        }
    }

    fun addFavorite(manga: Manga) {
        screenModelScope.launchIO {
            // Move to default category if applicable
            val categories = getCategories()
            val defaultCategoryId = libraryPreferences.defaultCategory.get().toLong()
            val defaultCategory = categories.find { it.id == defaultCategoryId }

            when {
                // Default category set
                defaultCategory != null -> {
                    val result = updateManga.awaitUpdateFavorite(manga.id, true)
                    if (!result) return@launchIO
                    moveMangaToCategory(manga.id, defaultCategory)
                }

                // Automatic 'Default' or no categories
                defaultCategoryId == 0L || categories.isEmpty() -> {
                    val result = updateManga.awaitUpdateFavorite(manga.id, true)
                    if (!result) return@launchIO
                    moveMangaToCategory(manga.id, null)
                }

                // Choose a category
                else -> showChangeCategoryDialog(manga)
            }

            // Sync with tracking services if applicable
            addTracks.bindEnhancedTrackers(manga, sourceManager.getOrStub(manga.source))
        }
    }

    fun showMigrateDialog(target: Manga, current: Manga) {
        mutableState.update { currentState ->
            currentState.copy(dialog = Dialog.Migrate(target = target, current = current))
        }
    }

    private fun showChangeCategoryDialog(manga: Manga) {
        screenModelScope.launch {
            val categories = getCategories()
            val selection = getMangaCategoryIds(manga)
            mutableState.update { currentState ->
                currentState.copy(
                    dialog = Dialog.ChangeCategory(
                        manga = manga,
                        initialSelection = categories.mapAsCheckboxState { it.id in selection }.toImmutableList(),
                    ),
                )
            }
        }
    }

    // KMK -->
    data class HistorySelectionOptions(
        val selected: Boolean,
        val fromLongPress: Boolean = false,
    )

    fun toggleSelection(
        item: HistoryWithRelations,
        selectionOptions: HistorySelectionOptions,
    ) {
        val (selected, fromLongPress) = selectionOptions

        mutableState.update { state ->
            if (item.chapterId in state.selection == selected) return@update state
            val selectedIndex = state.list.indexOfFirst { it.chapterId == item.chapterId }
            if (selectedIndex < 0) return@update state

            val selection = state.selection.mutate { list ->
                state.list.run {
                    // The list can change between two selections (reload, search, filter), so read the first and
                    // last selected index from it rather than trusting the ones stored at the last selection. A
                    // selection whose items are all out of the list counts as a first one.
                    selectedPositions[0] = indexOfFirst { it.chapterId in list }
                    selectedPositions[1] = indexOfLast { it.chapterId in list }
                    val firstSelection = selectedPositions[0] < 0
                    if (selected) list.add(item.chapterId) else list.remove(item.chapterId)

                    if (firstSelection) {
                        // Since it can go into selectionMode from toolbar (without long press), we need to set both positions here
                        selectedPositions[0] = selectedIndex
                        selectedPositions[1] = selectedIndex
                    } else if (selected && fromLongPress) {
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
                            if (inBetweenItem.chapterId !in list) {
                                list.add(inBetweenItem.chapterId)
                            }
                        }
                    } else if (!fromLongPress) {
                        if (!selected) {
                            if (selectedIndex == selectedPositions[0]) {
                                selectedPositions[0] = indexOfFirst { it.chapterId in list }
                            } else if (selectedIndex == selectedPositions[1]) {
                                selectedPositions[1] = indexOfLast { it.chapterId in list }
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
            }
            state.copy(
                selection = selection,
                selectionMode = selected || selection.isNotEmpty(),
            )
        }
    }

    fun toggleAllSelection(selected: Boolean) {
        mutableState.update { state ->
            val selection = if (selected) {
                state.list.mapTo(mutableSetOf()) { it.chapterId }
            } else {
                emptySet()
            }
            selectedPositions[0] = -1
            selectedPositions[1] = -1
            state.copy(
                selection = selection,
                selectionMode = selected,
            )
        }
    }

    fun invertSelection() {
        mutableState.update { state ->
            val selection = state.selection.mutate { list ->
                state.list.forEach { item ->
                    if (!list.remove(item.chapterId)) list.add(item.chapterId)
                }
            }
            selectedPositions[0] = -1
            selectedPositions[1] = -1
            state.copy(selection = selection)
        }
    }

    fun toggleSelectionMode(newMode: Boolean? = null) {
        if (newMode == false || state.value.selectionMode) {
            toggleAllSelection(false)
        } else {
            mutableState.update { it.copy(selectionMode = newMode ?: !it.selectionMode) }
        }
    }
    // KMK <--

    // KMK -->
    private fun getHistoryItemPreferenceFlow(): Flow<ItemPreferences> {
        return combine(
            historyPreferences.filterUnfinishedManga.changes(),
            historyPreferences.filterUnfinishedChapter.changes(),
            historyPreferences.filterNonLibraryManga.changes(),
            categoryFilterFlow(),
        ) { unfinishedManga, unfinishedChapter, nonLibraryManga, categories ->
            ItemPreferences(
                filterUnfinishedManga = unfinishedManga,
                filterUnfinishedChapter = unfinishedChapter,
                filterNonLibraryManga = nonLibraryManga,
                categories = categories,
            )
        }
    }

    /** The chosen categories that still exist, with the sub-categories that follow them. */
    private fun categoryFilterFlow(): Flow<CategoryFilter> = combine(
        libraryPreferences.historyCategoriesInclude.changes(),
        libraryPreferences.historyCategoriesExclude.changes(),
        ::Pair,
    )
        .flatMapLatest { (include, exclude) ->
            if (include.isEmpty() && exclude.isEmpty()) return@flatMapLatest flowOf(CategoryFilter())
            getCategories.subscribe().map { categories ->
                fun existing(ids: Set<String>) = categories.map { it.id }.filterTo(hashSetOf()) { it.toString() in ids }
                val choices = CategoryChoices(categories, included = existing(include), excluded = existing(exclude))
                CategoryFilter(included = choices.allIncluded, excluded = choices.allExcluded)
            }
        }
        .distinctUntilChanged()

    /** Only a head start: if it fails, the whole list still loads as usual. */
    private suspend fun recentHistory(): List<HistoryWithRelations> = try {
        getHistory.awaitRecent()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logcat(LogPriority.WARN, e) { "Recent history could not be read" }
        emptyList()
    }

    private fun subscribeHistory(query: String?, pref: ItemPreferences): Flow<List<HistoryWithRelations>> {
        return getHistory.subscribe(
            query ?: "",
            unfinishedManga = pref.filterUnfinishedManga.toBooleanOrNull(),
            unfinishedChapter = pref.filterUnfinishedChapter.toBooleanOrNull(),
            nonLibraryEntries = pref.filterNonLibraryManga.toBooleanOrNull(),
            includedCategories = pref.categories.included,
            excludedCategories = pref.categories.excluded,
        )
    }

    fun showFilterDialog() {
        mutableState.update { it.copy(dialog = Dialog.FilterSheet) }
    }

    @Immutable
    private data class ItemPreferences(
        val filterUnfinishedManga: TriState,
        val filterUnfinishedChapter: TriState,
        val filterNonLibraryManga: TriState,
        val categories: CategoryFilter,
    ) {
        val isActive: Boolean
            get() = listOf(filterUnfinishedManga, filterUnfinishedChapter, filterNonLibraryManga)
                .any { it != TriState.DISABLED } || categories.isActive
    }

    private data class CategoryFilter(val included: Set<Long> = emptySet(), val excluded: Set<Long> = emptySet()) {
        val isActive: Boolean get() = included.isNotEmpty() || excluded.isNotEmpty()
    }
    // KMK <--

    @Immutable
    data class State(
        val searchQuery: String? = null,
        // KMK -->
        val list: ImmutableList<HistoryWithRelations> = persistentListOf(),
        val isLoading: Boolean = true,
        // KMK <--
        val dialog: Dialog? = null,
        // KMk -->
        val selection: Set<Long> = emptySet(),
        val hasActiveFilters: Boolean = false,
        val selectionMode: Boolean = false,
    ) {
        val selected
            get() = list.fastFilter { it.chapterId in selection }

        fun getUiModel(): List<HistoryUiModel> {
            // KMK: A day can recur in a non-contiguous list, including preview data.
            val occurrences = mutableMapOf<LocalDate, Int>()
            return list.map { HistoryUiModel.Item(it) }
                .insertSeparators { before, after ->
                    val beforeDate = before?.item?.readAt?.time?.toLocalDate()
                    val afterDate = after?.item?.readAt?.time?.toLocalDate()
                    if (afterDate == null || beforeDate == afterDate) return@insertSeparators null
                    val occurrence = occurrences[afterDate] ?: 0
                    occurrences[afterDate] = occurrence + 1
                    HistoryUiModel.Header(afterDate, occurrence)
                }
        }
    }
    // KMK <--

    sealed interface Dialog {
        data object DeleteAll : Dialog
        // KMK -->
        data class Delete(val histories: List<HistoryWithRelations>) : Dialog {
            constructor(history: HistoryWithRelations) : this(listOf(history))
        }
        // KMK <--
        data class DuplicateManga(val manga: Manga, val duplicates: List<MangaWithChapterCount>) : Dialog
        data class ChangeCategory(
            val manga: Manga,
            val initialSelection: ImmutableList<CheckboxState<Category>>,
        ) : Dialog
        data class Migrate(val target: Manga, val current: Manga) : Dialog
        // KMK -->
        data object FilterSheet : Dialog
        // KMK <--
    }

    // KMK -->
    private fun TriState.toBooleanOrNull(): Boolean? {
        return when (this) {
            TriState.DISABLED -> null
            TriState.ENABLED_IS -> true
            TriState.ENABLED_NOT -> false
        }
    }
    // KMK <--

    sealed interface Event {
        data class OpenChapter(val chapter: Chapter?) : Event
        data object InternalError : Event
        data object EntriesCleared : Event
        data object MangaHistoryCleared : Event
        data object HistoryCleared : Event
        data object HistoryClearFailed : Event
    }
}

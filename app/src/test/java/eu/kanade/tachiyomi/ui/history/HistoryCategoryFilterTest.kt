package eu.kanade.tachiyomi.ui.history

import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModelStore
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.interactor.GetNextChapters
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.history.service.HistoryPreferences
import tachiyomi.domain.library.service.LibraryPreferences

@OptIn(ExperimentalCoroutinesApi::class, InternalVoyagerApi::class)
class HistoryCategoryFilterTest {

    private val main = Category(id = 1, name = "Manga", order = 0, flags = 0, hidden = false)
    private val sub = Category(id = 2, name = "Reading", order = 1, flags = 0, hidden = false, parentId = 1)
    private val categories = MutableStateFlow(listOf(main, sub))
    private val library = LibraryPreferences(FakePreferenceStore())
    private val repository = mockk<HistoryRepository>()
    private val getNextChapters = mockk<GetNextChapters>()

    private fun entry(id: Long) = mockk<HistoryWithRelations> {
        every { mangaId } returns id
        every { chapterId } returns id
    }

    @Test
    fun `a chosen category brings its sub-categories and marks the filter as active`() = runBlocking {
        val everything = listOf(entry(9), entry(8))
        val chosen = listOf(entry(8))
        val next = mockk<Chapter>()
        every { repository.getHistory("", null, null, null) } returns flowOf(everything)
        every { repository.getHistory("", null, null, null, setOf(1L, 2L), emptySet()) } returns flowOf(chosen)
        coEvery { getNextChapters.await(8L, 8L, onlyUnread = false) } returns listOf(next)
        withModel {
            assertEquals(everything, state.first { !it.isLoading }.list)
            assertFalse(state.value.hasActiveFilters)

            library.historyCategoriesInclude.set(setOf("1"))
            assertEquals(chosen, state.first { it.list.size == 1 }.list)
            assertTrue(state.first { it.hasActiveFilters }.hasActiveFilters)
            // Pressing History again resumes what the list shows on top
            assertEquals(next, getNextChapter())

            library.historyCategoriesInclude.set(emptySet())
            assertEquals(everything, state.first { it.list.size == 2 }.list)
            state.first { !it.hasActiveFilters }
        }
    }

    @Test
    fun `a chosen category that no longer exists hides nothing`() = runBlocking {
        val everything = listOf(entry(9))
        every { repository.getHistory("", null, null, null) } returns flowOf(everything)
        library.historyCategoriesInclude.set(setOf("77"))
        withModel {
            assertEquals(everything, state.first { !it.isLoading }.list)
            assertFalse(state.value.hasActiveFilters)
        }
    }

    @Test
    fun `the last reads show while the whole list is still loading, but never past a filter`() = runBlocking {
        val everything = listOf(entry(9), entry(8), entry(7))
        val recent = everything.take(1)
        val loaded = CompletableDeferred<Unit>()
        coEvery { repository.getRecentHistory(any()) } returns recent
        every { repository.getHistory("", null, null, null) } returns flow {
            loaded.await()
            emit(everything)
        }
        withModel {
            assertEquals(recent, state.first { !it.isLoading }.list)
            loaded.complete(Unit)
            assertEquals(everything, state.first { it.list.size == 3 }.list)
        }

        library.historyCategoriesInclude.set(setOf("2"))
        every { repository.getHistory("", null, null, null, setOf(2L), emptySet()) } returns flowOf(listOf(entry(7)))
        withModel { assertEquals(7L, state.first { !it.isLoading }.list.single().mangaId) }
        coVerify(exactly = 1) { repository.getRecentHistory(any()) }
    }

    private suspend fun withModel(check: suspend HistoryScreenModel.() -> Unit) {
        val holder = "history-category-test"
        val getCategories = mockk<GetCategories> { every { subscribe() } returns categories }
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val model = ScreenModelStore.getOrPut(holder, null) {
                HistoryScreenModel(
                    addTracks = mockk(),
                    getCategories = getCategories,
                    getDuplicateLibraryManga = mockk(),
                    getHistory = GetHistory(repository),
                    getChapter = mockk(),
                    getManga = mockk(),
                    getNextChapters = getNextChapters,
                    libraryPreferences = library,
                    removeHistory = mockk(),
                    setMangaCategories = mockk(),
                    updateManga = mockk(),
                    sourceManager = mockk(),
                    sourcePreferences = mockk(),
                    historyPreferences = HistoryPreferences(FakePreferenceStore()),
                )
            }
            withTimeout(5_000) { model.check() }
        } finally {
            try {
                ScreenModelStore.onDisposeNavigator(holder)
            } finally {
                Dispatchers.resetMain()
            }
        }
    }
}

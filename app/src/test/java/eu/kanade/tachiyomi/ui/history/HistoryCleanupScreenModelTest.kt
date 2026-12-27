package eu.kanade.tachiyomi.ui.history

import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModelStore
import eu.kanade.tachiyomi.ui.history.HistoryScreenModel.Event
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.interactor.RemoveHistory
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.history.service.HistoryPreferences
import tachiyomi.domain.library.service.LibraryPreferences

@OptIn(ExperimentalCoroutinesApi::class, InternalVoyagerApi::class)
class HistoryCleanupScreenModelTest {
    private val repository = mockk<HistoryRepository>()
    private val entry = mockk<HistoryWithRelations> {
        every { id } returns 11L
        every { chapterId } returns 22L
        every { mangaId } returns 33L
    }

    private val other = mockk<HistoryWithRelations> {
        every { id } returns 12L
        every { chapterId } returns 23L
        every { mangaId } returns 34L
    }

    @Test
    fun selectedEntriesRemainSelectedUntilASuccessfulRetry() = withModel {
        toggleSelection(entry, HistoryScreenModel.HistorySelectionOptions(selected = true))
        coEvery { repository.resetHistory(listOf(11L)) } returns false
        removeFromHistory(state.value.selected)
        assertEquals(Event.HistoryClearFailed, events.first())
        assertTrue(state.value.selectionMode)
        assertEquals(setOf(22L), state.value.selection)

        coEvery { repository.resetHistory(listOf(11L)) } returns true
        removeFromHistory(state.value.selected)
        assertEquals(Event.EntriesCleared, events.first())
        assertFalse(state.value.selectionMode)
        assertTrue(state.value.selection.isEmpty())
    }

    @Test
    fun allChaptersUsesMangaIdsAndReportsTheConfirmedScope() = withModel {
        coEvery { repository.resetHistoryByMangaIds(listOf(33L)) } returns false
        removeAllFromHistory(listOf(entry))
        assertEquals(Event.HistoryClearFailed, events.first())

        coEvery { repository.resetHistoryByMangaIds(listOf(33L)) } returns true
        removeAllFromHistory(listOf(entry))
        assertEquals(Event.MangaHistoryCleared, events.first())
    }

    @Test
    fun clearAllReportsFalseAndThrownFailuresBeforeSuccess() = withModel {
        coEvery { repository.deleteAllHistory() } returns false
        removeAllHistory()
        assertEquals(Event.HistoryClearFailed, events.first())
        coEvery { repository.deleteAllHistory() } throws IllegalStateException("unavailable")
        removeAllHistory()
        assertEquals(Event.HistoryClearFailed, events.first())
        coEvery { repository.deleteAllHistory() } returns true
        removeAllHistory()
        assertEquals(Event.HistoryCleared, events.first())
    }

    @Test
    fun completingASingleEntryDoesNotDiscardANewSelection() = withModel {
        val result = CompletableDeferred<Boolean>()
        coEvery { repository.resetHistory(listOf(11L)) } coAnswers { result.await() }
        removeFromHistory(listOf(entry))
        toggleSelection(other, HistoryScreenModel.HistorySelectionOptions(selected = true))
        result.complete(true)
        assertEquals(Event.EntriesCleared, events.first())
        assertEquals(setOf(23L), state.value.selection)
    }

    private fun withModel(check: suspend HistoryScreenModel.() -> Unit) = runBlocking {
        every { repository.getHistory("", null, null, null) } returns flowOf(listOf(entry, other))
        val holder = "history-cleanup-test"
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val model = ScreenModelStore.getOrPut(holder, null) {
                HistoryScreenModel(
                    addTracks = mockk(),
                    getCategories = mockk(),
                    getDuplicateLibraryManga = mockk(),
                    getHistory = GetHistory(repository),
                    getChapter = mockk(),
                    getManga = mockk(),
                    getNextChapters = mockk(),
                    libraryPreferences = LibraryPreferences(FakePreferenceStore()),
                    removeHistory = RemoveHistory(repository),
                    setMangaCategories = mockk(),
                    updateManga = mockk(),
                    sourceManager = mockk(),
                    sourcePreferences = mockk(),
                    historyPreferences = HistoryPreferences(FakePreferenceStore()),
                )
            }
            withTimeout(5_000) {
                model.state.first { !it.isLoading }
                model.check()
            }
        } finally {
            try {
                ScreenModelStore.onDisposeNavigator(holder)
            } finally {
                Dispatchers.resetMain()
            }
        }
    }
}

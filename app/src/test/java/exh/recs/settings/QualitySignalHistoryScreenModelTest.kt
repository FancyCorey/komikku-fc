package exh.recs.settings

import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModelStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.interactor.DeleteMangaSourceQualitySignal
import tachiyomi.domain.taste.interactor.GetMangaSourceQualitySignals
import tachiyomi.domain.taste.model.MangaSourceQualitySignal

@OptIn(ExperimentalCoroutinesApi::class, InternalVoyagerApi::class)
class QualitySignalHistoryScreenModelTest {

    @Test
    fun `deleting a decision and clearing the rest update history only after a successful write`() = runBlocking {
        val first = record(1L)
        val second = record(2L)
        val reader = mockk<GetMangaSourceQualitySignals>()
        val writer = mockk<DeleteMangaSourceQualitySignal>(relaxed = true)
        coEvery { reader.getAll() } returns listOf(first, second)
        coEvery { writer.awaitAll() } throws IllegalStateException("unavailable")
        val holder = "best-version-history-test"
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val model = ScreenModelStore.getOrPut(holder, null) {
                QualitySignalHistoryScreenModel(reader, writer)
            }
            fun QualitySignalHistoryScreenModel.State.ids() = groups.flatMap { group -> group.records.map { it.id } }
            withTimeout(5_000) {
                assertEquals(listOf(2L, 1L), model.state.first { !it.isLoading }.ids())
                model.deleteRecord(first.id)
                assertEquals(listOf(2L), model.state.first { it.ids().size == 1 }.ids())

                model.requestDeleteAll()
                assertTrue(model.state.value.showDeleteAllDialog)
                model.dismissDeleteAllDialog()
                model.confirmDeleteAll()
                assertFalse(model.state.value.showDeleteAllDialog)
                coVerify(exactly = 0) { writer.awaitAll() }

                model.requestDeleteAll()
                model.confirmDeleteAll()
                model.deletionErrors.first()
                assertEquals(listOf(2L), model.state.value.ids())

                coEvery { writer.awaitAll() } returns Unit
                model.requestDeleteAll()
                model.confirmDeleteAll()
                model.state.first { it.groups.isEmpty() }
                coVerify(exactly = 1) { writer.await(first.id) }
                coVerify(exactly = 2) { writer.awaitAll() }
            }
        } finally {
            try {
                ScreenModelStore.onDisposeNavigator(holder)
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    private fun record(id: Long) = MangaSourceQualitySignal(
        id = id,
        originSourceId = 10L,
        originUrl = "/origin",
        originTitle = "Origin",
        selectedSourceId = 20L,
        selectedUrl = "/selected",
        selectedTitle = "Selected",
        selectedSourceName = "Source",
        comparedCandidatesJson = "[]",
        chapterNumber = null,
        chapterName = "",
        sampleSize = 1,
        sampledPagesJson = "[]",
        selectedAt = id,
        qualitySignalVersion = 1,
    )
}

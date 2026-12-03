package exh.recs.settings

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.ClearRecommendationExposure
import tachiyomi.domain.taste.interactor.GetRecommendationExposure
import tachiyomi.domain.taste.model.RecommendationExposure
import tachiyomi.domain.taste.repository.RecommendationExposureRepository

// KMK v0.9.0: Repeat history shows what clearing removes, clears one manga or all, and Undo puts them back
@OptIn(ExperimentalCoroutinesApi::class)
class RepeatHistoryScreenModelTest {

    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day
    private val dispatcher = StandardTestDispatcher()

    private class FakeRepo(var rows: MutableList<RecommendationExposure>) : RecommendationExposureRepository {
        override suspend fun getBySourceUrls(keys: List<Pair<Long, String>>) = rows.filter { (it.sourceId to it.url) in keys }
        override suspend fun getBySource(sourceId: Long) = rows.filter { it.sourceId == sourceId }
        override suspend fun recordExposureBatch(keys: List<Pair<Long, String>>, mangaIds: Map<Pair<Long, String>, Long?>, timestamp: Long) = Unit
        override suspend fun pruneOlderThan(cutoff: Long) = Unit
        override suspend fun deleteBySource(sourceId: Long) {
            rows.removeAll { it.sourceId == sourceId }
        }
        override suspend fun deleteAll() = rows.clear()
        override suspend fun getAll() = rows.sortedByDescending { it.exposureCount }
        override suspend fun deleteBySourceUrl(sourceId: Long, url: String) {
            rows.removeAll { it.sourceId == sourceId && it.url == url }
        }
        override suspend fun restore(rows: List<RecommendationExposure>) {
            this.rows.addAll(rows)
        }
    }

    private fun exposure(url: String, count: Int, lastDaysAgo: Long) =
        RecommendationExposure(1L, url, null, now - 30 * day, now - lastDaysAgo * day, count)

    private val repeated = exposure("/repeated", 3, lastDaysAgo = 1)
    private val once = exposure("/once", 1, lastDaysAgo = 1)
    private val oldRepeat = exposure("/old", 4, lastDaysAgo = 40)

    @BeforeEach fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.model(repo: FakeRepo): RepeatHistoryScreenModel {
        val getManga = mockk<GetManga>()
        coEvery { getManga.await(any<Long>()) } returns null
        coEvery { getManga.await(any<String>(), any()) } returns null
        coEvery { getManga.await("/repeated", 1L) } returns Manga.create().copy(id = 5, source = 1, url = "/repeated", ogTitle = "Nano Machine")
        val source = mockk<Source> { every { name } returns "Source A" }
        val sources = mockk<SourceManager> { every { getOrStub(any()) } returns source }
        return RepeatHistoryScreenModel(
            GetRecommendationExposure(repo),
            ClearRecommendationExposure(repo),
            getManga,
            sources,
            SourcePreferences(FakePreferenceStore()),
            now = { now },
            io = dispatcher,
        ).also { advanceUntilIdle() }
    }

    @Test
    fun `recent repeats may appear lower and everything else is listed as shown before`() = runTest(dispatcher) {
        val state = model(FakeRepo(mutableListOf(repeated, once, oldRepeat))).state.value
        assertEquals(listOf("/repeated"), state.lower.map { it.exposure.url })
        assertEquals(setOf("/once", "/old"), state.others.map { it.exposure.url }.toSet())
        assertEquals("Nano Machine", state.lower.single().title)
        assertEquals("Source A", state.others.first().sourceName)
    }

    @Test
    fun `clearing one manga removes only it and Undo restores it`() = runTest(dispatcher) {
        val repo = FakeRepo(mutableListOf(repeated, once))
        val model = model(repo)
        model.clear(model.state.value.lower.single())
        advanceUntilIdle()
        assertEquals(listOf("/once"), repo.rows.map { it.url })
        val cleared = model.state.value.cleared!!
        assertEquals("Nano Machine", cleared.title)
        assertEquals(listOf("/once"), model.state.value.rows.map { it.exposure.url })

        model.undo(cleared)
        advanceUntilIdle()
        assertEquals(setOf("/repeated", "/once"), repo.rows.map { it.url }.toSet())
        assertEquals(listOf("/repeated"), model.state.value.lower.map { it.exposure.url })
    }

    @Test
    fun `Clear all removes everything and Undo restores everything`() = runTest(dispatcher) {
        val repo = FakeRepo(mutableListOf(repeated, once, oldRepeat))
        val model = model(repo)
        model.clearAll()
        advanceUntilIdle()
        assertTrue(repo.rows.isEmpty())
        assertTrue(model.state.value.rows.isEmpty())

        model.undo(model.state.value.cleared!!)
        advanceUntilIdle()
        assertEquals(3, repo.rows.size)
        assertEquals(3, model.state.value.rows.size)
    }
}

package exh.recs

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Isolated
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga

@Isolated
@OptIn(ExperimentalCoroutinesApi::class)
class RecommendationBackgroundTest {
    private val gate = ForYouVisibility.process
    private val titles = (1L..6L).map { Manga.create().copy(id = it, source = 71L, url = "/$it", ogTitle = "Sample $it") }

    @AfterEach
    fun restoreVisibility() {
        gate.setVisible(true)
    }

    @Test
    fun `queued chapter requests wait while hidden and recheck eligibility on return`() = runTest {
        val requests = mutableListOf<Long>()
        val firstWave = CompletableDeferred<Unit>()
        val checker = RecommendationChapterCountChecker(mockk(), SourcePreferences(FakePreferenceStore()), loadCount = {
            requests += it.id
            firstWave.await()
            5L
        })
        var current = true
        gate.setVisible(false)
        val job = launch { checker.checkShown(listOf(titles), emptyMap(), titles.size, { current }) {} }
        runCurrent()
        assertTrue(requests.isEmpty())
        gate.setVisible(true)
        runCurrent()
        assertEquals(ForYouChapterCountCheck.CONCURRENT_CHECKS, requests.size)
        gate.setVisible(false)
        firstWave.complete(Unit)
        runCurrent()
        assertFalse(job.isCompleted)
        current = false
        gate.setVisible(true)
        job.join()
        assertEquals(ForYouChapterCountCheck.CONCURRENT_CHECKS, requests.size)
    }

    @Test
    fun `a cancelled hidden check never restarts and a surviving check resumes once`() = runTest {
        val requests = mutableListOf<Long>()
        val checker = RecommendationChapterCountChecker(mockk(), SourcePreferences(FakePreferenceStore()), loadCount = {
            requests += it.id
            5L
        })
        gate.setVisible(false)
        val obsolete = launch { checker.check(titles.take(1)) }
        val current = launch { checker.check(titles.drop(1)) }
        runCurrent()
        obsolete.cancelAndJoin()
        assertTrue(requests.isEmpty())
        gate.setVisible(true)
        current.join()
        assertEquals(titles.drop(1).map { it.id }, requests.sorted())
    }

    @Test
    fun `optional detail loop stops between requests without spending the rest of the budget`() = runTest {
        val source = mockk<Source>(relaxed = true)
        every { source.id } returns 71L
        every { source.name } returns "Sample"
        every { source.lang } returns "en"
        var calls = 0
        coEvery { source.getMangaUpdate(any(), any(), true, false) } answers {
            calls++
            gate.setVisible(false)
            SMangaUpdate(firstArg(), emptyList())
        }
        val localize = mockk<NetworkToLocalManga>()
        coEvery { localize.invoke(any<List<Manga>>(), any()) } returns listOf(titles.first())
        val enricher = RecommendationCandidateEnricher(localize, StandardTestDispatcher(testScheduler))
        val raw = titles.associate { item ->
            item.url to SManga.create().apply {
                title = item.title
                url = item.url
            }
        }
        val budget = EnrichmentBudget(2)
        withContext(budget) {
            gate.setVisible(false)
            assertEquals(titles, enricher.enrich(source, titles, raw, 2))
            assertEquals(0, calls)
            gate.setVisible(true)
            enricher.enrich(source, titles, raw, 2)
        }
        assertEquals(1, calls)
        assertTrue(budget.hasLeft())
    }
}

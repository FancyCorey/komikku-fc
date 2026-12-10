package exh.recs.matching

import eu.kanade.domain.source.service.SourcePreferences
import exh.util.FakePreferenceStore
import exh.validation.route.HostRouteTestEnvironment
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

class CrossSourceIdentityReviewScreenModelTest {
    @Test
    fun refreshKeepsCoversAndRowsVisibleAndDoesNotReadTheSameEditionTwicePerPage() {
        HostRouteTestEnvironment().use { environment ->
            val decisions = mockk<GetCrossSourceIdentityDecisions>()
            val getManga = mockk<GetManga>()
            val coverManga = Manga.create().copy(id = 1, ogTitle = "Fixture", ogThumbnailUrl = "https://example.test/cover")
            val confirmed = listOf("/b", "/c").map { url ->
                CrossSourceIdentityDecisionPolicy.userDecision(
                    CrossSourceIdentityDecisionPolicy.canonicalPair(CrossSourceRecordKey(1, "/a"), CrossSourceRecordKey(2, url)),
                    CrossSourceIdentityDecisionValue.USER_CONFIRMED,
                    previous = null,
                    timestamp = 1,
                )
            }
            coEvery { decisions.awaitAll() } returns confirmed
            coEvery { getManga.await(any<String>(), any<Long>()) } returns null
            coEvery { getManga.await("/a", 1) } returns coverManga
            val model = environment.createScreenModel {
                CrossSourceIdentityReviewScreenModel(
                    getDecisions = decisions,
                    getLinks = mockk(),
                    getManga = getManga,
                    sourceManager = mockk(relaxed = true),
                    sourcePreferences = SourcePreferences(FakePreferenceStore()),
                    controller = mockk(),
                    loadDispatcher = environment.dispatcher,
                )
            }

            model.reload()
            environment.advanceUntilIdle()
            val firstLoad = model.state.value.rows
            assertEquals(2, firstLoad.size)
            assertEquals(coverManga.asMangaCover(), firstLoad.first().firstCover)
            coVerify(exactly = 1) { getManga.await("/a", 1) }

            val pending = CompletableDeferred<List<CrossSourceIdentityDecision>>()
            coEvery { decisions.awaitAll() } coAnswers { pending.await() }
            model.reload()
            environment.runCurrent()
            assertTrue(model.state.value.isLoading)
            assertEquals(firstLoad, model.state.value.rows)
            pending.complete(confirmed)
            environment.advanceUntilIdle()
            assertEquals(firstLoad, model.state.value.rows)
            assertFalse(model.state.value.isLoading)
        }
    }

    @Test
    fun selectedPageResolvesOnlyItsRowsAndLegacyRetryKeepsMasks() {
        HostRouteTestEnvironment().use { environment ->
            val limit = CrossSourceIdentityReviewScreenModel.MAX_REVIEW_ROWS
            val decisions = mockk<GetCrossSourceIdentityDecisions>()
            val links = mockk<GetCrossSourceMangaLinks>()
            val getManga = mockk<GetManga>()
            val preferences = SourcePreferences(FakePreferenceStore())
            val confirmed = (1..(limit + 1)).map { index ->
                CrossSourceIdentityDecisionPolicy.userDecision(
                    CrossSourceIdentityDecisionPolicy.canonicalPair(
                        CrossSourceRecordKey(1, "/a/$index"),
                        CrossSourceRecordKey(2, "/b/$index"),
                    ),
                    CrossSourceIdentityDecisionValue.USER_CONFIRMED,
                    previous = null,
                    timestamp = 1,
                )
            }
            val rejected = CrossSourceIdentityDecisionPolicy.userDecision(
                CrossSourceIdentityDecisionPolicy.canonicalPair(
                    CrossSourceRecordKey(3, "/rejected-a"),
                    CrossSourceRecordKey(4, "/rejected-b"),
                ),
                CrossSourceIdentityDecisionValue.USER_REJECTED,
                previous = null,
                timestamp = 1,
            )
            coEvery { decisions.awaitAll() } returns (confirmed + rejected)
            coEvery { getManga.await(any<String>(), any<Long>()) } returns null

            val model = environment.createScreenModel {
                CrossSourceIdentityReviewScreenModel(
                    getDecisions = decisions,
                    getLinks = links,
                    getManga = getManga,
                    sourceManager = mockk(relaxed = true),
                    sourcePreferences = preferences,
                    controller = mockk(),
                    loadDispatcher = environment.dispatcher,
                )
            }

            model.reload()
            environment.advanceUntilIdle()
            assertEquals(limit, model.state.value.rows.size)
            assertTrue(model.state.value.hasNextPage)
            assertEquals(2, model.state.value.pageCount)
            coVerify(exactly = limit * 2) { getManga.await(any<String>(), any<Long>()) }
            coVerify(exactly = 0) { links.awaitAll() }
            val staleToken = model.state.value.rows.first().token
            model.nextPage()
            environment.advanceUntilIdle()
            assertEquals(1, model.state.value.rows.size)
            assertFalse(model.state.value.hasNextPage)
            model.inspect(staleToken)
            assertEquals(null, model.state.value.inspectedRow)
            coVerify(exactly = (limit + 1) * 2) { getManga.await(any<String>(), any<Long>()) }

            model.selectFilter(CrossSourceIdentityReviewFilter.REJECTED)
            environment.advanceUntilIdle()
            assertEquals(CrossSourceIdentityReviewFilter.REJECTED, model.state.value.rows.single().filter)
            assertEquals(0, model.state.value.pageIndex)

            preferences.evaluationMode().set(true)
            coEvery { links.awaitAll() } throws IllegalStateException("unavailable")
            model.selectFilter(CrossSourceIdentityReviewFilter.LEGACY)
            environment.advanceUntilIdle()
            assertTrue(model.state.value.failed)
            coEvery { links.awaitAll() } returns listOf(
                CrossSourceMangaLink(10, "/private-a", "saved", "Private A", 1, 1),
                CrossSourceMangaLink(20, "/private-b", "saved", "Private B", 1, 1),
            )
            model.reload()
            environment.advanceUntilIdle()
            val row = model.state.value.rows.single()
            assertEquals(CrossSourceIdentityReviewFilter.LEGACY, row.filter)
            assertTrue(row.firstTitle.isEmpty() && row.secondTitle.isEmpty())
            assertEquals(null, row.firstSource)
            assertEquals(null, row.secondSource)
            assertEquals(null, row.firstCover)
            assertEquals(null, row.secondCover)
            assertFalse(model.state.value.failed)
            coVerify(exactly = (limit + 2) * 2) { getManga.await(any<String>(), any<Long>()) }
        }
    }
}

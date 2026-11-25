package exh.recs.matching

import eu.kanade.domain.source.service.SourcePreferences
import exh.util.FakePreferenceStore
import exh.validation.route.HostRouteTestEnvironment
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

class CrossSourceIdentityReviewScreenModelTest {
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
                )
            }

            model.reload()
            environment.advanceUntilIdle()
            assertEquals(limit, model.state.value.rows.size)
            assertTrue(model.state.value.hasNextPage)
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
            assertFalse(model.state.value.failed)
            coVerify(exactly = (limit + 2) * 2) { getManga.await(any<String>(), any<Long>()) }
        }
    }
}

package exh.recs.matching

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceIdentityReasonCode
import tachiyomi.domain.taste.model.CrossSourceIdentityReviewState
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

class CrossSourceIdentityReviewPolicyTest {
    @Test
    fun `needs review takes precedence over stored decision value`() {
        assertEquals(
            CrossSourceIdentityReviewFilter.NEEDS_REVIEW,
            CrossSourceIdentityReviewPolicy.filterFor(decision(review = CrossSourceIdentityReviewState.NEEDS_REVIEW)),
        )
    }

    @Test
    fun `legacy groups produce bounded anchor pairs and omit active decisions`() {
        val links = (1L..5L).map { source -> CrossSourceMangaLink(source, "/$source", "g", "Title", 1, 1) }
        val active = decision().copy(
            pair = CrossSourceIdentityDecisionPolicy.canonicalPair(CrossSourceRecordKey(1, "/1"), CrossSourceRecordKey(2, "/2")),
        )
        val page = CrossSourceIdentityReviewPolicy.page(CrossSourceIdentityReviewFilter.LEGACY, 0, 2, listOf(active), links)
        assertEquals(2, page.pairs.size)
        assertFalse(active.pair in page.pairs)
        assertTrue(page.pairs.all { it.left == CrossSourceRecordKey(1, "/1") })
        assertTrue(page.hasNext)
    }

    @Test
    fun `confirmed rejected and conflict filters are distinct`() {
        assertEquals(CrossSourceIdentityReviewFilter.CONFIRMED, CrossSourceIdentityReviewPolicy.filterFor(decision()))
        assertEquals(
            CrossSourceIdentityReviewFilter.REJECTED,
            CrossSourceIdentityReviewPolicy.filterFor(decision(CrossSourceIdentityDecisionValue.USER_REJECTED)),
        )
        assertEquals(
            CrossSourceIdentityReviewFilter.NEEDS_REVIEW,
            CrossSourceIdentityReviewPolicy.filterFor(decision(review = CrossSourceIdentityReviewState.NEEDS_REVIEW)),
        )
    }

    @Test
    fun `evaluation mode display contains no manga or source identity`() {
        val display = CrossSourceIdentityReviewPolicy.display(
            evaluationMode = true,
            firstTitle = "Private title A",
            secondTitle = "Private title B",
            firstSource = "Private source A",
            secondSource = "Private source B",
        )

        assertEquals(CrossSourceIdentityReviewDisplay("", "", null, null), display)
    }

    @Test
    fun `normal display preserves available presentation labels`() {
        val display = CrossSourceIdentityReviewPolicy.display(
            evaluationMode = false,
            firstTitle = "Title A",
            secondTitle = null,
            firstSource = "Source A",
            secondSource = null,
        )

        assertEquals(CrossSourceIdentityReviewDisplay("Title A", "", "Source A", null), display)
    }

    @Test
    fun eachFilterHasIndependentPagesEvenWithMoreThanFiveHundredConfirmedRecords() {
        val limit = 500
        val confirmed = (1..503).map { i -> decision().copy(pair = pair(i)) }
        val rejected = decision(CrossSourceIdentityDecisionValue.USER_REJECTED).copy(pair = pair(600))
        val conflict = decision(review = CrossSourceIdentityReviewState.NEEDS_REVIEW).copy(pair = pair(601))
        val deleted = decision().copy(pair = pair(602), deletedAt = 3)
        val decisions = confirmed + listOf(confirmed.first(), rejected, conflict, deleted)
        val links = (1L..503L).map { source -> CrossSourceMangaLink(source, "/legacy/$source", "legacy", "", 1, 1) }
        fun page(filter: CrossSourceIdentityReviewFilter, index: Int = 0) =
            CrossSourceIdentityReviewPolicy.page(filter, index, limit, decisions, links)

        val first = page(CrossSourceIdentityReviewFilter.CONFIRMED)
        val second = page(CrossSourceIdentityReviewFilter.CONFIRMED, 1)
        assertEquals(limit, first.pairs.size)
        assertEquals(2, first.pageCount)
        assertEquals(second, page(CrossSourceIdentityReviewFilter.CONFIRMED, Int.MAX_VALUE))
        assertTrue(first.hasNext)
        assertEquals(3, second.pairs.size)
        assertEquals(confirmed.map { it.pair }.toSet(), (first.pairs + second.pairs).toSet())
        assertEquals(
            first,
            CrossSourceIdentityReviewPolicy.page(CrossSourceIdentityReviewFilter.CONFIRMED, 0, limit, decisions.reversed(), links),
        )
        assertFalse(second.hasNext)
        assertEquals(listOf(rejected.pair), page(CrossSourceIdentityReviewFilter.REJECTED).pairs)
        assertEquals(listOf(conflict.pair), page(CrossSourceIdentityReviewFilter.NEEDS_REVIEW).pairs)
        assertEquals(limit, page(CrossSourceIdentityReviewFilter.LEGACY).pairs.size)
        assertEquals(2, page(CrossSourceIdentityReviewFilter.LEGACY, 1).pairs.size)
        assertFalse(page(CrossSourceIdentityReviewFilter.LEGACY, 1).hasNext)
    }

    @Test
    fun removedLastPageFallsBackToTheFirstPageOfTheSameFilter() {
        val rejected = decision(CrossSourceIdentityDecisionValue.USER_REJECTED)
        val page = CrossSourceIdentityReviewPolicy.page(
            CrossSourceIdentityReviewFilter.REJECTED,
            index = 1,
            limit = 500,
            decisions = listOf(rejected),
            links = emptyList(),
        )
        assertEquals(0, page.index)
        assertEquals(listOf(rejected.pair), page.pairs)
    }

    private fun pair(index: Int) =
        CrossSourceIdentityDecisionPolicy.canonicalPair(CrossSourceRecordKey(1, "/a/$index"), CrossSourceRecordKey(2, "/b/$index"))

    private fun decision(
        value: CrossSourceIdentityDecisionValue = CrossSourceIdentityDecisionValue.USER_CONFIRMED,
        review: CrossSourceIdentityReviewState = CrossSourceIdentityReviewState.CURRENT,
    ) = CrossSourceIdentityDecision(
        pair = CrossSourceIdentityDecisionPolicy.canonicalPair(CrossSourceRecordKey(1, "/a"), CrossSourceRecordKey(2, "/b")),
        decision = value,
        decisionVersion = 1,
        evidenceVersion = 1,
        reasonCodes = setOf(
            if (value == CrossSourceIdentityDecisionValue.USER_CONFIRMED) {
                CrossSourceIdentityReasonCode.USER_CONFIRMATION
            } else {
                CrossSourceIdentityReasonCode.USER_REJECTION
            },
        ),
        reviewState = review,
        createdAt = 1,
        updatedAt = 2,
    )
}

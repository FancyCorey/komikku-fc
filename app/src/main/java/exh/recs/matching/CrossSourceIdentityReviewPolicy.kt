package exh.recs.matching

import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceIdentityReviewState
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

data class CrossSourceIdentityReviewDisplay(
    val firstTitle: String,
    val secondTitle: String,
    val firstSource: String?,
    val secondSource: String?,
)

object CrossSourceIdentityReviewPolicy {
    fun filterFor(decision: CrossSourceIdentityDecision): CrossSourceIdentityReviewFilter = when {
        decision.reviewState == CrossSourceIdentityReviewState.NEEDS_REVIEW ->
            CrossSourceIdentityReviewFilter.NEEDS_REVIEW
        decision.decision == CrossSourceIdentityDecisionValue.USER_CONFIRMED ->
            CrossSourceIdentityReviewFilter.CONFIRMED
        else -> CrossSourceIdentityReviewFilter.REJECTED
    }

    data class Page(val index: Int, val pairs: List<CrossSourceIdentityPair>, val pageCount: Int) {
        val hasNext: Boolean get() = index + 1 < pageCount
    }

    /** Page identity keys before resolving any presentation labels. */
    fun page(
        filter: CrossSourceIdentityReviewFilter,
        index: Int,
        limit: Int,
        decisions: List<CrossSourceIdentityDecision>,
        links: List<CrossSourceMangaLink>,
    ): Page {
        require(index >= 0 && limit > 0)
        val active = decisions.asSequence().filter { it.deletedAt == null }
        val pairs = if (filter == CrossSourceIdentityReviewFilter.LEGACY) {
            legacyPairs(links, active.map { it.pair }.toSet()).toList()
        } else {
            active.distinctBy { it.pair }.filter { filterFor(it) == filter }.map { it.pair }
                .sortedWith(compareBy({ it.left.source }, { it.left.url }, { it.right.source }, { it.right.url }))
                .toList()
        }
        val count = if (pairs.isEmpty()) 0 else (pairs.lastIndex / limit) + 1
        // A mutation or an external edit can remove the final page between reads.
        val actualIndex = index.coerceAtMost((count - 1).coerceAtLeast(0))
        val start = actualIndex * limit
        return Page(actualIndex, pairs.subList(start, start + minOf(limit, pairs.size - start)), count)
    }

    private fun legacyPairs(
        links: List<CrossSourceMangaLink>,
        activePairs: Set<CrossSourceIdentityPair>,
    ): Sequence<CrossSourceIdentityPair> =
        links.groupBy { it.groupId }.toSortedMap().values.asSequence().flatMap { group ->
            val keys = group.map { CrossSourceRecordKey(it.source, it.url) }
                .distinct()
                .sortedWith(compareBy<CrossSourceRecordKey> { it.source }.thenBy { it.url })
            val anchor = keys.firstOrNull()
            if (anchor == null) {
                emptySequence()
            } else {
                keys.drop(1).asSequence().map { CrossSourceIdentityDecisionPolicy.canonicalPair(anchor, it) }
            }
        }.filterNot { it in activePairs }.distinct()

    fun display(
        evaluationMode: Boolean,
        firstTitle: String?,
        secondTitle: String?,
        firstSource: String?,
        secondSource: String?,
    ): CrossSourceIdentityReviewDisplay = if (evaluationMode) {
        CrossSourceIdentityReviewDisplay("", "", null, null)
    } else {
        CrossSourceIdentityReviewDisplay(
            firstTitle.orEmpty(),
            secondTitle.orEmpty(),
            firstSource,
            secondSource,
        )
    }
}

package exh.recs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.source.model.Pins
import tachiyomi.domain.source.model.Source

class SuggestedSourcesTest {

    private fun stats(id: Long, runs: Int, shown: Int, visible: Int = shown * 4, errors: Int = 0, topPicks: Int = 0) = SourceFitStats(
        sourceId = id,
        runCount = runs,
        shownCount = shown,
        noMatchCount = runs - shown - errors,
        filteredOutCount = 0,
        errorCount = errors,
        hiddenByDuplicateCount = 0,
        totalVisibleCandidates = visible,
        lastSuccessAt = 0L,
        lastErrorAt = 0L,
        updatedAt = 0L,
        topPicksContributionCount = topPicks,
    )

    private fun source(id: Long, lang: String = "en") = Source(id, lang, "Source $id", supportsLatest = true, isStub = false)

    @Test
    fun `only great and good fits qualify, best first`() {
        val ranked = SuggestedSources.rank(
            stats = listOf(
                stats(1, runs = 10, shown = 4), // good
                stats(2, runs = 10, shown = 9), // great
                stats(3, runs = 10, shown = 1), // not a good fit
                stats(4, runs = 2, shown = 2), // too little data
                stats(5, runs = 10, shown = 2, errors = 8), // often errors
                stats(6, runs = 10, shown = 8), // great, lower rate than 2
            ).associateBy { it.sourceId },
            reactions = emptyMap(),
            excluded = emptySet(),
        )
        assertEquals(listOf(2L to SourceFitLabel.GreatFit, 6L to SourceFitLabel.GreatFit, 1L to SourceFitLabel.GoodFit), ranked)
    }

    @Test
    fun `disliked sources are never suggested`() {
        val ranked = SuggestedSources.rank(
            stats = listOf(stats(1, runs = 10, shown = 9), stats(2, runs = 10, shown = 9)).associateBy { it.sourceId },
            reactions = emptyMap(),
            excluded = setOf(1L),
        )
        assertEquals(listOf(2L), ranked.map { it.first })
    }

    @Test
    fun `pick keeps five, skips sources already shown above, and uses the language entry`() {
        val plain = (1L..8L).map { source(it) }
        val pinned = source(2).copy(pin = Pins.pinned)
        val lastUsed = source(3).copy(isUsedLast = true)
        val categoryCopy = source(4).copy(category = "Favourites")
        val sources = listOf(pinned, lastUsed, categoryCopy) + plain.filter { it.id != 2L }
        val ranked = (1L..8L).map { it to SourceFitLabel.GreatFit }

        val picked = SuggestedSources.pick(sources, ranked)

        assertEquals(listOf(1L, 4L, 5L, 6L, 7L), picked.map { it.first.id })
        assertEquals(null, picked.first { it.first.id == 4L }.first.category)
        assertEquals(false, picked.any { it.first.isUsedLast })
    }

    @Test
    fun `nothing qualifies, nothing is picked`() {
        assertEquals(emptyList<Pair<Source, SourceFitLabel>>(), SuggestedSources.pick(listOf(source(1)), emptyList()))
    }
}

package exh.recs

import eu.kanade.tachiyomi.source.model.SManga
import exh.recs.batch.rankRecommendationResults
import exh.recs.sources.RecommendationProviderKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class RankedRecommendationResultsTest {

    @Test
    fun `providers using the same implementation have separate collection and row keys`() {
        val first = RecommendationProviderKey("CrossExtensionGenreSearchSource", 11L)
        val second = RecommendationProviderKey("CrossExtensionGenreSearchSource", 12L)

        assertEquals(2, setOf(first, second, first.copy()).size)
        assertNotEquals(first.itemKey, second.itemKey)
    }

    @Test
    fun `ranking counts repeats and retains the first result and tie order`() {
        val firstHit = result("/repeated", "First title")
        val firstTie = result("/first-tie", "First tie")
        val secondTie = result("/second-tie", "Second tie")
        val ranked = rankRecommendationResults(
            listOf(firstTie, firstHit, secondTie, result("/repeated", "Other title")),
        )

        assertEquals(listOf("/repeated", "/first-tie", "/second-tie"), ranked.keys.map { it.url })
        assertEquals(listOf(2, 1, 1), ranked.values.toList())
        assertSame(firstHit, ranked.keys.first())
    }

    private fun result(path: String, name: String) = SManga.create().apply {
        url = path
        title = name
    }
}

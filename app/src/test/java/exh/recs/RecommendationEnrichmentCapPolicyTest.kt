package exh.recs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RecommendationEnrichmentCapPolicyTest {
    @Test
    fun offDoesNotGrantDetailRequestsEvenToBoostedSources() {
        assertEquals(0, RecommendationEnrichmentCapPolicy.resolve(0))
        for (boosted in listOf(false, true)) {
            val limit = RecommendationEnrichmentCapPolicy.forSource(0, boosted)
            assertEquals(0, limit)
            assertEquals(false, EnrichmentBudget(limit).take())
        }
    }

    @Test
    fun `range keeps existing default and accepts exact values`() {
        assertEquals(5, RecommendationEnrichmentCapPolicy.DEFAULT)
        assertEquals(1, RecommendationEnrichmentCapPolicy.resolve(1))
        assertEquals(17, RecommendationEnrichmentCapPolicy.resolve(17))
        assertEquals(20, RecommendationEnrichmentCapPolicy.resolve(20))
    }

    @Test
    fun `malformed values fall back to default`() {
        listOf(-1, 21, Int.MIN_VALUE, Int.MAX_VALUE).forEach { value ->
            assertEquals(RecommendationEnrichmentCapPolicy.DEFAULT, RecommendationEnrichmentCapPolicy.resolve(value))
        }
    }
}

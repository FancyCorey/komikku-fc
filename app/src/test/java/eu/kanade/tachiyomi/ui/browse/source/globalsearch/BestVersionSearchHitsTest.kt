package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class BestVersionSearchHitsTest {
    @Test
    fun `reuses matching titles from different sources and keeps unrelated search hits out`() {
        val origin = manga(1, 10, "The Paper Lantern")
        val equivalent = manga(2, 20, "The Paper Lantern")
        val unrelated = manga(3, 30, "The Lantern Festival")
        assertEquals(
            listOf(origin, equivalent),
            bestVersionSearchHits("the paper lantern", listOf(origin, equivalent, unrelated)),
        )
    }

    @Test
    fun `one source with two hits does not enable comparison`() {
        assertTrue(
            bestVersionSearchHits(
                "The Paper Lantern",
                listOf(manga(1, 10, "The Paper Lantern"), manga(2, 10, "The Paper Lantern")),
            ).isEmpty(),
        )
    }

    private fun manga(id: Long, source: Long, title: String) =
        Manga.create().copy(id = id, source = source, url = "/$id", ogTitle = title)
}

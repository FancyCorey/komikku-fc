package exh.recs.links

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus

// KMK v0.9.0: Tracked manga groups filter by every rating, not only Love
class GroupListFilterTest {

    private fun preview(rating: MangaRating? = null, status: LocalTrackedWorkStatus? = null) =
        CataloguePreview(count = 2, ordinal = null, maskedOrdinal = null, cover = null, rating = rating?.value, status = status)

    @Test
    fun `each rating filter keeps only groups with that rating`() {
        val groups = MangaRating.entries.map { preview(rating = it) } + preview()
        fun kept(filter: GroupListFilter) = groups.filter(filter::accepts).map { it.rating }

        assertEquals(listOf(MangaRating.LOVE.value), kept(GroupListFilter.LOVE))
        assertEquals(listOf(MangaRating.LIKE.value), kept(GroupListFilter.LIKE))
        assertEquals(listOf(MangaRating.DISLIKE.value), kept(GroupListFilter.DISLIKE))
        assertEquals(listOf(MangaRating.NOT_INTERESTED.value), kept(GroupListFilter.NOT_INTERESTED))
        assertEquals(groups.size, groups.count(GroupListFilter.ALL::accepts))
    }

    @Test
    fun `status filters ignore the rating`() {
        val reading = preview(rating = MangaRating.DISLIKE, status = LocalTrackedWorkStatus.READING)
        assertEquals(true, GroupListFilter.READING.accepts(reading))
        assertEquals(false, GroupListFilter.LIKE.accepts(reading))
    }
}

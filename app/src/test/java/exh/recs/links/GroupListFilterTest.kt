package exh.recs.links

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.CrossSourceRecordKey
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
    fun `standalone titles combine search with status and rating filters`() {
        fun entry(id: Long, title: String, status: LocalTrackedWorkStatus, rating: MangaRating?) = StandaloneTrackedManga(
            id,
            title,
            ManagedEdition(CrossSourceRecordKey(id, "/$id"), title, null),
            status,
            rating?.value,
        )
        val reading = entry(1, "Hero", LocalTrackedWorkStatus.READING, MangaRating.LIKE)
        val planned = entry(2, "Hero Returns", LocalTrackedWorkStatus.PLANNED, null)
        val completed = entry(3, "Other", LocalTrackedWorkStatus.COMPLETED, MangaRating.LIKE)
        val entries = listOf(reading, planned, completed)
        val list = StandaloneTrackedMangaList(entries, StandaloneTrackedMangaLoad.LOADED) {}

        assertEquals(entries, list.filtered("", GroupListFilter.ALL).entries)
        assertEquals(listOf(reading), list.filtered(" HERO ", GroupListFilter.READING).entries)
        assertEquals(listOf(planned), list.filtered("", GroupListFilter.PLANNED).entries)
        assertEquals(listOf(completed), list.filtered("", GroupListFilter.COMPLETED).entries)
        assertEquals(listOf(reading), list.filtered("hero", GroupListFilter.LIKE).entries)
        assertEquals(true, list.filtered("", GroupListFilter.LOVE).hasNoMatches)
        assertEquals(false, list.filtered("", GroupListFilter.LIKE).hasNoMatches)
        for (load in listOf(StandaloneTrackedMangaLoad.LOADING, StandaloneTrackedMangaLoad.FAILED)) {
            assertEquals(false, list.copy(load = load).filtered("missing", GroupListFilter.ALL).hasNoMatches)
        }
    }

    @Test
    fun `status filters ignore the rating`() {
        val reading = preview(rating = MangaRating.DISLIKE, status = LocalTrackedWorkStatus.READING)
        assertEquals(true, GroupListFilter.READING.accepts(reading))
        assertEquals(false, GroupListFilter.LIKE.accepts(reading))
    }
}

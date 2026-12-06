package exh.recs.tracking

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste

class RatingDropDecisionTest {

    private val now = 1_000_000_000L

    private fun taste(id: Long, rating: MangaRating, updatedAt: Long = now) =
        MangaTaste(id, 1L, "/m$id", "Manga $id", rating.value, updatedAt, updatedAt)

    @Test
    fun `a fresh dislike or not interested drops, a like does not`() {
        val after = listOf(
            taste(1, MangaRating.DISLIKE),
            taste(2, MangaRating.NOT_INTERESTED),
            taste(3, MangaRating.LIKE),
        ).associateBy { it.mangaId }

        val changes = RatingDropDecision.changes(emptyMap(), after, now)

        assertEquals(listOf(1L, 2L), changes.toDrop.map { it.mangaId })
        assertTrue(changes.toRestore.isEmpty())
    }

    @Test
    fun `moving between dislike and not interested changes nothing`() {
        val before = mapOf(1L to taste(1, MangaRating.DISLIKE, now - 10))
        val after = mapOf(1L to taste(1, MangaRating.NOT_INTERESTED))

        val changes = RatingDropDecision.changes(before, after, now)

        assertTrue(changes.toDrop.isEmpty())
        assertTrue(changes.toRestore.isEmpty())
    }

    @Test
    fun `undoing, clearing or re-rating restores`() {
        val before = listOf(taste(1, MangaRating.DISLIKE), taste(2, MangaRating.NOT_INTERESTED)).associateBy { it.mangaId }
        val after = mapOf(2L to taste(2, MangaRating.LOVE))

        assertEquals(listOf(1L, 2L), RatingDropDecision.changes(before, after, now).toRestore.sorted())
    }

    @Test
    fun `old timestamps from a restore or sync never drop`() {
        val after = mapOf(1L to taste(1, MangaRating.DISLIKE, now - RatingDropDecision.FRESH_WINDOW_MS - 1))

        assertTrue(RatingDropDecision.changes(emptyMap(), after, now).toDrop.isEmpty())
    }

    @Test
    fun `a mass change is ignored`() {
        val after = (1L..RatingDropDecision.MAX_CHANGES + 1L).map { taste(it, MangaRating.DISLIKE) }.associateBy { it.mangaId }

        val changes = RatingDropDecision.changes(emptyMap(), after, now)

        assertTrue(changes.toDrop.isEmpty())
        assertTrue(changes.toRestore.isEmpty())
    }

    @Test
    fun `remembered statuses round-trip and reject junk`() {
        val entry = RememberedStatus(7L, RememberedStatus.Kind.LOCAL, "work|id", "READING")

        assertEquals(entry, RememberedStatus.decode(entry.encode()))
        assertNull(RememberedStatus.decode("7|LOCAL"))
    }
}

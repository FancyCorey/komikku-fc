package exh.recs

import eu.kanade.tachiyomi.data.sync.optional.SavedPages
import eu.kanade.tachiyomi.data.sync.optional.SavedPick
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class SavedPageSelectionTest {
    @Test
    fun `selection keeps display order and first row and caps eligible picks`() {
        val first = pick(1).copy(row = SAVED_PAGE_TOP_PICKS)
        val blocked = pick(2)
        val otherSource = first.copy(source = 3, row = SAVED_PAGE_SOURCE_ROW)
        val candidates = sequenceOf(first, first.copy(row = SAVED_PAGE_SOURCE_ROW), blocked, otherSource) +
            (3..200).asSequence().map(::pick)

        val saved = selectSavedPicks(candidates) { it != blocked }

        assertEquals(SavedPages.MAX_PICKS, saved.size)
        assertEquals(listOf(first, otherSource, pick(3)), saved.take(3))
        assertFalse(blocked in saved)
    }

    @Test
    fun `addresses with credentials queries and traversal are excluded`() {
        val invalid = listOf(
            "//other.example/title",
            "https://name:password@example.org/title",
            "/title?token=value",
            "/title#private",
            "/title/%2e%2e/private",
            "/title/%252e%252e/private",
            "/%2fexample.org/title",
            "/title/%5Cprivate",
        )

        assertTrue(isSavedPageAddress("/manga/my%20title"))
        assertTrue(selectSavedPicks(invalid.asSequence().map { pick(1).copy(url = it) }) { true }.isEmpty())
    }

    @Test
    fun `receiving restrictions hide private and blocked titles before preview`() {
        val allowed = pick(1)
        val hidden = pick(2)
        val unavailable = pick(3).copy(source = 2)
        val restrictions = SavedPageRestrictions(
            sources = setOf(1L),
            hidden = setOf(hidden.key()),
            blockedGroups = setOf("blocked group"),
            aliases = mapOf("alias" to "blocked group"),
            requireKnownGenres = true,
        )
        val safe = Manga.create().copy(ogGenre = listOf("Adventure"))

        assertTrue(restrictions.permits(allowed, safe))
        assertFalse(restrictions.permits(hidden, safe))
        assertFalse(restrictions.permits(unavailable, safe))
        assertFalse(restrictions.permits(allowed.copy(title = "Hentai"), safe))
        assertFalse(restrictions.permits(allowed, safe.copy(ogGenre = listOf("Adult"))))
        assertFalse(restrictions.permits(allowed, safe.copy(ogGenre = listOf("Alias"))))
        assertFalse(restrictions.permits(allowed, null))
    }

    @Test
    fun `uncached picks require unrestricted title metadata`() {
        val restrictions = SavedPageRestrictions(setOf(1L), emptySet(), emptySet(), emptyMap(), requireKnownGenres = false)

        assertTrue(restrictions.permits(pick(1), null))
    }

    private fun pick(index: Int) = SavedPick(1L, "/title/$index", "Title $index", "Source", SAVED_PAGE_SOURCE_ROW)
}

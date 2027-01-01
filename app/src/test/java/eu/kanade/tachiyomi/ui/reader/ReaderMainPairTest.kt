package eu.kanade.tachiyomi.ui.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class ReaderMainPairTest {
    @Test
    fun onlyDistinctEditionsInAnActualReadCanBePinned() {
        val origin = Manga.create().copy(id = 10, source = 22, url = "/series/a")
        val other = origin.copy(id = 11, url = "/series/b")
        val pair = requireNotNull(ReaderMainPair.fromComparison(origin, other, 1, false))
        assertEquals(11L, pair.targetId)
        assertNotEquals(pair, ReaderMainPair.fromComparison(origin, other, 2, false))
        assertNull(ReaderMainPair.fromComparison(null, other, 1, false))
        assertNull(ReaderMainPair.fromComparison(origin, other, 1, true))
        assertNull(ReaderMainPair.fromComparison(origin, other.copy(id = 10), 1, false))
        assertNull(ReaderMainPair.fromComparison(origin, other.copy(url = origin.url), 1, false))
    }
}

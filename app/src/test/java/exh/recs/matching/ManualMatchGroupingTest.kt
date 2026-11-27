package exh.recs.matching

import eu.kanade.tachiyomi.source.Source
import io.mockk.mockk
import kotlinx.collections.immutable.persistentMapOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class ManualMatchGroupingTest {
    private val origin = manga(1L, "/origin")

    @Test
    fun `an empty source list still offers explicit grouping of the origin`() {
        assertEquals(listOf(origin), CrossExtensionMatchScreenModel.State().manualGroupingTargets(origin))
    }

    @Test
    fun `manual grouping offers only selected result identities`() {
        val first = manga(2L, "/shared")
        val second = manga(3L, "/shared")
        val unselected = manga(4L, "/other")
        val state = CrossExtensionMatchScreenModel.State(
            items = persistentMapOf(mockk<Source>() to MatchItemResult.Success(listOf(first, second, first, unselected))),
            selectedKeys = setOf(MangaIdentityKey(first.source, first.url), MangaIdentityKey(second.source, second.url)),
        )

        assertEquals(listOf(first, second), state.manualGroupingTargets(origin))
    }

    @Test
    fun `a missing selected result cannot fall back to moving the origin`() {
        val state = CrossExtensionMatchScreenModel.State(selectedKeys = setOf(MangaIdentityKey(2L, "/gone")))
        assertEquals(emptyList<Manga>(), state.manualGroupingTargets(origin))
    }

    private fun manga(source: Long, url: String): Manga = Manga.create().copy(source = source, url = url)
}

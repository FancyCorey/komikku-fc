package exh.recs

import exh.recs.ForYouCardVisibility.Row
import exh.recs.ForYouCardVisibility.Span
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class ForYouCardVisibilityTest {
    private fun card(source: Long, url: String) =
        PersonalRecommendation(Manga.create().copy(id = url.hashCode().toLong(), source = source, url = url, ogTitle = url), 1.0, emptyList())

    /** A row of [count] 100-px cards starting at [scroll] px to the left, in a 300-px viewport. */
    private fun row(shown: List<PersonalRecommendation>, scroll: Int = 0, height: Int = 200) = Row(
        viewportStart = 0,
        viewportEnd = 300,
        height = height,
        cards = shown.indices.map { Span(it, it, it * 100 - scroll, 100) }
            .filter { it.offset + it.size > 0 && it.offset < 300 },
        shown = shown,
    )

    @Test
    fun `a card counts only when at least half of it is inside the viewport`() {
        assertEquals(0.5f, ForYouCardVisibility.visibleFraction(250, 100, 0, 300))
        assertEquals(0.49f, ForYouCardVisibility.visibleFraction(251, 100, 0, 300), 0.001f)
        assertEquals(0f, ForYouCardVisibility.visibleFraction(300, 100, 0, 300))
        assertEquals(1f, ForYouCardVisibility.visibleFraction(-10, 100, -20, 300))
        assertEquals(0f, ForYouCardVisibility.visibleFraction(0, 0, 0, 300))
    }

    @Test
    fun `cards past the row's edge and rows below the fold are not counted`() {
        val topPicks = (0 until 10).map { card(1L, "/top/$it") }
        val lower = (0 until 10).map { card(2L, "/lower/$it") }
        val visible = ForYouCardVisibility.visibleCards(
            feedItems = listOf(
                Span(0, "top_picks", 0, 260),
                // Laid out (prefetched) below the 800-px viewport: not on screen.
                Span(1, 2L, 900, 260),
            ),
            feedViewportStart = 0,
            feedViewportEnd = 800,
            rows = mapOf("top_picks" to row(topPicks, scroll = 40), 2L to row(lower)),
        )
        // Scrolled 40 px: card 0 shows 60 %, cards 1 and 2 fully, card 3 at [260, 360) only 40 %.
        assertEquals(topPicks.take(3), visible)
    }

    @Test
    fun `a row whose header is on screen but whose cards are not does not count`() {
        val shown = listOf(card(1L, "/a"))
        fun visibleAt(offset: Int) = ForYouCardVisibility.visibleCards(
            listOf(Span(0, 1L, offset, 260)),
            0,
            800,
            mapOf(1L to row(shown, height = 200)),
        )
        // The 200-px card band starts 60 px into the item. At 700 only 40 px of it is on screen.
        assertEquals(emptyList<PersonalRecommendation>(), visibleAt(700))
        // At 640 the band spans [700, 900): exactly half is visible.
        assertEquals(shown, visibleAt(640))
        // Scrolled up past the top: the band [ -160, 40 ) is 20 % visible.
        assertEquals(emptyList<PersonalRecommendation>(), visibleAt(-220))
    }

    @Test
    fun `a title in Top Picks and its source row counts once, in display order`() {
        val shared = card(2L, "/shared")
        val visible = ForYouCardVisibility.visibleCards(
            listOf(Span(0, "top_picks", 0, 260), Span(1, 2L, 260, 260)),
            0,
            800,
            mapOf(
                "top_picks" to row(listOf(shared, card(3L, "/other"))),
                2L to row(listOf(card(2L, "/first"), shared)),
            ),
        )
        assertEquals(listOf("/shared", "/other", "/first"), visible.map { it.manga.url })
    }

    @Test
    fun `an unmeasured row falls back to the whole item and unknown indexes are skipped`() {
        val shown = listOf(card(1L, "/a"))
        val unmeasured = row(shown, height = 0).copy(cards = listOf(Span(0, 0, 0, 100), Span(5, 5, 100, 100)))
        val visible = ForYouCardVisibility.visibleCards(listOf(Span(0, 1L, 0, 260)), 0, 800, mapOf(1L to unmeasured))
        assertEquals(shown, visible)
        // A feed item that is not a card row (a banner) is ignored.
        assertEquals(
            emptyList<PersonalRecommendation>(),
            ForYouCardVisibility.visibleCards(listOf(Span(0, "broader_results_banner", 0, 100)), 0, 800, emptyMap()),
        )
    }
}

package eu.kanade.tachiyomi.ui.browse

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BrowseTabLayoutTest {

    @Test
    fun `no saved order keeps the default, including Feed in front`() {
        assertEquals(listOf("sources", "for_you", "feed", "extensions", "migrate"), BrowseTabLayout.parse("", feedInFront = false))
        assertEquals(listOf("feed", "sources", "for_you", "extensions", "migrate"), BrowseTabLayout.parse("", feedInFront = true))
    }

    @Test
    fun `a saved order is kept, junk is dropped, and missing tabs come last`() {
        assertEquals(
            listOf("extensions", "feed", "sources", "for_you", "migrate"),
            BrowseTabLayout.parse("extensions, feed,bogus,feed", feedInFront = false),
        )
    }

    @Test
    fun `moving stops at either end`() {
        val order = BrowseTabLayout.defaultOrder(feedInFront = false)
        assertEquals(listOf("for_you", "sources", "feed", "extensions", "migrate"), BrowseTabLayout.move(order, "for_you", -1))
        assertEquals(order, BrowseTabLayout.move(order, "sources", -1))
        assertEquals(order, BrowseTabLayout.move(order, "migrate", 1))
        assertEquals(order, BrowseTabLayout.parse(BrowseTabLayout.serialize(order), feedInFront = true))
    }

    @Test
    fun `Sources and Extensions cannot be hidden`() {
        assertEquals(setOf("feed", "for_you", "migrate"), BrowseTabLayout.HIDEABLE)
    }
}

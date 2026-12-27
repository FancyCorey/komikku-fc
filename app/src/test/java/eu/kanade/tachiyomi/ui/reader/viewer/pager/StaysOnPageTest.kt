package eu.kanade.tachiyomi.ui.reader.viewer.pager

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StaysOnPageTest {
    private val chapters = listOf("3-1" to null, "3-2" to "4-1", "4-2" to null)

    @Test
    fun `swiping back while a chapter opens keeps the page on screen`() {
        assertTrue(staysOnPage(openAtStart = false, page = "4-1", items = chapters))
        assertTrue(staysOnPage(openAtStart = false, page = "3-1", items = chapters))
    }

    @Test
    fun `a chapter that was asked for opens at its start`() {
        assertFalse(staysOnPage(openAtStart = true, page = "4-1", items = chapters))
        assertFalse(staysOnPage(openAtStart = false, page = "5-1", items = chapters))
    }
}

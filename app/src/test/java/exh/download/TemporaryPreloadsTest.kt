package exh.download

import exh.util.FakePreferenceStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.download.service.DownloadPreferences

class TemporaryPreloadsTest {

    @Test
    fun `a preloaded chapter is taken once, anything else never`() {
        val prefs = DownloadPreferences(FakePreferenceStore())
        TemporaryPreloads.add(prefs, listOf(1L, 2L))

        assertTrue(TemporaryPreloads.take(prefs, 1L))
        assertFalse(TemporaryPreloads.take(prefs, 1L))
        assertFalse(TemporaryPreloads.take(prefs, 3L))
        assertEquals(setOf("2"), prefs.temporaryPreloadedChapterIds.get())
    }

    @Test
    fun `a forgotten chapter is no longer a preload`() {
        val prefs = DownloadPreferences(FakePreferenceStore())
        TemporaryPreloads.add(prefs, listOf(1L, 2L, 3L))

        TemporaryPreloads.forget(prefs, listOf(1L, 3L, 4L))

        assertFalse(TemporaryPreloads.take(prefs, 1L))
        assertFalse(TemporaryPreloads.take(prefs, 3L))
        assertTrue(TemporaryPreloads.take(prefs, 2L))
    }

    @Test
    fun `the list keeps only the newest entries`() {
        val ids = (1L..TemporaryPreloads.MAX_REMEMBERED + 10L).toList()

        val kept = TemporaryPreloads.added(emptySet(), ids)

        assertEquals(TemporaryPreloads.MAX_REMEMBERED, kept.size)
        assertTrue("11" in kept)
        assertFalse("10" in kept)
    }
}

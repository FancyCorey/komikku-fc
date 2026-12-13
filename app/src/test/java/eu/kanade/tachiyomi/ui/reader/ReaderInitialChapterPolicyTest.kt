package eu.kanade.tachiyomi.ui.reader

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter

class ReaderInitialChapterPolicyTest {
    @Test
    fun `restored position wins over the original launch page`() {
        assertEquals(1, ReaderInitialChapterPolicy.resolvePage(10L, 10L, 0, 1))
        assertEquals(0, ReaderInitialChapterPolicy.resolvePage(10L, 10L, 7, 0))
    }

    @Test
    fun `fresh explicit page remains selected without restored progress`() {
        assertEquals(7, ReaderInitialChapterPolicy.resolvePage(10L, 10L, 7))
        assertEquals(0, ReaderInitialChapterPolicy.resolvePage(10L, 10L, 0, -1))
    }

    @Test
    fun `missing page leaves chapter progress to the loader`() {
        assertNull(ReaderInitialChapterPolicy.resolvePage(10L, 10L, null))
        assertNull(ReaderInitialChapterPolicy.resolvePage(10L, 10L, -1, -2))
    }

    @Test
    fun `fallback chapter does not inherit requested or restored page`() {
        assertNull(ReaderInitialChapterPolicy.resolvePage(10L, 20L, 7, 9))
    }

    @Test
    fun `a shorter alternate chapter starts at the first page instead of the last`() {
        assertEquals(0, ReaderInitialChapterPolicy.resolveAlternatePage(requestedPage = 5, pageCount = 3))
        assertEquals(2, ReaderInitialChapterPolicy.resolveAlternatePage(requestedPage = 2, pageCount = 3))
    }

    @Test
    fun `exact chapter opens even if the manga filter hides it`() {
        val visible = mockk<Chapter> { every { id } returns 1L }
        val requested = mockk<Chapter> { every { id } returns 12L }
        assertEquals(
            requested,
            ReaderInitialChapterPolicy.selectChapter(listOf(visible), listOf(visible, requested), 12L, requireExact = true),
        )
    }

    @Test
    fun `switching sources cannot silently open a different chapter`() {
        val visible = mockk<Chapter> { every { id } returns 1L }
        assertNull(ReaderInitialChapterPolicy.selectChapter(listOf(visible), listOf(visible), 12L, requireExact = true))
    }

    @Test
    fun `stale reader launch falls back to the first visible chapter`() {
        val first = mockk<Chapter> { every { id } returns 5L }
        val second = mockk<Chapter> { every { id } returns 10L }
        assertEquals(
            first,
            ReaderInitialChapterPolicy.selectChapter(listOf(first, second), listOf(first, second), 99L, requireExact = false),
        )
    }

    @Test
    fun `empty chapter list remains unavailable`() {
        assertNull(ReaderInitialChapterPolicy.selectChapter(emptyList(), emptyList(), 99L, requireExact = false))
    }
}

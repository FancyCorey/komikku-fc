package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter

class DownloadChapterDeletionTest {

    @Test
    fun `failed directory deletion is excluded from returned chapters`() {
        val first = mockk<UniFile>()
        val second = mockk<UniFile>()
        every { first.delete() } returns true
        every { second.delete() } returns false
        val firstChapter = Chapter.create().copy(id = 1L)
        val secondChapter = Chapter.create().copy(id = 2L)

        val deleted = deleteChapterDirectories(
            listOf(firstChapter to first, secondChapter to second),
        )

        assertEquals(listOf(firstChapter), deleted)
    }

    @Test
    fun `provider refusal and exceptions preserve chapter state and allow other deletions`() {
        val revoked = mockk<UniFile> { every { delete() } throws SecurityException() }
        val removed = mockk<UniFile> { every { delete() } returns true }
        val first = Chapter.create().copy(id = 1L)
        val second = Chapter.create().copy(id = 2L)
        assertEquals(listOf(second), deleteChapterDirectories(listOf(first to revoked, second to removed)))
    }

    @Test
    fun `cleanup only accepts an exact chapter temporary path`() {
        val known = setOf("Chapter 1", "Chapter 2")
        assertTrue(isKnownTemporaryDownload("Chapter 1_tmp", known))
        assertFalse(isKnownTemporaryDownload("Chapter 1", known))
        assertFalse(isKnownTemporaryDownload("Old release.cbz", known))
        assertFalse(isKnownTemporaryDownload("Unknown_tmp", known))
        assertFalse(isKnownTemporaryDownload("kmk-unverified-stage_tmp", known))
        assertFalse(isKnownTemporaryDownload("Chapter 1_tmp", emptySet()))
    }
}

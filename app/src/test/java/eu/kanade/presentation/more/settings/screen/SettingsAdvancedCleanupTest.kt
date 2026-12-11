package eu.kanade.presentation.more.settings.screen

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import java.io.File
import java.io.IOException

class SettingsAdvancedCleanupTest {
    @Test
    fun failedLookupProtectsItsTitleAndKeepsTheResultIncomplete() = runBlocking {
        val repository = mockk<ChapterRepository>()
        val chapter = mockk<Chapter>()
        coEvery { repository.getChapterByMangaId(1L, false) } throws IOException("database unavailable")
        coEvery { repository.getChapterByMangaId(2L, false) } returns listOf(chapter)
        val lookup = GetChaptersByMangaId(repository)
        val progress = AdvancedDownloadCleanup(lookup)

        progress.cleanKnownTitle(1L) { error("Cleanup must skip this title") }
        assertEquals(0, progress.foldersCleared)
        progress.cleanKnownTitle(2L) {
            assertSame(chapter, it.single())
            2
        }
        assertEquals(2, progress.foldersCleared)
        assertTrue(progress.lookupFailed)
        assertTrue(lookup.await(1L).isEmpty())
    }

    @Test
    fun successfulEmptyLookupStillAllowsConfirmedCleanup() = runBlocking {
        val repository = mockk<ChapterRepository>()
        coEvery { repository.getChapterByMangaId(1L, false) } returns emptyList()
        val progress = AdvancedDownloadCleanup(GetChaptersByMangaId(repository))
        progress.cleanKnownTitle(1L) {
            assertTrue(it.isEmpty())
            1
        }
        assertEquals(1, progress.foldersCleared)
        assertFalse(progress.lookupFailed)
    }

    @Test
    fun cancellationStopsCleanup() {
        val repository = mockk<ChapterRepository>()
        coEvery { repository.getChapterByMangaId(1L, false) } throws CancellationException("cancelled")
        val progress = AdvancedDownloadCleanup(GetChaptersByMangaId(repository))
        assertThrows(CancellationException::class.java) {
            runBlocking { progress.cleanKnownTitle(1L) { error("Cancelled cleanup") } }
        }
    }

    @Test
    fun onlyWebViewFolderIsDeletedOffTheCallerThread(@TempDir root: File) = runBlocking {
        val caller = Thread.currentThread()
        val directory = File(root, "app_webview").apply { mkdir() }
        val unrelated = File(root, "keep").apply { createNewFile() }
        val cleared = clearWebViewStorage(
            root.absolutePath,
            delete = {
                assertNotSame(caller, Thread.currentThread())
                assertEquals(directory, it)
                it.deleteRecursively()
            },
        ) {
            assertSame(caller, Thread.currentThread())
            File(directory, "cache").createNewFile()
        }
        assertTrue(cleared)
        assertFalse(directory.exists())
        assertTrue(unrelated.exists())
    }

    @Test
    fun webViewRequiresSuccessfulDeletionAndNoRemainingFolder(@TempDir root: File) = runBlocking {
        assertFalse(clearWebViewStorage(null) { error("Missing data directory") })
        assertTrue(clearWebViewStorage(root.absolutePath) {})
        File(root, "app_webview").mkdir()
        assertFalse(clearWebViewStorage(root.absolutePath, delete = { false }) {})
        assertFalse(clearWebViewStorage(root.absolutePath, delete = { true }) {})
    }
}

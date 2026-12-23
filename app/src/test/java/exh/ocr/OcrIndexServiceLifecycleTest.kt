package exh.ocr

import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import java.io.IOException

class OcrIndexServiceLifecycleTest {

    @Test
    fun `page enumeration failure publishes a stable terminal error`() = runBlocking {
        val recognizer = RecordingRecognizer()
        val pageProvider = mockk<OcrDownloadPageProvider>()
        val repository = mockk<OcrIndexRepository>()
        coEvery { repository.beginIndexing() } returns 7L
        coEvery { repository.finishIndexing(7L) } returns Unit
        coEvery { pageProvider.enumeratePages(any(), any()) } throws IOException("/private/page.cbz")
        val progress = mutableListOf<OcrIndexProgress>()
        val service = OcrIndexService(
            context = mockk<Context>(relaxed = true),
            recognizer = recognizer,
            pageProvider = pageProvider,
            repository = repository,
        )

        service.runIndexing(OcrScope.AllDownloaded, onProgress = progress::add)

        coVerify(exactly = 1) { repository.finishIndexing(7L) }
        assertEquals(1, progress.size)
        assertTrue(progress.single().isFailed)
        assertEquals(OcrErrorKey.Storage.storageKey, progress.single().lastError)
        assertTrue(progress.single().lastError!!.contains("ocr_error_"))
        assertTrue(!progress.single().lastError!!.contains("private"))
    }

    @Test
    fun `an unreadable chapter is a terminal failure when no pages are available`() = runBlocking {
        val pageProvider = mockk<OcrDownloadPageProvider>()
        val repository = mockk<OcrIndexRepository>()
        coEvery { repository.beginIndexing() } returns 7L
        coEvery { repository.finishIndexing(7L) } returns Unit
        coEvery { pageProvider.enumeratePages(any(), any()) } returns OcrPageEnumeration(emptyList(), 2)
        val service = OcrIndexService(mockk(), RecordingRecognizer(), pageProvider, repository)
        val progress = mutableListOf<OcrIndexProgress>()

        service.runIndexing(OcrScope.AllDownloaded, onProgress = progress::add)

        val terminal = progress.single()
        assertTrue(terminal.isFailed)
        assertEquals(2, terminal.unreadableChapters)
        assertEquals(0, terminal.failedPages)
        assertEquals(OcrErrorKey.UnreadableChapters.storageKey, terminal.lastError)
    }

    @Test
    fun `a partial run preserves recognized pages and reports unreadable chapters separately`() = runBlocking {
        val pageProvider = mockk<OcrDownloadPageProvider>()
        val repository = mockk<OcrIndexRepository>()
        val manga = Manga.create().copy(id = 1)
        val chapter = Chapter.create().copy(id = 2, mangaId = manga.id)
        val page = OcrPageRef(manga, chapter, 0, "page", 30, 40, streamProvider = {
            fail("An unchanged successful page should be reused")
        })
        coEvery { repository.beginIndexing() } returns 7L
        coEvery { repository.finishIndexing(7L) } returns Unit
        coEvery { repository.getExistingPageState(2, 0, "page", "test", "test") } returns
            OcrPageState("page", OCR_STATUS_SUCCESS, 2, null, 30, 40)
        coEvery { pageProvider.enumeratePages(any(), any()) } returns OcrPageEnumeration(listOf(page), 2)
        val service = OcrIndexService(mockk(), RecordingRecognizer(), pageProvider, repository)
        val progress = mutableListOf<OcrIndexProgress>()

        service.runIndexing(OcrScope.AllDownloaded, onProgress = progress::add)

        val terminal = progress.last()
        assertTrue(terminal.isComplete)
        assertEquals(1, terminal.totalPages)
        assertEquals(1, terminal.recognizedPages)
        assertEquals(2, terminal.unreadableChapters)
        assertEquals(0, terminal.failedPages)
    }

    @Test
    fun `service close delegates to the recognizer`() {
        val recognizer = RecordingRecognizer()
        val service = OcrIndexService(
            context = mockk<Context>(relaxed = true),
            recognizer = recognizer,
            pageProvider = mockk(relaxed = true),
            repository = mockk(relaxed = true),
        )

        service.close()

        assertTrue(recognizer.closed)
    }

    private class RecordingRecognizer : OcrTextRecognizer {
        var closed = false

        override val engineKey = "test"
        override val engineVersion = "test"

        override suspend fun recognizeText(input: OcrImageInput): OcrPageText = OcrPageText("")

        override fun close() {
            closed = true
        }
    }
}

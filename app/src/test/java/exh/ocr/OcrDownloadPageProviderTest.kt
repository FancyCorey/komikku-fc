package exh.ocr

import android.content.Context
import android.net.Uri
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Page
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import mihon.core.archive.ArchiveEntry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.io.Closeable
import java.io.IOException
import java.io.InputStream

class OcrDownloadPageProviderTest {

    @Test
    fun `owned archive stream closes reader when entry close fails`() {
        val reader = mockk<Closeable>(relaxed = true)
        val entryStream = object : InputStream() {
            override fun read(): Int = -1

            override fun close() {
                throw IOException("entry-close-failed")
            }
        }

        val stream = ownedArchiveEntryStream(reader, entryStream)

        assertThrows(IOException::class.java) { stream.close() }
        verify(exactly = 1) { reader.close() }
    }

    @Test
    fun `capped archive selection keeps sorted image names without retaining every entry`() {
        val entries = sequenceOf(
            ArchiveEntry("page-04.jpg", true, false),
            ArchiveEntry("notes.txt", true, false),
            ArchiveEntry("page-02.jpg", true, false),
            ArchiveEntry("page-01.jpg", true, false),
            ArchiveEntry("page-03.jpg", true, false),
        )

        assertEquals(
            listOf("page-01.jpg", "page-02.jpg"),
            selectArchiveImageNames(entries, isImage = { it.endsWith(".jpg") }, maxPages = 2),
        )
    }

    @Test
    fun `archive selector accepts the remaining global page capacity`() {
        val remainingPages = 5 - 3
        val entries = sequenceOf(
            ArchiveEntry("page-04.jpg", true, false),
            ArchiveEntry("page-02.jpg", true, false),
            ArchiveEntry("page-01.jpg", true, false),
        )

        assertEquals(
            listOf("page-01.jpg", "page-02.jpg"),
            selectArchiveImageNames(entries, isImage = { it.endsWith(".jpg") }, maxPages = remainingPages),
        )
    }

    @Test
    fun `archive selector follows canonical reader natural ordering`() {
        val entries = sequenceOf(
            ArchiveEntry("page-10.jpg", true, false),
            ArchiveEntry("page-2.jpg", true, false),
            ArchiveEntry("page-1.jpg", true, false),
        )

        assertEquals(
            listOf("page-1.jpg", "page-2.jpg", "page-10.jpg"),
            selectArchiveImageNames(
                entries,
                isImage = { it.endsWith(".jpg") },
                maxPages = 0,
            ),
        )
    }

    @Test
    fun `enumeration applies one page cap across indexed and verified shared chapters`() = mockkStatic(UniFile::class) {
        runTest {
            val pageUri = mockk<Uri>()
            val excludedPageUri = mockk<Uri>()
            val context = mockk<Context>()
            every { UniFile.fromUri(context, pageUri) } returns null
            val downloadManager = mockk<DownloadManager>()
            val downloadProvider = mockk<DownloadProvider>()
            val sourceManager = mockk<SourceManager>()
            val getLibraryManga = mockk<GetLibraryManga>()
            val getChapters = mockk<GetChaptersByMangaId>()
            val source = mockk<Source>()
            val chapterDir = mockk<UniFile>()
            val secondDir = mockk<UniFile>()
            val manga = Manga.create().copy(id = 1, source = 10, ogTitle = "Manga")
            val first = Chapter.create().copy(id = 11, mangaId = manga.id, name = "Chapter 1", url = "/1")
            val second = Chapter.create().copy(id = 12, mangaId = manga.id, name = "Chapter 2", url = "/2")

            every { sourceManager.getOrStub(manga.source) } returns source
            coEvery { getLibraryManga.await() } returns listOf(
                LibraryManga(manga, emptyList(), 2, 0, 0, 0, 0, 0, 0, 0),
            )
            coEvery { getChapters.await(manga.id, applyFilter = false) } returns listOf(first, second)
            every { downloadManager.isChapterDownloaded(any(), any(), first.url, any(), any(), any()) } returns true
            every { downloadManager.isChapterDownloaded(any(), any(), second.url, any(), any(), any()) } returns false
            every { downloadProvider.hasSharedDownloadFolders(source) } returns true
            coEvery { downloadProvider.findOwnedChapterDir(any(), any(), first.url, manga, source) } returns chapterDir
            coEvery { downloadProvider.findOwnedChapterDir(any(), any(), second.url, manga, source) } returns secondDir
            every { chapterDir.isFile } returns false
            every { secondDir.isFile } returns false
            every { downloadManager.buildPagesFromDownload(chapterDir) } returns listOf(
                Page(0, uri = pageUri),
                Page(1, uri = pageUri),
            )
            every { downloadManager.buildPagesFromDownload(secondDir) } returns listOf(
                Page(0, uri = pageUri),
                Page(1, uri = excludedPageUri),
            )

            val result = OcrDownloadPageProvider(
                context = context,
                downloadManager = downloadManager,
                downloadProvider = downloadProvider,
                sourceManager = sourceManager,
                getLibraryManga = getLibraryManga,
                getChaptersByMangaId = getChapters,
            ).enumeratePages(OcrScope.AllDownloaded, maxPages = 3)

            assertEquals(0, result.unreadableChapters)
            assertEquals(listOf(first.id, first.id, second.id), result.pages.map { it.chapter.id })
            assertEquals(listOf(0, 1, 0), result.pages.map { it.pageIndex })
            verify(exactly = 0) { UniFile.fromUri(context, excludedPageUri) }
        }
    }

    @Test
    fun `enumeration counts unreadable downloads and skips ordinary online chapters`() = runTest {
        val downloads = mockk<DownloadManager>()
        val provider = mockk<DownloadProvider>()
        val sources = mockk<SourceManager>()
        val library = mockk<GetLibraryManga>()
        val chapters = mockk<GetChaptersByMangaId>()
        val source = mockk<Source>()
        val directory = mockk<UniFile>()
        val manga = Manga.create().copy(id = 1, source = 10)
        val missing = Chapter.create().copy(id = 11, mangaId = manga.id, url = "/missing")
        val broken = missing.copy(id = 12, url = "/broken")
        val online = missing.copy(id = 13, url = "/online")
        val ocr = OcrDownloadPageProvider(mockk(), downloads, provider, sources, library, chapters)
        coEvery { library.await() } returns listOf(LibraryManga(manga, emptyList(), 3, 0, 0, 0, 0, 0, 0, 0))
        every { sources.getOrStub(manga.source) } returns source
        coEvery { chapters.await(manga.id) } returns listOf(missing, broken, online)
        every { downloads.isChapterDownloaded(any(), any(), "/missing", any(), any(), any()) } returns true
        every { downloads.isChapterDownloaded(any(), any(), "/broken", any(), any(), any()) } returns true
        every { downloads.isChapterDownloaded(any(), any(), "/online", any(), any(), any()) } returns false
        every { provider.hasSharedDownloadFolders(source) } returns false
        coEvery { provider.findOwnedChapterDir(any(), any(), "/missing", any(), source) } returns null
        coEvery { provider.findOwnedChapterDir(any(), any(), "/broken", any(), source) } returns directory
        every { directory.isFile } returns false
        every { downloads.buildPagesFromDownload(any()) } throws IOException()

        val result = ocr.enumeratePages(OcrScope.SingleManga(manga.id))

        assertEquals(2, result.unreadableChapters)
        assertEquals(emptyList<OcrPageRef>(), result.pages)
        coVerify(exactly = 0) { provider.findOwnedChapterDir(any(), any(), "/online", any(), source) }

        every { downloads.buildPagesFromDownload(any()) } throws CancellationException()
        try {
            ocr.enumeratePages(OcrScope.SingleManga(manga.id))
            fail<Unit>("Enumeration swallowed cancellation")
        } catch (_: CancellationException) {
            verify(exactly = 1) { downloads.isChapterDownloaded(any(), any(), "/online", any(), any(), any()) }
        }
    }
}

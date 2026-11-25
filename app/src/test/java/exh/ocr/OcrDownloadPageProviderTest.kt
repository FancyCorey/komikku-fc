package exh.ocr

import android.content.Context
import android.net.Uri
import com.hippo.unifile.UniFile
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Page
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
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
import tachiyomi.source.local.LocalSource
import tachiyomi.source.local.io.Format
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
    fun `enumeration applies one page cap across downloaded chapters`() = runTest {
        mockkStatic(UniFile::class)
        val pageUri = mockk<Uri>(relaxed = true)
        every { UniFile.fromUri(any(), pageUri) } returns null
        val context = mockk<Context>(relaxed = true)
        val downloadManager = mockk<DownloadManager>(relaxed = true)
        val downloadProvider = mockk<DownloadProvider>(relaxed = true)
        val sourceManager = mockk<SourceManager>(relaxed = true)
        val getLibraryManga = mockk<GetLibraryManga>()
        val getChapters = mockk<GetChaptersByMangaId>()
        val source = mockk<Source>(relaxed = true)
        val chapterDir = mockk<com.hippo.unifile.UniFile>(relaxed = true)
        val manga = Manga.create().copy(id = 1, source = 10, ogTitle = "Manga")
        val first = Chapter.create().copy(id = 11, mangaId = manga.id, name = "Chapter 1", url = "/1")
        val second = Chapter.create().copy(id = 12, mangaId = manga.id, name = "Chapter 2", url = "/2")

        every { sourceManager.get(manga.source) } returns null
        every { sourceManager.getOrStub(manga.source) } returns source
        every { source.id } returns 10
        coEvery { getLibraryManga.await() } returns listOf(
            LibraryManga(manga, emptyList(), 2, 0, 0, 0, 0, 0, 0, 0),
        )
        coEvery { getChapters.await(manga.id) } returns listOf(first, second)
        every { downloadManager.isChapterDownloaded(any(), any(), any(), any(), any()) } returns true
        every { downloadProvider.findChapterDir(any(), any(), any(), any(), any()) } returns chapterDir
        every { chapterDir.isFile } returns false
        every { downloadManager.buildPageList(source, manga, first) } returns listOf(
            Page(0, uri = pageUri),
            Page(1, uri = pageUri),
        )
        every { downloadManager.buildPageList(source, manga, second) } returns listOf(
            Page(0, uri = pageUri),
            Page(1, uri = Uri.parse("content://chapter-2/page-2")),
        )

        val pages = OcrDownloadPageProvider(
            context = context,
            downloadManager = downloadManager,
            downloadProvider = downloadProvider,
            sourceManager = sourceManager,
            getLibraryManga = getLibraryManga,
            getChaptersByMangaId = getChapters,
        ).enumeratePages(OcrScope.AllDownloaded, maxPages = 3).pages

        assertEquals(3, pages.size)
        assertEquals(listOf(first.id, first.id, second.id), pages.map { it.chapter.id })
        assertEquals(listOf(0, 1, 0), pages.map { it.pageIndex })
        unmockkStatic(UniFile::class)
    }

    @Test
    fun `local directories follow the reader natural ordering`() = runTest {
        val context = mockk<Context>()
        val downloads = mockk<DownloadManager>()
        val provider = mockk<DownloadProvider>()
        val sourceManager = mockk<SourceManager>()
        val library = mockk<GetLibraryManga>()
        val chapters = mockk<GetChaptersByMangaId>()
        val source = mockk<LocalSource>()
        val directory = mockk<UniFile>()
        val page2 = mockk<UniFile>(relaxed = true)
        val page10 = mockk<UniFile>(relaxed = true)
        val uri2 = mockk<Uri> { every { toString() } returns "content://local/2.jpg" }
        val uri10 = mockk<Uri> { every { toString() } returns "content://local/10.jpg" }
        val manga = Manga.create().copy(id = 2, source = 0, ogTitle = "Local Manga")
        val chapter = Chapter.create().copy(id = 21, mangaId = manga.id, name = "Chapter 1", url = "fixture/chapter-1")
        every { sourceManager.getOrStub(manga.source) } returns source
        coEvery { library.await() } returns listOf(LibraryManga(manga, emptyList(), 1, 0, 0, 0, 0, 0, 0, 0))
        coEvery { chapters.await(manga.id) } returns listOf(chapter)
        every { provider.findChapterDir(any(), any(), any(), any(), source) } returns null
        every { source.getFormat(match { it.url == chapter.toSChapter().url }) } returns Format.Directory(directory)
        every { directory.listFiles() } returns arrayOf(page10, page2)
        every { page2.name } returns "2.jpg"
        every { page2.uri } returns uri2
        every { page10.name } returns "10.jpg"
        every { page10.uri } returns uri10

        val result = OcrDownloadPageProvider(context, downloads, provider, sourceManager, library, chapters)
            .enumeratePages(OcrScope.AllDownloaded)

        assertEquals(listOf(uri2.toString(), uri10.toString()), result.pages.map { it.pageIdentity })
        assertEquals(0, result.unreadableChapters)
        verify { downloads wasNot Called }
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
        every { downloads.isChapterDownloaded(any(), any(), "/missing", any(), any()) } returns true
        every { downloads.isChapterDownloaded(any(), any(), "/broken", any(), any()) } returns true
        every { downloads.isChapterDownloaded(any(), any(), "/online", any(), any()) } returns false
        every { provider.findChapterDir(any(), any(), "/missing", any(), source) } returns null
        every { provider.findChapterDir(any(), any(), "/broken", any(), source) } returns directory
        every { directory.isFile } returns false
        every { downloads.buildPageList(source, manga, broken) } throws IOException()

        val result = ocr.enumeratePages(OcrScope.SingleManga(manga.id))

        assertEquals(2, result.unreadableChapters)
        assertEquals(emptyList<OcrPageRef>(), result.pages)
        verify(exactly = 0) { provider.findChapterDir(any(), any(), "/online", any(), source) }

        every { downloads.buildPageList(source, manga, broken) } throws CancellationException()
        try {
            ocr.enumeratePages(OcrScope.SingleManga(manga.id))
            fail<Unit>("Enumeration swallowed cancellation")
        } catch (_: CancellationException) {
            verify(exactly = 1) { downloads.isChapterDownloaded(any(), any(), "/online", any(), any()) }
        }
    }
}

package exh.ocr

import android.app.Application
import com.hippo.unifile.UniFile
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.LocalSource
import tachiyomi.source.local.io.Format

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, manifest = Config.NONE, sdk = [30])
class OcrLocalDirectoryPageProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `local directories follow the reader natural ordering`() = runTest {
        val downloads = mockk<DownloadManager>()
        val provider = mockk<DownloadProvider>()
        val sourceManager = mockk<SourceManager>()
        val library = mockk<GetLibraryManga>()
        val chapters = mockk<GetChaptersByMangaId>()
        val source = mockk<LocalSource>()
        val directory = mockk<UniFile>()
        val page2 = requireNotNull(UniFile.fromFile(tempFolder.newFile("2.jpg")))
        val page10 = requireNotNull(UniFile.fromFile(tempFolder.newFile("10.jpg")))
        val manga = Manga.create().copy(id = 2, source = 0, ogTitle = "Local Manga")
        val chapter = Chapter.create().copy(id = 21, mangaId = manga.id, name = "Chapter 1", url = "fixture/chapter-1")
        val sourceChapterUrl = chapter.toSChapter().url
        every { sourceManager.getOrStub(manga.source) } returns source
        coEvery { library.await() } returns listOf(LibraryManga(manga, emptyList(), 1, 0, 0, 0, 0, 0, 0, 0))
        coEvery { chapters.await(manga.id, applyFilter = false) } returns listOf(chapter)
        coEvery { provider.findOwnedChapterDir(any(), any(), any(), any(), source) } returns null
        every { source.getFormat(match { it.url == sourceChapterUrl }) } returns Format.Directory(directory)
        every { directory.listFiles() } returns arrayOf(page10, page2)

        val result = OcrDownloadPageProvider(
            RuntimeEnvironment.getApplication(),
            downloads,
            provider,
            sourceManager,
            library,
            chapters,
        ).enumeratePages(OcrScope.AllDownloaded)

        assertEquals(listOf(page2.uri.toString(), page10.uri.toString()), result.pages.map { it.pageIdentity })
        assertEquals(listOf(0, 1), result.pages.map { it.pageIndex })
        assertEquals(0, result.unreadableChapters)
        verify { downloads wasNot Called }
    }
}

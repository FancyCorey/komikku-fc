package eu.kanade.tachiyomi.data.download

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.hippo.unifile.UniFile
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class DownloadAfterReadingTest {
    @Test
    fun queuedDownloadsUseCurrentChapterOwnershipAndKeepUnreadAndBookmarkedChapters() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 1L, source = 2L, ogTitle = "Manga")
        val finished = Chapter.create().copy(id = 3L, mangaId = manga.id, url = "/one", name = "One", read = true)
        val unread = finished.copy(id = 4L, url = "/two", name = "Two")
        val bookmark = finished.copy(id = 5L, url = "/three", name = "Three")
        val moved = finished.copy(id = 6L, url = "/four", name = "Four")
        val getChapter = mockk<GetChapter> {
            coEvery { await(finished.id) } returns finished
            coEvery { await(unread.id) } returns unread.copy(read = false)
            coEvery { await(bookmark.id) } returns bookmark.copy(bookmark = true)
            coEvery { await(moved.id) } returns moved.copy(mangaId = 9L)
        }
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(getChapter)
            }
            DownloadPendingDeleter(context).addChapters(listOf(finished, unread, bookmark, moved), manga)
            val source = mockk<Source> { every { id } returns manga.source }
            val sources = mockk<SourceManager> { every { get(manga.source) } returns source }
            val chapterDir = mockk<UniFile> { every { delete() } returns true }
            val provider = mockk<DownloadProvider> {
                every { findChapterDirs(listOf(finished), any(), source) } returns (null to listOf(finished to chapterDir))
            }
            val prefs = FakePreferenceStore()
            val manager = DownloadManager(
                context = context,
                provider = provider,
                cache = mockk(relaxed = true),
                getCategories = mockk { coEvery { await(manga.id) } returns emptyList() },
                sourceManager = sources,
                downloadPreferences = DownloadPreferences(prefs).also { it.removeBookmarkedChapters.set(false) },
                sourcePreferences = SourcePreferences(prefs),
                downloader = mockk(relaxed = true),
            )

            manager.deletePendingChapters()
            manager.deletePendingChapters()

            verify(exactly = 1) { provider.findChapterDirs(listOf(finished), any(), source) }
            verify(exactly = 1) { chapterDir.delete() }
        } finally {
            Injekt = originalInjector
        }
    }
}

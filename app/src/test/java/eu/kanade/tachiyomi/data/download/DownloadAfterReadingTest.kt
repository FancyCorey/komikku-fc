package eu.kanade.tachiyomi.data.download

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.hippo.unifile.UniFile
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.source.Source
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.model.History
import tachiyomi.domain.manga.interactor.GetAllManga
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.util.Date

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
            var sourceAvailable = false
            val sources = mockk<SourceManager> { every { get(manga.source) } answers { source.takeIf { sourceAvailable } } }
            val chapterDir = mockk<UniFile> { every { delete() } returns true }
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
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
            verify(exactly = 0) { chapterDir.delete() }
            sourceAvailable = true
            manager.deletePendingChapters()
            manager.deletePendingChapters()

            verify(exactly = 1) { provider.findChapterDirs(listOf(finished), any(), source) }
            verify(exactly = 1) { chapterDir.delete() }
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun refreshRemovesOnlyTheLatestCompletedVerifiedDownloadWhenEnabled() = runBlocking {
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 10, source = 12)
        val older = Chapter.create().copy(id = 11, mangaId = manga.id, name = "Older", url = "/old", read = true)
        val latest = older.copy(id = 12, name = "Latest", url = "/latest")
        val source = mockk<Source> { every { id } returns manga.source }
        val prefs = FakePreferenceStore()
        val settings = DownloadPreferences(prefs).also { it.removeBookmarkedChapters.set(false) }
        var bookmark = true
        var verified = true
        var queued = false
        val archive = mockk<UniFile> {
            every { name } returns "Latest.cbz"
            every { uri } returns android.net.Uri.parse("content://downloads/title/Latest.cbz")
            every { lastModified() } returns 42L
            every { length() } returns 512L
            every { isFile } returns true
            every { delete() } returns true
        }
        val folder = mockk<UniFile> {
            every { findFile("Latest.cbz") } returns archive
            every { listFiles() } returns arrayOf(archive)
            every { uri } returns android.net.Uri.parse("content://downloads/title")
        }
        val provider = mockk<DownloadProvider> {
            every { isDownloadsDirAccessible() } returns true
            coEvery { awaitSourceFolderRegistration() } returns DownloadProvider.SourceFolderRegistration(emptyMap())
            every { chapterStatusLookup() } returns mockk { every { ownsCleanupFolder(folder, manga) } returns true }
            every { findMangaDirs(manga, source) } returns sequenceOf(folder)
            every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>() + ".cbz") }
            coEvery { matchesCleanupChapter(archive, folder, source, latest) } answers { verified }
        }
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(mockk<GetManga> { coEvery { await(manga.id) } returns manga })
                addSingleton(mockk<GetChaptersByMangaId> { coEvery { await(manga.id) } returns listOf(latest, older) })
                addSingleton(mockk<GetChapter> { coEvery { await(latest.id) } answers { latest.copy(bookmark = bookmark) } })
                addSingleton(
                    mockk<GetHistory> {
                        coEvery { await(manga.id) } returns listOf(History(1, older.id, Date(1), 1), History(2, latest.id, Date(2), 1))
                    },
                )
            }
            val cache = mockk<DownloadCache>(relaxed = true) { every { getDownloadCount(manga) } returns 2 }
            val manager = DownloadManager(
                context = ApplicationProvider.getApplicationContext<Application>(),
                provider = provider,
                cache = cache,
                getCategories = mockk { coEvery { await(manga.id) } returns emptyList() },
                sourceManager = mockk { every { get(manga.source) } returns source },
                downloadPreferences = settings,
                sourcePreferences = SourcePreferences(prefs),
                downloader = mockk {
                    every { queueState } returns MutableStateFlow<List<Download>>(emptyList()).asStateFlow()
                    coEvery { cleanUnqueuedManga<Unit>(manga.id, any()) } coAnswers {
                        if (queued) null else secondArg<suspend () -> Unit>()()
                    }
                },
            )
            settings.removeAfterReadSlots.set(-1)
            manager.deleteLastReadDownloadAfterRefresh(manga, source)
            settings.removeAfterReadSlots.set(1)
            manager.deleteLastReadDownloadAfterRefresh(manga, source)
            coVerify(exactly = 0) { provider.awaitSourceFolderRegistration() }

            settings.removeAfterReadSlots.set(0)
            manager.deleteLastReadDownloadAfterRefresh(manga, source)
            bookmark = false
            verified = false
            manager.deleteLastReadDownloadAfterRefresh(manga, source)
            verified = true
            queued = true
            manager.deleteLastReadDownloadAfterRefresh(manga, source)
            verify(exactly = 0) { archive.delete() }

            queued = false
            manager.deleteLastReadDownloadAfterRefresh(manga, source)
            verify(exactly = 1) { archive.delete() }
            verify(exactly = 1) { cache.invalidateCache() }
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun nonLibraryCleanupRechecksLibraryAndQueueAfterDiscovery() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val eligible = Manga.create().copy(id = 101, source = 12)
        val addedToLibrary = eligible.copy(id = 102)
        val libraryVersion = mockk<Manga> { every { favorite } returns true }
        val newlyQueued = eligible.copy(id = 103)
        val source = mockk<Source> { every { id } returns eligible.source }
        val queue = MutableStateFlow<List<Download>>(emptyList())
        val archive = mockk<UniFile> {
            every { name } returns "One.cbz"
            every { uri } returns android.net.Uri.parse("content://downloads/eligible/One.cbz")
            every { lastModified() } returns 42L
            every { length() } returns 512L
            every { isFile } returns true
            every { delete() } returns true
        }
        val protected = mockk<UniFile> {
            every { name } returns "Two.cbz"
            every { uri } returns android.net.Uri.parse("content://downloads/eligible/Two.cbz")
            every { lastModified() } returns 42L
            every { length() } returns 512L
            every { isFile } returns true
        }
        val folder = mockk<UniFile> {
            every { findFile("One.cbz") } returns archive
            every { listFiles() } returnsMany listOf(arrayOf(archive, protected), arrayOf(protected), arrayOf(archive))
            every { uri } returns android.net.Uri.parse("file:///downloads/eligible")
        }
        val lookup = mockk<DownloadProvider.ChapterStatusLookup> {
            every { ownsCleanupFolder(folder, eligible) } returns true
            every { ownsCleanupFolder(folder, addedToLibrary) } returns true
        }
        val first = Chapter.create().copy(id = 1, mangaId = eligible.id, name = "One", url = "/one")
        val second = first.copy(id = 2, name = "Two", url = "/two")
        var bookmarked = false
        val provider = mockk<DownloadProvider> {
            coEvery { awaitSourceFolderRegistration() } returns DownloadProvider.SourceFolderRegistration(emptyMap())
            every { chapterStatusLookup() } returns lookup
            every { findMangaDirs(any(), source) } answers {
                queue.value = listOf(Download(mockk(), newlyQueued, Chapter.create()))
                sequenceOf(folder)
            }
            every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>() + ".cbz") }
            coEvery { matchesCleanupChapter(any(), folder, source, any()) } answers {
                if (firstArg<UniFile>() === protected) bookmarked = true
                true
            }
        }
        val cache = mockk<DownloadCache>(relaxed = true)
        val prefs = FakePreferenceStore()
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(
                    mockk<GetChaptersByMangaId> {
                        coEvery { await(any()) } answers {
                            listOf(first, second).map { it.copy(mangaId = firstArg<Long>()) }
                        }
                    },
                )
                addSingleton(
                    mockk<GetChapter> {
                        coEvery { await(first.id) } returnsMany listOf(first, first.copy(mangaId = addedToLibrary.id))
                        coEvery { await(second.id) } answers { second.copy(bookmark = bookmarked) }
                    },
                )
                addSingleton(
                    mockk<GetAllManga> {
                        coEvery { await() } returns listOf(eligible, addedToLibrary, newlyQueued)
                    },
                )
                addSingleton(
                    mockk<GetManga> {
                        coEvery { await(eligible.id) } returns eligible
                        coEvery { await(addedToLibrary.id) } returns libraryVersion
                        coEvery { await(newlyQueued.id) } returns newlyQueued
                    },
                )
            }
            val manager = DownloadManager(
                context = context,
                provider = provider,
                cache = cache,
                getCategories = mockk { coEvery { await(any()) } returns emptyList() },
                sourceManager = mockk { every { get(eligible.source) } returns source },
                downloadPreferences = DownloadPreferences(prefs).also { it.removeBookmarkedChapters.set(false) },
                sourcePreferences = SourcePreferences(prefs),
                downloader = mockk {
                    every { queueState } returns queue.asStateFlow()
                    every { queueRestoreJob } returns Job().apply { complete() }
                    every { isQueueReadyForCleanup() } returns true
                    coEvery { cleanUnqueuedManga<Unit>(any(), any()) } coAnswers {
                        val mangaId = firstArg<Long>()
                        if (queue.value.any { it.manga.id == mangaId }) null else secondArg<suspend () -> Unit>()()
                    }
                },
            )
            val counts = manager.clearDownloadsOutsideLibrary()
            assertEquals(1, counts.downloads)
            assertEquals(1, counts.titles)
            assertTrue(bookmarked)
            verify(exactly = 0) { protected.delete() }
            verify(exactly = 1) { archive.delete() }
            verify(exactly = 0) { folder.delete() }
            verify(exactly = 1) { cache.invalidateCache() }
            verify(exactly = 3) { folder.listFiles() }

            val release = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            assertTrue(
                manager.startCleanup(
                    cleanup = {
                        release.await()
                        finished.complete(Unit)
                        0
                    },
                    onComplete = {},
                ),
            )
            try {
                assertEquals(false, manager.startCleanup({ 0 }, {}))
            } finally {
                release.complete(Unit)
                withTimeout(5_000) { finished.await() }
            }
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun markingReadFromNotificationKeepsProtectedDownloadsAndRequiresSuccessfulSave() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val eligible = Manga.create().copy(id = 10L, source = 2L, ogTitle = "Eligible")
        val excluded = eligible.copy(id = 20L, ogTitle = "Excluded")
        val chapter = Chapter.create().copy(id = 11L, mangaId = eligible.id, url = "/one", name = "One")
        val bookmark = chapter.copy(id = 12L, url = "/two", bookmark = true)
        val protected = chapter.copy(id = 21L, mangaId = excluded.id)
        val failed = chapter.copy(id = 13L, url = "/three")
        val saved = mutableSetOf<Long>()
        val getChapter = mockk<GetChapter> {
            coEvery { await(chapter.url, eligible.id) } returns chapter
            coEvery { await(bookmark.url, eligible.id) } returns bookmark
            coEvery { await(failed.url, eligible.id) } returns failed
            coEvery { await(protected.url, excluded.id) } returns protected
        }
        val updateChapter = mockk<UpdateChapter> {
            coEvery { awaitAll(any()) } coAnswers {
                val updates = firstArg<List<ChapterUpdate>>()
                assertTrue(updates.all { it.read == true })
                if (updates.any { it.id == failed.id }) {
                    false
                } else {
                    saved.addAll(updates.map { it.id })
                    true
                }
            }
        }
        val getManga = mockk<GetManga> {
            coEvery { await(eligible.id) } returns eligible
            coEvery { await(excluded.id) } returns excluded
        }
        val source = mockk<Source> { every { id } returns eligible.source }
        val sources = mockk<SourceManager> { every { get(eligible.source) } returns source }
        val chapterDir = mockk<UniFile> { every { delete() } returns true }
        val finished = chapter.copy(read = true)
        val provider = mockk<DownloadProvider> {
            every { findChapterDirs(listOf(finished), eligible, source) } answers {
                assertTrue(saved.containsAll(listOf(chapter.id, bookmark.id)))
                null to listOf(finished to chapterDir)
            }
        }
        val prefs = FakePreferenceStore()
        val downloadPrefs = DownloadPreferences(prefs).also {
            it.removeAfterMarkedAsRead.set(true)
            it.removeBookmarkedChapters.set(false)
            it.removeExcludeCategories.set(setOf("7"))
        }
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(getChapter)
                addSingleton(getManga)
                addSingleton(updateChapter)
                addSingleton(downloadPrefs)
                addSingleton(sources)
            }
            val manager = DownloadManager(
                context = context,
                provider = provider,
                cache = mockk(relaxed = true),
                getCategories = mockk {
                    coEvery { await(eligible.id) } returns emptyList()
                    coEvery { await(excluded.id) } returns listOf(Category(7L, "Keep downloads", 0L, 0L, false))
                },
                sourceManager = sources,
                downloadPreferences = downloadPrefs,
                sourcePreferences = SourcePreferences(prefs),
                downloader = mockk(relaxed = true),
            )
            Injekt.addSingleton(manager)
            val receiver = NotificationReceiver()

            receiver.markAsRead(arrayOf(chapter.url, bookmark.url), eligible.id)
            receiver.markAsRead(arrayOf(protected.url), excluded.id)
            receiver.markAsRead(arrayOf(failed.url), eligible.id)

            assertTrue(protected.id in saved)
            coVerify(exactly = 1) { getManga.await(eligible.id) }
            verify(exactly = 1) { provider.findChapterDirs(any(), any(), any()) }
            verify(exactly = 1) { chapterDir.delete() }
        } finally {
            Injekt = originalInjector
        }
    }
}

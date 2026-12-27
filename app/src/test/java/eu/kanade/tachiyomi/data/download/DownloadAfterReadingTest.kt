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
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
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
import kotlin.concurrent.thread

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
                addSingleton(chaptersOf(finished, unread, bookmark))
            }
            DownloadPendingDeleter(context).addChapters(listOf(finished, unread, bookmark, moved), manga)
            val source = mockk<Source> { every { id } returns manga.source }
            var sourceAvailable = false
            val sources = mockk<SourceManager> { every { get(manga.source) } answers { source.takeIf { sourceAvailable } } }
            val chapterDir = folder("One")
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
                coEvery { provesQueuedChapter(any(), any(), any()) } returns true
                every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>()) }
                every { findChapterDirs(any(), any(), source) } answers {
                    null to firstArg<List<Chapter>>().filter { it.id == finished.id }.map { it to chapterDir }
                }
            }
            val prefs = FakePreferenceStore()
            val manager = DownloadManager(
                context = context,
                provider = provider,
                cache = mockk(relaxed = true),
                getCategories = mockk {
                    coEvery { await() } returns emptyList()
                    coEvery { await(manga.id) } returns emptyList()
                },
                sourceManager = sources,
                downloadPreferences = DownloadPreferences(prefs).also {
                    it.removeBookmarkedChapters.set(false)
                    it.removeAfterReadSlots.set(0)
                },
                sourcePreferences = SourcePreferences(prefs),
                downloader = idleDownloader(),
                chapterWrites = noWrites,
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
    fun removingChosenChaptersLeavesTheRestQueuedAndKeepsFoldersAnotherChapterUses() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 11L, source = 2L, ogTitle = "Manga")
        val one = Chapter.create().copy(id = 21L, mangaId = manga.id, url = "/one", name = "One", read = true)
        val two = one.copy(id = 22L, url = "/two", name = "Two")
        // An older folder name without the URL hash: "Three" and its re-upload answer to the same folder.
        val three = one.copy(id = 23L, url = "/three", name = "Three")
        val reupload = one.copy(id = 24L, url = "/three-again", name = "Three", read = false)
        val getChapter = mockk<GetChapter> {
            listOf(one, two, three, reupload).forEach { chapter -> coEvery { await(chapter.id) } returns chapter }
        }
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(getChapter)
                addSingleton(chaptersOf(one, two, three, reupload))
            }
            DownloadPendingDeleter(context).addChapters(listOf(one, two, three), manga)
            val source = mockk<Source> { every { id } returns manga.source }
            val dirs = mapOf(one.id to folder("One"), two.id to folder("Two"), three.id to folder("Three"))
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
                coEvery { provesQueuedChapter(any(), any(), any()) } returns true
                every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>()) }
                every { findChapterDirs(any(), any(), source) } answers {
                    null to firstArg<List<Chapter>>().mapNotNull { chapter -> dirs[chapter.id]?.let { chapter to it } }
                }
            }
            val manager = manager(context, manga, provider, source)

            manager.deletePendingChapters(only = setOf(one.id))
            verify(exactly = 1) { dirs.getValue(one.id).delete() }
            verify(exactly = 0) { dirs.getValue(two.id).delete() }
            assertEquals(listOf(two.id, three.id), DownloadPendingDeleter(context).getPendingChapters().values.single().map { it.id })

            manager.deletePendingChapters()
            verify(exactly = 1) { dirs.getValue(two.id).delete() }
            // The shared folder may hold the re-upload's pages: kept, and not queued again.
            verify(exactly = 0) { dirs.getValue(three.id).delete() }
            assertTrue(DownloadPendingDeleter(context).getPendingChapters().isEmpty())
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun aRemovalThatCantReadTheTitlesChaptersKeepsTheEntryQueued() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 12L, source = 2L, ogTitle = "Manga")
        val one = Chapter.create().copy(id = 31L, mangaId = manga.id, url = "/one", name = "One", read = true)
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(mockk<GetChapter> { coEvery { await(one.id) } returns one })
                addSingleton(mockk<GetChaptersByMangaId> { coEvery { awaitOrNull(manga.id, any()) } returns null })
            }
            DownloadPendingDeleter(context).addChapters(listOf(one), manga)
            val source = mockk<Source> { every { id } returns manga.source }
            val dir = folder("One")
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
                coEvery { provesQueuedChapter(any(), any(), any()) } returns true
                every { findChapterDirs(any(), any(), source) } returns (null to listOf(one to dir))
            }
            manager(context, manga, provider, source).deletePendingChapters(only = setOf(one.id))
            verify(exactly = 0) { dir.delete() }
            assertEquals(listOf(one.id), DownloadPendingDeleter(context).getPendingChapters().values.single().map { it.id })
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun aRemovalToldToStopPartwayLeavesTheRestQueued() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 13L, source = 2L, ogTitle = "Manga")
        val one = Chapter.create().copy(id = 41L, mangaId = manga.id, url = "/one", name = "One", read = true)
        val two = one.copy(id = 42L, url = "/two", name = "Two")
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(mockk<GetChapter> { listOf(one, two).forEach { c -> coEvery { await(c.id) } returns c } })
                addSingleton(chaptersOf(one, two))
            }
            DownloadPendingDeleter(context).addChapters(listOf(one, two), manga)
            val source = mockk<Source> { every { id } returns manga.source }
            val dirs = mapOf(one.id to folder("One"), two.id to folder("Two"))
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
                coEvery { provesQueuedChapter(any(), any(), any()) } returns true
                every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>()) }
                every { findChapterDirs(any(), any(), source) } answers {
                    null to firstArg<List<Chapter>>().mapNotNull { chapter -> dirs[chapter.id]?.let { chapter to it } }
                }
            }
            // The setting changes after the first chapter (asked before its lookups, before its download is cancelled
            // and before its deletion), and back: a stop is kept for the rest.
            var asked = 0
            val settled = manager(context, manga, provider, source)
                .deletePendingChapters(only = setOf(one.id, two.id)) { asked++ < 3 || asked > 4 }
            assertEquals(setOf(one.id), settled)
            verify(exactly = 1) { dirs.getValue(one.id).delete() }
            verify(exactly = 0) { dirs.getValue(two.id).delete() }
            assertEquals(listOf(two.id), DownloadPendingDeleter(context).getPendingChapters().values.single().map { it.id })
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun aFolderThatCantBeDeletedWhileReadingStaysQueued() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 14L, source = 2L, ogTitle = "Manga")
        val one = Chapter.create().copy(id = 51L, mangaId = manga.id, url = "/one", name = "One", read = true)
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(mockk<GetChapter> { coEvery { await(one.id) } returns one })
                addSingleton(chaptersOf(one))
            }
            DownloadPendingDeleter(context).addChapters(listOf(one), manga)
            val source = mockk<Source> { every { id } returns manga.source }
            val dir = mockk<UniFile> {
                every { name } returns "One"
                every { isDirectory } returns false
                every { delete() } returns false
            }
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
                coEvery { provesQueuedChapter(any(), any(), any()) } returns true
                every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>()) }
                every { findChapterDirs(any(), any(), source) } returns (null to listOf(one to dir))
            }
            val settled = manager(context, manga, provider, source).deletePendingChapters(only = setOf(one.id))
            assertEquals(emptySet<Long>(), settled)
            assertEquals(listOf(one.id), DownloadPendingDeleter(context).getPendingChapters().values.single().map { it.id })
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun backReadsTheTitleOnceAndAgainOnlyAfterARefreshAddsAChapterSharingAnOlderFolderName() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 15L, source = 2L, ogTitle = "Manga")
        val one = Chapter.create().copy(id = 61L, mangaId = manga.id, url = "/one", name = "One", read = true)
        val two = one.copy(id = 62L, url = "/two", name = "Two")
        val three = one.copy(id = 63L, url = "/three", name = "Three")
        // A refresh adds a re-upload that answers to Three's older folder name, without the URL hash.
        val reupload = one.copy(id = 64L, url = "/three-again", name = "Three", read = false)
        val rows = mutableListOf(one, two, three)
        var titleReads = 0
        val writes = TestChapterWrites()
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(mockk<GetChapter> { listOf(one, two, three).forEach { c -> coEvery { await(c.id) } returns c } })
                addSingleton(
                    mockk<GetChaptersByMangaId> {
                        coEvery { awaitOrNull(manga.id, any()) } answers {
                            titleReads++
                            rows.toList()
                        }
                    },
                )
            }
            DownloadPendingDeleter(context).addChapters(listOf(one, two, three), manga, slots = 0)
            val source = mockk<Source> { every { id } returns manga.source }
            val dirs = mapOf(one.id to folder("One"), two.id to folder("Two"), three.id to folder("Three"))
            // The refresh commits while Two's folder is being removed.
            every { dirs.getValue(two.id).delete() } answers {
                rows += reupload
                writes.write()
                true
            }
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
                coEvery { provesQueuedChapter(any(), any(), any()) } returns true
                every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>()) }
                every { findChapterDirs(any(), any(), source) } answers {
                    null to firstArg<List<Chapter>>().mapNotNull { chapter -> dirs[chapter.id]?.let { chapter to it } }
                }
            }

            manager(context, manga, provider, source, writes = writes).deletePendingChapters()

            verify(exactly = 1) { dirs.getValue(one.id).delete() }
            verify(exactly = 1) { dirs.getValue(two.id).delete() }
            // The re-upload may hold its pages there now.
            verify(exactly = 0) { dirs.getValue(three.id).delete() }
            // Read for One and reused for Two; read again for Three only because of the refresh.
            assertEquals(2, titleReads)
            assertTrue(DownloadPendingDeleter(context).getPendingChapters().isEmpty())
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun aFolderNotSurelyTheChaptersIsKeptAndNoLongerQueued() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 16L, source = 2L, ogTitle = "Manga")
        val one = Chapter.create().copy(id = 71L, mangaId = manga.id, url = "/one", name = "One", read = true)
        val two = one.copy(id = 72L, url = "/two", name = "Two")
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(mockk<GetChapter> { listOf(one, two).forEach { c -> coEvery { await(c.id) } returns c } })
                addSingleton(chaptersOf(one, two))
            }
            DownloadPendingDeleter(context).addChapters(listOf(one, two), manga, slots = 0)
            val source = mockk<Source> { every { id } returns manga.source }
            val dirs = mapOf(one.id to folder("One"), two.id to folder("Two"))
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
                coEvery { provesQueuedChapter(dirs.getValue(one.id), source, one) } returns false
                coEvery { provesQueuedChapter(dirs.getValue(two.id), source, two) } returns true
                every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>()) }
                every { findChapterDirs(any(), any(), source) } answers {
                    null to firstArg<List<Chapter>>().mapNotNull { chapter -> dirs[chapter.id]?.let { chapter to it } }
                }
            }

            manager(context, manga, provider, source).deletePendingChapters()

            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            verify(exactly = 1) { dirs.getValue(two.id).delete() }
            assertTrue(DownloadPendingDeleter(context).getPendingChapters().isEmpty())
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun aQueueKeptOverARestartFollowsTheSettingWhenItsWorkedThrough() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 17L, source = 2L, ogTitle = "Manga")
        val lastRead = Chapter.create().copy(id = 81L, mangaId = manga.id, url = "/one", name = "One", read = true)
        val twoBehind = lastRead.copy(id = 82L, url = "/two", name = "Two")
        val older = lastRead.copy(id = 83L, url = "/three", name = "Three")
        val preload = lastRead.copy(id = 84L, url = "/four", name = "Four")
        val all = listOf(lastRead, twoBehind, older, preload)
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(mockk<GetChapter> { all.forEach { c -> coEvery { await(c.id) } returns c } })
                addSingleton(chaptersOf(*all.toTypedArray()))
            }
            val source = mockk<Source> { every { id } returns manga.source }
            val dirs = all.associate { it.id to folder(it.name) }
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
                coEvery { provesQueuedChapter(any(), any(), any()) } returns true
                every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>()) }
                every { findChapterDirs(any(), any(), source) } answers {
                    null to firstArg<List<Chapter>>().mapNotNull { chapter -> dirs[chapter.id]?.let { chapter to it } }
                }
            }
            fun queueAll(prefs: FakePreferenceStore) = runBlocking {
                // Queued by an earlier version, which didn't record the setting.
                DownloadPendingDeleter(context).addChapters(listOf(older), manga)
                val settings = DownloadPreferences(prefs)
                val queuing = manager(context, manga, provider, source, prefs)
                settings.removeAfterReadSlots.set(0)
                queuing.enqueueChaptersToDelete(listOf(lastRead), manga)
                settings.removeAfterReadSlots.set(2)
                queuing.enqueueChaptersToDelete(listOf(twoBehind), manga)
                settings.removeAfterReadSlots.set(-1)
                exh.download.TemporaryPreloads.add(settings, listOf(preload.id))
                queuing.enqueueChaptersToDelete(listOf(preload), manga, temporary = true)
            }

            val prefs = FakePreferenceStore()
            queueAll(prefs)
            val reasons = DownloadPendingDeleter(context).getQueueReasons()
            assertEquals(DownloadPendingDeleter.QueueReason(temporary = false, slots = 0), reasons[lastRead.id])
            assertEquals(DownloadPendingDeleter.QueueReason(temporary = false, slots = 2), reasons[twoBehind.id])
            assertEquals(DownloadPendingDeleter.QueueReason(temporary = false, slots = null), reasons[older.id])
            assertEquals(DownloadPendingDeleter.QueueReason(temporary = true, slots = null), reasons[preload.id])

            // Restarted with the setting now "Never": only the preload goes, the rest leave the queue untouched.
            DownloadPreferences(prefs).removeAfterReadSlots.set(-1)
            manager(context, manga, provider, source, prefs).deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(lastRead.id).delete() }
            verify(exactly = 0) { dirs.getValue(twoBehind.id).delete() }
            verify(exactly = 0) { dirs.getValue(older.id).delete() }
            verify(exactly = 1) { dirs.getValue(preload.id).delete() }
            assertTrue(DownloadPendingDeleter(context).getPendingChapters().isEmpty())

            // Queued again, then restarted keeping one more chapter: "1 behind" isn't due for the last read one, nor for
            // the older entry, counted as "Last read chapter".
            queueAll(prefs)
            DownloadPreferences(prefs).removeAfterReadSlots.set(1)
            manager(context, manga, provider, source, prefs).deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(lastRead.id).delete() }
            verify(exactly = 1) { dirs.getValue(twoBehind.id).delete() }
            verify(exactly = 0) { dirs.getValue(older.id).delete() }
            verify(exactly = 2) { dirs.getValue(preload.id).delete() }
            assertTrue(DownloadPendingDeleter(context).getPendingChapters().isEmpty())

            // And under "Last read chapter" all of them go.
            queueAll(prefs)
            DownloadPreferences(prefs).removeAfterReadSlots.set(0)
            manager(context, manga, provider, source, prefs).deletePendingChapters()
            listOf(lastRead, older).forEach { chapter -> verify(exactly = 1) { dirs.getValue(chapter.id).delete() } }
            verify(exactly = 2) { dirs.getValue(twoBehind.id).delete() }
            verify(exactly = 3) { dirs.getValue(preload.id).delete() }
            assertTrue(DownloadPendingDeleter(context).getPendingChapters().isEmpty())

            // The setting that chose a chapter is kept with it, even if the setting has changed since.
            DownloadPreferences(prefs).removeAfterReadSlots.set(2)
            manager(context, manga, provider, source, prefs).enqueueChaptersToDelete(listOf(lastRead), manga, slots = 0)
            assertEquals(0, DownloadPendingDeleter(context).getQueueReason(lastRead, manga)?.slots)
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun aBookmarkOrExclusionAddedWhileTheFolderIsLookedUpKeepsIt() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 18L, source = 2L, ogTitle = "Manga")
        val one = Chapter.create().copy(id = 91L, mangaId = manga.id, url = "/one", name = "One", read = true)
        val two = one.copy(id = 92L, url = "/two", name = "Two")
        var bookmarked = false
        var excluded = false
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(
                    mockk<GetChapter> {
                        coEvery { await(one.id) } answers { one.copy(bookmark = bookmarked) }
                        coEvery { await(two.id) } returns two
                    },
                )
                addSingleton(chaptersOf(one, two))
            }
            DownloadPendingDeleter(context).addChapters(listOf(one, two), manga, slots = 0)
            val source = mockk<Source> { every { id } returns manga.source }
            val dirs = mapOf(one.id to folder("One"), two.id to folder("Two"))
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
                coEvery { provesQueuedChapter(any(), any(), any()) } returns true
                every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>()) }
                // A slow lookup: One is bookmarked meanwhile, then the title is moved to an excluded category.
                every { findChapterDirs(any(), any(), source) } answers {
                    val chapter = firstArg<List<Chapter>>().single()
                    if (chapter.id == one.id) bookmarked = true else excluded = true
                    null to listOfNotNull(dirs[chapter.id]?.let { chapter to it })
                }
            }
            val prefs = FakePreferenceStore()
            DownloadPreferences(prefs).removeExcludeCategories.set(setOf("7"))
            val keep = Category(7L, "Keep downloads", 0L, 0L, false)

            manager(context, manga, provider, source, prefs, categories = { listOfNotNull(keep.takeIf { excluded }) })
                .deletePendingChapters()

            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            verify(exactly = 0) { dirs.getValue(two.id).delete() }
            assertTrue(DownloadPendingDeleter(context).getPendingChapters().isEmpty())
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun backKeepsEveryFolderThatCouldntBeRemovedQueuedForAnotherTry() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 19L, source = 2L, ogTitle = "Manga")
        val removed = Chapter.create().copy(id = 101L, mangaId = manga.id, url = "/one", name = "One", read = true)
        val refused = removed.copy(id = 102L, url = "/two", name = "Two")
        val throwing = removed.copy(id = 103L, url = "/three", name = "Three")
        val unlisted = removed.copy(id = 104L, url = "/four", name = "Four")
        val unreadable = removed.copy(id = 105L, url = "/five", name = "Five")
        val all = listOf(removed, refused, throwing, unlisted, unreadable)
        var storageFails = true
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton<Json>(Json)
                addSingleton(mockk<GetChapter> { all.forEach { c -> coEvery { await(c.id) } returns c } })
                addSingleton(chaptersOf(*all.toTypedArray()))
            }
            DownloadPendingDeleter(context).addChapters(all, manga, slots = 0)
            val source = mockk<Source> { every { id } returns manga.source }
            val dirs = all.associate { it.id to folder(it.name) }
            every { dirs.getValue(refused.id).delete() } answers { !storageFails }
            every { dirs.getValue(throwing.id).delete() } answers {
                if (storageFails) throw java.io.IOException("storage provider failed") else true
            }
            val provider = mockk<DownloadProvider> {
                every { isDownloadsDirAccessible() } returns true
                coEvery { provesQueuedChapter(any(), any(), any()) } returns true
                coEvery { provesQueuedChapter(dirs.getValue(unreadable.id), source, unreadable) } answers {
                    if (storageFails) throw java.io.IOException("unreadable") else true
                }
                every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>()) }
                every { findChapterDirs(any(), any(), source) } answers {
                    val chapters = firstArg<List<Chapter>>()
                    if (storageFails && chapters.any { it.id == unlisted.id }) throw SecurityException("listing refused")
                    null to chapters.mapNotNull { chapter -> dirs[chapter.id]?.let { chapter to it } }
                }
            }
            val manager = manager(context, manga, provider, source)

            // Back, with its defaults.
            manager.deletePendingChapters()
            verify(exactly = 1) { dirs.getValue(removed.id).delete() }
            verify(exactly = 0) { dirs.getValue(unlisted.id).delete() }
            verify(exactly = 0) { dirs.getValue(unreadable.id).delete() }
            assertEquals(
                listOf(refused.id, throwing.id, unlisted.id, unreadable.id),
                DownloadPendingDeleter(context).getPendingChapters().values.single().map { it.id },
            )

            // Tried again on the next Back, checked again as before.
            storageFails = false
            manager.deletePendingChapters()
            verify(exactly = 1) { dirs.getValue(removed.id).delete() }
            listOf(refused, throwing).forEach { chapter -> verify(exactly = 2) { dirs.getValue(chapter.id).delete() } }
            listOf(unlisted, unreadable).forEach { chapter -> verify(exactly = 1) { dirs.getValue(chapter.id).delete() } }
            assertTrue(DownloadPendingDeleter(context).getPendingChapters().isEmpty())
        } finally {
            Injekt = originalInjector
        }
    }

    @Test
    fun downloadingAChapterAgainCancelsItsQueuedRemoval() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val originalInjector = Injekt
        val manga = Manga.create().copy(id = 20L, source = 2L, ogTitle = "Manga")
        val one = Chapter.create().copy(id = 111L, mangaId = manga.id, url = "/one", name = "One", read = true)
        val two = one.copy(id = 112L, url = "/two", name = "Two")
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply { addSingleton<Json>(Json) }
            DownloadPendingDeleter(context).addChapters(listOf(one, two), manga, slots = 0)
            val source = mockk<Source> { every { id } returns manga.source }
            val provider = mockk<DownloadProvider>()
            manager(context, manga, provider, source).downloadChapters(manga, listOf(one))
            assertEquals(listOf(two.id), DownloadPendingDeleter(context).getPendingChapters().values.single().map { it.id })
        } finally {
            Injekt = originalInjector
        }
    }

    /** One title's queued chapters, each with a folder named after it, and hooks into the slow steps. */
    private inner class QueueRig(mangaId: Long, names: List<String>) {
        val context: Application = ApplicationProvider.getApplicationContext()
        val manga: Manga = Manga.create().copy(id = mangaId, source = 2L, ogTitle = "Manga")
        val chapters = names.mapIndexed { index, name ->
            Chapter.create().copy(id = mangaId * 100 + index, mangaId = mangaId, url = "/$name", name = name, read = true)
        }
        val rows = chapters.toMutableList()
        val dirs = chapters.associate { it.id to folder(it.name) }
        val prefs = FakePreferenceStore()
        val writes = TestChapterWrites()
        val source = mockk<Source> { every { id } returns manga.source }
        var mangaDir: UniFile? = null
        var bookmarked = emptySet<Long>()
        var onLookup: (Chapter) -> Unit = {}
        var onLive: (Chapter, Int) -> Unit = { _, _ -> }
        var onTitleRead: () -> Unit = {}
        private val liveReads = HashMap<Long, Int>()
        val provider = mockk<DownloadProvider> {
            every { isDownloadsDirAccessible() } returns true
            coEvery { provesQueuedChapter(any(), any(), any()) } returns true
            every { getValidChapterDirNames(any(), any(), any()) } answers { listOf(firstArg<String>()) }
            every { findChapterDirs(any(), any(), source) } answers {
                val chapter = firstArg<List<Chapter>>().single()
                onLookup(chapter)
                mangaDir to listOfNotNull(dirs[chapter.id]?.let { chapter to it })
            }
        }
        val cache = mockk<DownloadCache>(relaxed = true)
        val downloadQueue = MutableStateFlow(emptyList<Download>())
        val downloader = mockk<Downloader>(relaxed = true) {
            every { queueState } returns downloadQueue.asStateFlow()
        }
        var categories: suspend () -> List<Category> = { emptyList() }
        val manager by lazy {
            val settings = DownloadPreferences(prefs)
            if (!settings.removeAfterReadSlots.isSet()) settings.removeAfterReadSlots.set(0)
            DownloadManager(
                context = context,
                provider = provider,
                cache = cache,
                getCategories = mockk {
                    coEvery { await() } returns emptyList()
                    coEvery { await(manga.id) } coAnswers { categories() }
                },
                sourceManager = mockk { every { get(manga.source) } returns source },
                downloadPreferences = settings,
                sourcePreferences = SourcePreferences(prefs),
                downloader = downloader,
                chapterWrites = writes,
            )
        }

        suspend fun run(body: suspend QueueRig.() -> Unit) {
            val originalInjector = Injekt
            try {
                Injekt = InjektScope(DefaultRegistrar()).apply {
                    addSingleton<Json>(Json)
                    addSingleton(
                        mockk<GetChapter> {
                            chapters.forEach { chapter ->
                                coEvery { await(chapter.id) } answers {
                                    val read = liveReads.merge(chapter.id, 1, Int::plus)!!
                                    onLive(chapter, read)
                                    chapter.copy(bookmark = chapter.id in bookmarked)
                                }
                            }
                        },
                    )
                    addSingleton(
                        mockk<GetChaptersByMangaId> {
                            coEvery { awaitOrNull(manga.id, any()) } answers {
                                onTitleRead()
                                rows.toList()
                            }
                        },
                    )
                }
                DownloadPendingDeleter(context).addChapters(chapters, manga, slots = 0)
                body()
            } finally {
                Injekt = originalInjector
            }
        }

        fun queuedIds() = DownloadPendingDeleter(context).getPendingChapters().values.flatten().map { it.id }
    }

    @Test
    fun aRefreshDuringTheLastChecksRunsThemAgain() = runBlocking {
        QueueRig(21L, listOf("One")).run {
            val one = chapters.single()
            // The refresh adds a re-upload under the same folder name while the live chapter is read a second time.
            onLive = { _, read ->
                if (read == 2) {
                    rows += one.copy(id = 9_999L, url = "/one-again", read = false)
                    writes.write()
                }
            }
            manager.deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aBookmarkAddedWhileTheTitlesChaptersAreReadKeepsTheFolder() = runBlocking {
        QueueRig(22L, listOf("One")).run {
            val one = chapters.single()
            onTitleRead = { bookmarked = setOf(one.id) }
            manager.deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aNewDownloadOrTheSettingTurnedOffDuringTheLookupKeepsTheFolder() = runBlocking {
        QueueRig(23L, listOf("One", "Two")).run {
            val (one, two) = chapters
            onLookup = { chapter ->
                if (chapter.id == one.id) {
                    manager.downloadChapters(manga, listOf(one))
                } else {
                    DownloadPreferences(prefs).removeAfterReadSlots.set(-1)
                }
            }
            manager.deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            verify(exactly = 0) { dirs.getValue(two.id).delete() }
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun howAChapterIsQueuedIsReadWhenItsTurnComes() = runBlocking {
        QueueRig(24L, listOf("One", "Two")).run {
            val (one, two) = chapters
            DownloadPreferences(prefs).removeAfterReadSlots.set(-1)
            exh.download.TemporaryPreloads.add(DownloadPreferences(prefs), chapters.map { it.id })
            DownloadPendingDeleter(context).addChapters(listOf(one), manga, temporary = true)
            // Two is queued again as a preload while One is looked up.
            onLookup = { chapter -> if (chapter.id == one.id) DownloadPendingDeleter(context).addChapters(listOf(two), manga, temporary = true) }
            manager.deletePendingChapters()
            verify(exactly = 1) { dirs.getValue(one.id).delete() }
            verify(exactly = 1) { dirs.getValue(two.id).delete() }
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aQueuedRemovalLeavesTheTitleFolderAndUpdatesTheCacheOnlyAfterTheFolderGoes() = runBlocking {
        QueueRig(25L, listOf("One")).run {
            // An empty listing can also be a failed one: the title folder isn't removed after a queued removal.
            mangaDir = mockk(relaxed = true) { every { listFiles() } returns emptyArray() }
            manager.deletePendingChapters()
            val folder = dirs.getValue(chapters.single().id)
            coVerifyOrder {
                folder.delete()
                cache.removeChapters(listOf(chapters.single()), manga)
            }
            verify(exactly = 0) { mangaDir!!.delete() }
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun theReaderComingBackToAChapterDuringTheLastChecksKeepsIt() = runBlocking {
        QueueRig(26L, listOf("One")).run {
            val one = chapters.single()
            var shown = false
            onLive = { _, read -> if (read == 2) shown = true }
            val settled = manager.deletePendingChapters(only = setOf(one.id)) { !shown }
            assertEquals(emptySet<Long>(), settled)
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            assertEquals(listOf(one.id), queuedIds())
        }
    }

    @Test
    fun anEntryQueuedAgainAsAPreloadWhileItsJudgedStaysQueued() = runBlocking {
        QueueRig(27L, listOf("One")).run {
            val one = chapters.single()
            bookmarked = setOf(one.id)
            onLive = { _, read -> if (read == 1) DownloadPendingDeleter(context).addChapters(listOf(one), manga, temporary = true) }
            manager.deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            assertEquals(DownloadPendingDeleter.QueueReason(temporary = true, slots = 0), DownloadPendingDeleter(context).getQueueReason(one, manga))
        }
    }

    @Test
    fun anExclusionTurnedOnWhileTheCategoriesAreReadKeepsTheFolder() = runBlocking {
        QueueRig(28L, listOf("One")).run {
            val keep = Category(7L, "Keep downloads", 0L, 0L, false)
            var categoryReads = 0
            // The title is already in the category; the exclusion is turned on while the final check reads it.
            categories = {
                if (++categoryReads == 2) DownloadPreferences(prefs).removeExcludeCategories.set(setOf("7"))
                listOf(keep)
            }
            manager.deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(chapters.single().id).delete() }
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aChapterAnsweringToTheSameFolderNameInAnotherCaseKeepsIt() = runBlocking {
        QueueRig(29L, listOf("One")).run {
            val one = chapters.single()
            rows += one.copy(id = 9_998L, name = "one", url = "/one-again", read = false)
            manager.deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
        }
    }

    @Test
    fun aNewDownloadBeforeTheFolderIsLookedUpStaysOnTheDownloadQueue() = runBlocking {
        QueueRig(30L, listOf("One")).run {
            val one = chapters.single()
            onLive = { _, read -> if (read == 1) manager.downloadChapters(manga, listOf(one)) }
            manager.deletePendingChapters()
            verify(exactly = 0) { downloader.removeFromQueue(any<List<Chapter>>()) }
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
        }
    }

    @Test
    fun aFolderWhoseNameCantBeReadStaysQueued() = runBlocking {
        QueueRig(31L, listOf("One")).run {
            val one = chapters.single()
            every { dirs.getValue(one.id).name } returns null
            manager.deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            assertEquals(listOf(one.id), queuedIds())
        }
    }

    @Test
    fun aRetryWhoseStorageWentAwayDuringTheLookupStaysQueued() = runBlocking {
        QueueRig(32L, listOf("One")).run {
            val one = chapters.single()
            var gone = false
            every { provider.isDownloadsDirAccessible() } answers { !gone }
            // The storage is disconnected after the start of the cleanup: no folder is found.
            onLookup = { gone = true }
            every { provider.findChapterDirs(any(), any(), source) } answers {
                onLookup(firstArg<List<Chapter>>().single())
                null to emptyList()
            }
            manager.deletePendingChapters()
            assertEquals(listOf(one.id), queuedIds())
            // Reconnected: the folder's gone for good this time.
            gone = false
            onLookup = {}
            manager.deletePendingChapters()
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aChapterDownloadedAndQueuedAgainWhileItsFolderGoesStaysQueued() = runBlocking {
        QueueRig(33L, listOf("One")).run {
            val one = chapters.single()
            // While the old folder is removed: downloaded again, read again, queued again under the same setting.
            every { dirs.getValue(one.id).delete() } answers {
                manager.downloadChapters(manga, listOf(one))
                DownloadPendingDeleter(context).addChapters(listOf(one), manga, slots = 0)
                true
            }
            manager.deletePendingChapters()
            assertEquals(listOf(one.id), queuedIds())
        }
    }

    @Test
    fun anExclusionRestoredWhileTheFinalCategoriesAreReadKeepsTheFolder() = runBlocking {
        QueueRig(34L, listOf("One")).run {
            val one = chapters.single()
            val exclusions = DownloadPreferences(prefs).removeExcludeCategories
            var categoryReads = 0
            categories = {
                if (++categoryReads == 2) exclusions.set(setOf("7"))
                listOf(Category(7L, "Keep downloads", 0L, 0L, false))
            }
            // Excluded during the folder lookup, briefly cleared, then restored while the categories are read.
            onLookup = { exclusions.set(setOf("7")) }
            onLive = { _, read -> if (read == 2) exclusions.set(emptySet()) }
            manager.deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
        }
    }

    @Test
    fun aNewDownloadWaitsForARemovalAlreadyTakingTheChapterOffTheQueue() = runBlocking {
        QueueRig(35L, listOf("One")).run {
            val one = chapters.single()
            lateinit var download: Thread
            var waitedForRemoval = false
            every { downloader.removeFromQueue(any<List<Chapter>>()) } answers {
                download = thread { manager.downloadChapters(manga, listOf(one)) }
                download.join(300)
                waitedForRemoval = download.isAlive
            }
            // The lookup goes on once the download has gone through.
            onLookup = { download.join(5_000) }
            manager.deletePendingChapters()
            download.join(5_000)
            assertTrue(waitedForRemoval)
            verifyOrder {
                downloader.removeFromQueue(any<List<Chapter>>())
                downloader.queueChapters(manga, listOf(one), any(), any())
            }
            // The new download cancelled the removal: the folder stays.
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aDownloadTurnedAwayDuringTheTitlesCleanupLeavesTheRemovalQueued() = runBlocking {
        QueueRig(36L, listOf("One")).run {
            val one = chapters.single()
            every { downloader.queueChapters(manga, any(), any(), any()) } returns
                DownloadEnqueueResult(requested = 1, cleaningUp = 1)
            manager.downloadChapters(manga, listOf(one))
            assertEquals(listOf(one.id), queuedIds())
        }
    }

    @Test
    fun aNewDownloadWaitsForTheFolderToGoInsteadOfFindingItStillThere() = runBlocking {
        QueueRig(37L, listOf("One")).run {
            val one = chapters.single()
            lateinit var download: Thread
            var waitedForDelete = false
            every { dirs.getValue(one.id).delete() } answers {
                download = thread { manager.downloadChapters(manga, listOf(one)) }
                download.join(300)
                waitedForDelete = download.isAlive
                true
            }
            manager.deletePendingChapters()
            download.join(5_000)
            assertTrue(waitedForDelete)
            verifyOrder {
                dirs.getValue(one.id).delete()
                downloader.queueChapters(manga, listOf(one), any(), any())
            }
        }
    }

    @Test
    fun aChapterDownloadedByHandOrWhosePreloadWasCancelledIsNoLongerAPreload() = runBlocking {
        QueueRig(38L, listOf("One", "Two", "Three")).run {
            val (one, two, three) = chapters
            val settings = DownloadPreferences(prefs)
            fun marked() = settings.temporaryPreloadedChapterIds.get().mapTo(hashSetOf(), String::toLong)
            exh.download.TemporaryPreloads.add(settings, chapters.map { it.id })
            // Preloading asking again leaves them preloads.
            manager.downloadChapters(manga, listOf(one, two), preload = true)
            assertEquals(chapters.mapTo(hashSetOf()) { it.id }, marked())
            // A cancelled preload, and one that finished before its cancel went through.
            fun download(chapter: Chapter, state: Download.State) = mockk<Download> {
                every { this@mockk.chapter } returns chapter
                every { status } returns state
            }
            downloadQueue.value = listOf(download(one, Download.State.QUEUE), download(three, Download.State.DOWNLOADED))
            manager.cancelQueuedDownloads(downloadQueue.value)
            assertEquals(setOf(two.id, three.id), marked())
            // A download by hand, as after turning preloading off.
            manager.downloadChapters(manga, listOf(two))
            assertEquals(setOf(three.id), marked())
            // Turned away while the title is cleaned up: nothing was downloaded by hand.
            every { downloader.queueChapters(manga, listOf(three), any(), any()) } returns
                DownloadEnqueueResult(requested = 1, cleaningUp = 1)
            manager.downloadChapters(manga, listOf(three))
            assertEquals(setOf(three.id), marked())
        }
    }

    @Test
    fun aPreloadMarksOnlyWhatItAddsAndIsTakenOnlyWhileStillMarked() = runBlocking {
        QueueRig(39L, listOf("One", "Two", "Three")).run {
            val (one, two, three) = chapters
            val settings = DownloadPreferences(prefs)
            fun marked() = settings.temporaryPreloadedChapterIds.get().mapTo(hashSetOf(), String::toLong)
            // Already saved, such as by hand just before: not marked.
            every { cache.isChapterDownloaded(one.name, any(), one.url, any(), any(), any(), any()) } returns true
            manager.downloadChapters(manga, listOf(one, two), preload = true)
            assertEquals(setOf(two.id), marked())
            // Turned away during the title's cleanup: nothing was preloaded.
            every { downloader.queueChapters(manga, listOf(three), any(), any()) } returns
                DownloadEnqueueResult(requested = 1, cleaningUp = 1)
            manager.downloadChapters(manga, listOf(three), preload = true)
            assertEquals(setOf(two.id), marked())
            // Read: a preload still marked is queued as one, and stays marked until its folder goes; one not marked isn't.
            val deleter = DownloadPendingDeleter(context)
            assertEquals(listOf(two), manager.enqueueChaptersToDelete(listOf(two), manga, temporary = true))
            assertEquals(setOf(two.id), marked())
            assertEquals(true, deleter.getQueueReason(two, manga)?.temporary)
            manager.deletePendingChapters(only = setOf(two.id))
            verify { dirs.getValue(two.id).delete() }
            assertTrue(marked().isEmpty())
            assertEquals(emptyList<Chapter>(), manager.enqueueChaptersToDelete(listOf(three), manga, temporary = true))
            assertEquals(false, deleter.getQueueReason(three, manga)?.temporary)
        }
    }

    @Test
    fun aPreloadAskingAgainLeavesAQueuedRemovalWhereADownloadByHandCancelsIt() = runBlocking {
        QueueRig(40L, listOf("One", "Two")).run {
            val (one, two) = chapters
            // Both read and queued for removal; one was a preload read with removal off. Neither reading ahead nor
            // preloading asking for it again cancels its removal.
            manager.downloadChapters(manga, listOf(one), ahead = true)
            manager.downloadChapters(manga, listOf(one), preload = true)
            assertEquals(chapters.map { it.id }, queuedIds())
            manager.downloadChapters(manga, listOf(two))
            assertEquals(listOf(one.id), queuedIds())
        }
    }

    @Test
    fun aPreloadKeptForNowOrFinishingAsItsCancelledStaysMarked() = runBlocking {
        QueueRig(41L, listOf("One", "Two")).run {
            val (one, two) = chapters
            val settings = DownloadPreferences(prefs)
            fun marked() = settings.temporaryPreloadedChapterIds.get().mapTo(hashSetOf(), String::toLong)
            exh.download.TemporaryPreloads.add(settings, chapters.map { it.id })
            // Read while bookmarked: kept for now, and still a preload.
            assertEquals(emptyList<Chapter>(), manager.enqueueChaptersToDelete(listOf(one.copy(bookmark = true)), manga, temporary = true))
            assertEquals(setOf(one.id, two.id), marked())
            // Queued as a preload, then bookmarked before the queue is worked through: kept, and still a preload.
            assertEquals(listOf(one), manager.enqueueChaptersToDelete(listOf(one), manga, temporary = true))
            bookmarked = setOf(one.id)
            manager.deletePendingChapters(only = setOf(one.id))
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            assertEquals(setOf(one.id, two.id), marked())
            // Removal after reading on: queued the usual way, it's still a preload, should the setting go off.
            manager.enqueueChaptersToDelete(listOf(two), manga)
            assertEquals(setOf(one.id, two.id), marked())
            // Asked for again by reading ahead, not by hand.
            manager.downloadChapters(manga, listOf(one), ahead = true)
            assertEquals(setOf(one.id, two.id), marked())
            // Its download finishes while the cancel takes it off the queue.
            var state = Download.State.DOWNLOADING
            val download = mockk<Download> {
                every { chapter } returns two
                every { status } answers { state }
            }
            downloadQueue.value = listOf(download)
            every { downloader.removeFromQueue(any<List<Chapter>>()) } answers { state = Download.State.DOWNLOADED }
            manager.cancelQueuedDownloads(listOf(download))
            assertEquals(setOf(one.id, two.id), marked())
        }
    }

    @Test
    fun aPreloadTheQueueCancelsBeforeItsSavedIsNoLongerOne() = runBlocking {
        QueueRig(43L, listOf("One")).run {
            val one = chapters.single()
            val settings = DownloadPreferences(prefs)
            exh.download.TemporaryPreloads.add(settings, listOf(one.id))
            downloadQueue.value = listOf(
                mockk {
                    every { chapter } returns one
                    every { status } returns Download.State.DOWNLOADING
                },
            )
            every { provider.findChapterDirs(any(), any(), source) } returns (null to emptyList())
            manager.deletePendingChapters()
            verify { downloader.removeFromQueue(listOf(one)) }
            assertTrue(settings.temporaryPreloadedChapterIds.get().isEmpty())
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aChapterWrittenAsItsLookedAtIsLeftAndTriedAgain() = runBlocking {
        QueueRig(44L, listOf("One")).run {
            val one = chapters.single()
            // Such as bookmarked right after it was looked at.
            onLive = { _, read -> if (read == 1) writes.write() }
            manager.deletePendingChapters()
            verify(exactly = 0) { downloader.removeFromQueue(any<List<Chapter>>()) }
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            assertEquals(listOf(one.id), queuedIds())
            manager.deletePendingChapters()
            verify { dirs.getValue(one.id).delete() }
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aPreloadsRemovalCountsOnlyWhileItsStillAPreload() = runBlocking {
        QueueRig(45L, listOf("One", "Two")).run {
            val (one, two) = chapters
            val settings = DownloadPreferences(prefs)
            settings.removeAfterReadSlots.set(-1)
            DownloadPendingDeleter(context).removeChapters(chapters, manga)
            // Two's removal was queued by an earlier version, which took the mark as it queued it.
            DownloadPendingDeleter(context).addChapters(listOf(two), manga, temporary = true)
            val stored = context.getSharedPreferences("chapters_to_delete", android.content.Context.MODE_PRIVATE)
            stored.all.forEach { (key, value) ->
                stored.edit().putString(key, (value as String).replace(Regex(",?\"token\":-?\\d+"), "")).commit()
            }
            assertEquals(0L, DownloadPendingDeleter(context).getQueueReason(two, manga)?.token)
            // One's preload was cancelled after its removal was queued, so it's downloaded the usual way since.
            exh.download.TemporaryPreloads.add(settings, listOf(one.id))
            DownloadPendingDeleter(context).addChapters(listOf(one), manga, temporary = true)
            exh.download.TemporaryPreloads.forget(settings, listOf(one.id))
            manager.deletePendingChapters()
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            verify(exactly = 1) { dirs.getValue(two.id).delete() }
            assertTrue(queuedIds().isEmpty())
            // An earlier version's usual removal, queued again as a preload's: counted as this version's.
            DownloadPendingDeleter(context).addChapters(listOf(two), manga, slots = 0)
            stored.all.forEach { (key, value) ->
                stored.edit().putString(key, (value as String).replace(Regex(",?\"token\":-?\\d+"), "")).commit()
            }
            DownloadPendingDeleter(context).addChapters(listOf(two), manga, temporary = true)
            assertTrue(DownloadPendingDeleter(context).getQueueReason(two, manga)!!.token != 0L)
        }
    }

    @Test
    fun aRemovalQueuedBothWaysStillFollowsTheSettingOnceNoLongerAPreload() = runBlocking {
        QueueRig(48L, listOf("One", "Two")).run {
            val (one, two) = chapters
            val settings = DownloadPreferences(prefs)
            // Both queued the usual way ("Last read chapter") and as preloads; neither is a preload any more.
            exh.download.TemporaryPreloads.add(settings, chapters.map { it.id })
            DownloadPendingDeleter(context).addChapters(chapters, manga, temporary = true)
            exh.download.TemporaryPreloads.forget(settings, chapters.map { it.id })
            // Two only while removal after reading was off.
            settings.removeAfterReadSlots.set(-1)
            manager.deletePendingChapters(only = setOf(two.id))
            verify(exactly = 0) { dirs.getValue(two.id).delete() }
            settings.removeAfterReadSlots.set(0)
            manager.deletePendingChapters()
            verify(exactly = 1) { dirs.getValue(one.id).delete() }
            verify(exactly = 0) { dirs.getValue(two.id).delete() }
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aFolderAlreadyGoneIsNoLongerAPreloadUnlessItsQueuedAgain() = runBlocking {
        QueueRig(46L, listOf("One", "Two", "Three")).run {
            val (one, two, three) = chapters
            // Three is preloaded and saved again just after it's looked up.
            every { cache.isChapterDownloaded(three.name, any(), three.url, any(), any(), any(), any()) } returns true
            val settings = DownloadPreferences(prefs)
            fun marked() = settings.temporaryPreloadedChapterIds.get().mapTo(hashSetOf(), String::toLong)
            exh.download.TemporaryPreloads.add(settings, chapters.map { it.id })
            every { provider.findChapterDirs(any(), any(), source) } answers {
                // Two is preloaded again while it's looked up.
                if (firstArg<List<Chapter>>().single().id == two.id) {
                    downloadQueue.value = listOf(
                        mockk {
                            every { chapter } returns two
                            every { status } returns Download.State.QUEUE
                        },
                    )
                }
                null to emptyList()
            }
            manager.deletePendingChapters()
            assertEquals(setOf(two.id, three.id), marked())
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aStopOrAProtectionChangeBeforeItsDownloadIsCancelledLeavesIt() = runBlocking {
        QueueRig(47L, listOf("One")).run {
            val one = chapters.single()
            var asked = 0
            // Told to stop just after it was looked at.
            manager.deletePendingChapters(proceed = { ++asked < 2 })
            verify(exactly = 0) { downloader.removeFromQueue(any<List<Chapter>>()) }
            assertEquals(listOf(one.id), queuedIds())
            // Bookmarked chapters now kept, just after it was looked at.
            val settings = DownloadPreferences(prefs)
            settings.removeBookmarkedChapters.set(true)
            var changed = false
            onLive = { _, _ ->
                if (!changed) {
                    changed = true
                    settings.removeBookmarkedChapters.set(false)
                }
            }
            manager.deletePendingChapters()
            verify(exactly = 0) { downloader.removeFromQueue(any<List<Chapter>>()) }
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            assertEquals(listOf(one.id), queuedIds())
        }
    }

    @Test
    fun aBookmarkAddedJustBeforeTheFolderGoesKeepsIt() = runBlocking {
        QueueRig(42L, listOf("One")).run {
            val one = chapters.single()
            var asked = 0
            manager.deletePendingChapters(
                proceed = {
                    // Asked again just before the folder goes: bookmarked in between.
                    if (++asked == 3) {
                        bookmarked = setOf(one.id)
                        writes.write()
                    }
                    true
                },
            )
            verify(exactly = 0) { dirs.getValue(one.id).delete() }
            assertTrue(queuedIds().isEmpty())
        }
    }

    @Test
    fun aFolderPartlyRemovedKeepsItsComicInfoForTheNextTry() {
        val page = mockk<UniFile> {
            every { name } returns "001.png"
            every { delete() } returns false
        }
        val metadata = mockk<UniFile> { every { name } returns "ComicInfo.xml" }
        val folder = mockk<UniFile> {
            every { isDirectory } returns true
            every { listFiles() } returns arrayOf(metadata, page)
        }
        assertEquals(false, folder.tryDeleteDownloadProofLast())
        verify(exactly = 0) { metadata.delete() }
        verify(exactly = 0) { folder.delete() }
        // A listing that failed isn't an empty folder.
        every { folder.listFiles() } returns null
        assertEquals(false, folder.tryDeleteDownloadProofLast())
        verify(exactly = 0) { folder.delete() }
        every { folder.listFiles() } returns arrayOf(metadata, page)
        every { page.delete() } returns true
        every { folder.delete() } returns true
        assertEquals(true, folder.tryDeleteDownloadProofLast())
    }

    @Test
    fun onlyTheChaptersOwnAddressInComicInfoCounts() {
        val expected = "https://example.org/chapter/1"
        // Missing metadata proves nothing.
        assertEquals(false, webNamesChapter(null, expected))
        assertEquals(false, webNamesChapter("", expected))
        assertEquals(true, webNamesChapter("https://tracker.example/manga/5 $expected", expected))
        // The source moved to another domain: same chapter.
        assertEquals(true, webNamesChapter("https://old.example/chapter/1", expected))
        assertEquals(false, webNamesChapter("https://example.org/chapter/2", expected))
        // The chapter's own address is the last one; an earlier match doesn't count.
        assertEquals(false, webNamesChapter("$expected https://example.org/chapter/2", expected))
        // Chapters told apart only by the fragment.
        assertEquals(false, webNamesChapter("https://example.org/read#/c/2", "https://example.org/read#/c/1"))
        assertEquals(true, webNamesChapter("https://old.example/read#/c/1", "https://example.org/read#/c/1"))
    }

    private fun chaptersOf(vararg chapters: Chapter) = mockk<GetChaptersByMangaId> {
        coEvery { awaitOrNull(any(), any()) } answers { chapters.filter { it.mangaId == firstArg<Long>() } }
    }

    private fun folder(name: String) = mockk<UniFile> {
        every { this@mockk.name } returns name
        every { isDirectory } returns false
        every { delete() } returns true
    }

    private val noWrites = ChapterWrites { AutoCloseable {} }

    /** Stands in for the chapters table listener: [write] is a refresh committing a chapter change. */
    private class TestChapterWrites : ChapterWrites {
        private var listener: (() -> Unit)? = null
        override fun watch(onWrite: () -> Unit): AutoCloseable {
            listener = onWrite
            return AutoCloseable { listener = null }
        }
        fun write() = listener?.invoke()
    }

    /** Nothing queued for download. */
    private fun idleDownloader() = mockk<Downloader>(relaxed = true) {
        every { queueState } returns MutableStateFlow(emptyList<Download>()).asStateFlow()
    }

    private fun manager(
        context: Application,
        manga: Manga,
        provider: DownloadProvider,
        source: Source,
        prefs: FakePreferenceStore = FakePreferenceStore(),
        writes: ChapterWrites = noWrites,
        categories: suspend () -> List<Category> = { emptyList() },
    ): DownloadManager {
        val settings = DownloadPreferences(prefs)
        // As when the chapters were queued: "Last read chapter", unless a test changes it.
        if (!settings.removeAfterReadSlots.isSet()) settings.removeAfterReadSlots.set(0)
        return DownloadManager(
            context = context,
            provider = provider,
            cache = mockk(relaxed = true),
            getCategories = mockk {
                coEvery { await() } returns emptyList()
                coEvery { await(manga.id) } coAnswers { categories() }
            },
            sourceManager = mockk { every { get(manga.source) } returns source },
            downloadPreferences = settings,
            sourcePreferences = SourcePreferences(prefs),
            downloader = idleDownloader(),
            chapterWrites = writes,
        )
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
                addSingleton(mockk<GetChaptersByMangaId> { coEvery { awaitOrNull(manga.id) } returns listOf(latest, older) })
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
                getCategories = mockk {
                    coEvery { await() } returns emptyList()
                    coEvery { await(manga.id) } returns emptyList()
                },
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
        var lookupFails = false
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
                        coEvery { awaitOrNull(any()) } answers {
                            if (lookupFails) return@answers null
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
                getCategories = mockk {
                    coEvery { await() } returns emptyList()
                    coEvery { await(any()) } returns emptyList()
                },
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

            lookupFails = true
            val partial = manager.clearDownloadsOutsideLibrary()
            assertTrue(partial.incomplete)
            assertEquals(0, partial.downloads)
            verify(exactly = 3) { folder.listFiles() }
            verify(exactly = 1) { archive.delete() }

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
                    coEvery { await() } returns emptyList()
                    coEvery { await(eligible.id) } returns emptyList()
                    coEvery { await(excluded.id) } returns listOf(Category(7L, "Keep downloads", 0L, 0L, false))
                },
                sourceManager = sources,
                downloadPreferences = downloadPrefs,
                sourcePreferences = SourcePreferences(prefs),
                downloader = idleDownloader(),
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

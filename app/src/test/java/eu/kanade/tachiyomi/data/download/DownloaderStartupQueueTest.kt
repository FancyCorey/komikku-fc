package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.content.SharedPreferences
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.system.NetworkState
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.cancelNotification
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

private const val MANGA_ID = 7L
private const val OTHER_MANGA_ID = 9L
private const val SOURCE_ID = 8L

class DownloaderStartupQueueTest {

    private lateinit var previousInjekt: InjektScope

    @BeforeEach
    fun bindJson() {
        previousInjekt = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply { addSingleton<Json>(Json) }
    }

    @AfterEach
    fun resetInjekt() {
        Injekt = previousInjekt
    }

    @TempDir
    lateinit var files: File

    @Test
    fun `startup appends an interleaved enqueue after old rows and restarts in the same order`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        fixture.entries["malformed"] = "invalid"
        fixture.entries["90"] = """{"mangaId":7,"chapterId":90,"order":2}"""
        fixture.entries["91"] = """{"mangaId":999,"chapterId":91,"order":3}"""
        fixture.entries["92"] = """{"mangaId":7,"chapterId":92,"order":4}"""
        coEvery { fixture.chapters.getChapterById(92L) } returns fixture.chapter(92L, OTHER_MANGA_ID)
        val downloader = fixture.downloader()
        val loading = fixture.blockFirstChapter()
        assertFalse(loading.entered.isCompleted)
        assertEquals(setOf("3", "1", "malformed", "90", "91", "92"), fixture.entries.keys)
        fixture.initialized.value = true

        loading.duringRestore {
            assertEquals(0, downloader.queueChapters(fixture.manga, listOf(fixture.chapter(3)), autoStart = true).queued)
            assertEquals(1, downloader.queueChapters(fixture.manga, listOf(fixture.chapter(2)), autoStart = true).queued)
            assertEquals(listOf(2L), downloader.chapterIds())
            assertEquals(0, fixture.startRequests.get())
        }

        downloader.awaitRestore()
        assertEquals(listOf(3L, 1L, 2L), downloader.chapterIds())
        assertEquals(setOf("3", "1", "2"), fixture.entries.keys)
        assertEquals(1, fixture.startRequests.get())
        val restarted = fixture.downloader()
        restarted.awaitRestore()
        assertEquals(downloader.chapterIds(), restarted.chapterIds())
        assertEquals(1, fixture.startRequests.get())
    }

    @Test
    fun `cleanup waits for restore and skips an owner from the saved queue`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        val (downloader, loading) = fixture.startBlocked()
        loading.duringRestore {
            assertNull(downloader.cleanUnqueuedManga<Int>(OTHER_MANGA_ID) { error("Queue is restoring") })
        }
        downloader.awaitRestore()
        assertNull(downloader.cleanUnqueuedManga<Int>(MANGA_ID) { error("Manga is queued") })
        assertEquals(1, downloader.cleanUnqueuedManga(OTHER_MANGA_ID) { 1 })
    }

    @Test
    fun `download space protects queued chapters while allowing cleanup of a completed sibling`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        fixture.initialized.value = true
        val downloader = fixture.downloader()
        downloader.awaitRestore()

        val before = downloader.queueState.value
        val saved = fixture.store().snapshot()
        assertNull(downloader.cleanUnqueuedChapter<Int>(fixture.chapter(3)) { error("Chapter is queued") })
        assertEquals(
            1,
            downloader.cleanUnqueuedChapter(fixture.chapter(2)) {
                val enqueue = downloader.queueChapters(
                    fixture.manga,
                    listOf(fixture.chapter(2), fixture.chapter(5)),
                    autoStart = false,
                )
                assertEquals(1, enqueue.cleaningUp)
                assertEquals(1, enqueue.queued)
                1
            },
        )
        assertEquals(before, downloader.queueState.value.filterNot { it.chapter.id == 5L })
        assertEquals(saved, fixture.store().snapshot().filterNot { it.chapterId == 5L })
        assertEquals(1, downloader.queueChapters(fixture.manga, listOf(fixture.chapter(2)), autoStart = false).queued)
    }

    @Test
    fun `reorder preserves each download status and a retry is scoped to the selected source`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        fixture.initialized.value = true
        val downloader = fixture.downloader()
        downloader.awaitRestore()
        val (first, second) = downloader.queueState.value
        first.status = Download.State.DOWNLOADING
        second.status = Download.State.ERROR

        downloader.updateQueue(listOf(second, first))
        assertEquals(listOf(second, first), downloader.queueState.value)
        assertEquals(Download.State.DOWNLOADING, first.status)
        assertEquals(Download.State.ERROR, second.status)

        downloader.retrySource(SOURCE_ID + 1)
        assertEquals(Download.State.ERROR, second.status)
        downloader.retrySource(SOURCE_ID)
        assertEquals(Download.State.QUEUE, second.status)
        assertEquals(Download.State.DOWNLOADING, first.status)
        assertEquals(1, fixture.startRequests.get())
    }

    @Test
    fun partialScanlatorAdmissionReportsOnlyTheAvailableOwnersChapters() = runBlocking {
        val fixture = Fixture(files)
        fixture.initialized.value = true
        val downloader = fixture.downloader()
        downloader.awaitRestore()
        val accepted = fixture.chapter(1).copy(scanlator = "Branch")
        val refused = fixture.chapter(4, OTHER_MANGA_ID).copy(scanlator = "Branch")
        val unavailableManga = mockk<Manga> {
            every { id } returns OTHER_MANGA_ID
            every { source } returns 20L
        }
        val settledIds = mutableSetOf<Long>()

        val first = downloader.queueChapters(fixture.manga, listOf(accepted), autoStart = false) {
            settledIds.addAll(it)
        }
        val second = downloader.queueChapters(unavailableManga, listOf(refused), autoStart = false) {
            settledIds.addAll(it)
        }

        assertEquals(DownloadEnqueueResult(requested = 2, queued = 1, unavailable = 1), first + second)
        assertEquals(listOf(accepted.id), downloader.chapterIds())
        downloader.removeFromQueue(listOf(accepted))
        assertEquals(
            listOf(refused),
            ScanlatorBranchPolicy.chaptersOf("Branch", listOf(accepted, refused), settledIds, unreadOnly = true),
        )
    }

    @Test
    fun `chapter and manga removal apply to unresolved rows without resurrecting them`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        fixture.store().addAll(listOf(fixture.download(4L, fixture.otherManga)))
        val (downloader, loading) = fixture.startBlocked()
        loading.duringRestore {
            downloader.removeFromQueue(listOf(fixture.chapter(3)))
            downloader.removeFromQueue(fixture.otherManga)
        }
        downloader.awaitRestore()
        assertEquals(listOf(1L), downloader.chapterIds())
        val restarted = fixture.downloader()
        restarted.awaitRestore()
        assertEquals(listOf(1L), restarted.chapterIds())
    }

    @Test
    fun `clear supersedes the startup snapshot and cancels its pending start`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        val (downloader, loading) = fixture.startBlocked()
        mockkStatic(Context::cancelNotification)
        try {
            justRun { any<Context>().cancelNotification(any()) }
            loading.duringRestore {
                fixture.manager(downloader).startDownloads()
                downloader.clearQueue()
                assertEquals(1, downloader.queueChapters(fixture.manga, listOf(fixture.chapter(3)), autoStart = false).queued)
            }
            downloader.awaitRestore()
        } finally {
            unmockkStatic(Context::cancelNotification)
        }
        assertEquals(listOf(3L), downloader.chapterIds())
        assertEquals(0, fixture.startRequests.get())
        val restarted = fixture.downloader()
        restarted.awaitRestore()
        assertEquals(listOf(3L), restarted.chapterIds())
    }

    @Test
    fun `plain reorder puts visible items first and keeps pending saved rows`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        val (downloader, loading) = fixture.startBlocked()
        val manager = fixture.manager(downloader)
        val visibleBeforeRestore = loading.duringRestore {
            downloader.queueChapters(fixture.manga, listOf(fixture.chapter(2)), autoStart = true)
            val visible = downloader.queueState.value
            assertEquals(listOf(2L), downloader.chapterIds())
            manager.reorderQueue(visible)
            assertEquals(listOf(2L, 3L, 1L), fixture.store().snapshot().map { it.chapterId })
            visible
        }
        downloader.awaitRestore()
        assertEquals(listOf(2L, 3L, 1L), downloader.chapterIds())
        assertEquals(1, fixture.startRequests.get())

        // A drag can submit its partial snapshot after the restore finishes.
        manager.reorderQueue(visibleBeforeRestore)
        assertEquals(listOf(2L, 3L, 1L), downloader.chapterIds())
        val restarted = fixture.downloader()
        restarted.awaitRestore()
        assertEquals(listOf(2L, 3L, 1L), restarted.chapterIds())
    }

    @Test
    fun `repository failure preserves saved work and releases later start requests`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        val partial = files.resolve("download_work/3/page.jpg").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("partial")
        }
        val (downloader, loading) = fixture.startBlocked(IllegalStateException("database failure"))
        val manager = fixture.manager(downloader)
        loading.duringRestore {
            downloader.queueChapters(fixture.manga, listOf(fixture.chapter(2)), autoStart = true)
        }
        downloader.awaitRestore()
        assertEquals(listOf(2L), downloader.chapterIds())
        assertEquals(listOf(3L, 1L, 2L), fixture.store().snapshot().map { it.chapterId })
        assertEquals("partial", partial.readText())
        verify(exactly = 0) { fixture.context.filesDir }
        assertEquals(1, fixture.startRequests.get())
        manager.startDownloads()
        assertEquals(2, fixture.startRequests.get())

        val restarted = fixture.downloader()
        restarted.awaitRestore()
        assertEquals(listOf(3L, 1L, 2L), restarted.chapterIds())
    }

    @Test
    fun `failed source discovery releases the worker and preserves the queue for the next startup`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        val partial = files.resolve("download_work/3/page.jpg").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("partial")
        }
        val discovery = CompletableDeferred<Unit>()
        fixture.awaitDiscovery = { discovery.await() }
        val downloader = fixture.downloader()
        val worker = async(start = CoroutineStart.UNDISPATCHED) {
            downloader.startFromWorker(isStopped = { false }, isNetworkUsable = { true })
        }

        assertFalse(worker.isCompleted)
        discovery.completeExceptionally(IllegalStateException("discovery failed"))
        assertFalse(withTimeout(5_000) { worker.await() })
        assertEquals(emptyList<Long>(), downloader.chapterIds())
        assertEquals(listOf(3L, 1L), fixture.store().snapshot().map { it.chapterId })
        assertEquals("partial", partial.readText())
        verify(exactly = 0) { fixture.context.filesDir }

        fixture.awaitDiscovery = {}
        fixture.initialized.value = true
        val restarted = fixture.downloader()
        restarted.awaitRestore()
        assertEquals(listOf(3L, 1L), restarted.chapterIds())
    }

    @Test
    fun `a dispatched worker waits cancellably and a stopped worker never requests a replacement`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        val (downloader, loading) = fixture.startBlocked()
        val manager = fixture.manager(downloader)
        val originalInjekt = Injekt
        mockkStatic(Context::activeNetworkState, Context::cancelNotification)
        mockkObject(DownloadJob.Companion)
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton(manager)
                addSingleton(DownloadPreferences(FakePreferenceStore()))
            }
            every { any<Context>().activeNetworkState() } returns NetworkState(true, true, true)
            justRun { any<Context>().cancelNotification(any()) }
            justRun { DownloadJob.stop(any()) }
            loading.duringRestore {
                val waiting = DownloadJob(fixture.context, mockk(relaxed = true))
                val cancelled = async(start = CoroutineStart.UNDISPATCHED) { waiting.doWork() }
                assertFalse(cancelled.isCompleted)
                cancelled.cancel()

                manager.pauseDownloads()
                val late = DownloadJob(fixture.context, mockk(relaxed = true))
                assertFalse(late.isStopped)
                val stale = async(start = CoroutineStart.UNDISPATCHED) { late.doWork() }
                assertEquals(ListenableWorker.Result.failure(), withTimeout(5_000) { stale.await() })
                cancelled.cancelAndJoin()
            }
            downloader.awaitRestore()
            assertEquals(0, fixture.startRequests.get())
            assertFalse(downloader.isRunning)
            val late = DownloadJob(fixture.context, mockk(relaxed = true))
            assertFalse(late.isStopped)
            assertEquals(ListenableWorker.Result.failure(), late.doWork())
            verify(exactly = 0) { any<Context>().activeNetworkState() }

            manager.startDownloads()
            assertEquals(1, fixture.startRequests.get())
            assertWorkerAdmitted(manager)

            manager.clearQueue()
            assertEquals(1, downloader.queueChapters(fixture.manga, listOf(fixture.chapter(2)), autoStart = true).queued)
            assertEquals(2, fixture.startRequests.get())
            assertWorkerAdmitted(manager)
        } finally {
            Injekt = originalInjekt
            unmockkObject(DownloadJob.Companion)
            unmockkStatic(Context::activeNetworkState, Context::cancelNotification)
        }
    }

    @Test
    fun `manager start now puts a visible chapter ahead of unresolved saved rows`() = runBlocking {
        val fixture = Fixture(files)
        fixture.seed()
        val (downloader, loading) = fixture.startBlocked()
        val manager = fixture.manager(downloader)
        loading.duringRestore {
            downloader.pause()
            downloader.queueChapters(fixture.manga, listOf(fixture.chapter(2)), autoStart = false)
            manager.startDownloadNow(2L)
            assertEquals(listOf(2L, 3L, 1L), fixture.store().snapshot().map { it.chapterId })
            assertEquals(0, fixture.startRequests.get())
        }
        downloader.awaitRestore()
        assertEquals(listOf(2L, 3L, 1L), downloader.chapterIds())
        assertEquals(1, fixture.startRequests.get())
        assertWorkerAdmitted(manager)
        val restarted = fixture.downloader()
        restarted.awaitRestore()
        assertEquals(downloader.chapterIds(), restarted.chapterIds())
    }

    private suspend fun assertWorkerAdmitted(manager: DownloadManager) {
        var reachedNetworkCheck = false
        assertFalse(
            manager.downloaderStart({ false }) {
                reachedNetworkCheck = true
                false
            },
        )
        assertEquals(true, reachedNetworkCheck)
    }

    private fun Downloader.chapterIds() = queueState.value.map { it.chapter.id }

    private suspend fun Downloader.awaitRestore() {
        withTimeout(5_000) { queueRestoreJob.join() }
    }

    private class RestoreBlock {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        suspend fun <T> duringRestore(action: suspend () -> T): T {
            try {
                withTimeout(5_000) { entered.await() }
                return action()
            } finally {
                release.complete(Unit)
            }
        }
    }

    private class Fixture(val files: File) {
        val entries = mutableMapOf<String, String>()
        val initialized = MutableStateFlow(false)
        var awaitDiscovery: suspend () -> Unit = {}
        val startRequests = AtomicInteger()
        private val preferences = mockk<SharedPreferences> {
            every { all } answers { synchronized(entries) { entries.toMap() } }
            every { edit() } answers { editor() }
        }
        val context = mockk<Context> {
            every { getSharedPreferences("active_downloads", Context.MODE_PRIVATE) } returns preferences
            every { getSharedPreferences("chapters_to_delete", Context.MODE_PRIVATE) } returns mockk()
            every { filesDir } returns files
        }
        private val source = mockk<HttpSource> { every { id } returns SOURCE_ID }
        private val sourceManager = mockk<SourceManager> {
            every { isInitialized } returns initialized
            coEvery { awaitInitialization() } coAnswers {
                awaitDiscovery()
                initialized.first { it }
                Unit
            }
            every { get(20L) } returns null
            every { get(SOURCE_ID) } answers { source.takeIf { initialized.value } }
        }
        val manga = manga(MANGA_ID)
        val otherManga = manga(OTHER_MANGA_ID)
        private val mangas = mockk<MangaRepository> {
            coEvery { getMangaByIds(any()) } coAnswers {
                val wanted = firstArg<Collection<Long>>()
                listOf(manga, otherManga).filter { it.id in wanted }
            }
        }
        val chapters = mockk<ChapterRepository> {
            coEvery { getChapterById(any()) } coAnswers {
                when (val id = firstArg<Long>()) {
                    1L, 2L, 3L, 5L -> chapter(id)
                    4L -> chapter(id, OTHER_MANGA_ID)
                    else -> null
                }
            }
        }
        private val provider = mockk<DownloadProvider> {
            every { hasAvailableChapter(any(), any(), any(), any(), any(), any(), any()) } returns false
        }

        fun store() = DownloadStore(context, sourceManager, Json, mangas, chapters)

        fun seed() {
            store().addAll(listOf(download(3), download(1)))
        }

        fun downloader() = Downloader(
            context = context,
            provider = provider,
            cache = mockk(),
            sourceManager = sourceManager,
            chapterCache = mockk(),
            downloadPreferences = DownloadPreferences(FakePreferenceStore()),
            xml = mockk(),
            getCategories = mockk(),
            getTracks = mockk(),
            sourcePreferences = mockk(),
            store = store(),
            requestDownloadJob = { startRequests.incrementAndGet() },
        )

        fun manager(downloader: Downloader) = DownloadManager(
            context = context,
            provider = provider,
            cache = mockk(),
            getCategories = mockk(),
            sourceManager = sourceManager,
            downloadPreferences = DownloadPreferences(FakePreferenceStore()),
            sourcePreferences = mockk(),
            downloader = downloader,
        )

        fun startBlocked(failure: Exception? = null): Pair<Downloader, RestoreBlock> {
            val block = blockFirstChapter(failure)
            val downloader = downloader()
            initialized.value = true
            return downloader to block
        }

        fun blockFirstChapter(failure: Exception? = null): RestoreBlock {
            val block = RestoreBlock()
            coEvery { chapters.getChapterById(3L) } coAnswers {
                if (block.entered.complete(Unit)) {
                    block.release.await()
                    if (failure != null) throw failure
                }
                chapter(3)
            }
            return block
        }

        fun chapter(id: Long, mangaId: Long = MANGA_ID) =
            Chapter.create().copy(id = id, mangaId = mangaId, name = "Chapter $id")

        fun download(id: Long, owner: Manga = manga) = Download(source, owner, chapter(id, owner.id))

        private fun manga(mangaId: Long) = mockk<Manga> {
            every { id } returns mangaId
            every { source } returns SOURCE_ID
            every { ogTitle } returns "Fixture"
            every { url } returns "/manga/$mangaId"
        }

        private fun editor(): SharedPreferences.Editor {
            var clear = false
            val changes = mutableMapOf<String, String?>()
            return mockk<SharedPreferences.Editor> {
                every { putString(any(), any()) } answers {
                    changes[firstArg()] = secondArg()
                    self as SharedPreferences.Editor
                }
                every { remove(any()) } answers {
                    changes[firstArg()] = null
                    self as SharedPreferences.Editor
                }
                every { clear() } answers {
                    clear = true
                    self as SharedPreferences.Editor
                }
                every { apply() } answers {
                    synchronized(entries) {
                        if (clear) entries.clear()
                        changes.forEach { (key, value) ->
                            if (value == null) entries.remove(key) else entries[key] = value
                        }
                    }
                }
            }
        }
    }
}

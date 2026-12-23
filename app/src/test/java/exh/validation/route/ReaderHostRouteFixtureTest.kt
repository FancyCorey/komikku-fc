package exh.validation.route

import eu.kanade.tachiyomi.data.database.models.ChapterImpl
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.reader.ChapterCompletionPromptReducer
import eu.kanade.tachiyomi.ui.reader.ChapterCompletionPromptState
import eu.kanade.tachiyomi.ui.reader.LatestChapterCompletionPolicy
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.loader.PageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.schedule.ReaderScheduleEntitlement
import eu.kanade.tachiyomi.ui.reader.schedule.ReaderScheduleResult
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import exh.util.FakePreferenceStore
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.io.ByteArrayInputStream

class ReaderHostRouteFixtureTest {

    @Test
    fun `ordered in-memory pages travel from wait through loading to loaded`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(101L)
            val pages = listOf(page(0, "page-zero"), page(1, "page-one"), page(2, "page-two"))
            val pagesGate = CompletableDeferred<List<ReaderPage>>()
            val pageLoader = ScriptedPageLoader { pagesGate.await() }
            val route = chapterLoader(environment, factory = { pageLoader })
            var result: Result<Unit>? = null

            environment.scope.launch { result = runCatching { route.loadChapter(chapter) } }
            environment.runCurrent()

            assertSame(ReaderChapter.State.Loading, chapter.state)
            assertSame(pageLoader, chapter.pageLoader)

            pagesGate.complete(pages)
            environment.advanceUntilIdle()

            assertTrue(checkNotNull(result).isSuccess)
            val loaded = assertInstanceOf(ReaderChapter.State.Loaded::class.java, chapter.state)
            assertEquals(listOf(0, 1, 2), loaded.pages.map { it.index })
            assertTrue(loaded.pages.all { it.chapter === chapter })
            assertEquals("page-one", loaded.pages[1].stream?.invoke()?.readBytes()?.decodeToString())
            assertEquals(0, pageLoader.recycleCount)

            chapter.ref()
            chapter.unref()
            assertEquals(1, pageLoader.recycleCount)
            assertSame(ReaderChapter.State.Wait, chapter.state)
        }
    }

    @Test
    fun `ordinary typed failure is terminal and a public retry can recover`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(102L)
            val failure = SyntheticReaderFailure("synthetic-reader-failure")
            val failedLoader = ScriptedPageLoader { throw failure }
            val recoveredLoader = ScriptedPageLoader { listOf(page(0, "recovered")) }
            val loaders = ArrayDeque(listOf(failedLoader, recoveredLoader))
            val route = chapterLoader(environment, factory = { loaders.removeFirst() })

            val thrown = assertThrows(SyntheticReaderFailure::class.java) {
                environment.execute { route.loadChapter(chapter) }
            }

            assertSame(failure, thrown)
            assertSame(failure, assertInstanceOf(ReaderChapter.State.Error::class.java, chapter.state).error)
            assertNull(chapter.pageLoader)
            assertEquals(1, failedLoader.recycleCount)

            environment.execute { route.loadChapter(chapter) }

            assertInstanceOf(ReaderChapter.State.Loaded::class.java, chapter.state)
            assertSame(recoveredLoader, chapter.pageLoader)
        }
    }

    @Test
    fun `cancellation returns the owned chapter to wait and never becomes an error`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(103L)
            val pageLoader = ScriptedPageLoader { awaitCancellation() }
            val route = chapterLoader(environment, factory = { pageLoader })
            var result: Result<Unit>? = null

            val loadJob = environment.scope.launch {
                result = runCatching { route.loadChapter(chapter) }
            }
            environment.runCurrent()
            assertSame(ReaderChapter.State.Loading, chapter.state)

            loadJob.cancel()
            environment.advanceUntilIdle()

            assertTrue(checkNotNull(result).exceptionOrNull() is CancellationException)
            assertSame(ReaderChapter.State.Wait, chapter.state)
            assertNull(chapter.pageLoader)
            assertEquals(1, pageLoader.recycleCount)
        }
    }

    @Test
    fun `stale cancelled load recycles itself without replacing a newer loaded state`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(104L)
            val staleLoader = ScriptedPageLoader { awaitCancellation() }
            val currentLoader = ScriptedPageLoader { listOf(page(0, "current")) }
            val loaders = ArrayDeque(listOf(staleLoader, currentLoader))
            val route = chapterLoader(environment, factory = { loaders.removeFirst() })
            var staleResult: Result<Unit>? = null

            val staleJob = environment.scope.launch {
                staleResult = runCatching { route.loadChapter(chapter) }
            }
            environment.runCurrent()
            assertSame(staleLoader, chapter.pageLoader)

            environment.execute { route.loadChapter(chapter) }
            assertSame(currentLoader, chapter.pageLoader)
            assertInstanceOf(ReaderChapter.State.Loaded::class.java, chapter.state)

            staleJob.cancel()
            environment.advanceUntilIdle()

            assertTrue(checkNotNull(staleResult).exceptionOrNull() is CancellationException)
            assertSame(currentLoader, chapter.pageLoader)
            assertInstanceOf(ReaderChapter.State.Loaded::class.java, chapter.state)
            assertEquals(1, staleLoader.recycleCount)
            assertEquals(0, currentLoader.recycleCount)
        }
    }

    @Test
    fun `a preload that finishes after a newer load was cancelled leaves the chapter waiting`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(106L)
            val preloadPages = CompletableDeferred<List<ReaderPage>>()
            val preloadLoader = ScriptedPageLoader { preloadPages.await() }
            val adjacentLoader = ScriptedPageLoader { awaitCancellation() }
            val loaders = ArrayDeque(listOf(preloadLoader, adjacentLoader))
            val route = chapterLoader(environment, factory = { loaders.removeFirst() })

            // The viewer preloads the next chapter; the toolbar then opens the same chapter.
            environment.scope.launch { runCatching { route.loadChapter(chapter) } }
            environment.runCurrent()
            val adjacentJob = environment.scope.launch { runCatching { route.loadChapter(chapter) } }
            environment.runCurrent()
            assertSame(adjacentLoader, chapter.pageLoader)

            // Back cancels the toolbar load, then the preload's pages arrive.
            adjacentJob.cancel()
            environment.advanceUntilIdle()
            preloadPages.complete(listOf(page(0, "preload")))
            environment.advanceUntilIdle()

            // Pages are never shown without the loader that fetches their images.
            assertFalse(chapter.state is ReaderChapter.State.Loaded && chapter.pageLoader == null)
            assertSame(ReaderChapter.State.Wait, chapter.state)
            assertNull(chapter.pageLoader)
            assertEquals(1, preloadLoader.recycleCount)
            assertEquals(1, adjacentLoader.recycleCount)
        }
    }

    @Test
    fun `an older preload finishing last never replaces the pages of the load that owns the chapter`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(107L)
            val preloadPages = CompletableDeferred<List<ReaderPage>>()
            val preloadLoader = ScriptedPageLoader { preloadPages.await() }
            val currentLoader = ScriptedPageLoader { listOf(page(0, "current"), page(1, "current")) }
            val loaders = ArrayDeque(listOf(preloadLoader, currentLoader))
            val route = chapterLoader(environment, factory = { loaders.removeFirst() })

            environment.scope.launch { runCatching { route.loadChapter(chapter) } }
            environment.runCurrent()
            environment.execute { route.loadChapter(chapter) }
            val shown = assertInstanceOf(ReaderChapter.State.Loaded::class.java, chapter.state).pages

            preloadPages.complete(listOf(page(0, "stale")))
            environment.advanceUntilIdle()

            assertSame(currentLoader, chapter.pageLoader)
            assertSame(shown, assertInstanceOf(ReaderChapter.State.Loaded::class.java, chapter.state).pages)
            assertEquals(1, preloadLoader.recycleCount)
            assertEquals(0, currentLoader.recycleCount)
        }
    }

    @Test
    fun `an older load finishing while a newer one is still creating its loader does not publish`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(108L)
            val preloadPages = CompletableDeferred<List<ReaderPage>>()
            val preloadLoader = ScriptedPageLoader { preloadPages.await() }
            val currentLoader = ScriptedPageLoader { listOf(page(0, "current")) }
            val loaders = ArrayDeque(listOf(preloadLoader, currentLoader))
            // Loads run on their own dispatcher, as on IO, so the newer load is claimed before its loader exists.
            val io = StandardTestDispatcher(environment.scheduler)
            val route = chapterLoader(environment, io) { loaders.removeFirst() }

            environment.scope.launch { runCatching { route.loadChapter(chapter) } }
            environment.runCurrent()
            assertSame(preloadLoader, chapter.pageLoader)

            environment.scope.launch { runCatching { route.loadChapter(chapter) } }
            preloadPages.complete(listOf(page(0, "stale")))
            environment.advanceUntilIdle()

            assertSame(currentLoader, chapter.pageLoader)
            val pages = assertInstanceOf(ReaderChapter.State.Loaded::class.java, chapter.state).pages
            assertEquals("/synthetic/page/0", pages.single().url)
            assertEquals(1, preloadLoader.recycleCount)
            assertEquals(0, currentLoader.recycleCount)
        }
    }

    @Test
    fun `releasing a chapter while its pages load keeps it released and recycles the loader`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(111L)
            val pages = CompletableDeferred<List<ReaderPage>>()
            val loader = ScriptedPageLoader { pages.await() }
            val route = chapterLoader(environment) { loader }

            chapter.ref()
            environment.scope.launch { runCatching { route.loadChapter(chapter) } }
            environment.runCurrent()
            assertSame(loader, chapter.pageLoader)

            // The viewer moves on and releases the chapter before its pages arrive.
            chapter.unref()
            pages.complete(listOf(page(0, "late")))
            environment.advanceUntilIdle()

            assertSame(ReaderChapter.State.Wait, chapter.state)
            assertNull(chapter.pageLoader)
            assertEquals(1, loader.recycleCount)
        }
    }

    @Test
    fun `a load cancelled before it starts on the load dispatcher leaves the chapter waiting`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(110L)
            var created = 0
            val io = StandardTestDispatcher(environment.scheduler)
            val route = chapterLoader(environment, io) {
                created++
                ScriptedPageLoader { listOf(page(0, "fresh")) }
            }

            // Back cancels the load after it marked the chapter Loading, before its work starts on IO.
            val load = environment.scope.launch(start = CoroutineStart.UNDISPATCHED) { route.loadChapter(chapter) }
            assertSame(ReaderChapter.State.Loading, chapter.state)
            load.cancel()
            environment.advanceUntilIdle()

            assertEquals(0, created)
            assertSame(ReaderChapter.State.Wait, chapter.state)
            assertNull(chapter.pageLoader)

            // A later preload is not blocked by a chapter left Loading.
            environment.scope.launch { route.loadChapter(chapter) }
            environment.advanceUntilIdle()
            assertInstanceOf(ReaderChapter.State.Loaded::class.java, chapter.state)
        }
    }

    @Test
    fun `pages that return after their load was cancelled are never published`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(112L)
            lateinit var load: Job
            // A loader that ignores cancellation: Back cancels the load while it works, and it still returns pages.
            val loader = ScriptedPageLoader {
                load.cancel()
                listOf(page(0, "late"))
            }
            val route = chapterLoader(environment) { loader }

            load = environment.scope.launch { route.loadChapter(chapter) }
            environment.advanceUntilIdle()

            assertTrue(load.isCancelled)
            assertSame(ReaderChapter.State.Wait, chapter.state)
            assertNull(chapter.pageLoader)
            assertEquals(1, loader.recycleCount)
        }
    }

    @Test
    fun `an empty page list returned after cancellation leaves the chapter waiting, not failed`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(114L)
            lateinit var load: Job
            val loader = ScriptedPageLoader {
                load.cancel()
                emptyList()
            }
            val route = chapterLoader(environment) { loader }

            load = environment.scope.launch { route.loadChapter(chapter) }
            environment.advanceUntilIdle()

            assertSame(ReaderChapter.State.Wait, chapter.state)
            assertNull(chapter.pageLoader)
            assertEquals(1, loader.recycleCount)
        }
    }

    @Test
    fun `a loader that fails after its load was cancelled leaves the chapter waiting, not failed`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(115L)
            lateinit var load: Job
            val loader = ScriptedPageLoader {
                load.cancel()
                throw java.io.IOException("synthetic-late-failure")
            }
            val route = chapterLoader(environment) { loader }

            load = environment.scope.launch { route.loadChapter(chapter) }
            environment.advanceUntilIdle()

            assertSame(ReaderChapter.State.Wait, chapter.state)
            assertNull(chapter.pageLoader)
            assertEquals(1, loader.recycleCount)
        }
    }

    @Test
    fun `a loader created after its load was cancelled is recycled without asking for pages`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(113L)
            lateinit var load: Job
            var pageRequests = 0
            val loader = ScriptedPageLoader {
                pageRequests++
                listOf(page(0, "late"))
            }
            val route = chapterLoader(environment) {
                load.cancel()
                loader
            }

            load = environment.scope.launch { route.loadChapter(chapter) }
            environment.advanceUntilIdle()

            assertEquals(0, pageRequests)
            assertSame(ReaderChapter.State.Wait, chapter.state)
            assertNull(chapter.pageLoader)
            assertEquals(1, loader.recycleCount)
        }
    }

    @Test
    fun `a load of a chapter whose download is being removed starts once the removal ends`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(115L)
            val removal = CompletableDeferred<Unit>()
            assertTrue(chapter.releaseForDownloadRemoval(removal))
            var created = 0
            val route = chapterLoader(environment) {
                created++
                ScriptedPageLoader { listOf(page(0, "after removal")) }
            }

            environment.scope.launch { route.loadChapter(chapter) }
            environment.advanceUntilIdle()
            assertEquals(0, created)
            assertSame(ReaderChapter.State.Wait, chapter.state)

            chapter.endDownloadRemoval(removal)
            removal.complete(Unit)
            environment.advanceUntilIdle()
            assertEquals(1, created)
            assertTrue(chapter.state is ReaderChapter.State.Loaded)
        }
    }

    @Test
    fun `a chapter a load holds can't be released for download removal, and an ended claim never blocks a load`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(116L)
            val pages = CompletableDeferred<List<ReaderPage>>()
            val route = chapterLoader(environment) { ScriptedPageLoader { pages.await() } }
            environment.scope.launch { route.loadChapter(chapter) }
            environment.runCurrent()
            assertSame(ReaderChapter.State.Loading, chapter.state)
            assertFalse(chapter.releaseForDownloadRemoval(CompletableDeferred()))
            pages.complete(listOf(page(0, "kept")))
            environment.advanceUntilIdle()
            assertTrue(chapter.state is ReaderChapter.State.Loaded)

            // A late viewer answer after its pass ended changes nothing.
            assertFalse(chapter.releaseForDownloadRemoval(CompletableDeferred<Unit>().apply { complete(Unit) }))
            assertTrue(chapter.state is ReaderChapter.State.Loaded)

            // A claim whose pass ended without clearing it doesn't hold up the next load.
            val other = chapter(117L)
            val ended = CompletableDeferred<Unit>()
            assertTrue(other.releaseForDownloadRemoval(ended))
            ended.complete(Unit)
            val otherRoute = chapterLoader(environment) { ScriptedPageLoader { listOf(page(0, "other")) } }
            environment.scope.launch { otherRoute.loadChapter(other) }
            environment.advanceUntilIdle()
            assertTrue(other.state is ReaderChapter.State.Loaded)
        }
    }

    @Test
    fun `an older load that fails after a newer one started never shows its error`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(109L)
            val preloadPages = CompletableDeferred<List<ReaderPage>>()
            val preloadLoader = ScriptedPageLoader { preloadPages.await() }
            val currentLoader = ScriptedPageLoader { listOf(page(0, "current")) }
            var stateWhenNewerLoaderCreated: ReaderChapter.State? = null
            val loaders = ArrayDeque(listOf(preloadLoader, currentLoader))
            val io = StandardTestDispatcher(environment.scheduler)
            val route = chapterLoader(environment, io) {
                if (loaders.size == 1) stateWhenNewerLoaderCreated = chapter.state
                loaders.removeFirst()
            }

            environment.scope.launch { runCatching { route.loadChapter(chapter) } }
            environment.runCurrent()
            environment.scope.launch { runCatching { route.loadChapter(chapter) } }
            preloadPages.completeExceptionally(SyntheticReaderFailure("stale-preload-failure"))
            environment.advanceUntilIdle()

            assertSame(ReaderChapter.State.Loading, stateWhenNewerLoaderCreated)
            assertSame(currentLoader, chapter.pageLoader)
            assertInstanceOf(ReaderChapter.State.Loaded::class.java, chapter.state)
            assertEquals(1, preloadLoader.recycleCount)
        }
    }

    @Test
    fun `empty page list is a typed terminal error and leaves no loader attached`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(105L)
            val pageLoader = ScriptedPageLoader { emptyList() }
            val route = chapterLoader(environment, factory = { pageLoader })

            val thrown = assertThrows(EmptySyntheticPageList::class.java) {
                environment.execute { route.loadChapter(chapter) }
            }

            assertSame(thrown, assertInstanceOf(ReaderChapter.State.Error::class.java, chapter.state).error)
            assertNull(chapter.pageLoader)
            assertEquals(1, pageLoader.recycleCount)
        }
    }

    @Test
    fun `viewer window switch retains shared chapter and reader leave releases the remaining window`() {
        val first = loadedChapter(106L)
        val shared = loadedChapter(107L)
        val last = loadedChapter(108L)
        val firstWindow = ViewerChapters(first.chapter, null, shared.chapter)
        val secondWindow = ViewerChapters(shared.chapter, first.chapter, last.chapter)

        firstWindow.ref()
        secondWindow.ref()
        firstWindow.unref()

        assertEquals(0, first.loader.recycleCount)
        assertEquals(0, shared.loader.recycleCount)
        assertEquals(0, last.loader.recycleCount)

        secondWindow.unref()

        assertEquals(1, first.loader.recycleCount)
        assertEquals(1, shared.loader.recycleCount)
        assertEquals(1, last.loader.recycleCount)
        assertSame(ReaderChapter.State.Wait, first.chapter.state)
        assertSame(ReaderChapter.State.Wait, shared.chapter.state)
        assertSame(ReaderChapter.State.Wait, last.chapter.state)
    }

    @Test
    fun `already loaded chapter ignores duplicate load without constructing another loader`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(109L)
            val pageLoader = ScriptedPageLoader { listOf(page(0, "only")) }
            var factoryCalls = 0
            val route = chapterLoader(environment) {
                factoryCalls += 1
                pageLoader
            }

            environment.execute { route.loadChapter(chapter) }
            environment.execute { route.loadChapter(chapter) }

            assertEquals(1, factoryCalls)
            assertSame(pageLoader, chapter.pageLoader)
            assertInstanceOf(ReaderChapter.State.Loaded::class.java, chapter.state)
        }
    }

    @Test
    fun `fatal loader failure propagates and remains an explicit terminal error`() {
        HostRouteTestEnvironment().use { environment ->
            val chapter = chapter(110L)
            val fatal = SyntheticFatalReaderError()
            val pageLoader = ScriptedPageLoader { throw fatal }
            val route = chapterLoader(environment, factory = { pageLoader })

            val thrown = assertThrows(SyntheticFatalReaderError::class.java) {
                environment.execute { route.loadChapter(chapter) }
            }

            assertSame(fatal, thrown)
            assertSame(fatal, assertInstanceOf(ReaderChapter.State.Error::class.java, chapter.state).error)
            assertEquals(1, pageLoader.recycleCount)
        }
    }

    @Test
    fun `completion and schedule decisions derive from the same current chapter`() {
        val current = loadedChapter(111L, mangaId = 401L, pageCount = 3).chapter
        val window = ViewerChapters(current, prevChapter = null, nextChapter = null)
        val reachedPage = checkNotNull(window.currChapter.pages).last()

        val completed = LatestChapterCompletionPolicy.isGenuineLatestChapterCompletion(
            pageIndex = reachedPage.index,
            lastPageIndex = window.currChapter.pages?.lastIndex,
            hasExtraPage = false,
            hasNextChapter = window.nextChapter != null,
            isErrorPage = false,
        )
        val prompt = if (completed) {
            ChapterCompletionPromptReducer.onGenuineCompletion(
                ChapterCompletionPromptState.None,
                checkNotNull(window.currChapter.chapter.manga_id),
            )
        } else {
            ChapterCompletionPromptState.None
        }
        val scheduleChapterKey = checkNotNull(window.currChapter.chapter.id).toString()
        val entitlement = ReaderScheduleEntitlement.next(
            ReaderScheduleEntitlement.NotStarted,
            ReaderScheduleResult.ALLOWED,
            graceConsumed = false,
        )

        assertTrue(completed)
        assertEquals(ChapterCompletionPromptState.PendingOnExit(401L), prompt)
        assertEquals("111", scheduleChapterKey)
        assertFalse(entitlement.blocksReading)
    }

    private fun chapterLoader(
        environment: HostRouteTestEnvironment,
        loadDispatcher: CoroutineDispatcher = environment.dispatcher,
        factory: (ReaderChapter) -> PageLoader,
    ) = ChapterLoader(
        context = mockk(relaxed = true),
        downloadManager = mockk<DownloadManager>(relaxed = true),
        downloadProvider = mockk<DownloadProvider>(relaxed = true),
        manga = Manga.create().copy(id = 401L, source = 501L, ogTitle = "Synthetic Reader Manga"),
        source = mockk<Source>(relaxed = true),
        sourceManager = mockk<SourceManager>(relaxed = true),
        readerPrefs = ReaderPreferences(FakePreferenceStore()),
        mergedReferences = emptyList(),
        mergedManga = null,
        loadDispatcher = loadDispatcher,
        pageLoaderFactory = factory,
        emptyPageExceptionFactory = { EmptySyntheticPageList() },
    )

    private fun chapter(id: Long, mangaId: Long = 401L) = ReaderChapter(
        ChapterImpl().apply {
            this.id = id
            manga_id = mangaId
            url = "/synthetic/chapter/$id"
            name = "Synthetic Chapter $id"
            chapter_number = id.toFloat()
        },
    )

    private fun page(index: Int, payload: String) = ReaderPage(
        index = index,
        url = "/synthetic/page/$index",
        stream = { ByteArrayInputStream(payload.encodeToByteArray()) },
    )

    private fun loadedChapter(
        id: Long,
        mangaId: Long = 401L,
        pageCount: Int = 1,
    ): LoadedChapter {
        val chapter = chapter(id, mangaId)
        val loader = ScriptedPageLoader { error("already-loaded") }
        val pages = List(pageCount) { index -> page(index, "payload-$index").also { it.chapter = chapter } }
        chapter.pageLoader = loader
        chapter.state = ReaderChapter.State.Loaded(pages)
        return LoadedChapter(chapter, loader)
    }

    private fun <T> HostRouteTestEnvironment.execute(block: suspend () -> T): T {
        var result: Result<T>? = null
        scope.launch { result = runCatching { block() } }
        advanceUntilIdle()
        return checkNotNull(result).getOrThrow()
    }

    private data class LoadedChapter(
        val chapter: ReaderChapter,
        val loader: ScriptedPageLoader,
    )

    private class ScriptedPageLoader(
        private val pages: suspend () -> List<ReaderPage>,
    ) : PageLoader() {
        override var isLocal = false
        var recycleCount = 0
            private set

        override suspend fun getPages() = pages()

        override fun recycle() {
            recycleCount += 1
            super.recycle()
        }
    }

    private class SyntheticReaderFailure(message: String) : Exception(message)

    private class EmptySyntheticPageList : Exception("synthetic-empty-page-list")

    private class SyntheticFatalReaderError : AssertionError("synthetic-fatal-reader-error")
}

package eu.kanade.tachiyomi.ui.reader.loader

import android.content.Context
import com.jakewharton.disklrucache.DiskLruCache
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.source.SourceRuntimeFailure
import eu.kanade.tachiyomi.source.SourceRuntimeFailureKind
import eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.storage.DiskUtil
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.chapter.model.Chapter
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class HttpPageLoaderRetryLifecycleTest {

    @Test
    fun `explicit retry clears only the affected source suppression`() {
        val source = mockk<HttpSource>(relaxed = true)
        val sibling = mockk<HttpSource>(relaxed = true)
        every { source.id } returns 901L
        every { sibling.id } returns 902L
        SourceRuntimeFailureRegistry.clearAll()
        SourceRuntimeFailureRegistry.record(failureFor(source.id))
        SourceRuntimeFailureRegistry.record(failureFor(sibling.id))

        val chapter = ReaderChapter(Chapter.create().copy(id = 903L, mangaId = 904L))
        val preferenceStore = FakePreferenceStore()
        preferenceStore.getBoolean("eh_reader_instant_retry", true).set(false)
        val loader = HttpPageLoader(
            chapter = chapter,
            source = source,
            chapterCache = mockk<ChapterCache>(relaxed = true),
            readerPreferences = ReaderPreferences(preferenceStore),
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
        )
        val page = ReaderPage(index = 0).apply {
            status = Page.State.Error(IllegalStateException("synthetic-page-failure"))
        }
        page.chapter = chapter
        chapter.state = ReaderChapter.State.Loaded(listOf(page))

        loader.onReaderBackground()
        loader.retryPage(page)

        assertFalse(SourceRuntimeFailureRegistry.isTemporarilyUnavailable(source.id))
        assertTrue(SourceRuntimeFailureRegistry.isTemporarilyUnavailable(sibling.id))
        assertFalse(page.status is Page.State.Error)

        loader.recycle()
        SourceRuntimeFailureRegistry.clearAll()
    }

    @Test
    fun `individual retry fans out to failed siblings but preserves nonfailed and unrelated pages`() {
        val source = mockk<HttpSource>(relaxed = true)
        every { source.id } returns 905L
        val chapter = ReaderChapter(Chapter.create().copy(id = 906L, mangaId = 907L))
        val tappedFailure = ReaderPage(index = 0).apply {
            status = Page.State.Error(IllegalStateException("tapped-failure"))
            this.chapter = chapter
        }
        val siblingFailure = ReaderPage(index = 1).apply {
            status = Page.State.Error(IllegalStateException("sibling-failure"))
            this.chapter = chapter
        }
        val ready = ReaderPage(index = 2).apply {
            status = Page.State.Ready
            this.chapter = chapter
        }
        val loading = ReaderPage(index = 3).apply {
            status = Page.State.LoadPage
            this.chapter = chapter
        }
        val queued = ReaderPage(index = 4).apply {
            status = Page.State.Queue
            this.chapter = chapter
        }
        chapter.state = ReaderChapter.State.Loaded(listOf(tappedFailure, siblingFailure, ready, loading, queued))
        val otherChapter = ReaderChapter(Chapter.create().copy(id = 908L, mangaId = 909L))
        val unrelatedFailure = ReaderPage(index = 0).apply {
            status = Page.State.Error(IllegalStateException("unrelated-failure"))
            this.chapter = otherChapter
        }
        otherChapter.state = ReaderChapter.State.Loaded(listOf(unrelatedFailure))

        val loader = HttpPageLoader(
            chapter = chapter,
            source = source,
            chapterCache = mockk<ChapterCache>(relaxed = true),
            readerPreferences = ReaderPreferences(FakePreferenceStore()),
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
        )

        loader.onReaderBackground()
        loader.retryPage(tappedFailure)

        assertSame(Page.State.LoadPage, tappedFailure.status)
        assertSame(Page.State.LoadPage, siblingFailure.status)
        assertTrue(ready.status == Page.State.Ready)
        assertTrue(loading.status == Page.State.LoadPage)
        assertTrue(queued.status == Page.State.Queue)
        assertTrue(unrelatedFailure.status is Page.State.Error)

        loader.recycle()
        SourceRuntimeFailureRegistry.clearAll()
    }

    @Test
    fun `instant decoder retry skips the cache and waits for a worker slot without duplicating the download`() = runBlocking {
        val chapter = ReaderChapter(Chapter.create().copy(id = 910L, mangaId = 911L))
        val blocker = ReaderPage(index = 0, imageUrl = "https://example.invalid/first").apply {
            this.chapter = chapter
        }
        val failedDecode = ReaderPage(index = 1, imageUrl = "https://example.invalid/cached").apply {
            this.chapter = chapter
            status = Page.State.Ready
        }
        chapter.state = ReaderChapter.State.Loaded(listOf(blocker, failedDecode))
        val blockerStarted = CompletableDeferred<Unit>()
        val releaseBlocker = CompletableDeferred<Unit>()
        val retryStarted = CompletableDeferred<Unit>()
        val source = mockk<HttpSource>(relaxed = true)
        every { source.id } returns 912L
        val response = mockk<Response>(relaxed = true)
        coEvery { source.getImage(blocker) } coAnswers {
            blockerStarted.complete(Unit)
            releaseBlocker.await()
            response
        }
        coEvery { source.getImage(failedDecode) } coAnswers {
            retryStarted.complete(Unit)
            response
        }
        val cache = mockk<ChapterCache>(relaxed = true)
        every { cache.isImageInCache(failedDecode.imageUrl!!) } returns true
        val preferenceStore = FakePreferenceStore()
        preferenceStore.getInt("eh_reader_threads", 2).set(1)
        val loader = HttpPageLoader(
            chapter = chapter,
            source = source,
            chapterCache = cache,
            readerPreferences = ReaderPreferences(preferenceStore),
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
        )

        try {
            loader.boostPage(blocker)
            withTimeout(5_000) { blockerStarted.await() }
            loader.retryPage(failedDecode)
            loader.retryPage(failedDecode)

            assertSame(Page.State.LoadPage, failedDecode.status)
            assertNull(withTimeoutOrNull(150) { retryStarted.await() })
            releaseBlocker.complete(Unit)

            withTimeout(5_000) { failedDecode.statusFlow.first { it == Page.State.Ready } }
            coVerify(exactly = 1) { source.getImage(failedDecode) }
        } finally {
            loader.recycle()
        }
    }

    @Test
    fun `retry after recycle cannot mutate page state or image identity`() {
        val loader = HttpPageLoader(
            chapter = ReaderChapter(Chapter.create().copy(id = 901L, mangaId = 902L)),
            source = mockk<HttpSource>(relaxed = true),
            chapterCache = mockk<ChapterCache>(relaxed = true),
            readerPreferences = ReaderPreferences(FakePreferenceStore()),
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
        )
        val failure = IllegalStateException("synthetic-page-failure")
        val errorState = Page.State.Error(failure)
        val page = ReaderPage(index = 0, imageUrl = "https://invalid.example/synthetic-page").apply {
            status = errorState
        }

        loader.recycle()
        loader.retryPage(page)

        assertTrue(loader.isRecycled)
        assertSame(errorState, page.status)
        assertSame(failure, (page.status as Page.State.Error).error)
        assertTrue(page.imageUrl == "https://invalid.example/synthetic-page")
    }

    @Test
    fun `saving mobile data loads fewer pages ahead, on mobile data only`() = runBlocking {
        suspend fun loadedAhead(save: Boolean, mobileData: Boolean): Int {
            val pages = List(9) { ReaderPage(index = it, imageUrl = "https://example.invalid/$it") }
            val chapter = loadedChapter(*pages.toTypedArray())
            val cache = mockk<ChapterCache>(relaxed = true)
            every { cache.isImageInCache(any()) } returns true
            val loader = HttpPageLoader(
                chapter = chapter,
                source = mockk<HttpSource>(relaxed = true),
                chapterCache = cache,
                readerPreferences = ReaderPreferences(FakePreferenceStore()).apply {
                    saveMobileData.set(save)
                    preloadSize.set(6)
                },
                sourcePreferences = SourcePreferences(FakePreferenceStore()),
                isMobileData = { mobileData },
            )
            val reading = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { loader.loadPage(pages[0]) }
            try {
                val expected = if (save && mobileData) 2 else 6
                withTimeout(5_000) { pages[expected].statusFlow.first { it == Page.State.Ready } }
                // Time for a page too many to load as well
                delay(200)
                return pages.count { it.status == Page.State.Ready } - 1
            } finally {
                reading.cancelAndJoin()
                loader.recycle()
            }
        }
        assertEquals(2, loadedAhead(save = true, mobileData = true))
        assertEquals(6, loadedAhead(save = true, mobileData = false))
        assertEquals(6, loadedAhead(save = false, mobileData = true))
    }

    @Test
    fun `cancelling one page subscription leaves the shared request queued for the other`() = runBlocking {
        val page = ReaderPage(index = 0, imageUrl = "https://example.invalid/shared")
        val chapter = loadedChapter(page)
        val source = mockk<HttpSource>(relaxed = true)
        val cache = mockk<ChapterCache>(relaxed = true)
        every { cache.isImageInCache(page.imageUrl!!) } returns true
        val loader = loaderFor(chapter, source, cache)
        loader.onReaderBackground()

        // Both subscriptions reach their cancellation wait while the queue is paused.
        val first = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { loader.loadPage(page) }
        val second = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { loader.loadPage(page) }
        try {
            first.cancelAndJoin()
            loader.onReaderForeground()

            withTimeout(5_000) { page.statusFlow.first { it == Page.State.Ready } }
        } finally {
            second.cancelAndJoin()
            loader.recycle()
        }
    }

    @Test
    fun `a cache write finishing after background cancellation requeues the page`() = runBlocking {
        val imageUrl = "https://example.invalid/background"
        val page = ReaderPage(index = 0, imageUrl = imageUrl)
        val chapter = loadedChapter(page)
        val writeStarted = CompletableDeferred<Unit>()
        val releaseWrite = CountDownLatch(1)
        val committed = AtomicBoolean(false)
        val source = mockk<HttpSource>(relaxed = true)
        val response = mockk<Response>(relaxed = true)
        val cache = mockk<ChapterCache>(relaxed = true)
        coEvery { source.getImage(page) } returns response
        every { cache.isImageInCache(imageUrl) } answers { committed.get() }
        every { cache.putImageToCache(imageUrl, response, false) } answers {
            writeStarted.complete(Unit)
            check(releaseWrite.await(5, TimeUnit.SECONDS))
            committed.set(true)
        }
        val loader = loaderFor(chapter, source, cache)

        try {
            loader.boostPage(page)
            withTimeout(5_000) { writeStarted.await() }
            loader.onReaderBackground()
            releaseWrite.countDown()

            val state = withTimeout(5_000) {
                page.statusFlow.first { it == Page.State.Queue || it == Page.State.Ready }
            }
            assertSame(Page.State.Queue, state)
            assertNull(page.stream)

            loader.onReaderForeground()
            withTimeout(5_000) { page.statusFlow.first { it == Page.State.Ready } }
            coVerify(exactly = 1) { source.getImage(page) }
        } finally {
            releaseWrite.countDown()
            loader.recycle()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `forced retry with a busy image editor fails and closes the unused response`(@TempDir cacheDir: File) {
        val imageUrl = "https://example.invalid/contention"
        val page = ReaderPage(index = 0, imageUrl = imageUrl).apply { status = Page.State.Ready }
        val chapter = loadedChapter(page)
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val source = mockk<HttpSource>(relaxed = true)
        val freshBody = mockk<ResponseBody>(relaxed = true)
        coEvery { source.getImage(page) } returns imageResponse(imageUrl, freshBody)

        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val cache = ChapterCache(context, Json, ReaderPreferences(FakePreferenceStore()))
            val diskCacheField = ChapterCache::class.java.getDeclaredField("diskCache").apply { isAccessible = true }
            (diskCacheField.get(cache) as DiskLruCache).use { diskCache ->
                cache.putImageToCache(imageUrl, imageResponse(imageUrl, "old image".toResponseBody()))
                val editor = checkNotNull(diskCache.edit(DiskUtil.hashKeyForDisk(imageUrl)))
                val loader = loaderFor(chapter, source, cache)
                try {
                    runBlocking {
                        loader.retryPage(page)
                        val state = withTimeout(5_000) {
                            page.statusFlow.first { it is Page.State.Error || it == Page.State.Ready }
                        }
                        assertTrue((state as? Page.State.Error)?.error is IOException)
                    }
                    assertEquals("old image", cache.getImageFile(imageUrl).readText())
                    verify(exactly = 1) { freshBody.close() }
                } finally {
                    chapter.state = ReaderChapter.State.Wait
                    loader.recycle()
                    editor.abort()
                }
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `recycle saves the resolved source URL even during a data saver fetch`() = runBlocking {
        val imageUrl = "https://example.invalid/resolved.jpg"
        val page = ReaderPage(index = 0, url = "https://example.invalid/page")
        val chapter = loadedChapter(page)
        val source = mockk<HttpSource>(relaxed = true)
        val downloadStarted = CompletableDeferred<String?>()
        coEvery { source.getImageUrl(page) } returns imageUrl
        coEvery { source.getImage(page) } coAnswers {
            downloadStarted.complete(page.imageUrl)
            awaitCancellation()
        }
        val cache = mockk<ChapterCache>(relaxed = true)
        val savedPages = slot<List<Page>>()
        val sourcePreferences = SourcePreferences(FakePreferenceStore()).apply {
            dataSaver.set(SourcePreferences.DataSaver.WSRV_NL)
        }
        val loader = loaderFor(chapter, source, cache, sourcePreferences)

        try {
            loader.boostPage(page)
            val requestedUrl = withTimeout(5_000) { downloadStarted.await() }
            assertTrue(requestedUrl.orEmpty().startsWith("https://wsrv.nl/"))
            loader.recycle()
            loader.recycle()

            verify(exactly = 1) { cache.savePageListOnRecycle(any(), capture(savedPages)) }
            val savedPage = savedPages.captured.single()
            assertEquals(Page::class, savedPage::class)
            assertEquals(page.url, savedPage.url)
            assertEquals(imageUrl, savedPage.imageUrl)
        } finally {
            loader.recycle()
        }
    }

    private fun loadedChapter(vararg pages: ReaderPage): ReaderChapter {
        val chapter = ReaderChapter(Chapter.create().copy(id = 913L, mangaId = 914L))
        pages.forEach { it.chapter = chapter }
        chapter.state = ReaderChapter.State.Loaded(pages.toList())
        return chapter
    }

    private fun loaderFor(
        chapter: ReaderChapter,
        source: HttpSource,
        cache: ChapterCache,
        sourcePreferences: SourcePreferences = SourcePreferences(FakePreferenceStore()),
    ) = HttpPageLoader(
        chapter = chapter,
        source = source,
        chapterCache = cache,
        readerPreferences = ReaderPreferences(FakePreferenceStore()),
        sourcePreferences = sourcePreferences,
    )

    private fun imageResponse(url: String, body: ResponseBody): Response = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(body)
        .build()

    private fun failureFor(sourceId: Long) = SourceRuntimeFailure(
        sourceId = sourceId,
        sourceName = "Synthetic source $sourceId",
        sourceLang = "en",
        operation = SourceRuntimeOperation.Image,
        kind = SourceRuntimeFailureKind.Network,
        throwable = IllegalStateException("synthetic failure"),
    )
}

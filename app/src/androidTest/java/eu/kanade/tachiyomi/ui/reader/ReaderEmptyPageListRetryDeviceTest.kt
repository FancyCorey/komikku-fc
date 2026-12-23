package eu.kanade.tachiyomi.ui.reader

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.jakewharton.disklrucache.DiskLruCache
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.database.models.ChapterImpl
import eu.kanade.tachiyomi.data.database.models.toDomainChapter
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.loader.HttpPageLoader
import eu.kanade.tachiyomi.ui.reader.loader.PageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * KMK 0.9.6, on a disposable emulator with an in-process synthetic source (no network, no account): an empty page
 * list from a source that is briefly offline is never cached, so Retry after reconnecting asks the source again; and
 * a preload that finishes after Back cancelled a newer load of the same chapter never leaves pages without a loader.
 * Uses the app's real chapter cache, chapter loader and page loader, on the real IO dispatcher.
 */
class ReaderEmptyPageListRetryDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun guard() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolatedReader") == "true")
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(context.packageName == "app.komikku.dev")
        val name = android.provider.Settings.Global.getString(context.contentResolver, "device_name")
        assumeTrue(name == "KFC-Reader-Disposable")
    }

    /** Answers with no pages while "offline", then with three; [gate] can hold a request open. */
    private class SyntheticPagesSource : HttpSource() {
        override val name = "KMK synthetic pages"
        override val lang = "en"
        override val baseUrl = "https://synthetic.invalid"
        override val supportsLatest = false
        override val id = 910_000_000_000_000_901L

        @Volatile var online = false

        @Volatile var gate: CompletableDeferred<Unit>? = null
        val calls = java.util.concurrent.atomic.AtomicInteger()

        override suspend fun getPageList(chapter: SChapter): List<Page> {
            calls.incrementAndGet()
            gate?.await()
            return if (online) (0 until 3).map { Page(it, "/p/$it", "$baseUrl/p/$it.png") } else emptyList()
        }

        override fun popularMangaRequest(page: Int) = throw UnsupportedOperationException()
        override fun popularMangaParse(response: okhttp3.Response) = throw UnsupportedOperationException()
        override fun searchMangaRequest(page: Int, query: String, filters: eu.kanade.tachiyomi.source.model.FilterList) =
            throw UnsupportedOperationException()
        override fun searchMangaParse(response: okhttp3.Response) = throw UnsupportedOperationException()
        override fun latestUpdatesRequest(page: Int) = throw UnsupportedOperationException()
        override fun latestUpdatesParse(response: okhttp3.Response) = throw UnsupportedOperationException()
        override fun mangaDetailsParse(response: okhttp3.Response) = throw UnsupportedOperationException()
        override fun chapterListParse(response: okhttp3.Response) = throw UnsupportedOperationException()
        override fun pageListParse(response: okhttp3.Response) = throw UnsupportedOperationException()
        override fun imageUrlParse(response: okhttp3.Response) = throw UnsupportedOperationException()
    }

    private val source = SyntheticPagesSource()
    private val cache: ChapterCache = Injekt.get()
    private val run = System.currentTimeMillis()

    private fun chapter(n: Int) = ReaderChapter(
        ChapterImpl().apply {
            id = run * 10 + n
            manga_id = MANGA_ID
            url = "/kmk-synthetic/$run/chapter-$n"
            name = "Synthetic chapter $n"
            chapter_number = n.toFloat()
        },
    )

    private fun loader(factory: (ReaderChapter) -> PageLoader = { HttpPageLoader(it, source) }) = ChapterLoader(
        context = context,
        downloadManager = Injekt.get(),
        downloadProvider = Injekt.get(),
        manga = Manga.create().copy(id = MANGA_ID, source = source.id, ogTitle = "KMK synthetic manga"),
        source = source,
        sourceManager = Injekt.get(),
        readerPrefs = Injekt.get<ReaderPreferences>(),
        mergedReferences = emptyList(),
        mergedManga = null,
        pageLoaderFactory = factory,
    )

    private fun cached(chapter: ReaderChapter): Int? =
        runCatching { cache.getPageListFromCache(chapter.chapter.toDomainChapter()!!).size }.getOrNull()

    @Test
    fun anEmptyPageListIsNotCachedSoRetryAfterReconnectingAsksTheSourceAgain() {
        val chapter = chapter(1)
        val route = loader()

        // Offline: the source answers with no pages. The reader shows an error and caches nothing.
        val first = runBlocking { runCatching { route.loadChapter(chapter) } }
        assertTrue("Expected an empty-page error", first.isFailure)
        assertTrue(chapter.state is ReaderChapter.State.Error)
        assertNull("Empty page list was cached", cached(chapter))

        // Reconnected: Retry reaches the source again and gets the pages.
        source.online = true
        runBlocking { route.loadChapter(chapter) }
        assertEquals(3, (chapter.state as ReaderChapter.State.Loaded).pages.size)
        assertEquals(2, source.calls.get())
        assertEquals(3, cached(chapter))
        chapter.pageLoader?.recycle()
    }

    @Test
    fun anEmptyListLeftInTheCacheByAnOlderVersionIsTreatedAsAMiss() {
        val chapter = chapter(2)
        writeRawCacheEntry(chapter, "[]")
        source.online = true

        runBlocking { loader().loadChapter(chapter) }

        assertEquals(1, source.calls.get())
        assertEquals(3, (chapter.state as ReaderChapter.State.Loaded).pages.size)
        assertEquals(3, cached(chapter))
        chapter.pageLoader?.recycle()
    }

    @Test
    fun aPreloadFinishingAfterBackCancelledTheToolbarLoadLeavesTheChapterWaiting() {
        val chapter = chapter(3)
        source.online = true
        val preloadGate = CompletableDeferred<Unit>()
        val loaders = mutableListOf<PageLoader>()
        val route = loader { HttpPageLoader(it, source).also(loaders::add) }

        runBlocking {
            // The viewer's preload is held open by a slow source.
            source.gate = preloadGate
            val preload = async(Dispatchers.Default) { runCatching { route.loadChapter(chapter) } }
            withTimeout(10_000) { while (source.calls.get() < 1) delay(10) }
            // The toolbar opens the same chapter; Back cancels it while the source still answers slowly.
            val toolbar = async(Dispatchers.Default) { runCatching { route.loadChapter(chapter) } }
            withTimeout(10_000) { while (source.calls.get() < 2) delay(10) }
            toolbar.cancelAndJoin()
            // The source answers; the preload's pages arrive after the newer load was cancelled.
            preloadGate.complete(Unit)
            preload.await()
        }

        assertSame(ReaderChapter.State.Wait, chapter.state)
        assertNull(chapter.pageLoader)
        assertEquals(2, loaders.size)
        assertTrue("Both loaders recycled", loaders.all { it.isRecycled })
        source.gate = null
    }

    /** Writes a page-list entry directly, as an older version could have stored it. */
    private fun writeRawCacheEntry(chapter: ReaderChapter, json: String) {
        val field = ChapterCache::class.java.getDeclaredField("diskCache").apply { isAccessible = true }
        val disk = field.get(cache) as DiskLruCache
        val key = DiskUtil.hashKeyForDisk("${chapter.chapter.manga_id}${chapter.chapter.url}")
        val editor = checkNotNull(disk.edit(key))
        editor.set(0, json)
        editor.commit()
        disk.flush()
    }

    private companion object {
        const val MANGA_ID = 910_000_000_000_901L
    }
}

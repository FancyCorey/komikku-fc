package eu.kanade.tachiyomi.data.download

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import android.net.Uri
import android.text.TextUtils
import android.util.DisplayMetrics
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.hippo.unifile.UniFile
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.chapter.model.applyFilters
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.loader.DownloadPageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import exh.ocr.OcrDownloadPageProvider
import exh.ocr.OcrErrorKey
import exh.ocr.OcrIndexRepository
import exh.ocr.OcrMatchType
import exh.ocr.OcrPageFingerprint
import exh.ocr.OcrReaderTarget
import exh.ocr.OcrResultPageValidator
import exh.ocr.OcrSearchResult
import exh.ocr.OcrSearchScreenModel
import exh.source.MERGED_SOURCE_ID
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import nl.adaptivity.xmlutil.serialization.XML
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StorageManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class SharedSourceDownloadTest {
    @TempDir
    lateinit var downloads: File
    private lateinit var previousInjekt: InjektScope
    private val uris = ConcurrentHashMap<File, Uri>()
    private val files = ConcurrentHashMap<Uri, File>()
    private val alpha = FixtureSource(ALPHA)
    private val beta = FixtureSource(BETA)
    private val titleDatabases = mutableListOf<TitleDatabase>()
    private val xml = XML { defaultToGenericParser = true }

    @BeforeEach
    fun setup() {
        previousInjekt = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply {
            addSingleton<Json>(Json)
            addSingleton(xml)
            addSingleton(DownloadPreferences(FakePreferenceStore()))
            addSingleton(BasePreferences(mockk<Context>(relaxed = true), FakePreferenceStore()))
        }
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkStatic(TextUtils::class, Uri::class, UniFile::class, Resources::class)
        every { Uri.fromFile(any()) } answers {
            val file = firstArg<File>()
            uris.computeIfAbsent(file) {
                mockk<Uri>().also { uri ->
                    every { uri.scheme } returns "file"
                    every { uri.toString() } returns file.toURI().toString()
                    files[uri] = file
                }
            }
        }
        every { UniFile.fromUri(any(), any()) } answers { files[secondArg<Uri>()]?.let(UniFile::fromFile) }
        every { Resources.getSystem() } returns mockk {
            every { displayMetrics } returns mockk<DisplayMetrics>()
        }
        // The host exercises selection and stream opening, without loading Android's image decoder.
        mockkObject(ImageUtil)
        every { ImageUtil.isImage(any(), any()) } answers { firstArg<String?>()?.endsWith(".png") == true }
        every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }
    }

    @AfterEach
    fun teardown() {
        titleDatabases.forEach { it.driver.close() }
        unmockkObject(ImageUtil)
        unmockkStatic(TextUtils::class, Uri::class, UniFile::class, Resources::class)
        Dispatchers.resetMain()
        Injekt = previousInjekt
    }

    @Test
    fun `worker readiness waits for pending attempts and returns immediately on refusal`() = runTest {
        val fixture = Fixture(listOf(alpha), emptyList(), cacheScope = backgroundScope)
        val provider = fixture.provider

        val pending = async(start = CoroutineStart.UNDISPATCHED) { provider.awaitSourceFolderRegistration() }
        advanceTimeBy(1_000)
        assertFalse(pending.isCompleted)
        fixture.registerFolders(listOf(alpha))
        assertSame(provider.currentSourceFolderRegistration, pending.await())
        assertNotNull(provider.currentSourceFolderRegistration)

        val attempt = provider.beginSourceRegistration()
        val refused = async(start = CoroutineStart.UNDISPATCHED) { provider.awaitSourceFolderRegistration() }
        assertFalse(refused.isCompleted)
        assertFalse(provider.recordSourceFolders(listOf(alpha), null, attempt))
        runCurrent()
        assertTrue(refused.isCompleted)
        assertNull(refused.await())
        assertNull(provider.awaitSourceFolderRegistration())

        val retryAttempt = provider.beginSourceRegistration()
        val cancelled = async(start = CoroutineStart.UNDISPATCHED) { provider.awaitSourceFolderRegistration() }
        cancelled.cancelAndJoin()
        val retried = async(start = CoroutineStart.UNDISPATCHED) { provider.awaitSourceFolderRegistration() }
        provider.refuseSourceRegistration(attempt)
        assertFalse(retried.isCompleted)
        assertTrue(provider.recordSourceFolders(listOf(alpha), emptyList(), retryAttempt))
        assertSame(provider.currentSourceFolderRegistration, retried.await())
        assertNotNull(provider.currentSourceFolderRegistration)

        provider.beginSourceRegistration()
        val stalled = async(start = CoroutineStart.UNDISPATCHED) { provider.awaitSourceFolderRegistration() }
        advanceTimeBy(30_000)
        runCurrent()
        assertTrue(stalled.isCompleted)
        assertNull(stalled.await())
    }

    @Test
    fun `cleanup requires the stored series and exact chapter URL even for a unique legacy name`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val chapter = chapter(manga, 1)
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val provider = fixture.provider
        val title = downloads.resolve(provider.getSourceDirName(alpha)).resolve(manga.ogTitle)
        title.mkdirs()
        val root = requireNotNull(fixture.chapterStatusRoot)
        val sourceDir = requireNotNull(root.findFile(provider.getSourceDirName(alpha)))
        val folder = requireNotNull(sourceDir.findFile(manga.ogTitle))
        suspend fun matches(web: String?, series: String?): Boolean {
            val file = writeCbz(title, chapter, "page", web, series)
            val child = requireNotNull(folder.listFiles()).single { it.name == file.name }
            assertEquals(folder.uri, child.parentFile?.uri)
            return provider.matchesCleanupChapter(child, folder, alpha, chapter)
        }
        assertFalse(matches(null, null))
        assertFalse(matches(sourceUrl(chapter) + "-old", manga.ogTitle))
        assertFalse(matches(sourceUrl(chapter), "Other title"))
        assertTrue(matches(sourceUrl(chapter), manga.ogTitle))
        fixture.register()
        val claims = requireNotNull(provider.chapterStatusLookup())
        assertTrue(claims.ownsCleanupFolder(folder, manga))
        assertFalse(claims.ownsCleanupFolder(folder, manga.copy(url = "/different")))
        provider.beginSourceRegistration()
        assertFalse(claims.ownsCleanupFolder(folder, manga))
    }

    @Test
    fun `a removal after reading needs the chapter's URL hash or its own ComicInfo address`() = runTest {
        val manga = row(11, alpha, "/replaced", "Replaced title")
        // A replacement of a deleted chapter with the same display name and another address.
        val replacement = chapter(manga, 1)
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val provider = fixture.provider
        val title = downloads.resolve(provider.getSourceDirName(alpha)).resolve(manga.ogTitle).apply { mkdirs() }
        suspend fun proves(file: File) =
            provider.provesQueuedChapter(requireNotNull(UniFile.fromFile(file)), alpha, replacement)
        fun comicInfo(folder: File, web: String) = folder.resolve("ComicInfo.xml")
            .writeText("<ComicInfo><Series>${manga.ogTitle}</Series><Web>$web</Web></ComicInfo>")

        // The deleted chapter's file under the name without the hash.
        val orphan = title.resolve(replacement.name).apply { mkdirs() }
        orphan.resolve("001.png").writeText("old page")
        assertFalse(proves(orphan))
        orphan.resolve("ComicInfo.xml").writeText("<ComicInfo><Web>")
        assertFalse(proves(orphan))
        comicInfo(orphan, sourceUrl(replacement) + "-deleted")
        assertFalse(proves(orphan))
        assertFalse(proves(writeCbz(title.resolve("archived-orphan"), replacement, "old page", null, null)))

        // The replacement's own download under that name, as with the URL hash turned off.
        comicInfo(orphan, sourceUrl(replacement))
        assertTrue(proves(orphan))
        assertTrue(proves(writeCbz(title.resolve("archived"), replacement, "page", sourceUrl(replacement), manga.ogTitle)))
        // Named with its URL hash: its own, even without metadata.
        val hashed = title.resolve(
            provider.getChapterDirName(replacement.name, replacement.scanlator, replacement.url, includeChapterUrlHash = true),
        ).apply { mkdirs() }
        hashed.resolve("001.png").writeText("page")
        assertTrue(proves(hashed))
        comicInfo(hashed, sourceUrl(replacement))
        assertTrue(proves(hashed))
        // A name that only looks hashed: another chapter's display name that happens to end the same way.
        comicInfo(hashed, sourceUrl(replacement) + "-other")
        assertFalse(proves(hashed))
    }

    @Test
    fun `cleanup skips provider lookups for unclaimed manga`() = runTest {
        val manga = row(10, alpha, "/never-downloaded", "Never downloaded")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        fixture.register()
        val root = fixture.countedRoot(downloads)
        assertTrue(fixture.provider.findMangaDirs(manga, alpha).none())
        io.mockk.verify(exactly = 0) { root.file.findFile(any()) }
    }

    @Test
    fun `missing registration ends renewal and retries once a valid registration arrives`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val chapter = chapter(manga, 1)
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val sourceDir = fixture.provider.getSourceDirName(alpha)
        writeCbz(downloads.resolve(sourceDir).resolve(manga.ogTitle), chapter, "ordinary page", null, null)
        val index = fixture.context.cacheDir.resolve("dl_index_cache_v3")
        val root = fixture.countedRoot(downloads)

        fixture.registerFolders(listOf(alpha))
        fixture.cache.invalidateCache()
        runCurrent()
        assertTrue(fixture.cache.isChapterDownloaded(chapter.name, null, chapter.url, manga.ogTitle, manga.source, manga.id, false))
        advanceTimeBy(1000)
        runCurrent()
        val previous = index.readBytes()
        assertEquals(1, root.scans)

        fixture.provider.beginSourceRegistration()
        fixture.cache.invalidateCache()
        runCurrent()
        assertFalse(fixture.cache.isChapterDownloaded(chapter.name, null, chapter.url, manga.ogTitle, manga.source, manga.id, false))
        // A second renewal request can finish while registration is still missing.
        fixture.provider.beginSourceRegistration()
        fixture.cache.invalidateCache()
        runCurrent()
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(1, root.scans)
        assertTrue(previous.contentEquals(index.readBytes()))

        fixture.registerFolders(listOf(alpha))
        runCurrent()
        assertEquals(2, root.scans)
        assertEquals(1, fixture.cache.getDownloadCount(manga))
        assertTrue(fixture.cache.isChapterDownloaded(chapter.name, null, chapter.url, manga.ogTitle, manga.source, manga.id, false))
        // A successful registration with no requested renewal does not rescan.
        fixture.provider.beginSourceRegistration()
        fixture.registerFolders(listOf(alpha))
        runCurrent()
        assertEquals(2, root.scans)
    }

    @Test
    fun `a missing index is built once even when it is only renewed by hand`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        Injekt.get<DownloadPreferences>().downloadCacheRenewInterval.set(-1)
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        writeCbz(downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle), chapter(manga, 1), "page", null, null)
        val root = fixture.countedRoot(downloads)
        runCurrent()
        assertEquals(0, root.scans)

        fixture.registerFolders(listOf(alpha))
        runCurrent()
        assertEquals(1, fixture.cache.getDownloadCount(manga))
        fixture.cache.awaitListed()
        runCurrent()
        assertEquals(1, root.scans)
    }

    @Test
    fun `waiting for the list only returns once the downloads were looked at`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        writeCbz(downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle), chapter(manga, 1), "page", null, null)
        fixture.registerFolders(listOf(alpha))
        fixture.cache.awaitListed()
        assertEquals(1, fixture.cache.getDownloadCount(manga))
    }

    @Test
    fun `a scan crossing a registration gap is discarded and the current root and mapping are indexed`() = runTest {
        val other = FixtureSource(BETA, name = "Other fixture source")
        val first = row(10, alpha, "/ordinary", "Ordinary title")
        val second = row(20, other, "/other", "Other title")
        val fixture = Fixture(listOf(alpha, other), listOf(first, second), cacheScope = backgroundScope)
        val firstFolder = fixture.provider.getSourceDirName(alpha)
        val secondFolder = fixture.provider.getSourceDirName(other)
        writeCbz(downloads.resolve(firstFolder).resolve(first.ogTitle), chapter(first, 1), "ordinary page", null, null)
        writeCbz(downloads.resolve(secondFolder).resolve(second.ogTitle), chapter(second, 1), "other page", null, null)
        val index = fixture.context.cacheDir.resolve("dl_index_cache_v3")
        val root = fixture.countedRoot(downloads)

        fixture.registerFolders(listOf(alpha))
        root.beforeScan = { fixture.provider.beginSourceRegistration() }
        fixture.cache.invalidateCache()
        runCurrent()
        assertEquals(1, root.scans)
        assertFalse(index.exists())
        fixture.registerFolders(listOf(alpha))
        runCurrent()
        assertEquals(2, root.scans)
        assertEquals(1, fixture.cache.getDownloadCount(first))
        advanceTimeBy(1000)
        runCurrent()
        val previous = index.readBytes()

        root.beforeScan = { fixture.provider.beginSourceRegistration() }
        fixture.cache.invalidateCache()
        runCurrent()
        assertEquals(3, root.scans)
        fixture.registerFolders(listOf(other))
        runCurrent()
        assertEquals(4, root.scans)
        assertEquals(1, fixture.cache.getDownloadCount(second))
        assertEquals(0, fixture.cache.getDownloadCount(first))

        // Switch roots after publication but before the writer's debounce expires.
        // The storage-change event has deliberately not been delivered yet.
        val alternate = downloads.resolve("alternate-root").apply { mkdirs() }
        val alternateRoot = fixture.countedRoot(alternate)
        advanceTimeBy(1000)
        runCurrent()
        assertTrue(previous.contentEquals(index.readBytes()))
        assertEquals(listOf(index), index.parentFile!!.listFiles()!!.toList())

        val finalDirectory = downloads.resolve("last-root").apply { mkdirs() }
        lateinit var finalRoot: CountedRoot
        alternateRoot.beforeScan = { finalRoot = fixture.countedRoot(finalDirectory) }
        fixture.provider.beginSourceRegistration()
        fixture.registerFolders(emptyList())
        fixture.cache.invalidateCache()
        runCurrent()
        assertEquals(1, alternateRoot.scans)
        assertEquals(1, finalRoot.scans)
        assertEquals(0, fixture.cache.getTotalDownloadCount())
        advanceTimeBy(1000)
        runCurrent()
        assertFalse(previous.contentEquals(index.readBytes()))
        assertEquals(listOf(index), index.parentFile!!.listFiles()!!.toList())
    }

    @Test
    fun `an unavailable root preserves the index and a readable empty root replaces it on retry`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val chapter = chapter(manga, 1)
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val folder = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle)
        writeCbz(folder, chapter, "ordinary page", null, null)
        val root = fixture.countedRoot(downloads)
        val index = fixture.context.cacheDir.resolve("dl_index_cache_v3")
        fixture.registerFolders(listOf(alpha))
        fixture.cache.getTotalDownloadCount()
        runCurrent()
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(1, root.scans)
        val previous = index.readBytes()

        fixture.setDownloadsRoot(null)
        fixture.cache.invalidateCache()
        runCurrent()
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(1, fixture.cache.getDownloadCount(manga))
        runCurrent()
        assertEquals(1, root.scans)
        assertTrue(previous.contentEquals(index.readBytes()))

        val readableEmpty = fixture.countedRoot(downloads.resolve("empty-root").apply { mkdirs() })
        // An ordinary lookup retries immediately, without another invalidate or a clock advance.
        fixture.cache.getTotalDownloadCount()
        runCurrent()
        assertEquals(1, readableEmpty.scans)
        assertEquals(0, fixture.cache.getDownloadCount(manga))
        advanceTimeBy(1000)
        runCurrent()
        assertFalse(previous.contentEquals(index.readBytes()))
    }

    @Test
    fun `a changed completed registration refreshes a fresh index and cold cache loads the winner`() = runTest {
        val other = FixtureSource(BETA, name = "Other fixture source")
        val first = row(10, alpha, "/ordinary", "Ordinary title")
        val second = row(20, other, "/other", "Other title")
        val firstChapter = chapter(first, 1)
        val secondChapter = chapter(second, 1)
        val fixture = Fixture(listOf(alpha, other), listOf(first, second), cacheScope = backgroundScope)
        val firstDir = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(first.ogTitle)
        val secondDir = downloads.resolve(fixture.provider.getSourceDirName(other)).resolve(second.ogTitle)
        writeCbz(firstDir, firstChapter, "ordinary page", null, null)
        writeCbz(secondDir, secondChapter, "other page", null, null)
        val root = fixture.countedRoot(downloads)
        fixture.registerFolders(listOf(alpha))
        fixture.cache.getTotalDownloadCount()
        runCurrent()
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(1, root.scans)
        assertEquals(1, fixture.cache.getDownloadCount(first))

        fixture.provider.beginSourceRegistration()
        fixture.registerFolders(listOf(alpha))
        runCurrent()
        assertEquals(1, root.scans)

        fixture.provider.beginSourceRegistration()
        fixture.registerFolders(listOf(other))
        // This mutation still addresses the old RAM index while the registration observer is queued.
        val oldChapterFolder = requireNotNull(UniFile.fromFile(firstDir))
        fixture.cache.addChapter("old-index-only", oldChapterFolder, first)
        runCurrent()
        assertEquals(2, root.scans)
        // A completion from the departed source also cannot reinsert it into the proven replacement.
        fixture.cache.addChapter(firstChapter.name, oldChapterFolder, first)
        assertEquals(0, fixture.cache.getDownloadCount(first))
        assertEquals(1, fixture.cache.getDownloadCount(second))
        advanceTimeBy(1000)
        runCurrent()

        makeSavedListReadable()
        val coldCache = fixture.newCache(backgroundScope)
        runCurrent()
        assertEquals(0, coldCache.getDownloadCount(first))
        assertTrue(
            coldCache.isChapterDownloaded(
                secondChapter.name,
                null,
                secondChapter.url,
                second.ogTitle,
                second.source,
                second.id,
                false,
            ),
        )
        runCurrent()
        assertEquals(2, root.scans)
    }

    @Test
    fun `chapters added while the app was closed appear soon after it opens, without reindexing`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val folder = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle)
        writeCbz(folder, chapter(manga, 1), "page", null, null)
        val root = fixture.countedRoot(downloads)
        saveList(fixture)
        assertEquals(1, root.scans)

        writeCbz(folder, chapter(manga, 2), "page", null, null)
        val reopened = fixture.newCache(backgroundScope)
        runCurrent()
        // The saved list is there straight away.
        assertEquals(1, reopened.getDownloadCount(manga))
        assertEquals(1, root.scans)

        advanceTimeBy(6_000)
        runCurrent()
        assertEquals(2, reopened.getDownloadCount(manga))
        assertEquals(2, root.scans)

        // Once per launch.
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(2, root.scans)
    }

    @Test
    fun `a check asked for right after opening is not repeated`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        writeCbz(downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle), chapter(manga, 1), "page", null, null)
        val root = fixture.countedRoot(downloads)
        saveList(fixture)

        val reopened = fixture.newCache(backgroundScope)
        runCurrent()
        reopened.invalidateCache()
        runCurrent()
        assertEquals(2, root.scans)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(2, root.scans)
    }

    @Test
    fun `with manual checks the saved list is kept as it is, and only a missing one is built`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        Injekt.get<DownloadPreferences>().downloadCacheRenewInterval.set(-1)
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val folder = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle)
        writeCbz(folder, chapter(manga, 1), "page", null, null)
        val root = fixture.countedRoot(downloads)
        runCurrent()
        assertEquals(0, root.scans)

        // Android may have cleared the saved list.
        fixture.registerFolders(listOf(alpha))
        runCurrent()
        assertEquals(1, fixture.cache.getDownloadCount(manga))
        assertEquals(1, root.scans)
        advanceTimeBy(1000)
        runCurrent()

        makeSavedListReadable()
        writeCbz(folder, chapter(manga, 2), "page", null, null)
        val reopened = fixture.newCache(backgroundScope)
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, reopened.getDownloadCount(manga))
        assertEquals(1, root.scans)
    }

    @Test
    fun `reindexing finds downloads of manga added after the app started, as when a backup is restored`() = runTest {
        val manga = row(10, alpha, "/restored", "Restored title")
        val sameTitle = row(11, alpha, "/one", "Same title")
        val rows = mutableListOf<Manga>()
        val fixture = Fixture(listOf(alpha), rows, cacheScope = backgroundScope)
        val source = downloads.resolve(fixture.provider.getSourceDirName(alpha))
        writeCbz(source.resolve(manga.ogTitle), chapter(manga, 1), "page", null, null)
        writeCbz(source.resolve(sameTitle.ogTitle), chapter(sameTitle, 1), "page", null, null)
        fixture.registerFolders(listOf(alpha))
        fixture.cache.invalidateCache()
        runCurrent()

        rows += listOf(manga, sameTitle, row(12, alpha, "/two", "Same title"))
        fixture.cache.invalidateCache()
        runCurrent()
        val details = DownloadProvider.DetailDownloads(manga, listOf(chapter(manga, 1), chapter(manga, 2)))
        assertEquals(setOf(chapter(manga, 1).id), fixture.cache.downloadedChapterIds(details, emptySet()))
        assertEquals(1, fixture.cache.getDownloadCount(manga))
        // A folder two manga could own still belongs to neither.
        assertEquals(0, fixture.cache.getDownloadCount(sameTitle))
    }

    @Test
    fun `opening or refreshing a manga looks at its own folder only`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val other = row(11, alpha, "/other", "Other title")
        val fixture = Fixture(listOf(alpha), listOf(manga, other), cacheScope = backgroundScope)
        val source = downloads.resolve(fixture.provider.getSourceDirName(alpha))
        val first = writeCbz(source.resolve(manga.ogTitle), chapter(manga, 1), "page", null, null)
        writeCbz(source.resolve(other.ogTitle), chapter(other, 1), "page", null, null)
        val root = fixture.countedRoot(downloads)
        fixture.registerFolders(listOf(alpha))
        fixture.cache.invalidateCache()
        runCurrent()
        assertEquals(1, fixture.cache.getDownloadCount(manga))

        assertTrue(first.delete())
        writeCbz(source.resolve(manga.ogTitle), chapter(manga, 2), "page", null, null)
        writeCbz(source.resolve(manga.ogTitle), chapter(manga, 3), "page", null, null)
        writeCbz(source.resolve(other.ogTitle), chapter(other, 2), "page", null, null)
        fixture.cache.recheckManga(manga, byHand = false)
        assertEquals(2, fixture.cache.getDownloadCount(manga))
        val details = DownloadProvider.DetailDownloads(manga, (1..3).map { chapter(manga, it) })
        assertEquals(setOf(chapter(manga, 2).id, chapter(manga, 3).id), fixture.cache.downloadedChapterIds(details, emptySet()))
        // The other manga waits for its own turn, and the whole folder wasn't listed again.
        assertEquals(1, fixture.cache.getDownloadCount(other))
        assertEquals(1, root.scans)

        // The folder itself went away.
        assertTrue(source.resolve(manga.ogTitle).deleteRecursively())
        fixture.cache.recheckManga(manga, byHand = false)
        assertEquals(0, fixture.cache.getDownloadCount(manga))
    }

    @Test
    fun `with manual checks only a refresh by hand looks at the manga's folder`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        Injekt.get<DownloadPreferences>().downloadCacheRenewInterval.set(-1)
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val folder = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle)
        writeCbz(folder, chapter(manga, 1), "page", null, null)
        fixture.registerFolders(listOf(alpha))
        runCurrent()

        writeCbz(folder, chapter(manga, 2), "page", null, null)
        fixture.cache.recheckManga(manga, byHand = false)
        assertEquals(1, fixture.cache.getDownloadCount(manga))
        fixture.cache.recheckManga(manga, byHand = true)
        assertEquals(2, fixture.cache.getDownloadCount(manga))
    }

    @Test
    fun `opening a restored manga finds its downloads without a full listing`() = runTest {
        val manga = row(10, alpha, "/restored", "Restored title")
        val rows = mutableListOf<Manga>()
        val fixture = Fixture(listOf(alpha), rows, cacheScope = backgroundScope)
        writeCbz(downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle), chapter(manga, 1), "page", null, null)
        val root = fixture.countedRoot(downloads)
        fixture.registerFolders(listOf(alpha))
        fixture.cache.invalidateCache()
        runCurrent()
        rows += manga

        fixture.cache.recheckManga(manga, byHand = false)
        val details = DownloadProvider.DetailDownloads(manga, listOf(chapter(manga, 1)))
        assertEquals(setOf(chapter(manga, 1).id), fixture.cache.downloadedChapterIds(details, emptySet()))
        assertEquals(1, root.scans)
    }

    @Test
    fun `a manga's list is kept while its folder can't be looked up`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        writeCbz(downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle), chapter(manga, 1), "page", null, null)
        val root = fixture.countedRoot(downloads)
        fixture.registerFolders(listOf(alpha))
        fixture.cache.invalidateCache()
        runCurrent()

        fixture.setDownloadsRoot(null)
        fixture.cache.recheckManga(manga, byHand = true)
        fixture.setDownloadsRoot(root.file)
        fixture.provider.beginSourceRegistration()
        fixture.cache.recheckManga(manga, byHand = true)
        fixture.registerFolders(listOf(alpha))
        assertEquals(1, fixture.cache.getDownloadCount(manga))
        assertEquals(1, root.scans)
    }

    @Test
    fun `a chapter downloaded after another source became known is still saved for the next launch`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val folder = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle)
        writeCbz(folder, chapter(manga, 1), "page", null, null)
        saveList(fixture)

        // Opening a manga whose extension isn't installed adds its source to the known ones, for this session.
        every { fixture.sourceManager.getStubSources() } returns listOf(StubSource(99, "en", "Not installed"))
        writeCbz(folder, chapter(manga, 2), "page", null, null)
        fixture.cache.addChapter(chapter(manga, 2).name, requireNotNull(fixture.provider.findMangaDir(manga, alpha)), manga)
        advanceTimeBy(1000)
        runCurrent()

        every { fixture.sourceManager.getStubSources() } returns emptyList()
        makeSavedListReadable()
        val reopened = fixture.newCache(backgroundScope)
        runCurrent()
        assertEquals(2, reopened.getDownloadCount(manga))
    }

    @Test
    fun `refreshing a manga updates its page before there is any list, as after the app's cache was cleared`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val folder = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle)
        writeCbz(folder, chapter(manga, 1), "page", null, null)
        val root = fixture.countedRoot(downloads)
        fixture.registerFolders(listOf(alpha))
        var updates = 0
        backgroundScope.launch { fixture.cache.changes.collect { updates++ } }
        runCurrent()
        val shown = updates

        writeCbz(folder, chapter(manga, 2), "page", null, null)
        fixture.cache.recheckManga(manga, byHand = true)
        runCurrent()
        assertEquals(shown + 1, updates)
        val details = DownloadProvider.DetailDownloads(manga, (1..2).map { chapter(manga, it) })
        assertEquals(setOf(chapter(manga, 1).id, chapter(manga, 2).id), fixture.cache.downloadedChapterIds(details, emptySet()))
        assertEquals(0, root.scans)
    }

    @Test
    fun `counts asked for while the app opens wait for the saved list instead of listing everything`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        writeCbz(downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle), chapter(manga, 1), "page", null, null)
        val root = fixture.countedRoot(downloads)
        saveList(fixture)
        assertEquals(1, root.scans)

        // The library is on screen before the extensions have loaded.
        fixture.provider.beginSourceRegistration()
        val reopened = fixture.newCache(backgroundScope)
        var updates = 0
        backgroundScope.launch { reopened.changes.collect { updates++ } }
        runCurrent()
        assertEquals(0, reopened.getDownloadCount(manga))
        runCurrent()
        val shown = updates

        fixture.registerFolders(listOf(alpha))
        runCurrent()
        assertTrue(updates > shown)
        assertEquals(1, reopened.getDownloadCount(manga))
        assertEquals(1, root.scans)

        // It's still checked once.
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(2, root.scans)
    }

    @Test
    fun `an unreadable saved list is replaced by a new one`() = runTest {
        val manga = row(10, alpha, "/ordinary", "Ordinary title")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        writeCbz(downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle), chapter(manga, 1), "page", null, null)
        val root = fixture.countedRoot(downloads)
        saveList(fixture)
        fixture.provider.beginSourceRegistration()
        fixture.context.cacheDir.resolve("dl_index_cache_v3").writeBytes(byteArrayOf(1, 2, 3))

        val reopened = fixture.newCache(backgroundScope)
        assertEquals(0, reopened.getDownloadCount(manga))
        fixture.registerFolders(listOf(alpha))
        runCurrent()
        assertEquals(1, reopened.getDownloadCount(manga))
        assertEquals(2, root.scans)
    }

    /** Looks at the downloads and saves the list, for the next launch to read. */
    private suspend fun TestScope.saveList(fixture: Fixture) {
        fixture.registerFolders(listOf(alpha))
        fixture.cache.getTotalDownloadCount()
        runCurrent()
        advanceTimeBy(1000)
        runCurrent()
        makeSavedListReadable()
    }

    private fun makeSavedListReadable() {
        Injekt.addSingleton<Application>(mockk())
        uris.values.forEach { uri ->
            val spelling = uri.toString()
            every { Uri.parse(spelling) } returns uri
        }
    }

    @Test
    fun `300 unclaimed chapters do not probe source title or chapter paths`() = runTest {
        val manga = row(10, alpha, "/unclaimed", "Unclaimed")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        fixture.register()
        val root = ChapterStatusTree(downloads).also { fixture.chapterStatusRoot = it.root }
        val details = DownloadProvider.DetailDownloads(manga, (1..300).map { chapter(manga, it) })
        val preferencesBefore = fixture.reopenedPreferences().getAll()

        assertTrue(fixture.cache.downloadedChapterIds(details, emptySet()).isEmpty())

        assertTrue(root.finds.isEmpty())
        assertTrue(root.listings.isEmpty())

        // A display-name match on disk is still unclaimed.
        val ghost = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle)
        writeCbz(ghost, details.chapters.first(), "unclaimed archive", null, null)
        assertTrue(fixture.cache.downloadedChapterIds(details, emptySet()).isEmpty())
        assertTrue(root.finds.isEmpty())
        assertTrue(root.listings.isEmpty())
        assertEquals(preferencesBefore, fixture.reopenedPreferences().getAll())
        coVerify(exactly = 0) { fixture.repository.getMangaBySourceId(any()) }
    }

    @Test
    fun `renamed and merged owners list each owned folder once across a long chapter snapshot`() = runTest {
        val other = FixtureSource(BETA, "Independent")
        val first = row(10, alpha, "/one", "Original title")
        val second = row(20, alpha, "/two", "Second title")
        val third = row(30, other, "/three", "Original title")
        val local = row(40, StubSource(0, "", ""), "/local", "Local title")
        val fixture = Fixture(listOf(alpha, other), listOf(first, second, third), cacheScope = backgroundScope)
        val alphaFolder = downloads.resolve(fixture.provider.getSourceDirName(alpha))
        val otherFolder = downloads.resolve(fixture.provider.getSourceDirName(other))
        val original = alphaFolder.resolve(first.ogTitle)
        val secondFolder = alphaFolder.resolve(second.ogTitle)
        val thirdFolder = otherFolder.resolve(third.ogTitle)
        writeCbz(original, chapter(first, 1), "one", null, null)
        writeCbz(secondFolder, chapter(second, 2), "two", null, null)
        writeCbz(thirdFolder, chapter(third, 3), "three", null, null)
        fixture.register()
        val renamed = first.copy(ogTitle = "New title")
        val merged = first.copy(id = 50, source = MERGED_SOURCE_ID)
        val localChapter = chapter(local, 1)
        // Local has no registered source in this fixture, so resolving it as online would fail.
        val details = DownloadProvider.DetailDownloads(
            merged,
            (1..300).map { chapter(first, it) } + chapter(second, 2) + chapter(third, 3) + localChapter,
            listOf(renamed, second, third, local).associateBy { it.id },
        )
        val root = ChapterStatusTree(downloads).also { fixture.chapterStatusRoot = it.root }

        assertEquals(
            setOf(chapter(first, 1).id, chapter(second, 2).id, chapter(third, 3).id),
            fixture.cache.downloadedChapterIds(details, emptySet()),
        )
        assertEquals(
            mapOf(alphaFolder to 1, otherFolder to 1, original to 1, secondFolder to 1, thirdFolder to 1),
            root.finds.groupingBy { it }.eachCount(),
        )
        assertEquals(listOf(original, secondFolder, thirdFolder), root.listings)

        val queuedOnly = DownloadProvider.DetailDownloads(second, listOf(chapter(second, 2)))
        root.finds.clear()
        root.listings.clear()
        assertTrue(fixture.cache.downloadedChapterIds(queuedOnly, setOf(chapter(second, 2).id)).isEmpty())
        assertTrue(root.finds.isEmpty())
        assertTrue(root.listings.isEmpty())
    }

    @Test
    fun `ordinary index hits avoid directory probes and cannot leak across root or permission changes`() = runTest {
        val manga = row(10, alpha, "/indexed", "Indexed title")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val folder = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle)
        val downloaded = chapter(manga, 1)
        writeCbz(folder, downloaded, "page", null, null)
        fixture.register()
        fixture.cache.invalidateCache()
        runCurrent()
        val details = DownloadProvider.DetailDownloads(manga, listOf(downloaded, chapter(manga, 2)))
        val original = ChapterStatusTree(downloads).also { fixture.chapterStatusRoot = it.root }

        assertEquals(setOf(downloaded.id), fixture.cache.downloadedChapterIds(details, emptySet()))
        assertTrue(original.finds.isEmpty())
        assertTrue(original.listings.isEmpty())

        original.readable = false
        assertTrue(fixture.cache.downloadedChapterIds(details, emptySet()).isEmpty())
        original.readable = true
        fixture.chapterStatusRoot = null
        assertTrue(fixture.cache.downloadedChapterIds(details, emptySet()).isEmpty())

        val replacement = ChapterStatusTree(downloads.resolve("other-root").apply { mkdir() })
        fixture.chapterStatusRoot = replacement.root
        assertTrue(fixture.cache.downloadedChapterIds(details, emptySet()).isEmpty())

        val replacementFolder = downloads.resolve("other-root").resolve(folder.parentFile.name).resolve(folder.name)
        writeCbz(replacementFolder, downloaded, "replacement page", null, null)
        assertEquals(setOf(downloaded.id), fixture.cache.downloadedChapterIds(details, emptySet()))
        replacement.beforeList = { replacement.readable = false }
        assertTrue(fixture.cache.downloadedChapterIds(details, emptySet()).isEmpty())

        fixture.chapterStatusRoot = original.root
        fixture.provider.beginSourceRegistration()
        assertTrue(fixture.cache.downloadedChapterIds(details, emptySet()).isEmpty())
    }

    @Test
    fun `cold and indexed badge reads agree on folders archives bare files and temporary entries`() = runTest {
        val manga = row(10, alpha, "/formats", "Formats")
        val fixture = Fixture(listOf(alpha), listOf(manga), cacheScope = backgroundScope)
        val owned = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(manga.ogTitle)
        check(owned.mkdirs())
        val directory = chapter(manga, 1)
        val archive = chapter(manga, 2)
        val bare = chapter(manga, 3)
        val temp = chapter(manga, 4)
        val tempName = temp.name + Downloader.TMP_DIR_SUFFIX
        check(owned.resolve(directory.name).mkdir())
        writeCbz(owned, archive, "page", null, null)
        owned.resolve(bare.name).writeText("not a download")
        check(owned.resolve(tempName).mkdir())
        val extensionOnly = chapter(manga, 5).copy(name = "cbz")
        owned.resolve(extensionOnly.name).writeText("no file extension")
        val details = DownloadProvider.DetailDownloads(
            manga,
            listOf(directory, archive, bare, temp.copy(name = tempName), extensionOnly),
        )
        fixture.register()
        val tree = ChapterStatusTree(downloads).also { fixture.chapterStatusRoot = it.root }
        val expected = setOf(directory.id, archive.id)

        assertEquals(expected, fixture.cache.downloadedChapterIds(details, emptySet()))
        assertEquals(listOf(owned), tree.listings)

        fixture.cache.invalidateCache()
        runCurrent()
        tree.finds.clear()
        tree.listings.clear()
        assertEquals(expected, fixture.cache.downloadedChapterIds(details, emptySet()))
        assertTrue(tree.finds.isEmpty())
        assertTrue(tree.listings.isEmpty())
    }

    @Test
    fun `shared legacy badges list verified files together and keep proofs read only`() = runTest {
        val first = row(10, alpha, "/legacy-one", "Legacy title")
        val other = row(20, beta, "/legacy-two", "Other title")
        val fixture = Fixture(listOf(alpha, beta), listOf(first, other), cacheScope = backgroundScope)
        val folder = downloads.resolve(fixture.provider.getSourceDirName(alpha)).resolve(first.ogTitle)
        val chapters = (1..3).map { chapter(first, it) }
        val archives = chapters.map { writeCbz(folder, it, it.name, sourceUrl(it), first.ogTitle) }
        fixture.register()
        for (chapter in chapters.take(2)) assertEquals(chapter.name, fixture.open(first, alpha, chapter))
        val before = fixture.reopenedPreferences().getAll()
        val foreign = chapters.first().copy(id = 99, mangaId = other.id)
        val details = DownloadProvider.DetailDownloads(
            first,
            chapters + foreign,
            mapOf(other.id to other),
        )
        val root = ChapterStatusTree(downloads).also { fixture.chapterStatusRoot = it.root }

        assertEquals(chapters.take(2).map { it.id }.toSet(), fixture.cache.downloadedChapterIds(details, emptySet()))
        assertEquals(listOf(folder), root.listings)
        assertEquals(listOf(folder.parentFile, folder), root.finds)
        assertEquals(before, fixture.reopenedPreferences().getAll())

        val file = archives.first()
        val stamp = file.lastModified()
        assertTrue(file.setLastModified(stamp + 60_000))
        assertEquals(setOf(chapters[1].id), fixture.cache.downloadedChapterIds(details, emptySet()))
        assertEquals(before, fixture.reopenedPreferences().getAll())

        // A failed badge read must not prune the in-memory proof either.
        assertTrue(file.setLastModified(stamp))
        assertEquals(chapters.take(2).map { it.id }.toSet(), fixture.cache.downloadedChapterIds(details, emptySet()))
    }

    @Test
    fun `real pair IDs write and reopen isolated downloads while only proven legacy bytes open`() = runBlocking<Unit> {
        val a = row(10, alpha, "/kmk-fixture/f2/origin", "Fixture Pair A")
        val b = row(20, beta, "/kmk-fixture/f2/target", "Fixture Pair B")
        val aLegacy = chapter(a, 1)
        val bLegacy = chapter(b, 1)
        val wrongA = chapter(a, 2)
        val wrongB = chapter(b, 2)
        val aNew = chapter(a, 3)
        val bNew = chapter(b, 4)
        val first = Fixture(listOf(alpha, beta), listOf(a, b))
        val shared = first.provider.getSourceDirName(alpha)
        assertEquals(shared, first.provider.getSourceDirName(beta))
        val legacyRoot = downloads.resolve(shared)
        writeCbz(legacyRoot.resolve(a.ogTitle), aLegacy, "alpha legacy", sourceUrl(aLegacy), a.ogTitle)
        writeCbz(legacyRoot.resolve(b.ogTitle), bLegacy, "beta legacy", sourceUrl(bLegacy), b.ogTitle)
        val misplaced = writeCbz(legacyRoot.resolve(a.ogTitle), wrongA, "misplaced beta", sourceUrl(wrongB), b.ogTitle)
        val bare = writeCbz(legacyRoot.resolve(b.ogTitle), chapter(b, 3), "unattributed", null, null)
        first.register()

        val aDir = first.provider.getMangaDir(a, alpha).getOrThrow()
        val bDir = first.provider.getMangaDir(b, beta).getOrThrow()
        val aParent = requireNotNull(aDir.parentFile?.name)
        val bParent = requireNotNull(bDir.parentFile?.name)
        assertNotEquals(aParent, bParent)
        assertNotEquals(shared, aParent)
        assertNotEquals(shared, bParent)
        writeCbz(File(requireNotNull(aDir.filePath)), aNew, "alpha new", sourceUrl(aNew), a.ogTitle)
        writeCbz(File(requireNotNull(bDir.filePath)), bNew, "beta new", sourceUrl(bNew), b.ogTitle)

        assertEquals("alpha legacy", first.open(a, alpha, aLegacy))
        assertEquals("beta legacy", first.open(b, beta, bLegacy))
        assertNull(first.open(a, alpha, wrongA))

        val reopened = Fixture(listOf(beta, alpha), listOf(a, b), first.reopenedPreferences())
        reopened.register()
        assertEquals(aParent, reopened.provider.cacheSourceDirName(alpha))
        assertEquals(bParent, reopened.provider.cacheSourceDirName(beta))
        assertEquals(aParent, reopened.provider.getMangaDir(a, alpha).getOrThrow().parentFile?.name)
        assertEquals(bParent, reopened.provider.getMangaDir(b, beta).getOrThrow().parentFile?.name)
        // No read, reader or OCR call has run on the reopened provider.
        val downloadedOnly = a.copy(chapterFlags = Manga.CHAPTER_SHOW_DOWNLOADED)
        val candidates = listOf(aLegacy, wrongA, aNew)
        assertEquals(
            setOf(aLegacy.id, aNew.id),
            candidates.applyFilters(downloadedOnly, reopened.readManager, emptyMap()).map { it.id }.toSet(),
        )
        assertTrue(reopened.cache.isChapterDownloaded(aLegacy.name, null, aLegacy.url, a.ogTitle, a.source, a.id, false))
        assertFalse(reopened.cache.isChapterDownloaded(wrongA.name, null, wrongA.url, a.ogTitle, a.source, a.id, false))
        assertEquals(2, reopened.cache.getDownloadCount(a))
        assertEquals(2, reopened.cache.getDownloadCount(b))
        val queue = reopened.downloader()
        queue.queueRestoreJob.join()
        assertEquals(1, queue.queueChapters(a, candidates, autoStart = false).queued)
        assertEquals(listOf(wrongA.id), queue.queueState.value.map { it.chapter.id })
        coVerify(exactly = 0) { reopened.repository.getMangaBySourceId(any()) }

        assertEquals("alpha new", reopened.open(a, alpha, aNew))
        assertEquals("beta new", reopened.open(b, beta, bNew))
        assertEquals("alpha legacy", reopened.open(a, alpha, aLegacy))
        assertEquals("beta legacy", reopened.open(b, beta, bLegacy))
        assertNull(reopened.open(a, alpha, wrongA))
        assertNull(reopened.open(b, beta, wrongB))
        assertNull(reopened.open(b, beta, chapter(b, 3)))
        assertNull(reopened.open(a, beta, aLegacy))
        assertNull(reopened.ocr.pagesForChapter(a, wrongA, alpha))
        assertNull(reopened.ocr.pagesForChapter(a, bLegacy, alpha))

        assertTrue(reopened.cache.isChapterDownloaded(aNew.name, null, aNew.url, a.ogTitle, a.source, a.id, false))
        assertTrue(reopened.cache.isChapterDownloaded(bNew.name, null, bNew.url, b.ogTitle, b.source, b.id, false))
        assertTrue(reopened.cache.isChapterDownloaded(aLegacy.name, null, aLegacy.url, a.ogTitle, a.source, a.id, false))
        assertFalse(reopened.provider.canCountCachedTitle(alpha.id, shared, a.ogTitle))
        assertTrue(reopened.provider.canCountCachedTitle(alpha.id, aParent, a.ogTitle))
        assertEquals(2, reopened.cache.getDownloadCount(a))
        assertEquals(2, reopened.cache.getDownloadCount(b))
        assertTrue(reopened.provider.hasAvailableChapter(aLegacy.name, null, aLegacy.url, a.ogTitle, alpha, a.id, a.url))
        assertFalse(reopened.provider.hasAvailableChapter(wrongA.name, null, wrongA.url, a.ogTitle, alpha, a.id, a.url))
        assertNull(reopened.provider.findChapterDir(aLegacy.name, null, aLegacy.url, a.ogTitle, alpha, a.id, a.url))
        writeCbz(File(requireNotNull(aDir.filePath)), aLegacy, "alpha private copy", sourceUrl(aLegacy), a.ogTitle)
        assertEquals(2, reopened.cache.getDownloadCount(a))
        val foreignChapter = bLegacy.copy(name = aNew.name, url = aNew.url)
        assertEquals(listOf(aNew), reopened.provider.findChapterDirs(listOf(aNew, foreignChapter, wrongA), a, alpha).second.map { it.first })

        val before = misplaced.readBytes()
        assertNull(queue.cleanUnqueuedManga(a.id) { error("Queued titles must stay protected") })
        assertEquals(listOf(wrongA.id), queue.removeFromQueue(a))
        reopened.manager(queue).deleteManga(a, alpha, removeQueued = false).join()
        assertNull(reopened.open(a, alpha, aNew))
        assertEquals("beta new", reopened.open(b, beta, bNew))
        assertEquals("alpha legacy", reopened.open(a, alpha, aLegacy))
        assertEquals("beta legacy", reopened.open(b, beta, bLegacy))
        assertTrue(before.contentEquals(misplaced.readBytes()))
        assertTrue(bare.isFile)
    }

    @Test
    fun `shared legacy STORED descriptors open only when ComicInfo proves ownership`() = runBlocking<Unit> {
        val a = row(10, alpha, "/kmk-fixture/f2/origin", "Fixture Pair A")
        val b = row(20, beta, "/kmk-fixture/f2/target", "Fixture Pair B")
        val valid = chapter(b, 1)
        val wrongUrl = chapter(b, 2)
        val duplicate = chapter(b, 3)
        val fixture = Fixture(listOf(alpha, beta), listOf(a, b))
        fixture.register()
        val shared = fixture.provider.getSourceDirName(beta)
        assertEquals(shared, fixture.provider.getSourceDirName(alpha))
        val title = downloads.resolve(shared).resolve(b.ogTitle).apply { mkdirs() }
        val retained = writeStoredDescriptorCbz(title, valid, sourceUrl(valid), b.ogTitle)
        writeStoredDescriptorCbz(title, wrongUrl, sourceUrl(chapter(a, 2)), b.ogTitle)
        writeStoredDescriptorCbz(title, duplicate, sourceUrl(duplicate), b.ogTitle, duplicateMetadata = true)
        val originalBytes = retained.readBytes()
        val streamingFailure = assertThrows(ZipException::class.java) {
            ZipInputStream(retained.inputStream()).use { it.nextEntry }
        }
        assertEquals("only DEFLATED entries can have EXT descriptor", streamingFailure.message)

        assertEquals("beta page", fixture.open(b, beta, valid))
        assertNull(fixture.open(b, beta, wrongUrl))
        assertNull(fixture.open(b, beta, duplicate))
        assertNull(fixture.open(b, alpha, valid))
        assertTrue(originalBytes.contentEquals(retained.readBytes()))

        val reopened = Fixture(listOf(beta, alpha), listOf(a, b), fixture.reopenedPreferences())
        reopened.register()
        val downloadedOnly = b.copy(chapterFlags = Manga.CHAPTER_SHOW_DOWNLOADED)
        val visible = listOf(valid, wrongUrl, duplicate).applyFilters(downloadedOnly, reopened.readManager, emptyMap())
        assertEquals(listOf(valid.id), visible.map { it.id })
        assertEquals(1, reopened.cache.getDownloadCount(b))
    }

    @Test
    fun `detail observation batches shared proof on persisted include toggle and merged exclude`() = runTest {
        val betaManga = row(20, beta, "/target", "Fixture Pair B")
        val ambiguous = row(30, beta, "/ambiguous", "Same: title")
        val otherClaim = row(40, alpha, "/other", "same? title")
        val valid = chapter(betaManga, 1)
        val wrongUrl = chapter(betaManga, 2)
        val secondValid = chapter(betaManga, 3)
        val blocked = chapter(ambiguous, 1)
        val persistedFilters = listOf(Manga.CHAPTER_SHOW_DOWNLOADED, Manga.SHOW_ALL, Manga.CHAPTER_SHOW_NOT_DOWNLOADED)

        for (flag in persistedFilters) {
            val prefs = FakePreferenceStore()
            val fixture = Fixture(listOf(alpha, beta), listOf(betaManga, ambiguous, otherClaim), prefs, cacheScope = backgroundScope)
            val shared = downloads.resolve(fixture.provider.getSourceDirName(beta))
            val betaFolder = shared.resolve(fixture.provider.getMangaDirName(betaManga.ogTitle)).apply { mkdirs() }
            val disputedFolder = shared.resolve(fixture.provider.getMangaDirName(ambiguous.ogTitle)).apply { mkdirs() }
            assertTrue(disputedFolder.name.equals(fixture.provider.getMangaDirName(otherClaim.ogTitle), ignoreCase = true))
            writeStoredDescriptorCbz(betaFolder, valid, sourceUrl(valid), betaManga.ogTitle)
            writeStoredDescriptorCbz(betaFolder, wrongUrl, sourceUrl(blocked), betaManga.ogTitle)
            writeStoredDescriptorCbz(betaFolder, secondValid, sourceUrl(secondValid), betaManga.ogTitle)
            writeStoredDescriptorCbz(disputedFolder, blocked, sourceUrl(blocked), ambiguous.ogTitle)

            val mergedExclude = flag == Manga.CHAPTER_SHOW_NOT_DOWNLOADED
            val parent = if (mergedExclude) betaManga.copy(id = 90, source = MERGED_SOURCE_ID) else betaManga
            val chapters = listOf(valid, wrongUrl, secondValid)
            val childOwners = if (mergedExclude) mapOf(betaManga.id to betaManga) else emptyMap()
            val details = MutableStateFlow(DownloadProvider.DetailDownloads(parent.copy(chapterFlags = flag), chapters, childOwners))
            val visible = MutableStateFlow<Set<Long>>(emptySet())
            val proofSizes = mutableListOf<Int>()
            val proofWrites = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                prefs.getStringSet(Preference.appStateKey("verified_legacy_downloads_v1"), emptySet())
                    .changes().collect { proofSizes += it.size }
            }
            val rows = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                fixture.cache.changes.combine(details) { _, (manga, currentChapters, owners) ->
                    val owner = owners[betaManga.id] ?: manga
                    currentChapters.applyFilters(owner.copy(chapterFlags = manga.chapterFlags), fixture.readManager, emptyMap())
                        .map { it.id }.toSet()
                }.collect { visible.value = it }
            }
            val discovery = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                fixture.provider.observeSharedLegacyDownloads(details, fixture.sourceManager)
            }
            runCurrent()
            assertEquals(listOf(0), proofSizes)
            if (mergedExclude) assertEquals(chapters.map { it.id }.toSet(), visible.value)
            fixture.register()
            runCurrent()
            if (flag == Manga.SHOW_ALL) {
                assertEquals(listOf(0), proofSizes)
                details.value = details.value.copy(manga = parent.copy(chapterFlags = Manga.CHAPTER_SHOW_DOWNLOADED))
                runCurrent()
            }

            // Discovery refreshed the rows without invoking OCR or Reader.
            assertEquals(if (mergedExclude) setOf(wrongUrl.id) else setOf(valid.id, secondValid.id), visible.value)
            assertEquals(2, fixture.cache.getDownloadCount(betaManga))
            assertEquals(listOf(0, 2), proofSizes)
            details.value = DownloadProvider.DetailDownloads(
                ambiguous.copy(chapterFlags = Manga.CHAPTER_SHOW_DOWNLOADED),
                listOf(blocked),
            )
            runCurrent()
            assertTrue(visible.value.isEmpty())
            assertEquals(0, fixture.cache.getDownloadCount(ambiguous))
            assertEquals(0, fixture.cache.getDownloadCount(otherClaim))
            assertEquals(listOf(0, 2), proofSizes)
            discovery.cancel()
            rows.cancel()
            proofWrites.cancel()
        }
    }

    @Test
    fun `Android unknown-size STORED header uses the central directory before reading any payload`() {
        val manga = row(20, beta, "/kmk-fixture/f2/target", "Fixture Pair B")
        val validChapter = chapter(manga, 1)
        val valid = writeStoredDescriptorCbz(downloads, validChapter, sourceUrl(validChapter), manga.ogTitle)
        val duplicate = writeStoredDescriptorCbz(
            downloads,
            chapter(manga, 2),
            sourceUrl(validChapter),
            manga.ogTitle,
            duplicateMetadata = true,
        )
        val context = mockk<Context>()
        fun scan(file: File): String? {
            // API 30 returns this entry from getNextEntry without using the JVM exception path.
            val entry = ZipEntry("ComicInfo.xml").apply { method = ZipEntry.STORED }
            assertEquals(-1L, entry.size)
            var headerReads = 0
            var closed = false
            val stream = object : ZipInputStream(ByteArrayInputStream(byteArrayOf())) {
                override fun getNextEntry(): ZipEntry {
                    headerReads++
                    return entry
                }

                override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
                    error("The unknown-size STORED payload must not be streamed")

                override fun close() {
                    closed = true
                    super.close()
                }
            }
            val result = readZipComicInfo(context, requireNotNull(UniFile.fromFile(file)), {}, stream)
            assertEquals(1, headerReads)
            assertTrue(closed)
            return result?.decodeToString()
        }
        assertEquals(
            "<ComicInfo><Series>${manga.ogTitle}</Series><Web>${sourceUrl(validChapter)}</Web></ComicInfo>",
            scan(valid),
        )
        assertNull(scan(duplicate))
    }

    @Test
    fun `two unknown URL claimants cannot count enqueue-dedupe or delete the same existing bytes`() = runBlocking<Unit> {
        val a = row(10, alpha, "/first", "Title: X")
        val b = row(20, alpha, "/second", "Title? X")
        val aCh = chapter(a, 1)
        val bCh = chapter(b, 1)
        val fixture = Fixture(listOf(alpha), listOf(a, b))
        val sourceFolder = fixture.provider.getSourceDirName(alpha)
        val titleFolder = fixture.provider.getMangaDirName(a.ogTitle)
        val legacy = writeCbz(downloads.resolve(sourceFolder).resolve(titleFolder), aCh, "ambiguous", sourceUrl(aCh), a.ogTitle)
        fixture.register()
        val bytes = legacy.readBytes()
        val manager = fixture.manager(fixture.downloader())
        for ((manga, chapter) in listOf(a to aCh, b to bCh)) {
            assertEquals(0, fixture.cache.getDownloadCount(manga))
            assertFalse(fixture.cache.isChapterDownloaded(chapter.name, null, chapter.url, manga.ogTitle, manga.source, manga.id, false))
            assertNull(fixture.provider.findChapterDir(chapter.name, null, chapter.url, manga.ogTitle, alpha, manga.id))
            assertNull(fixture.provider.findMangaDir(manga, alpha))
            assertTrue(fixture.provider.findChapterDirs(listOf(chapter), manga, alpha).second.isEmpty())
            manager.deleteManga(manga, alpha, removeQueued = false).join()
            assertTrue(bytes.contentEquals(legacy.readBytes()))
            assertTrue(fixture.provider.getMangaDir(manga, alpha).isFailure)
        }
        assertNull(fixture.open(a, alpha, aCh))
        assertNull(fixture.open(b, alpha, bCh))
    }

    @Test
    fun `exclusive and Local layouts are unchanged`() = runBlocking<Unit> {
        val a = row(10, alpha, "/ordinary", "Ordinary")
        val fixture = Fixture(listOf(alpha), listOf(a))
        val parent = fixture.provider.getSourceDirName(alpha)
        val chapter = chapter(a, 1)
        writeCbz(downloads.resolve(parent).resolve(a.ogTitle), chapter, "ordinary", null, null)
        fixture.register()
        val owned = fixture.provider.getMangaDir(a, alpha).getOrThrow()
        assertEquals(parent, owned.parentFile?.name)
        repeat(3) { assertEquals("ordinary", fixture.open(a, alpha, chapter)) }
        coVerify(exactly = 1) { fixture.repository.getMangaBySourceId(alpha.id) }
        val local = StubSource(0, "", "")
        val localFolder = fixture.local.resolve("A local title").apply { mkdirs() }
        val localManga = row(20, local, "/local", localFolder.name)
        assertEquals(localFolder.path, fixture.provider.findMangaDir(localManga, local)?.filePath)
    }

    @Test
    fun `a search insert with the same folder title invalidates a verified chapter before reader opens`() = runBlocking<Unit> {
        val a = row(10, alpha, "/alpha", "Same: title").copy(chapterFlags = Manga.CHAPTER_SHOW_DOWNLOADED)
        val b = row(20, beta, "/beta", "same? title")
        val good = chapter(a, 1)
        val titles = TitleDatabase().also(titleDatabases::add)
        val first = Fixture(listOf(alpha, beta), listOf(a), titles = titles)
        val folder = first.provider.getMangaDirName(a.ogTitle)
        assertTrue(folder.equals(first.provider.getMangaDirName(b.ogTitle), ignoreCase = true))
        val parent = downloads.resolve(first.provider.getSourceDirName(alpha)).resolve(folder)
        val page = writeLegacyDirectory(parent, good, sourceUrl(good), a.ogTitle)
        first.register()

        assertEquals(2, first.reader(a, alpha, good).getPages().size)
        assertEquals(1, first.cache.getDownloadCount(a))
        val savedHints = first.reopenedPreferences()

        // An ordinary search inserts a non-favorite Beta row without recording a folder claim.
        val inserted = titles.search(b)
        assertFalse(inserted.favorite)
        assertFalse(first.provider.hasMangaFolderClaim(beta, folder))
        assertEquals(0, first.cache.getDownloadCount(a))

        // A fresh provider sees both the old on-disk hint and the current database before a reader opens.
        val cold = Fixture(listOf(alpha, beta), listOf(a), savedHints, titles)
        cold.register()
        assertTrue(listOf(good).applyFilters(a, cold.readManager, emptyMap()).isEmpty())
        assertFalse(cold.cache.isChapterDownloaded(good.name, null, good.url, a.ogTitle, a.source, a.id, false))
        assertEquals(0, cold.cache.getDownloadCount(a))
        val downloader = cold.downloader()
        withTimeout(5_000) { downloader.queueRestoreJob.join() }
        assertEquals(1, downloader.queueChapters(a, listOf(good), autoStart = false).queued)
        assertEquals(listOf(good.id), downloader.queueState.value.map { it.chapter.id })

        val opened = runCatching { cold.reader(a, alpha, good).getPages() }
        assertTrue(opened.exceptionOrNull() is FileNotFoundException)
        assertEquals("second page", page.readText())
    }

    @Test
    fun `downloaded-only OCR opens the exact verified page after a fresh reader process and refuses ambiguous bytes`() = runBlocking<Unit> {
        val a = row(10, alpha, "/kmk-fixture/f2/origin", "Fixture Pair A")
            .copy(chapterFlags = Manga.CHAPTER_SHOW_DOWNLOADED)
        val b = row(20, beta, "/kmk-fixture/f2/target", "Fixture Pair B")
        val good = chapter(a, 1)
        val ambiguous = chapter(a, 2)
        val search = Fixture(listOf(alpha, beta), listOf(a, b))
        val parent = downloads.resolve(search.provider.getSourceDirName(alpha)).resolve(a.ogTitle)
        val secondPage = writeLegacyDirectory(parent, good, sourceUrl(good), a.ogTitle)
        val wrongPage = writeLegacyDirectory(parent, ambiguous, sourceUrl(chapter(b, 2)), b.ogTitle)
        search.register()
        val goodHit = ocrHit(a, good, secondPage)
        val wrongHit = ocrHit(a, ambiguous, wrongPage)
        val validator = search.validator(a, listOf(good, ambiguous))
        val index = mockk<OcrIndexRepository>(relaxed = true) {
            coEvery { searchSmart("fixture", any()) } returns listOf(goodHit, wrongHit)
        }
        val screen = OcrSearchScreenModel(
            search.context,
            index,
            search.sourceManager,
            validateResultPage = validator::validate,
            persistedWorkInfoProvider = { null },
        )
        try {
            screen.onQueryChange("fixture")
            val hits = withTimeout(5_000) { screen.state.first { it.results.size == 2 }.results }
            var target: OcrReaderTarget? = null
            screen.openResult(hits.first { it.chapterId == good.id }) { target = it }
            val selected = requireNotNull(target)
            assertEquals(good.id, selected.chapterId)
            assertEquals(1, selected.pageIndex)
            assertEquals(1, search.cache.getDownloadCount(a))

            // A changed metadata stamp rejects the cold hint while the selected page is unchanged.
            val metadata = requireNotNull(secondPage.parentFile).resolve("ComicInfo.xml")
            metadata.appendText(" ")
            val reader = Fixture(listOf(alpha, beta), listOf(a, b), search.reopenedPreferences())
            reader.register()
            val repo = mockk<ChapterRepository> {
                coEvery { getChapterByMangaId(a.id, true) } answers {
                    listOf(good, ambiguous).applyFilters(a, reader.readManager, emptyMap())
                }
            }
            val getChapters = GetChaptersByMangaId(repo)
            assertTrue(getChapters.await(a.id, applyFilter = true).isEmpty())
            val readerValidator = reader.validator(a, listOf(good, ambiguous))
            val selectedChapters = readerValidator.filteredReaderChapters(a.id, selected) { getChapters.await(a.id, applyFilter = true) }
            assertEquals(listOf(good.id), selectedChapters.map { it.id })
            val shown = readerValidator.pageLoader(a, selectedChapters.single(), selected).getPages()[selected.pageIndex]
            assertEquals(1, shown.index)
            assertEquals("second page", shown.stream!!.invoke().bufferedReader().use { it.readText() })

            // Repeated status checks reuse the proof, without another catalogue or archive probe.
            io.mockk.clearMocks(reader.repository, answers = false, recordedCalls = true, childMocks = false)
            repeat(3) {
                assertTrue(reader.cache.isChapterDownloaded(good.name, null, good.url, a.ogTitle, a.source, a.id, false))
                assertFalse(reader.cache.isChapterDownloaded(ambiguous.name, null, ambiguous.url, a.ogTitle, a.source, a.id, false))
            }
            coVerify(exactly = 0) { reader.repository.getMangaBySourceId(any()) }

            val downloader = reader.downloader()
            downloader.queueRestoreJob.join()
            assertEquals(1, downloader.queueChapters(a, listOf(good, ambiguous), autoStart = false).queued)
            assertEquals(listOf(ambiguous.id), downloader.queueState.value.map { it.chapter.id })

            target = null
            screen.openResult(hits.first { it.chapterId == ambiguous.id }) { target = it }
            assertNull(target)
            assertEquals(OcrErrorKey.ResultUnavailable, screen.state.value.errorKey)
            val wrongTarget = OcrReaderTarget(a.source, ambiguous.id, 1, requireNotNull(wrongHit.pageFingerprint))
            val failure = runCatching {
                readerValidator.filteredReaderChapters(a.id, wrongTarget) { getChapters.await(a.id, applyFilter = true) }
            }
            assertTrue(failure.exceptionOrNull() is exh.ocr.OcrPageUnavailableException)

            // Repointing the proof's file invalidates cached status even before another real open.
            metadata.appendText(" ")
            assertFalse(reader.cache.isChapterDownloaded(good.name, null, good.url, a.ogTitle, a.source, a.id, false))
            assertEquals(0, reader.cache.getDownloadCount(a))
        } finally {
            screen.onDispose()
        }
    }

    private fun writeLegacyDirectory(parent: File, chapter: Chapter, web: String, series: String): File {
        val folder = parent.resolve(chapter.name).apply { mkdirs() }
        folder.resolve("ComicInfo.xml").writeText("<ComicInfo><Series>$series</Series><Web>$web</Web></ComicInfo>")
        folder.resolve("001.png").writeText("first page")
        return folder.resolve("002.png").apply { writeText("second page") }
    }

    private fun ocrHit(manga: Manga, chapter: Chapter, page: File): OcrSearchResult = OcrSearchResult(
        chapter.id * 10 + 2, manga.id, manga.ogTitle, manga.source, null, chapter.id, chapter.name, 1, "fixture",
        OcrMatchType.EXACT, listOf("fixture"), emptyList(), 1.0,
        OcrPageFingerprint(Uri.fromFile(page).toString(), page.lastModified(), page.length()),
    )

    private class TitleDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        val database = Database(
            driver = driver,
            historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
            mangasAdapter = Mangas.Adapter(
                genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = UpdateStrategyColumnAdapter,
                memoAdapter = MemoColumnAdapter,
            ),
            chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
        )
        val search = NetworkToLocalManga(MangaRepositoryImpl(AndroidDatabaseHandler(database, driver)))

        init {
            Database.Schema.create(driver)
        }
    }

    @Test
    fun `cache invalidation follows deleted folder URIs and retains other titles`() = runTest {
        val first = row(10, alpha, "/first", "First title")
        val second = row(11, alpha, "/second", "Second title")
        val fixture = Fixture(listOf(alpha), listOf(first, second), cacheScope = backgroundScope)
        val sourceDir = downloads.resolve(fixture.provider.getSourceDirName(alpha))
        writeCbz(sourceDir.resolve(first.ogTitle), chapter(first, 1), "first page", null, null)
        writeCbz(sourceDir.resolve(second.ogTitle), chapter(second, 1), "second page", null, null)
        fixture.registerFolders(listOf(alpha))
        fixture.cache.invalidateCache()
        runCurrent()
        assertEquals(1, fixture.cache.getDownloadCount(first))
        assertEquals(1, fixture.cache.getDownloadCount(second))

        val folder = requireNotNull(fixture.provider.findMangaDir(first, alpha))
        val removedUri = folder.uri
        assertTrue(folder.delete())
        fixture.cache.removeMangaFolders(alpha.id, setOf(removedUri))
        assertEquals(0, fixture.cache.getDownloadCount(first))
        assertEquals(1, fixture.cache.getDownloadCount(second))
    }

    private inner class Fixture(
        sources: List<Source>,
        private val rows: List<Manga>,
        private val prefs: FakePreferenceStore = FakePreferenceStore(),
        private val titles: TitleDatabase = TitleDatabase().also(titleDatabases::add),
        cacheScope: CoroutineScope = CoroutineScope(Dispatchers.IO),
    ) {
        private var visibleSources = sources.filterIsInstance<HttpSource>()
        val context = mockk<Context> {
            every { getSharedPreferences(any(), any()) } returns mockk<SharedPreferences>(relaxed = true) {
                every { all } returns emptyMap()
                every { edit() } returns mockk(relaxed = true)
            }
            every { resources } returns mockk(relaxed = true)
            every { contentResolver } returns mockk {
                every { openInputStream(any()) } answers { files[firstArg<Uri>()]?.inputStream() }
            }
            every { cacheDir } returns downloads.resolve("index").apply { mkdirs() }
            every { filesDir } returns downloads.resolve("work").apply { mkdirs() }
        }
        val local = downloads.resolve("local").apply { mkdirs() }
        val repository = mockk<MangaRepository> {
            coEvery { getMangaBySourceId(any()) } coAnswers { rows.filter { it.source == firstArg<Long>() } }
            coEvery { getMangaById(any()) } coAnswers { rows.single { it.id == firstArg<Long>() } }
        }
        val sourceManager = mockk<SourceManager>().also { manager ->
            every { manager.getOrStub(any()) } answers { sources.single { it.id == firstArg<Long>() } }
            every { manager.get(any()) } answers { sources.singleOrNull { it.id == firstArg<Long>() } }
            every { manager.getVisibleOnlineSources() } answers { visibleSources }
            every { manager.getStubSources() } returns emptyList()
            every { manager.isInitialized } returns MutableStateFlow(true)
            coEvery { manager.awaitInitialization() } returns Unit
        }
        private val storage = mockk<StorageManager> {
            every { getDownloadsDirectory() } returns UniFile.fromFile(downloads)
            every { getLocalSourceDirectory() } returns UniFile.fromFile(local)
            every { changes } returns MutableSharedFlow()
        }
        var chapterStatusRoot: UniFile? = UniFile.fromFile(downloads)
        private val downloadPrefs = DownloadPreferences(prefs)
        val provider = DownloadProvider(
            context,
            storage,
            LibraryPreferences(prefs),
            downloadPrefs,
            repository,
            prefs,
            mangaDatabase = { titles.database },
            mangaSqlDriver = { titles.driver },
            chapterStatusRoot = { chapterStatusRoot },
        )
        val cache = newCache(cacheScope)

        fun newCache(cacheScope: CoroutineScope) = DownloadCache(
            context,
            provider,
            sourceManager,
            mockk<ExtensionManager> { every { isInitialized } returns MutableStateFlow(true) },
            storage,
            cacheScope,
        )
        fun manager(queue: Downloader) = DownloadManager(
            context,
            provider,
            mockk(relaxed = true),
            mockk(),
            sourceManager,
            downloadPrefs,
            SourcePreferences(prefs),
            queue,
        )
        val readManager = DownloadManager(
            context,
            provider,
            cache,
            mockk(),
            sourceManager,
            downloadPrefs,
            SourcePreferences(prefs),
            mockk(),
        )
        val ocr = OcrDownloadPageProvider(context, readManager, provider, sourceManager, mockk(), mockk())

        fun downloader(): Downloader {
            Injekt.addSingleton<SourceManager>(sourceManager)
            Injekt.addSingleton<MangaRepository>(repository)
            Injekt.addSingleton<ChapterRepository>(mockk())
            return Downloader(
                context, provider, cache, sourceManager, mockk(), downloadPrefs, xml, mockk(), mockk(),
                SourcePreferences(prefs),
            )
        }

        fun validator(manga: Manga, chapters: List<Chapter>): OcrResultPageValidator = OcrResultPageValidator(
            context,
            { id -> manga.takeIf { it.id == id } },
            { id -> chapters.firstOrNull { it.id == id } },
        ) { row, chapter, cap -> ocr.pagesForChapter(row, chapter, maxPages = cap) }
        private val live = sources

        suspend fun register() {
            titles.search(rows, updateInfo = false)
            provider.beginSourceRegistration()
            registerFolders(live)
        }

        suspend fun registerFolders(sources: List<Source>) {
            visibleSources = sources.filterIsInstance<HttpSource>()
            assertTrue(provider.recordSourceFolders(sources, sources.map(StubSource::from)))
        }

        fun countedRoot(directory: File): CountedRoot = CountedRoot(directory).also { root ->
            setDownloadsRoot(root.file)
        }

        fun setDownloadsRoot(root: UniFile?) {
            every { storage.getDownloadsDirectory() } returns root
        }

        fun reopenedPreferences(): FakePreferenceStore = FakePreferenceStore().apply {
            for ((key, value) in prefs.getAll()) {
                if (value is Set<*>) assertTrue(getStringSet(key).commit(value.filterIsInstance<String>().toSet()))
            }
        }

        fun reader(manga: Manga, source: Source, chapter: Chapter) =
            DownloadPageLoader(ReaderChapter(chapter), manga, source, readManager, provider)

        suspend fun open(manga: Manga, source: Source, chapter: Chapter): String? {
            val file = provider.findOwnedChapterDir(chapter.name, null, chapter.url, manga, source) ?: return null
            return ZipFile(requireNotNull(file.filePath)).use { zip ->
                zip.getInputStream(zip.getEntry("001.png")).bufferedReader().use { it.readText() }
            }
        }
    }

    private class ChapterStatusTree(directory: File) {
        val finds = mutableListOf<File>()
        val listings = mutableListOf<File>()
        var readable = true
        var beforeList: (() -> Unit)? = null
        val root = wrap(directory)

        private fun wrap(path: File): UniFile {
            val raw = requireNotNull(UniFile.fromFile(path))
            return mockk {
                every { uri } answers { raw.uri }
                every { isDirectory } answers { raw.isDirectory }
                every { canRead() } answers { readable && raw.canRead() }
                every { findFile(any()) } answers {
                    val name = firstArg<String>()
                    val child = path.resolve(name)
                    finds.add(child)
                    raw.findFile(name)?.let { wrap(child) }
                }
                every { listFiles() } answers {
                    listings.add(path)
                    beforeList?.invoke()
                    raw.listFiles()
                }
            }
        }
    }

    private class CountedRoot(directory: File) {
        var scans = 0
            private set
        var beforeScan: (() -> Unit)? = null

        private val directoryFile = requireNotNull(UniFile.fromFile(directory))
        val file = mockk<UniFile> {
            every { uri } answers { directoryFile.uri }
            every { findFile(any()) } answers { directoryFile.findFile(firstArg()) }
            every { listFiles() } answers {
                scans++
                val callback = beforeScan
                beforeScan = null
                callback?.invoke()
                directoryFile.listFiles()
            }
        }
    }

    private class FixtureSource(override val id: Long, override val name: String = "Fixture Source") : HttpSource() {
        override val baseUrl = BASE_URL
        override val lang = "en"
        override val supportsLatest = true
        override fun getChapterUrl(chapter: SChapter): String = baseUrl + chapter.url
    }

    private fun row(id: Long, source: Source, url: String, title: String): Manga =
        Manga.create().copy(id = id, source = source.id, url = url, ogTitle = title)

    private fun chapter(manga: Manga, number: Int): Chapter = Chapter.create().copy(
        id = manga.id * 100 + number,
        mangaId = manga.id,
        url = "${manga.url}/chapter-$number",
        name = "Chapter $number",
    )

    private fun sourceUrl(chapter: Chapter): String = BASE_URL + chapter.url

    private fun writeCbz(parent: File, chapter: Chapter, page: String, web: String?, series: String?): File {
        check(parent.mkdirs() || parent.isDirectory)
        val file = parent.resolve("${chapter.name}.cbz")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("001.png"))
            zip.write(page.encodeToByteArray())
            zip.closeEntry()
            if (web != null && series != null) {
                zip.putNextEntry(ZipEntry("ComicInfo.xml"))
                zip.write("<ComicInfo><Series>$series</Series><Web>$web</Web></ComicInfo>".encodeToByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    private fun writeStoredDescriptorCbz(
        parent: File,
        chapter: Chapter,
        web: String,
        series: String,
        duplicateMetadata: Boolean = false,
    ): File {
        val metadata = "<ComicInfo><Series>$series</Series><Web>$web</Web></ComicInfo>"
        val entries = buildList {
            add("ComicInfo.xml" to metadata)
            add("001.png" to "beta page")
            if (duplicateMetadata) add("ComicInfo.xml" to metadata)
        }
        val archive = ByteArrayOutputStream()
        val central = ByteArrayOutputStream()
        for ((name, text) in entries) {
            val filename = name.encodeToByteArray()
            val data = text.encodeToByteArray()
            val crc = CRC32().apply { update(data) }.value.toInt()
            val offset = archive.size()
            // ZIP method 0 (STORED), flag 3 (CRC and sizes follow the payload).
            archive.write(
                zipHeader(30) {
                    putInt(0x04034b50)
                    putShort(20)
                    putShort(8)
                    position(26)
                    putShort(filename.size.toShort())
                },
            )
            archive.write(filename)
            archive.write(data)
            archive.write(
                zipHeader(16) {
                    putInt(0x08074b50)
                    putInt(crc)
                    putInt(data.size)
                    putInt(data.size)
                },
            )
            central.write(
                zipHeader(46) {
                    putInt(0x02014b50)
                    putShort(20)
                    putShort(20)
                    putShort(8)
                    position(16)
                    putInt(crc)
                    putInt(data.size)
                    putInt(data.size)
                    putShort(filename.size.toShort())
                    position(42)
                    putInt(offset)
                },
            )
            central.write(filename)
        }
        val centralOffset = archive.size()
        central.writeTo(archive)
        archive.write(
            zipHeader(22) {
                putInt(0x06054b50)
                position(8)
                putShort(entries.size.toShort())
                putShort(entries.size.toShort())
                putInt(central.size())
                putInt(centralOffset)
            },
        )
        return parent.resolve("${chapter.name}.cbz").apply { writeBytes(archive.toByteArray()) }
    }

    private fun zipHeader(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()

    private companion object {
        const val ALPHA = 910000000000000001L
        const val BETA = 910000000000000002L
        const val BASE_URL = "http://127.0.0.1:38291"
    }
}

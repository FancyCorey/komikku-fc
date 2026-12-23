package eu.kanade.tachiyomi.ui.reader

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import eu.kanade.tachiyomi.data.download.ChapterWrites
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadPendingDeleter
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.loader.DownloadPageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import tachiyomi.domain.category.interactor.CreateCategoryWithName
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.domain.storage.service.StoragePreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * KMK 0.9.6: "Last read chapter" removes a finished chapter's download as soon as the reader has moved past it,
 * not only when the reader closes. On a disposable emulator with the synthetic fixture source: downloads are
 * written into a private storage folder through the app's own download folders, and the storage and download
 * settings are put back afterwards. Nothing is fetched from the network.
 */
class ReaderFinishedDownloadDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val tag = System.nanoTime().toString()
    private val storage by lazy { Injekt.get<StoragePreferences>().baseStorageDirectory }
    private val downloadPreferences by lazy { Injekt.get<DownloadPreferences>() }
    private var previousStorage: String? = null
    private var previousSlots: Int? = null
    private var previousExcluded: Set<String>? = null
    private var previousBookmarked: Boolean? = null
    private var previousPreloads: Set<String>? = null
    private var previousUrlHash: Boolean? = null
    private var previousPreloadOnline: Boolean? = null
    private var storageChanged = false
    private val folders = HashMap<Long, File>()
    private lateinit var root: File

    // A title shared with other fixture tests (the served one) is put back as it was found.
    private val restoreActions = mutableListOf<suspend () -> Unit>()

    @Before
    fun guard() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolatedReader") == "true")
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(context.packageName == "app.komikku.dev")
        val name = android.provider.Settings.Global.getString(context.contentResolver, "device_name")
        assumeTrue(name == "KFC-Reader-Disposable")
        val sources = Injekt.get<SourceManager>()
        runBlocking { withTimeoutOrNull(60_000) { while (sources.get(ALPHA) !is HttpSource) delay(200) } }
        assertTrue("Fixture source missing", sources.get(ALPHA) is HttpSource)

        root = File(context.filesDir, "kfc-finished-downloads-$tag")
        val leftover = Uri.fromFile(File(context.filesDir, "kfc-finished-downloads-")).toString()
        previousStorage = storage.get().takeUnless { it.startsWith(leftover) }
        previousSlots = downloadPreferences.removeAfterReadSlots.get()
        previousExcluded = downloadPreferences.removeExcludeCategories.get()
        previousBookmarked = downloadPreferences.removeBookmarkedChapters.get()
        previousPreloads = downloadPreferences.temporaryPreloadedChapterIds.get()
        previousUrlHash = downloadPreferences.includeChapterUrlHash.get()
        previousPreloadOnline = downloadPreferences.preloadWhileReadingOnline.get()
        // Bookmarked chapters are protected only while "allow deleting bookmarked chapters" is off.
        downloadPreferences.removeBookmarkedChapters.set(false)
        root.mkdirs()
        storageChanged = true
        storage.set(Uri.fromFile(root).toString())
        val provider = Injekt.get<DownloadProvider>()
        waitFor("downloads folder moves to the test folder") {
            Injekt.get<StorageManager>().getDownloadsDirectory()?.uri?.path?.startsWith(root.absolutePath) == true &&
                provider.currentSourceFolderRegistration?.liveFolders?.containsKey(ALPHA) == true
        }
    }

    @After
    fun cleanUp() {
        runBlocking { restoreActions.asReversed().forEach { it() } }
        previousSlots?.let(downloadPreferences.removeAfterReadSlots::set)
        previousExcluded?.let(downloadPreferences.removeExcludeCategories::set)
        previousBookmarked?.let(downloadPreferences.removeBookmarkedChapters::set)
        previousPreloads?.let(downloadPreferences.temporaryPreloadedChapterIds::set)
        previousUrlHash?.let(downloadPreferences.includeChapterUrlHash::set)
        previousPreloadOnline?.let(downloadPreferences.preloadWhileReadingOnline::set)
        if (storageChanged) previousStorage?.let { storage.set(it) } ?: storage.delete()
        if (::root.isInitialized) {
            // A folder a test made unremovable.
            root.walkTopDown().forEach { it.setWritable(true, false) }
            root.deleteRecursively()
        }
    }

    @Test
    fun aFinishedChapterLeavesWhenTheReaderMovesOnAndTheOpenOneOnBack() {
        downloadPreferences.removeAfterReadSlots.set(0)
        // The fixture source serves pages for its own chapter addresses, so a removed chapter can open from it.
        val (manga, chapters) = downloadedManga("Finished", 3, ReadingMode.LEFT_TO_RIGHT, url = SERVED)
        val folders = chapters.map { folderOf(manga, it) }
        val device = UiDevice.getInstance(instrumentation)

        ActivityScenario.launch<ReaderActivity>(readerIntent(manga, chapters[0])).use { scenario ->
            val vm = viewModelOf(scenario)
            waitFor("chapter 1 opens from its download", vm) { vm.openChapter()?.chapter?.id == chapters[0].id && vm.openChapter()?.pageLoader is DownloadPageLoader }
            readToTheEnd(scenario, vm, chapters[0])

            // Turning past the last page into chapter 2, as a swipe does.
            val next = waitForNext(vm)
            scenario.onActivity { vm.state.value.viewer!!.moveToPage(next.pages!!.first()) }
            waitFor("chapter 2 opens", vm) { vm.openChapter()?.chapter?.id == chapters[1].id }
            waitFor("chapter 1's download is removed while the reader stays open", vm) { !folders[0].exists() }
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            assertTrue("chapter 2 kept while open", folders[1].exists())
            assertTrue("chapter 3 (unread) kept", folders[2].exists())
            assertEquals("still on chapter 2's first page", 1, vm.state.value.currentPage)
            assertTrue(vm.openChapter()?.state is ReaderChapter.State.Loaded)
            assertFalse("the app still lists chapter 1 as downloaded", isDownloaded(manga, chapters[0]))
            assertTrue(isDownloaded(manga, chapters[1]))
            device.waitForIdle()
            screenshot("01-chapter-2-open-after-chapter-1-removed")

            // Going back opens chapter 1 from the source; its pages aren't left pointing at removed files.
            assertTrue(runBlocking { vm.loadPreviousChapter() })
            waitFor("chapter 1 opens again from the source", vm) {
                vm.openChapter()?.chapter?.id == chapters[0].id && vm.openChapter()?.state is ReaderChapter.State.Loaded
            }
            assertFalse(vm.openChapter()?.pageLoader is DownloadPageLoader)
            device.waitForIdle()
            screenshot("02-chapter-1-reopened-from-source")
            assertTrue(runBlocking { vm.loadNextChapter() })
            waitFor("back on chapter 2", vm) { vm.openChapter()?.chapter?.id == chapters[1].id }

            readToTheEnd(scenario, vm, chapters[1])
            pause(2_000)
            assertTrue("the open chapter is kept until Back", folders[1].exists())
            device.pressBack()
            waitFor("chapter 2's download is removed on Back") { !folders[1].exists() }
        }
        assertTrue("chapter 3 (unread) kept", folders[2].exists())
        val saved = savedChapters(manga)
        assertTrue(saved.getValue(chapters[0].id).read)
        assertTrue(saved.getValue(chapters[1].id).read)
        assertFalse(saved.getValue(chapters[2].id).read)
    }

    @Test
    fun inAWebtoonAFinishedChapterLeavesOnceItsPagesAreOffScreenWithoutMovingThePage() {
        downloadPreferences.removeAfterReadSlots.set(0)
        val (manga, chapters) = downloadedManga("Strip", 2, ReadingMode.WEBTOON, pages = 6)
        val folders = chapters.map { folderOf(manga, it) }
        ActivityScenario.launch<ReaderActivity>(readerIntent(manga, chapters[0])).use { scenario ->
            val vm = viewModelOf(scenario)
            waitFor("chapter 1 opens", vm) { vm.openChapter()?.chapter?.id == chapters[0].id && vm.openChapter()?.pageLoader is DownloadPageLoader }
            readToTheEnd(scenario, vm, chapters[0])
            val next = waitForNext(vm)
            var removedAt = -1
            for (page in next.pages!!) {
                scenario.onActivity { vm.state.value.viewer!!.moveToPage(page) }
                waitFor("chapter 2 page ${page.index + 1}", vm) {
                    vm.openChapter()?.chapter?.id == chapters[1].id && vm.state.value.currentPage == page.index + 1
                }
                pause(1_500)
                if (!folders[0].exists()) {
                    removedAt = page.index + 1
                    // Dropping chapter 1's pages above didn't move the reader.
                    pause(500)
                    assertEquals(page.index + 1, vm.state.value.currentPage)
                    break
                }
                // Not removed yet: then chapter 1 must still be loaded, not half torn down.
                assertTrue(next.state is ReaderChapter.State.Loaded)
            }
            assertTrue("chapter 1 was never removed while reading chapter 2", removedAt > 0)
            android.util.Log.i(TAG, "webtoon: chapter 1 removed at chapter 2 page $removedAt")
            screenshot("03-webtoon-after-chapter-1-removed")
        }
    }

    @Test
    fun bookmarkedExcludedPartlyReadPreviewAndOtherSettingsKeepTheirDownloads() {
        downloadPreferences.removeAfterReadSlots.set(0)
        // Bookmarked chapter 1; chapter 2 read only partway; chapter 3 never opened.
        val (marked, markedChapters) = downloadedManga("Protected", 3, ReadingMode.LEFT_TO_RIGHT)
        runBlocking { Injekt.get<ChapterRepository>().update(ChapterUpdate(id = markedChapters[0].id, bookmark = true)) }
        val markedFolders = markedChapters.map { folderOf(marked, it) }
        ActivityScenario.launch<ReaderActivity>(readerIntent(marked, markedChapters[0])).use { scenario ->
            val vm = viewModelOf(scenario)
            waitFor("bookmarked chapter opens", vm) { vm.openChapter()?.chapter?.id == markedChapters[0].id }
            readToTheEnd(scenario, vm, markedChapters[0])
            assertTrue(runBlocking { vm.loadNextChapter() })
            waitFor("chapter 2 opens", vm) { vm.openChapter()?.chapter?.id == markedChapters[1].id }
            readPages(scenario, vm, 2)
            assertTrue(runBlocking { vm.loadNextChapter() })
            waitFor("chapter 3 opens", vm) { vm.openChapter()?.chapter?.id == markedChapters[2].id }
            pause(3_000)
            UiDevice.getInstance(instrumentation).pressBack()
        }
        pause(3_000)
        markedFolders.forEachIndexed { index, folder -> assertTrue("protected chapter ${index + 1} removed", folder.exists()) }

        // A title in a category excluded from removal.
        val (excluded, excludedChapters) = downloadedManga("Excluded", 2, ReadingMode.LEFT_TO_RIGHT)
        val category = runBlocking {
            val name = "Keep $tag"
            Injekt.get<CreateCategoryWithName>().await(name)
            Injekt.get<GetCategories>().await().single { it.name == name }
        }
        runBlocking { Injekt.get<SetMangaCategories>().await(excluded.id, listOf(category.id)) }
        downloadPreferences.removeExcludeCategories.set(setOf(category.id.toString()))
        assertKeptAfterFinishingAndMovingOn(excluded, excludedChapters)

        // A preview leaves nothing behind, and removes nothing.
        val (previewed, previewedChapters) = downloadedManga("Preview", 2, ReadingMode.LEFT_TO_RIGHT)
        assertKeptAfterFinishingAndMovingOn(previewed, previewedChapters, preview = true)

        // Removal off, and "second to last".
        for (slots in listOf(-1, 1)) {
            downloadPreferences.removeAfterReadSlots.set(slots)
            val (other, otherChapters) = downloadedManga("Setting $slots", 2, ReadingMode.LEFT_TO_RIGHT)
            assertKeptAfterFinishingAndMovingOn(other, otherChapters)
        }
    }

    @Test
    fun aSettingChangedBeforeBackDecidesWhatBackRemoves() {
        val device = UiDevice.getInstance(instrumentation)
        // "1 behind": finishing chapter 2 queues chapter 1. Before Back the setting is turned off, made to keep more,
        // or left as it was.
        for ((label, changeTo) in listOf("Never" to -1, "Longer" to 2, "Same" to 1)) {
            downloadPreferences.removeAfterReadSlots.set(1)
            val (manga, chapters) = downloadedManga("Changed $label", 3, ReadingMode.LEFT_TO_RIGHT)
            val folders = chapters.map { folderOf(manga, it) }
            ActivityScenario.launch<ReaderActivity>(readerIntent(manga, chapters[0])).use { scenario ->
                val vm = viewModelOf(scenario)
                waitFor("$label: chapter 1 opens", vm) { vm.openChapter()?.chapter?.id == chapters[0].id }
                readToTheEnd(scenario, vm, chapters[0])
                assertTrue(runBlocking { vm.loadNextChapter() })
                waitFor("$label: chapter 2 opens", vm) { vm.openChapter()?.chapter?.id == chapters[1].id }
                readToTheEnd(scenario, vm, chapters[1])
                waitFor("$label: chapter 1 queued") { chapters[0].id in queuedIds() }
                downloadPreferences.removeAfterReadSlots.set(changeTo)
                device.waitForIdle()
                if (changeTo == -1) screenshot("04-chapter-1-queued-then-removal-turned-off")
                device.pressBack()
            }
            waitFor("$label: Back worked through the queue") { chapters.none { it.id in queuedIds() } }
            if (changeTo == 1) waitFor("$label: chapter 1 removed on Back") { !folders[0].exists() }
            pause(1_000)
            assertEquals("$label: chapter 1 kept", changeTo != 1, folders[0].exists())
            assertEquals("$label: chapter 1 listed as downloaded", changeTo != 1, isDownloaded(manga, chapters[0]))
            assertTrue("$label: chapter 2 kept", folders[1].exists())
            assertTrue("$label: chapter 3 kept", folders[2].exists())
            val saved = savedChapters(manga)
            assertTrue(saved.getValue(chapters[0].id).read && saved.getValue(chapters[1].id).read)
            assertFalse(saved.getValue(chapters[2].id).read)
        }
    }

    @Test
    fun aChapterAddedUnderTheSameFolderNameBeforeBackKeepsTheFolder() {
        downloadPreferences.removeAfterReadSlots.set(0)
        // Folder names without the URL hash (the default; this emulator has it on): a re-upload shares the name.
        downloadPreferences.includeChapterUrlHash.set(false)
        val (manga, chapters) = downloadedManga("Shared", 2, ReadingMode.LEFT_TO_RIGHT)
        val folders = chapters.map { folderOf(manga, it) }
        val chapterRepository = Injekt.get<ChapterRepository>()
        // The chapters-table listener a cleanup watches, as the app uses it.
        val writes = AtomicInteger()
        val watch = ChapterWrites.Database.watch { writes.incrementAndGet() }
        try {
            ActivityScenario.launch<ReaderActivity>(readerIntent(manga, chapters[0])).use { scenario ->
                val vm = viewModelOf(scenario)
                waitFor("chapter 1 opens", vm) { vm.openChapter()?.chapter?.id == chapters[0].id }
                readToTheEnd(scenario, vm, chapters[0])
                assertTrue(runBlocking { vm.loadNextChapter() })
                waitFor("chapter 2 opens", vm) { vm.openChapter()?.chapter?.id == chapters[1].id }
                waitFor("chapter 1 removed while reading", vm) { !folders[0].exists() }
                readToTheEnd(scenario, vm, chapters[1])
                waitFor("chapter 2 queued") { chapters[1].id in queuedIds() }
                // A refresh adds a re-upload of chapter 2: same name, another address, so the same folder name.
                val before = writes.get()
                runBlocking {
                    chapterRepository.addAll(
                        listOf(
                            Chapter.create().copy(
                                mangaId = manga.id,
                                name = chapters[1].name,
                                url = chapters[1].url + "-reupload",
                                chapterNumber = 2.0,
                                sourceOrder = -1L,
                            ),
                        ),
                    )
                }
                waitFor("the listener saw the refresh") { writes.get() > before }
                // A change to the title's categories is told of too.
                val beforeCategories = writes.get()
                runBlocking { Injekt.get<MangaRepository>().setMangaCategories(manga.id, emptyList()) }
                waitFor("the listener saw the category change") { writes.get() > beforeCategories }
                UiDevice.getInstance(instrumentation).waitForIdle()
                screenshot("05-chapter-2-folder-shared-by-a-re-upload-before-back")
                UiDevice.getInstance(instrumentation).pressBack()
            }
            waitFor("Back worked through the queue") { chapters[1].id !in queuedIds() }
            assertTrue("the folder the re-upload answers to is kept", folders[1].exists())
        } finally {
            watch.close()
        }
        val afterClose = writes.get()
        runBlocking { chapterRepository.update(ChapterUpdate(id = chapters[1].id, bookmark = false)) }
        pause(500)
        assertEquals("no longer told once closed", afterClose, writes.get())
    }

    @Test
    fun aFolderThatCantBeRemovedOnBackStaysQueuedAndGoesOnTheNextBack() {
        downloadPreferences.removeAfterReadSlots.set(0)
        // Read earlier and still queued: it goes on the same Back as the one that fails.
        val (earlier, earlierChapters) = downloadedManga("Earlier", 1, ReadingMode.LEFT_TO_RIGHT)
        runBlocking {
            Injekt.get<ChapterRepository>().update(ChapterUpdate(id = earlierChapters[0].id, read = true))
            Injekt.get<DownloadManager>().enqueueChaptersToDelete(listOf(earlierChapters[0].copy(read = true)), earlier)
        }
        val earlierFolder = folderOf(earlier, earlierChapters[0])
        val (manga, chapters) = downloadedManga("Stuck", 2, ReadingMode.LEFT_TO_RIGHT)
        val folders = chapters.map { folderOf(manga, it) }
        try {
            ActivityScenario.launch<ReaderActivity>(readerIntent(manga, chapters[0])).use { scenario ->
                val vm = viewModelOf(scenario)
                waitFor("chapter 1 opens", vm) { vm.openChapter()?.chapter?.id == chapters[0].id }
                readToTheEnd(scenario, vm, chapters[0])
                waitFor("chapter 1 queued") { chapters[0].id in queuedIds() }
                // Its pages can't be removed now, as when storage refuses.
                assertTrue(folders[0].setWritable(false, false))
                assertFalse(File(folders[0], "probe").let { runCatching { it.createNewFile() }.getOrDefault(false) })
                UiDevice.getInstance(instrumentation).pressBack()
            }
            waitFor("the other queued chapter removed on the same Back") { !earlierFolder.exists() }
            pause(2_000)
            assertTrue("chapter 1's folder is still there", folders[0].exists())
            assertTrue("and still queued for another try", chapters[0].id in queuedIds())
            assertFalse(earlierChapters[0].id in queuedIds())
        } finally {
            folders[0].setWritable(true, false)
        }
        // The next Back tries again.
        ActivityScenario.launch<ReaderActivity>(readerIntent(manga, chapters[1])).use { scenario ->
            val vm = viewModelOf(scenario)
            waitFor("chapter 2 opens", vm) { vm.openChapter()?.chapter?.id == chapters[1].id }
            UiDevice.getInstance(instrumentation).waitForIdle()
            screenshot("06-chapter-2-open-before-the-retry")
            UiDevice.getInstance(instrumentation).pressBack()
        }
        waitFor("chapter 1 removed on the next Back") { !folders[0].exists() }
        assertFalse(chapters[0].id in queuedIds())
        assertTrue("chapter 2 (unread) kept", folders[1].exists())
        val saved = savedChapters(manga)
        assertTrue(saved.getValue(chapters[0].id).read)
        assertFalse(saved.getValue(chapters[1].id).read)
    }

    @Test
    fun aPreloadIsRemovedAfterReadingEvenWithRemovalOff() {
        downloadPreferences.removeAfterReadSlots.set(-1)
        val (manga, chapters) = downloadedManga("Preloaded", 2, ReadingMode.LEFT_TO_RIGHT)
        val folders = chapters.map { folderOf(manga, it) }
        exh.download.TemporaryPreloads.add(downloadPreferences, listOf(chapters[0].id))
        ActivityScenario.launch<ReaderActivity>(readerIntent(manga, chapters[0])).use { scenario ->
            val vm = viewModelOf(scenario)
            waitFor("chapter 1 opens", vm) { vm.openChapter()?.chapter?.id == chapters[0].id }
            readToTheEnd(scenario, vm, chapters[0])
            assertTrue(runBlocking { vm.loadNextChapter() })
            waitFor("chapter 2 opens", vm) { vm.openChapter()?.chapter?.id == chapters[1].id }
            pause(1_500)
            UiDevice.getInstance(instrumentation).pressBack()
        }
        waitFor("the preload removed on Back") { !folders[0].exists() }
        assertTrue("chapter 2 kept", folders[1].exists())
        assertFalse(chapters[0].id.toString() in downloadPreferences.temporaryPreloadedChapterIds.get())
    }

    @Test
    fun aDeletedChaptersOldFileIsKeptForItsReplacementAndAVerifiedOneStillGoes() {
        downloadPreferences.removeAfterReadSlots.set(0)
        downloadPreferences.includeChapterUrlHash.set(true)
        val (manga, chapters) = downloadedManga("Replaced", 2, ReadingMode.LEFT_TO_RIGHT)
        val provider = Injekt.get<DownloadProvider>()
        // Both chapters' files under the older name without the URL hash. Chapter 1 replaces a deleted chapter of the
        // same name: the file is the deleted one's, without metadata. Chapter 2's file is its own (its ComicInfo).
        val files = chapters.map { chapter ->
            val legacy = provider.getChapterDirName(chapter.name, chapter.scanlator, chapter.url, includeChapterUrlHash = false)
            File(folderOf(manga, chapter).parentFile, legacy).also { assertTrue(folderOf(manga, chapter).renameTo(it)) }
        }
        assertTrue(File(files[0], "ComicInfo.xml").delete())
        Injekt.get<DownloadCache>().invalidateCache()
        waitFor("the older files count as downloaded") { chapters.all { isDownloaded(manga, it) } }
        ActivityScenario.launch<ReaderActivity>(readerIntent(manga, chapters[0])).use { scenario ->
            val vm = viewModelOf(scenario)
            waitFor("chapter 1 opens", vm) { vm.openChapter()?.chapter?.id == chapters[0].id }
            readToTheEnd(scenario, vm, chapters[0])
            assertTrue(runBlocking { vm.loadNextChapter() })
            waitFor("chapter 2 opens", vm) { vm.openChapter()?.chapter?.id == chapters[1].id }
            waitFor("chapter 1 worked through while reading") { chapters[0].id !in queuedIds() }
            assertTrue("the deleted chapter's file is kept", files[0].exists())
            readToTheEnd(scenario, vm, chapters[1])
            UiDevice.getInstance(instrumentation).waitForIdle()
            screenshot("09-chapter-2-finished-an-older-file-kept-for-chapter-1")
            UiDevice.getInstance(instrumentation).pressBack()
        }
        waitFor("chapter 2's own older file removed on Back") { !files[1].exists() }
        // Acknowledged just after the folder goes.
        waitFor("Back worked through the queue") { queuedIds().isEmpty() }
        assertTrue("the deleted chapter's file is still kept", files[0].exists())
    }

    @Test
    fun aCancelledPreloadDownloadedAgainByHandIsKeptWithRemovalOff() {
        downloadPreferences.removeAfterReadSlots.set(-1)
        val (manga, chapters) = downloadedManga("Kept by hand", 2, ReadingMode.LEFT_TO_RIGHT)
        val folders = chapters.map { folderOf(manga, it) }
        val downloadManager = Injekt.get<DownloadManager>()
        val cache = Injekt.get<DownloadCache>()
        fun preloads() = downloadPreferences.temporaryPreloadedChapterIds.get()
        // Chapter 1 isn't saved yet: its preload is queued (downloads paused, so nothing is fetched), then cancelled.
        val aside = File(root, "aside-${chapters[0].id}")
        assertTrue(folders[0].renameTo(aside))
        cache.invalidateCache()
        waitFor("chapter 1 no longer saved") { !isDownloaded(manga, chapters[0]) }
        downloadManager.pauseDownloads()
        downloadManager.downloadChapters(manga, listOf(chapters[0]), autoStart = false, preload = true)
        waitFor("chapter 1's preload queued and marked") {
            downloadManager.getQueuedDownloadOrNull(chapters[0].id) != null && chapters[0].id.toString() in preloads()
        }
        downloadManager.cancelQueuedDownloads(listOfNotNull(downloadManager.getQueuedDownloadOrNull(chapters[0].id)))
        assertFalse(chapters[0].id.toString() in preloads())
        // Chapter 2 was preloaded earlier and is saved.
        exh.download.TemporaryPreloads.add(downloadPreferences, listOf(chapters[1].id))
        // Preloading turned off; both downloaded by hand (chapter 1's pages saved again here, so nothing is fetched).
        downloadPreferences.preloadWhileReadingOnline.set(false)
        assertTrue(aside.renameTo(folders[0]))
        cache.invalidateCache()
        waitFor("chapter 1 saved again") { isDownloaded(manga, chapters[0]) }
        downloadManager.downloadChapters(manga, chapters)
        assertTrue(chapters.none { it.id.toString() in preloads() })
        assertTrue(chapters.none { downloadManager.getQueuedDownloadOrNull(it.id) != null })
        ActivityScenario.launch<ReaderActivity>(readerIntent(manga, chapters[0])).use { scenario ->
            val vm = viewModelOf(scenario)
            waitFor("chapter 1 opens", vm) { vm.openChapter()?.chapter?.id == chapters[0].id }
            readToTheEnd(scenario, vm, chapters[0])
            assertTrue(runBlocking { vm.loadNextChapter() })
            waitFor("chapter 2 opens", vm) { vm.openChapter()?.chapter?.id == chapters[1].id }
            readToTheEnd(scenario, vm, chapters[1])
            UiDevice.getInstance(instrumentation).waitForIdle()
            screenshot("10-chapter-2-finished-downloads-kept-by-hand")
            UiDevice.getInstance(instrumentation).pressBack()
        }
        pause(3_000)
        assertTrue("chapter 1 downloaded by hand is kept", folders[0].exists())
        assertTrue("chapter 2 downloaded by hand is kept", folders[1].exists())
        assertTrue(queuedIds().isEmpty())
        assertTrue(savedChapters(manga).values.all { it.read })
    }

    private fun queuedIds(): Set<Long> =
        DownloadPendingDeleter(context).getPendingChapters().values.flatten().mapTo(hashSetOf()) { it.id }

    private fun assertKeptAfterFinishingAndMovingOn(manga: Manga, chapters: List<Chapter>, preview: Boolean = false) {
        val folders = chapters.map { folderOf(manga, it) }
        ActivityScenario.launch<ReaderActivity>(readerIntent(manga, chapters[0], preview)).use { scenario ->
            val vm = viewModelOf(scenario)
            waitFor("${manga.ogTitle} opens", vm) { vm.openChapter()?.chapter?.id == chapters[0].id }
            readToTheEnd(scenario, vm, chapters[0], expectRead = !preview)
            assertTrue(runBlocking { vm.loadNextChapter() })
            waitFor("${manga.ogTitle} chapter 2 opens", vm) { vm.openChapter()?.chapter?.id == chapters[1].id }
            pause(3_000)
            assertTrue("${manga.ogTitle}: chapter 1 removed while reading", folders[0].exists())
            UiDevice.getInstance(instrumentation).pressBack()
        }
        pause(3_000)
        // Nothing here asks for removal on Back either: "second to last" would remove chapter 1 only once chapter 2
        // is finished.
        assertTrue("${manga.ogTitle}: chapter 1 removed on Back", folders[0].exists())
        assertTrue("${manga.ogTitle}: chapter 2 removed", folders[1].exists())
    }

    // --- helpers ---

    private fun readerIntent(manga: Manga, chapter: Chapter, preview: Boolean = false) =
        ReaderActivity.newIntent(context, manga.id, chapter.id, preview = preview).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun viewModelOf(scenario: ActivityScenario<ReaderActivity>): ReaderViewModel {
        var vm: ReaderViewModel? = null
        scenario.onActivity { vm = it.viewModel }
        return vm!!
    }

    private fun ReaderViewModel.openChapter() = state.value.viewerChapters?.currChapter

    private fun waitForNext(vm: ReaderViewModel): ReaderChapter {
        var next: ReaderChapter? = null
        waitFor("next chapter preloads", vm) {
            next = vm.state.value.viewerChapters?.nextChapter
            next?.state is ReaderChapter.State.Loaded
        }
        return next!!
    }

    private fun readToTheEnd(
        scenario: ActivityScenario<ReaderActivity>,
        vm: ReaderViewModel,
        chapter: Chapter,
        expectRead: Boolean = true,
    ) {
        readPages(scenario, vm, Int.MAX_VALUE)
        if (expectRead) waitFor("${chapter.name} saved as read", vm) { savedChapters(chapter.mangaId).getValue(chapter.id).read }
    }

    /** Turns the open chapter's pages from the first, as the viewer does, up to [count] pages. */
    private fun readPages(scenario: ActivityScenario<ReaderActivity>, vm: ReaderViewModel, count: Int) {
        val open = vm.openChapter()!!
        val pages = open.pages!!
        for (page in pages.take(count)) {
            scenario.onActivity { vm.state.value.viewer!!.moveToPage(page) }
            waitFor("page ${page.index + 1}", vm) { vm.openChapter() === open && vm.state.value.currentPage == page.index + 1 }
        }
    }

    /** A library title on the fixture source whose chapters are downloaded as folders of synthetic pages. */
    private fun downloadedManga(
        title: String,
        chapters: Int,
        mode: ReadingMode,
        pages: Int = 4,
        url: String = "/kmk-fixture/finished-downloads/$tag/${title.lowercase().replace(' ', '-')}",
    ): Pair<Manga, List<Chapter>> =
        runBlocking {
            val mangaRepository = Injekt.get<MangaRepository>()
            val chapterRepository = Injekt.get<ChapterRepository>()
            val existing = mangaRepository.getMangaByUrlAndSourceId(url, ALPHA)
            val inserted = existing ?: mangaRepository.insertNetworkManga(
                listOf(Manga.create().copy(source = ALPHA, ogTitle = "$title $tag", url = url, initialized = true)),
            ).single()
            // Found as it was, or as a new one is made (unread, no bookmark, page 0): another fixture test may
            // open the same served title later in this emulator session.
            val before = existing?.let { chapterRepository.getChapterByMangaId(it.id) }.orEmpty().associateBy { it.id }
            restoreActions += {
                mangaRepository.update(
                    MangaUpdate(
                        id = inserted.id,
                        favorite = existing?.favorite ?: false,
                        viewerFlags = existing?.viewerFlags ?: 0L,
                    ),
                )
                chapterRepository.getChapterByMangaId(inserted.id).forEach { now ->
                    val was = before[now.id]
                    chapterRepository.update(
                        ChapterUpdate(
                            id = now.id,
                            read = was?.read ?: false,
                            bookmark = was?.bookmark ?: false,
                            lastPageRead = was?.lastPageRead ?: 0L,
                        ),
                    )
                }
            }
            mangaRepository.update(MangaUpdate(id = inserted.id, favorite = true, viewerFlags = mode.flagValue.toLong()))
            val missing = (1..chapters).filter { chapterRepository.getChapterByUrlAndMangaId("$url/chapter-$it", inserted.id) == null }
            chapterRepository.addAll(
                missing.map { number ->
                    Chapter.create().copy(
                        mangaId = inserted.id,
                        name = "Chapter $number",
                        url = "$url/chapter-$number",
                        chapterNumber = number.toDouble(),
                        sourceOrder = (chapters - number).toLong(),
                    )
                },
            )
            val manga = mangaRepository.getMangaById(inserted.id)
            val saved = chapterRepository.getChapterByMangaId(manga.id).sortedBy { it.chapterNumber }
            val provider = Injekt.get<DownloadProvider>()
            val source = Injekt.get<SourceManager>().get(ALPHA)!!
            val mangaDir = provider.getMangaDir(manga, source).getOrThrow()
            for (chapter in saved) {
                val name = provider.getChapterDirName(chapter.name, chapter.scanlator, chapter.url)
                requireNotNull(mangaDir.createDirectory(name)) { "no folder for ${chapter.name}" }
                val dir = File(requireNotNull(mangaDir.uri.path), name)
                assertTrue(dir.isDirectory)
                (1..pages).forEach { image(File(dir, "%03d.png".format(it)), it) }
                // As every download this app makes: the chapter's own address.
                val web = (source as HttpSource).getChapterUrl(
                    SChapter.create().apply {
                        this.url = chapter.url
                        this.name = chapter.name
                    },
                )
                File(dir, "ComicInfo.xml").writeText("<ComicInfo><Series>${manga.ogTitle}</Series><Web>$web</Web></ComicInfo>")
                folders[chapter.id] = dir
                Injekt.get<DownloadCache>().addChapter(name, mangaDir, manga)
            }
            saved.forEach { assertTrue("${it.name} not seen as downloaded", isDownloaded(manga, it)) }
            manga to saved
        }

    @Suppress("UNUSED_PARAMETER")
    private fun folderOf(manga: Manga, chapter: Chapter): File = folders.getValue(chapter.id)

    private fun isDownloaded(manga: Manga, chapter: Chapter) = Injekt.get<DownloadManager>().isChapterDownloaded(
        chapter.name,
        chapter.scanlator,
        chapter.url,
        manga.ogTitle,
        manga.source,
        manga.id,
    )

    private fun savedChapters(manga: Manga) = savedChapters(manga.id)

    private fun savedChapters(mangaId: Long) = runBlocking {
        Injekt.get<ChapterRepository>().getChapterByMangaId(mangaId).associateBy { it.id }
    }

    private fun image(file: File, number: Int) {
        val bitmap = Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.rgb(40 * number % 255, 90, 160))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun screenshot(name: String) {
        val dir = File(context.filesDir, "kfc-finished-downloads-shots").apply { mkdirs() }
        val shot = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pause(ms: Long) = Thread.sleep(ms)

    private fun waitFor(step: String, vm: ReaderViewModel? = null, timeoutMs: Long = 30_000, condition: () -> Boolean) {
        android.util.Log.i(TAG, "waiting: $step")
        val met = runBlocking { withTimeoutOrNull(timeoutMs) { while (!condition()) delay(100) } } != null
        if (!met) {
            val state = vm?.state?.value
            throw AssertionError(
                "Timed out: $step; chapter=${state?.viewerChapters?.currChapter?.chapter?.id} " +
                    "state=${state?.viewerChapters?.currChapter?.state} page=${state?.currentPage}",
            )
        }
    }

    private companion object {
        const val TAG = "ReaderFinishedDownloads"
        const val ALPHA = 910000000000000001L
        const val SERVED = "/kmk-fixture/f2/origin"
    }
}

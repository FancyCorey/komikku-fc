package eu.kanade.tachiyomi.ui.reader

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadPendingDeleter
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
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
import java.util.Properties

/**
 * KMK 0.9.6: chapters queued for removal after reading survive the app being stopped, and the next Back follows the
 * setting as it is then. Run one phase per instrumentation run, the app force-stopped in between:
 * [phase1QueueThenStop], [phase2AfterRestartKeepingMore], [phase3AfterRestartWithRemovalOff]. Synthetic downloads
 * in a private folder on a disposable emulator; phase 3 (or [restore]) puts the settings back.
 */
class ReaderQueuedDownloadRestartDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val base = File(context.filesDir, "kfc-queued-restart")
    private val stateFile = File(base, "state.properties")
    private val root = File(base, "storage")
    private val storage by lazy { Injekt.get<StoragePreferences>().baseStorageDirectory }
    private val downloadPreferences by lazy { Injekt.get<DownloadPreferences>() }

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
    }

    @Test
    fun phase1QueueThenStop() {
        if (stateFile.exists()) restore()
        root.mkdirs()
        val state = Properties()
        if (storage.isSet()) state["storage"] = storage.get()
        state["slots"] = downloadPreferences.removeAfterReadSlots.get().toString()
        state["bookmarked"] = downloadPreferences.removeBookmarkedChapters.get().toString()
        state["changed"] = "true"
        save(state)
        downloadPreferences.removeBookmarkedChapters.set(false)
        useTestStorage()

        val (manga, chapters) = downloadedManga("Restart", 3)
        markRead(chapters[0], chapters[1])
        // Queued as the reader queues them: chapter 1 under "Last read chapter", chapter 2 under "2 behind".
        val manager = Injekt.get<DownloadManager>()
        runBlocking {
            downloadPreferences.removeAfterReadSlots.set(0)
            manager.enqueueChaptersToDelete(listOf(chapters[0].copy(read = true)), manga)
            downloadPreferences.removeAfterReadSlots.set(2)
            manager.enqueueChaptersToDelete(listOf(chapters[1].copy(read = true)), manga)
        }
        // Then the setting is changed to "1 behind": more kept than chapter 1 was queued under, fewer than chapter 2.
        downloadPreferences.removeAfterReadSlots.set(1)
        assertEquals(setOf(chapters[0].id, chapters[1].id), queuedIds())
        state["stage"] = "1"
        state["manga"] = manga.id.toString()
        save(state)
        flush()
    }

    @Test
    fun phase2AfterRestartKeepingMore() {
        val state = load()
        assumeTrue(state["stage"] == "1")
        useTestStorage()
        val manga = mangaOf(state.getProperty("manga").toLong())
        val chapters = savedChapters(manga).values.sortedBy { it.chapterNumber }
        val folders = chapters.map { folderOf(manga, it) }
        // Kept over the restart, with the setting each was queued under.
        assertEquals(setOf(chapters[0].id, chapters[1].id), queuedIds())
        val reasons = DownloadPendingDeleter(context).getQueueReasons()
        assertEquals(0, reasons.getValue(chapters[0].id).slots)
        assertEquals(2, reasons.getValue(chapters[1].id).slots)
        folders.forEach { assertTrue(it.exists()) }

        openThenBack(manga, chapters[2], "07-after-restart-before-back-keeping-more")
        waitFor("chapter 2 removed on Back") { !folders[1].exists() }
        waitFor("Back worked through the queue") { queuedIds().isEmpty() }
        assertTrue("chapter 1 isn't due under \"1 behind\"", folders[0].exists())
        assertTrue(isDownloaded(manga, chapters[0]))
        assertFalse(isDownloaded(manga, chapters[1]))
        assertTrue("chapter 3 (unread) kept", folders[2].exists())
        val saved = savedChapters(manga)
        assertTrue(saved.getValue(chapters[0].id).read && saved.getValue(chapters[1].id).read)
        assertFalse(saved.getValue(chapters[2].id).read)

        // Queued again under "Last read chapter", then removal is turned off before the next restart.
        val (never, neverChapters) = downloadedManga("Never", 2)
        markRead(neverChapters[0])
        runBlocking {
            downloadPreferences.removeAfterReadSlots.set(0)
            Injekt.get<DownloadManager>().enqueueChaptersToDelete(listOf(neverChapters[0].copy(read = true)), never)
        }
        downloadPreferences.removeAfterReadSlots.set(-1)
        state["stage"] = "2"
        state["never"] = never.id.toString()
        save(state)
        flush()
    }

    @Test
    fun phase3AfterRestartWithRemovalOff() {
        val state = load()
        assumeTrue(state["stage"] == "2")
        try {
            useTestStorage()
            val manga = mangaOf(state.getProperty("never").toLong())
            val chapters = savedChapters(manga).values.sortedBy { it.chapterNumber }
            val folders = chapters.map { folderOf(manga, it) }
            assertEquals(setOf(chapters[0].id), queuedIds())
            openThenBack(manga, chapters[1], "08-after-restart-before-back-removal-off")
            waitFor("Back worked through the queue") { queuedIds().isEmpty() }
            pause(1_000)
            assertTrue("chapter 1 kept with removal off", folders[0].exists())
            assertTrue(isDownloaded(manga, chapters[0]))
            assertTrue(folders[1].exists())
            assertTrue(savedChapters(manga).getValue(chapters[0].id).read)
        } finally {
            restore()
        }
    }

    /** Puts the settings back and removes the test folder; safe to run on its own after a failed phase. */
    @Test
    fun restore() {
        val state = load()
        state.getProperty("slots")?.let { downloadPreferences.removeAfterReadSlots.set(it.toInt()) }
        state.getProperty("bookmarked")?.let { downloadPreferences.removeBookmarkedChapters.set(it.toBoolean()) }
        if (state.getProperty("changed") == "true") state.getProperty("storage")?.let { storage.set(it) } ?: storage.delete()
        base.deleteRecursively()
    }

    // --- helpers ---

    private fun useTestStorage() {
        storage.set(Uri.fromFile(root).toString())
        val provider = Injekt.get<DownloadProvider>()
        waitFor("downloads folder moves to the test folder") {
            Injekt.get<StorageManager>().getDownloadsDirectory()?.uri?.path?.startsWith(root.absolutePath) == true &&
                provider.currentSourceFolderRegistration?.liveFolders?.containsKey(ALPHA) == true
        }
    }

    private fun openThenBack(manga: Manga, chapter: Chapter, shot: String) {
        val intent = ReaderActivity.newIntent(context, manga.id, chapter.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
            var vm: ReaderViewModel? = null
            scenario.onActivity { vm = it.viewModel }
            waitFor("${chapter.name} opens") { vm!!.state.value.viewerChapters?.currChapter?.chapter?.id == chapter.id }
            val device = UiDevice.getInstance(instrumentation)
            device.waitForIdle()
            screenshot(shot)
            device.pressBack()
        }
    }

    private fun downloadedManga(title: String, count: Int): Pair<Manga, List<Chapter>> = runBlocking {
        val mangaRepository = Injekt.get<MangaRepository>()
        val chapterRepository = Injekt.get<ChapterRepository>()
        val url = "/kmk-fixture/queued-restart/${System.nanoTime()}/${title.lowercase()}"
        val inserted = mangaRepository.insertNetworkManga(
            listOf(Manga.create().copy(source = ALPHA, ogTitle = "$title ${System.nanoTime()}", url = url, initialized = true)),
        ).single()
        mangaRepository.update(MangaUpdate(id = inserted.id, favorite = true))
        chapterRepository.addAll(
            (1..count).map { number ->
                Chapter.create().copy(
                    mangaId = inserted.id,
                    name = "Chapter $number",
                    url = "$url/chapter-$number",
                    chapterNumber = number.toDouble(),
                    sourceOrder = (count - number).toLong(),
                )
            },
        )
        val manga = mangaRepository.getMangaById(inserted.id)
        val saved = chapterRepository.getChapterByMangaId(manga.id).sortedBy { it.chapterNumber }
        val provider = Injekt.get<DownloadProvider>()
        val mangaDir = provider.getMangaDir(manga, Injekt.get<SourceManager>().get(ALPHA)!!).getOrThrow()
        for (chapter in saved) {
            val name = provider.getChapterDirName(chapter.name, chapter.scanlator, chapter.url)
            requireNotNull(mangaDir.createDirectory(name))
            val dir = File(requireNotNull(mangaDir.uri.path), name)
            (1..3).forEach { image(File(dir, "%03d.png".format(it)), it) }
            Injekt.get<DownloadCache>().addChapter(name, mangaDir, manga)
        }
        saved.forEach { assertTrue(isDownloaded(manga, it)) }
        manga to saved
    }

    private fun mangaOf(id: Long) = runBlocking { Injekt.get<MangaRepository>().getMangaById(id) }

    private fun folderOf(manga: Manga, chapter: Chapter): File {
        val provider = Injekt.get<DownloadProvider>()
        val mangaDir = runBlocking { provider.getMangaDir(manga, Injekt.get<SourceManager>().get(ALPHA)!!).getOrThrow() }
        return File(requireNotNull(mangaDir.uri.path), provider.getChapterDirName(chapter.name, chapter.scanlator, chapter.url))
    }

    private fun markRead(vararg chapters: Chapter) = runBlocking {
        chapters.forEach { Injekt.get<ChapterRepository>().update(ChapterUpdate(id = it.id, read = true)) }
    }

    private fun isDownloaded(manga: Manga, chapter: Chapter) = Injekt.get<DownloadManager>().isChapterDownloaded(
        chapter.name,
        chapter.scanlator,
        chapter.url,
        manga.ogTitle,
        manga.source,
        manga.id,
    )

    private fun savedChapters(manga: Manga) = runBlocking {
        Injekt.get<ChapterRepository>().getChapterByMangaId(manga.id).associateBy { it.id }
    }

    private fun queuedIds(): Set<Long> =
        DownloadPendingDeleter(context).getPendingChapters().values.flatten().mapTo(hashSetOf()) { it.id }

    private fun save(state: Properties) {
        base.mkdirs()
        stateFile.outputStream().use { state.store(it, null) }
    }

    private fun load() = Properties().apply { if (stateFile.exists()) stateFile.inputStream().use(::load) }

    /** The queue is saved with apply(): give it time to reach the disk before the app is stopped. */
    private fun flush() = pause(2_000)

    private fun image(file: File, number: Int) {
        val bitmap = Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.rgb(40 * number % 255, 120, 90))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun screenshot(name: String) {
        val dir = File(context.filesDir, "kfc-finished-downloads-shots").apply { mkdirs() }
        val shot = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pause(ms: Long) = Thread.sleep(ms)

    private fun waitFor(step: String, timeoutMs: Long = 30_000, condition: () -> Boolean) {
        android.util.Log.i(TAG, "waiting: $step")
        val met = runBlocking { withTimeoutOrNull(timeoutMs) { while (!condition()) delay(100) } } != null
        if (!met) throw AssertionError("Timed out: $step")
    }

    private companion object {
        const val TAG = "ReaderQueuedRestart"
        const val ALPHA = 910000000000000001L
    }
}

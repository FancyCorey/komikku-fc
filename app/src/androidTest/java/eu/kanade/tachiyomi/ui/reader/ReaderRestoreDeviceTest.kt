package eu.kanade.tachiyomi.ui.reader

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import exh.ocr.OcrPageFingerprint
import exh.ocr.OcrReaderTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

// KMK: opt in only on a disposable, English-language emulator with no account data. Synthetic Local source
// manga live in the app's private files folder; the storage setting is put back afterwards.
class ReaderRestoreDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val storage by lazy { Injekt.get<StoragePreferences>().baseStorageDirectory }
    private var previousStorage: String? = null
    private var storageChanged = false
    private lateinit var root: File
    private val tag = System.nanoTime().toString()

    @Before
    fun guard() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolatedReader") == "true")
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(context.packageName == "app.komikku.dev")
        val name = android.provider.Settings.Global.getString(context.contentResolver, "device_name")
        assumeTrue(name == "KFC-Reader-Disposable")
        root = File(context.filesDir, "kfc-reader-restore-$tag")
        // A folder left by an interrupted earlier run of this test is not worth restoring; use the default.
        val leftover = Uri.fromFile(File(context.filesDir, "kfc-reader-restore-")).toString()
        previousStorage = storage.get().takeUnless { it.startsWith(leftover) }
        // The app accepts only an existing folder, and applies the change in the background.
        root.mkdirs()
        storageChanged = true
        storage.set(Uri.fromFile(root).toString())
        waitFor {
            Injekt.get<StorageManager>().getLocalSourceDirectory()?.uri?.path?.startsWith(root.absolutePath) == true
        }
    }

    @After
    fun cleanUp() {
        // Only undo what this test changed; a skipped test leaves storage alone.
        if (storageChanged) previousStorage?.let { storage.set(it) } ?: storage.delete()
        if (::root.isInitialized) root.deleteRecursively()
    }

    private fun image(file: File) {
        val bitmap = Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A Local source manga folder; chapter files are made by [make]. Returns the manga and its chapters. */
    private fun localManga(title: String, chapters: List<String>, make: (File, String) -> Unit): Pair<Manga, List<Chapter>> =
        runBlocking {
            val folder = "$title $tag"
            val dir = File(root, "local/$folder").apply { mkdirs() }
            chapters.forEach { make(dir, it) }
            val manga = Injekt.get<MangaRepository>().insertNetworkManga(
                listOf(Manga.create().copy(source = LocalSource.ID, ogTitle = folder, url = folder)),
            ).single()
            val saved = Injekt.get<ChapterRepository>().addAll(
                chapters.mapIndexed { index, chapter ->
                    Chapter.create().copy(
                        mangaId = manga.id,
                        name = chapter.substringBeforeLast('.'),
                        url = "$folder/$chapter",
                        chapterNumber = index + 1.0,
                        sourceOrder = (chapters.size - 1 - index).toLong(),
                    )
                },
            )
            manga to saved.sortedBy { it.chapterNumber }
        }

    // Eight pages: the pager preloads the next chapter only within the last five pages.
    private fun pages(dir: File, chapter: String) {
        val folder = File(dir, chapter).apply { mkdirs() }
        (1..8).forEach { image(File(folder, "%03d.png".format(it))) }
    }

    private fun ReaderViewModel.savedSnapshot(): Map<String, Any?> {
        val field = ReaderViewModel::class.java.getDeclaredField("savedState").apply { isAccessible = true }
        val handle = field.get(this) as SavedStateHandle
        return handle.keys().associateWith { handle.get<Any?>(it) }
    }

    private fun ReaderViewModel.currentIds() = state.value.manga?.id to state.value.viewerChapters?.currChapter?.chapter?.id

    private fun waitFor(timeoutMs: Long = 30_000, condition: () -> Boolean) = runBlocking {
        withTimeout(timeoutMs) { while (!condition()) delay(100) }
    }

    private fun adjacentLoadJob(vm: ReaderViewModel): kotlinx.coroutines.Job? {
        val field = ReaderViewModel::class.java.getDeclaredField("adjacentLoadJob").apply { isAccessible = true }
        return field.get(vm) as? kotlinx.coroutines.Job
    }

    /** What Android hands a new process: the saved state only, and the original intent. */
    private fun restoreInNewViewModel(
        saved: Map<String, Any?>,
        intentManga: Long,
        intentChapter: Long,
        ocrTarget: OcrReaderTarget? = null,
    ): Pair<Result<Boolean>, Pair<Long?, Long?>> = runBlocking {
        val restored = ReaderViewModel(SavedStateHandle(saved))
        val result = restored.init(intentManga, intentChapter, null, ocrTarget = ocrTarget)
        result to restored.currentIds()
    }

    @Test
    fun processDeathAfterAnIntentRouteChangeReopensTheSavedEdition() {
        val (a, aChapters) = localManga("Restore A", listOf("Chapter 1", "Chapter 2"), ::pages)
        val (b, bChapters) = localManga("Restore B", listOf("Chapter 1", "Chapter 2"), ::pages)
        val intent = ReaderActivity.newIntent(context, a.id, aChapters[0].id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val saved = ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
            var vm: ReaderViewModel? = null
            scenario.onActivity { vm = it.viewModel }
            waitFor { vm!!.currentIds() == a.id to aChapters[0].id }
            // Opens the other edition through the reader's route commit (openFromIntent). The in-reader alternate
            // switch is exercised by ReaderAlternateSwitchDeviceTest.
            runBlocking { vm!!.openFromIntent(b.id, bChapters[1].id, null) }
            waitFor { vm!!.currentIds() == b.id to bChapters[1].id }
            vm!!.savedSnapshot()
        }
        val (result, ids) = restoreInNewViewModel(saved, a.id, aChapters[0].id)
        assertEquals(Result.success(true), result)
        assertEquals("Saved edition and chapter", b.id to bChapters[1].id, ids)
    }

    @Test
    fun processDeathAfterLeavingTheOcrChapterReopensTheSavedChapter() {
        val (a, chapters) = localManga("Restore OCR", listOf("Chapter 1", "Chapter 2"), ::pages)
        val intent = ReaderActivity.newIntent(context, a.id, chapters[0].id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val saved = ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
            var vm: ReaderViewModel? = null
            scenario.onActivity { vm = it.viewModel }
            waitFor { vm!!.currentIds() == a.id to chapters[0].id }
            // Move on to chapter 2 the way the reader does, then take what Android would save.
            assertTrue("Next chapter not opened", runBlocking { vm!!.loadNextChapter() })
            waitFor { vm!!.currentIds() == a.id to chapters[1].id }
            vm!!.savedSnapshot()
        }
        assertEquals("Saved chapter in the handle", chapters[1].id, saved["chapter_id"])
        // The intent still names the OCR page in chapter 1. Any fingerprint: the restored chapter must not be
        // checked against the OCR page at all.
        val ocr = OcrReaderTarget(LocalSource.ID, chapters[0].id, 0, OcrPageFingerprint("synthetic", 0L, 0L))
        val (result, ids) = restoreInNewViewModel(saved, a.id, chapters[0].id, ocrTarget = ocr)
        assertEquals(Result.success(true), result)
        assertEquals("Saved chapter, not the OCR chapter", a.id to chapters[1].id, ids)
    }

    @Test
    fun backWhileTheNextChapterLoadsKeepsTheCurrentPage() {
        // Chapter 2 is an archive with so many entries that opening it takes seconds, like a slow source.
        val (manga, chapters) = localManga("Slow", listOf("Chapter 1", "Chapter 2.cbz")) { dir, chapter ->
            if (chapter.endsWith(".cbz")) slowArchive(File(dir, chapter)) else pages(dir, chapter)
        }
        val device = UiDevice.getInstance(instrumentation)
        // Start on page 4, so a reset to the first page would show.
        val intent = ReaderActivity.newIntent(context, manga.id, chapters[0].id, page = 3)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
            var vm: ReaderViewModel? = null
            scenario.onActivity { vm = it.viewModel }
            waitFor { vm!!.currentIds() == manga.id to chapters[0].id && vm!!.state.value.currentPage == 4 }
            device.waitForIdle()
            val page = vm!!.state.value.currentPage
            assertEquals("Opened on page 4", 4, page)
            // The reader's Next chapter button, from the menu a centre tap opens.
            device.click(device.displayWidth / 2, device.displayHeight / 2)
            val next = device.wait(Until.findObject(By.desc("Next chapter")), 10_000)
            assertTrue("Next chapter button missing", next != null)
            next.click()
            waitFor { vm!!.state.value.isLoadingAdjacentChapter }
            waitFor { adjacentLoadJob(vm!!) != null } // registered just after the dialog state
            val load = adjacentLoadJob(vm!!)
            assertTrue("Loading dialog missing", device.wait(Until.hasObject(By.text("Loading…")), 5_000))
            device.pressBack()
            assertTrue("Back left the loading dialog open", device.wait(Until.gone(By.text("Loading…")), 3_000))
            assertEquals("Current chapter kept", manga.id to chapters[0].id, vm!!.currentIds())
            assertEquals("Current page kept", page, vm!!.state.value.currentPage)
            assertTrue("Reader closed by Back", scenario.state != androidx.lifecycle.Lifecycle.State.DESTROYED)
            // The cancelled load may keep running in the background; wait until that job has finished, then
            // check that it did not replace the chapter or page.
            waitFor(120_000) { load!!.isCompleted }
            device.waitForIdle()
            Thread.sleep(1_000)
            assertEquals("Cancelled load published", manga.id to chapters[0].id, vm!!.currentIds())
            assertEquals("Page moved by the cancelled load", page, vm!!.state.value.currentPage)
            assertTrue("Dialog came back", !device.hasObject(By.text("Loading…")))
        }
    }

    private fun slowArchive(file: File) {
        val png = File(root, "page.png").also(::image).readBytes()
        java.util.zip.ZipOutputStream(file.outputStream().buffered()).use { zip ->
            zip.setLevel(0)
            repeat(ENTRIES) { index ->
                zip.putNextEntry(java.util.zip.ZipEntry("%06d.png".format(index)))
                zip.write(png)
                zip.closeEntry()
            }
        }
    }

    private companion object {
        const val ENTRIES = 150_000
    }
}

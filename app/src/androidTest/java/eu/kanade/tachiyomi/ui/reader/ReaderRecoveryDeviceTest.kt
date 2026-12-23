package eu.kanade.tachiyomi.ui.reader

import android.content.Intent
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK: opt in only on a disposable, English-language emulator with no account data.
class ReaderRecoveryDeviceTest {
    @Test
    fun unavailableSourceOffersRecoveryAfterRetry() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolatedReader") == "true")
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue(context.packageName == "app.komikku.dev")
        val name = android.provider.Settings.Global.getString(context.contentResolver, "device_name")
        assumeTrue(name == "KFC-Reader-Disposable")
        val device = UiDevice.getInstance(instrumentation)
        val chapter = runBlocking {
            val manga = Manga.create().copy(
                source = 917000000123L,
                ogTitle = "Offline reader test",
                url = "/offline-reader-" + System.nanoTime(),
            )
            val saved = Injekt.get<MangaRepository>().insertNetworkManga(listOf(manga)).single()
            val entry = Chapter.create().copy(mangaId = saved.id, name = "Chapter 1", url = "/chapter/1")
            Injekt.get<ChapterRepository>().addAll(listOf(entry)).single()
        }
        val intent = ReaderActivity.newIntent(context, chapter.mangaId, chapter.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
            assertTrue("Retry missing", device.wait(Until.hasObject(By.text("Retry")), 30000))
            assertTrue("Missing extension mislabeled", device.hasObject(By.text("Source not installed")))
            device.findObject(By.text("Retry")).click()
            device.waitForIdle()
            assertTrue("Alternate missing", device.wait(Until.hasObject(By.text("Try another source")), 30000))
            assertTrue("Retry lost", device.hasObject(By.text("Retry")))
            scenario.recreate()
            assertTrue("Retry after recreation", device.wait(Until.hasObject(By.text("Retry")), 30000))
            device.waitForIdle()
            device.findObject(By.text("Back")).click()
            instrumentation.waitForIdleSync()
            assertTrue("Reader stayed open", device.wait(Until.gone(By.text("Retry")), 10000))
        }
    }
}

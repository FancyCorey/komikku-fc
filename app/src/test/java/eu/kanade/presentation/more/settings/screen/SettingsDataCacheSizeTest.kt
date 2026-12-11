package eu.kanade.presentation.more.settings.screen

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.PreferenceItem
import eu.kanade.tachiyomi.data.cache.CacheClearResult
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.cache.PagePreviewCache
import eu.kanade.tachiyomi.data.cache.clearCacheEntries
import exh.util.FakePreferenceStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import tachiyomi.domain.library.service.LibraryPreferences
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30])
class SettingsDataCacheSizeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS")
    fun cacheRowsConfirmIndependentlyAndDownloadCleanupStartsImmediately() {
        val chapters = mockk<ChapterCache> {
            every { readableSize } returnsMany listOf("20 MB", "0 B")
            every { clearWithResult() } returns CacheClearResult(deleted = 4, incomplete = false)
        }
        val previews = mockk<PagePreviewCache> {
            every { readableSize } returnsMany listOf("1 MB", "0 B")
            every { clearWithResult() } returns CacheClearResult(deleted = 2, incomplete = false)
        }
        var downloadCleanups = 0
        compose.setContent {
            CleanupRows(chapters, previews) { downloadCleanups++ }
        }

        val chapter = "Clear chapter cache"
        val preview = "Clear page preview cache"
        awaitSize(chapter, "20 MB")
        awaitSize(preview, "1 MB")
        val messages = listOf(
            chapter to "temporary copies of chapter pages",
            preview to "temporary page previews",
        )
        for ((title, message) in messages) {
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithText(message, substring = true).assertIsDisplayed()
            compose.onNodeWithText("You keep your downloads and reading progress.", substring = true)
                .assertIsDisplayed()
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Clear").assertDoesNotExist()
        }
        verify(exactly = 0) {
            chapters.clearWithResult()
            previews.clearWithResult()
        }
        assertEquals(0, downloadCleanups)

        compose.onNodeWithText(chapter).performClick()
        compose.onNodeWithText("Clear").performClick()
        awaitSize(chapter, "0 B")
        assertEquals("Cache cleared, 4 files deleted", ShadowToast.getTextOfLatestToast().toString())
        awaitSize(preview, "1 MB")
        verify(exactly = 1) { chapters.clearWithResult() }
        verify(exactly = 0) { previews.clearWithResult() }

        compose.onNodeWithText(preview).performClick()
        compose.onNodeWithText("Clear").performClick()
        awaitSize(preview, "0 B")
        verify(exactly = 1) {
            chapters.clearWithResult()
            previews.clearWithResult()
        }
        verify(exactly = 2) {
            chapters.readableSize
            previews.readableSize
        }
        assertEquals(0, downloadCleanups)

        compose.onNodeWithText("Delete downloads outside library").performClick()
        compose.onNodeWithText("Clear").assertDoesNotExist()
        assertEquals(1, downloadCleanups)
    }

    @Test
    fun cleanupCountsRefusedAndFailedEntriesButIgnoresCacheBookkeeping() {
        val journal = arrayOf("journal", "journal.tmp", "journal.bkp", "a".repeat(32) + ".0.tmp")
        val empty = CacheClearResult(deleted = 0, incomplete = false)
        assertEquals(empty, clearCacheEntries(journal) { throw AssertionError("Unexpected removal of $it") })
        val failed = CacheClearResult(deleted = 0, incomplete = true)
        assertEquals(failed, clearCacheEntries(null) { true })
        val busy = "b".repeat(32)
        val broken = "c".repeat(32)
        val saved = "d".repeat(32)
        assertEquals(failed, clearCacheEntries(arrayOf("$busy.0")) { false })
        assertEquals(failed, clearCacheEntries(arrayOf("$broken.0")) { throw IOException("unavailable") })

        val names = journal + arrayOf("$busy.0", "$broken.0", "$saved.0")
        val result = clearCacheEntries(names) { key ->
            when (key) {
                busy -> false
                broken -> throw IOException("unavailable")
                saved -> true
                else -> throw AssertionError("Unexpected removal of $key")
            }
        }
        assertEquals(CacheClearResult(deleted = 1, incomplete = true), result)
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun partialClearRefreshesOnlyItsOwnSizeAfterReopeningSettings() {
        val visible = mutableStateOf(true)
        val started = AtomicBoolean()
        val resume = CountDownLatch(1)
        val size = AtomicReference("20 MB")
        val chapters = mockk<ChapterCache> {
            every { readableSize } answers { size.get() }
            every { clearWithResult() } answers {
                started.set(true)
                check(resume.await(15, TimeUnit.SECONDS))
                size.set("3 MB")
                CacheClearResult(deleted = 2, incomplete = true)
            }
        }
        val previews = mockk<PagePreviewCache> {
            every { readableSize } returns "1 MB"
            every { clearWithResult() } returns CacheClearResult(deleted = 0, incomplete = true)
        }
        compose.setContent {
            if (visible.value) CleanupRows(chapters, previews) {}
        }

        val chapter = "Clear chapter cache"
        val preview = "Clear page preview cache"
        try {
            awaitSize(chapter, "20 MB")
            awaitSize(preview, "1 MB")
            compose.onNodeWithText(chapter).performClick()
            compose.onNodeWithText("Clear").performClick()
            compose.waitUntil(timeoutMillis = 5_000L) { started.get() }
            compose.runOnIdle { visible.value = false }
            compose.onNodeWithText(chapter).assertDoesNotExist()
            compose.runOnIdle { visible.value = true }
            awaitSize(chapter, "20 MB")
            awaitSize(preview, "1 MB")
        } finally {
            resume.countDown()
        }

        awaitSize(chapter, "3 MB")
        assertEquals(
            "The cache was only partly cleared. Try again.",
            ShadowToast.getTextOfLatestToast().toString(),
        )
        verify(exactly = 2) { previews.readableSize }

        compose.onNodeWithText(preview).performClick()
        compose.onNodeWithText("Clear").performClick()
        compose.waitUntil(timeoutMillis = 5_000L) {
            compose.onAllNodes(hasText("Used: 1 MB")).fetchSemanticsNodes().isNotEmpty() &&
                ShadowToast.getTextOfLatestToast().toString() == "Error occurred while clearing"
        }
        awaitSize(preview, "1 MB")
        verify(exactly = 3) { chapters.readableSize }
    }

    @Composable
    private fun CleanupRows(chapters: ChapterCache, previews: PagePreviewCache, onDeleteOutsideLibrary: () -> Unit) {
        MaterialTheme {
            val group = SettingsDataScreen.storageCleanupGroup(
                libraryPreferences = remember { LibraryPreferences(FakePreferenceStore()) },
                chapterCache = lazyOf(chapters),
                pagePreviewCache = lazyOf(previews),
                onDeleteOutsideLibrary = onDeleteOutsideLibrary,
            )
            Column {
                group.preferenceItems.filterIsInstance<Preference.PreferenceItem.TextPreference>().forEach {
                    PreferenceItem(item = it, highlightKey = null)
                }
            }
        }
    }

    private fun awaitSize(title: String, size: String) {
        val row = hasText(title) and hasText("Used: $size")
        compose.waitUntil(timeoutMillis = 5_000L) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(row).assertIsDisplayed()
    }

    @Test
    fun readsOffMainAndRefreshesOnlyTheClearedCacheEvenAfterSizeFailure() {
        val refresh = mutableIntStateOf(0)
        val chapterSize = AtomicReference<String?>()
        val previewSize = AtomicReference<String?>()
        val previewReads = AtomicInteger()
        val chapterReads = AtomicInteger()
        val readOnMain = AtomicBoolean()
        compose.setContent {
            val ui = Thread.currentThread()
            val generation = refresh.intValue
            val chapter = rememberCacheReadableSize(generation) {
                if (Thread.currentThread() === ui) readOnMain.set(true)
                chapterReads.incrementAndGet()
                when (generation) {
                    0 -> "20 MB"
                    1 -> throw IOException("size unavailable")
                    else -> "0 B"
                }
            }
            val preview = rememberCacheReadableSize(0) {
                if (Thread.currentThread() === ui) readOnMain.set(true)
                previewReads.incrementAndGet()
                "1 MB"
            }
            SideEffect {
                chapterSize.set(chapter)
                previewSize.set(preview)
            }
        }

        compose.waitUntil(timeoutMillis = 5_000L) { chapterSize.get() == "20 MB" && previewSize.get() == "1 MB" }
        compose.runOnIdle { refresh.intValue++ }
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 5_000L) { chapterReads.get() == 2 && chapterSize.get() == null }
        compose.runOnIdle { refresh.intValue++ }
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 5_000L) { chapterSize.get() == "0 B" }
        assertFalse(readOnMain.get())
        assertEquals(3, chapterReads.get())
        assertEquals(1, previewReads.get())
        assertEquals("1 MB", previewSize.get())
    }
}

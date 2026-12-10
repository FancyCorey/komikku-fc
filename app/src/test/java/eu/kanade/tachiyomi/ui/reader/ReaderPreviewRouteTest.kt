package eu.kanade.tachiyomi.ui.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Wiring checks complement the real ViewModel preview/normal request regression. */
class ReaderPreviewRouteTest {
    @Test
    fun `comparison reads return the chosen chapter to the active reader`() {
        val source = File("src/main/java/exh/recs/bestversion/BestVersionCompareScreen.kt").readText()
        val play = source.substringAfter("fun playChapter(").substringBefore("val trialTargets =")
        val handback = play.substringAfter("if (!preview && returnSelection) {").substringBefore("launchingChapter = true")

        assertTrue(play.contains("if (!preview && returnSelection) {"))
        assertTrue(handback.contains("finishWithSelection(context, target.manga.id, target.chapter.url)"))
        assertTrue(handback.contains("return"))
        assertFalse(handback.contains("startActivity"))
        assertFalse(handback.contains("updateMangaFromRemote"))
        assertTrue(source.contains("onRead = { target, page -> playChapter(target, preview = false, page = page) }"))
        assertTrue(source.contains("playChapter(BestVersionTrialTarget(manga, chapter), preview = false)"))
    }

    @Test
    fun `full preview and the legacy comparison stay separate from reader handback`() {
        val source = File("src/main/java/exh/recs/bestversion/BestVersionCompareScreen.kt").readText()
        val legacy = source.split("onOpenReader = { manga, chapter ->").drop(1)
        assertEquals(1, legacy.size)
        val handback = legacy.single().substringBefore("} else {")
        assertTrue(handback.contains("if (returnSelection)"))
        assertTrue(handback.contains("screenModel.selectManualChapter(key, chapter)"))
        assertTrue(handback.contains("screenModel.openFullscreenCandidate(key)"))
        assertFalse(handback.contains("startActivity"))
        assertFalse(handback.contains("updateMangaFromRemote"))
        assertTrue(source.contains("onFullPreview = { target, page -> playChapter(target, preview = true, page = page) }"))
        assertTrue(source.contains("ReaderActivity.newIntent(context, target.manga.id, localChapter.id, page, preview)"))
    }
}

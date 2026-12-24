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
        val handback = play.substringAfter("} else if (!preview && returnSelection) {", "").substringBefore("} else {")
        val reader = File("src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt").readText()

        assertTrue(play.substringBefore("} else if (!preview && returnSelection) {").contains("if (localChapter == null)"))
        assertTrue(handback.contains("finishWithSelection(context, target.manga.id, target.chapter.url, page)"))
        assertFalse(handback.contains("startActivity"))
        assertFalse(handback.contains("updateMangaFromRemote"))
        assertTrue(source.contains("putExtra(eu.kanade.tachiyomi.ui.main.MainActivity.EXTRA_ALTERNATE_SOURCE_PAGE, it)"))
        assertTrue(reader.contains("getIntExtra(MainActivity.EXTRA_ALTERNATE_SOURCE_PAGE, -1)"))
        assertTrue(reader.contains("viewModel.acceptAlternateSourceSearchResult(mangaId, chapterUrl, page)"))
        assertTrue(source.contains("onRead = { target, page -> playChapter(target, preview = false, page = page) }"))
        assertTrue(source.contains("playChapter(BestVersionTrialTarget(manga, chapter), preview = false)"))
    }

    @Test
    fun `full preview and the legacy comparison stay separate from reader handback`() {
        val source = File("src/main/java/exh/recs/bestversion/BestVersionCompareScreen.kt").readText()
        val legacy = source.split("onOpenReader = openReader@{ manga, chapter ->").drop(1)
        assertEquals(1, legacy.size)
        val handback = legacy.single().substringBefore("} else {")
        assertTrue(handback.contains("if (returnSelection)"))
        assertTrue(handback.contains("if (state.comparisonChapter(key)?.url != chapter.url) return@openReader"))
        assertFalse(handback.contains("screenModel.selectManualChapter("))
        assertTrue(handback.contains("screenModel.openFullscreenCandidate(key)"))
        assertFalse(handback.contains("startActivity"))
        assertFalse(handback.contains("updateMangaFromRemote"))
        assertTrue(legacy.single().substringBefore("readerScope.launch {").contains("if (launchingChapter) return@openReader"))
        assertTrue(source.contains("onFullPreview = { target, page -> playChapter(target, preview = true, page = page) }"))
        assertTrue(source.contains("ReaderActivity.newIntent(context, target.manga.id, localChapter.id, page, preview)"))
    }
}

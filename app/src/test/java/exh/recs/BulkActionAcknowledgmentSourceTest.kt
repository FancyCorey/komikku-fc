package exh.recs

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class BulkActionAcknowledgmentSourceTest {
    @Test
    fun `For You bulk actions snapshot targets clear selection and await feedback`() {
        val source = source("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt")
        assertTrue(source.contains("val targets = selectedManga.values.toList()"))
        assertTrue(source.contains("selectedManga = ForYouSelectionPolicy.clear()"))
        assertTrue(source.contains("val outcome = screenModel.rateSelected(targets, rating)"))
        assertTrue(source.contains("val outcome = screenModel.markSelectedNotInterested(targets)"))
        assertTrue(source.contains("val (outcome, cleared) = screenModel.clearSelectedRatings(targets)"))
        assertTrue(source.contains("showBulkActionFeedback(context"))
    }

    @Test
    fun `cross-source follow-up is gated on confirmed success`() {
        val source = source("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt")
        assertTrue(source.contains("if (single != null && outcome.successCount > 0)"))
        assertTrue(source.contains("pendingRateOtherVersions = single.id to rating"))
        assertTrue(source.contains("onDismissRequest = { pendingRateOtherVersions = null }"))
    }

    @Test
    fun `For You opens confirmation before clearing ratings and offers Undo for cleared rows`() {
        val source = source("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt")
        val action = source.substringAfter("onClearRatingSelected = {").substringBefore("onFindBestVersionSelected")
        assertTrue(action.contains("ratingsToClear = selectedManga.values.toList()"))
        assertTrue(!action.contains("clearSelectedRatings("))

        val dialog = source.substringAfter("ratingsToClear?.let { targets ->")
            .substringBefore("ForYouStartupTrace.mark")
        assertTrue(dialog.contains("onDismissRequest = { ratingsToClear = null }"))
        assertTrue(dialog.contains("MangaTasteKey(target.source, target.url) !in exclusions"))
        assertTrue(dialog.indexOf("onClear = clear@{") in 0 until dialog.indexOf("screenModel.clearSelectedRatings(targets)"))
        assertTrue(dialog.contains("screenModel.restoreClearedRatings(cleared)"))
    }

    private fun source(path: String): String = File(path).also {
        assertTrue(it.isFile, "expected source file at $path")
    }.readText()
}

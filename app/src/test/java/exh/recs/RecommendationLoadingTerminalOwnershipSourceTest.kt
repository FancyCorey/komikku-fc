package exh.recs

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class RecommendationLoadingTerminalOwnershipSourceTest {
    @Test
    fun `recommendation loader terminates offline and empty profile states`() {
        val model = source("src/main/java/exh/recs/BrowsePersonalRecommendationsScreenModel.kt")
        val failure = model.substringAfter("private fun failLoad(").substringBefore("\n    }")
        assertTrue(failure.contains("if (state.checkingEligibility)"))
        assertTrue(failure.contains("state.withoutSourceRows("))
        assertTrue(failure.contains("state.withoutLoadingRows()"))
        assertTrue(failure.contains("verified.settled().copy(loadFailed = true)"))
        val settled = BrowsePersonalRecommendationsScreenModel.State(
            queuedRetrySourceIds = setOf(1L),
            activeRetrySourceIds = setOf(2L),
        ).settled()
        assertTrue(!settled.isLoading && settled.queuedRetrySourceIds.isEmpty() && settled.activeRetrySourceIds.isEmpty())
        assertTrue(model.contains("profileIsEmpty = false"))
        assertTrue(model.contains("isOffline = false"))
        val offline = model.substringAfter("return latest.settled().copy(").substringBefore("\n            )")
        assertTrue(offline.contains("isOffline = true"))
        assertTrue(offline.contains("items = latest.items.mapValues { it.value.filterCards() }"))
        assertTrue(offline.contains("profileIsEmpty = emptyProfile"))
        val empty = model.substringBefore("profileIsEmpty = true,").substringAfterLast("it.withoutSourceRows(")
        assertTrue(empty.contains(".settled().copy("))
        assertTrue(empty.contains("combinedResult = null") && empty.contains("combinedDetailResult = null"))
        assertTrue(model.contains("profileIsEmpty = true,"))
    }

    @Test
    fun `recommendation renderer distinguishes loading offline empty and no results`() {
        val screen = source("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt")
        assertTrue(screen.contains("state.isOffline"))
        assertTrue(screen.contains("state.isLoading"))
        assertTrue(screen.contains("state.isLoading && state.items.isEmpty()"))
        assertTrue(screen.contains("state.profileIsEmpty"))
        assertTrue(screen.contains("settledPresentation == ForYouSettledPresentation.NoMatches"))
        assertTrue(screen.contains("stringResource(KMR.strings.rec_for_you_offline)"))
    }

    @Test
    fun `visible exposure is guarded by generation and settled result policy`() {
        val model = source("src/main/java/exh/recs/BrowsePersonalRecommendationsScreenModel.kt")
        val tab = source("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt")
        assertTrue(model.contains("lastExposureRecordedGeneration"))
        assertTrue(model.contains("RecommendationExposureCapturePolicy.shouldRecord"))
        assertTrue(tab.contains("LaunchedEffect(state.resultGeneration, allDone, rowsReady)"))
        assertTrue(tab.contains("onVisibleResultsRendered(topPicks + sourceCards)"))
    }

    private fun source(path: String): String = File(path).also {
        assertTrue(it.isFile, "expected source file at $path")
    }.readText()
}

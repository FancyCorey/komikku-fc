package exh.recs

import org.junit.jupiter.api.Assertions.assertFalse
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
        assertTrue(offline.contains("items = latest.items.mapValues { it.value.filterCards(retained) }"))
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
    fun `visible exposure follows settled on-screen cards and grouping keeps the whole settled feed`() {
        val model = source("src/main/java/exh/recs/BrowsePersonalRecommendationsScreenModel.kt")
        val tab = source("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt")
        assertTrue(model.contains("RecommendationExposureCapturePolicy.isSettled"))
        assertTrue(model.contains("recorded.add(it)"))
        // A failed write releases its cards, and no path records the whole feed unfiltered.
        assertTrue(model.contains("recorded.removeAll(newlyShown.keys)"))
        assertFalse(model.contains("fun recordVisibleExposure() ="))
        assertTrue(tab.contains("modifier = Modifier.trackForYouFeedInWindow(visibleRows)"))
        // Exposure comes from the on-screen tracker, never from the list of every loaded card.
        val report = tab.substringAfter("ReportSettledVisibleCards(")
        assertTrue(report.length < tab.length)
        assertTrue(report.substringBefore(")").contains("active = allDone && rowsReady"))
        assertTrue(tab.contains("onVisible = onVisibleResultsRendered"))
        assertFalse(tab.contains("onVisibleResultsRendered(settledCards)"))
        assertTrue(tab.contains("TrackForYouRow(visibleRows, \"top_picks\", rowState, combinedShown.result)"))
        assertTrue(tab.contains("TrackForYouRow(visibleRows, source.id, rowState, shown.result)"))
        // Grouping still gathers the settled feed off the UI thread and waits for a quiet feed.
        val settled = tab.substringAfter("LaunchedEffect(state.resultGeneration, IdentityKey(display), useFocusedResults, allDone, rowsReady)")
        assertTrue(settled.length < tab.length)
        val group = settled.indexOf("onGroupWhenIdle(settledCards)")
        assertTrue(settled.indexOf("if (!allDone || !rowsReady) return@LaunchedEffect") in 0 until group)
        assertTrue(settled.indexOf("withContext(kotlinx.coroutines.Dispatchers.Default)") in 0 until group)
        assertTrue(settled.indexOf("awaitFeedIdle(") in 0 until group)
    }

    private fun source(path: String): String = File(path).also {
        assertTrue(it.isFile, "expected source file at $path")
    }.readText()
}

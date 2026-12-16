package eu.kanade.presentation.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK -->
/**
 * Source-level assertions proving each `KmkEmptyStateIllustration(...)` call site sits inside its
 * intended semantic branch and nowhere else -- specifically that it is textually absent from the
 * loading/success branches of the same file. A full Compose UI test harness (Robolectric or device
 * instrumentation) is not used here, per this project's standing preference for narrow JVM-only tests;
 * this is the source-level assertion alternative used here to prove each illustration appears only in
 * its intended branch.
 *
 * These are deliberately coarse (line-range / substring checks on the raw file text, not an AST parse)
 * -- they exist to catch a call site being added to (or accidentally left in) the wrong branch during a
 * future edit, not to fully verify runtime behavior. Reads relative to the `app` module directory,
 * which is Gradle's default working directory for `:app:testDebugUnitTest`.
 */
class KmkEmptyStateIntegrationSourceAssertionsTest {

    private fun readSource(path: String): String {
        val file = File(path)
        assertTrue(file.exists(), "expected source file at $path (relative to the app module directory) -- did it move?")
        return file.readText()
    }

    /** The exact substring every wired call site uses -- makes intent obvious in failure messages. */
    private fun assertIllustrationOnlyBetween(source: String, artwork: String, mustContainMarker: String, mustNotContain: List<String>) {
        val callSiteCount = Regex("KmkEmptyStateIllustration\\(").findAll(source).count()
        assertTrue(callSiteCount >= 1, "expected at least one KmkEmptyStateIllustration(...) call for $artwork")

        val markerIndex = source.indexOf(mustContainMarker)
        assertTrue(markerIndex >= 0, "expected to find the anchor '$mustContainMarker' near the $artwork call site")

        mustNotContain.forEach { forbidden ->
            // The forbidden branch text and the illustration call must never appear in the same
            // conditional block -- approximated here by requiring the forbidden branch's own source
            // slice (found independently) not to itself contain "KmkEmptyStateIllustration(".
            val forbiddenIndex = source.indexOf(forbidden)
            if (forbiddenIndex >= 0) {
                val nextBranchBoundary = source.indexOf("\n        state.", forbiddenIndex + forbidden.length)
                    .takeIf { it > 0 } ?: (forbiddenIndex + 400).coerceAtMost(source.length)
                val forbiddenSlice = source.substring(forbiddenIndex, nextBranchBoundary.coerceAtMost(source.length))
                assertFalse(
                    forbiddenSlice.contains("KmkEmptyStateIllustration("),
                    "did not expect $artwork's illustration inside the '$forbidden' branch",
                )
            }
        }
    }

    @Test
    fun `For You illustrates only an empty profile and settled no matches`() {
        val source = readSource("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt")
        val content = source.substringAfter("fun PersonalRecommendationsContent(")
            .substringBefore("private fun ForYouSelectionBottomBar(")
        val markers = listOf(
            "state.loadFailed && state.items.isEmpty() && state.combinedResult == null -> {",
            "state.isOffline && state.items.isEmpty() && state.combinedResult == null -> {",
            "state.isLoading && state.items.isEmpty() -> {",
            "state.profileIsEmpty -> {",
            "\n        else -> {",
        )
        val starts = markers.map { marker ->
            content.indexOf(marker).also { assertTrue(it >= 0, "expected For You branch '$marker'") }
        }
        assertTrue(starts.zipWithNext().all { (first, next) -> first < next }, "expected recovery before empty-state artwork")
        val (error, offline, loading, emptyProfile) = starts.zipWithNext { start, end -> content.substring(start, end) }
        val noMatchesStart = content.indexOf("if (settledPresentation == ForYouSettledPresentation.NoMatches) {", starts.last())
        assertTrue(noMatchesStart >= 0, "expected a settled no-matches branch in the feed")
        val noMatchesEnd = content.indexOf("\n            } else {", noMatchesStart)
        assertTrue(noMatchesEnd > noMatchesStart, "expected the feed branch after no matches")
        val noMatches = content.substring(noMatchesStart, noMatchesEnd)

        assertTrue(Regex("""ForYouLoadFailure\(\s*onRefresh""").containsMatchIn(error), "load failure must offer refresh")
        assertTrue(offline.contains("rec_for_you_offline") && offline.contains("onClick = onRefresh"), "offline must offer refresh")
        val placeholder = source.substringAfter("private fun ForYouLoading(").substringBefore("\n}")
        assertTrue(loading.contains("ForYouLoading("), "initial loading must show the feed placeholder")
        assertTrue(placeholder.contains("LinearProgressIndicator(Modifier.fillMaxWidth())"), "initial loading must show progress")
        assertTrue(placeholder.contains(".background(tint,"), "loading must retain the feed silhouette")
        for ((name, branch) in listOf("load failure" to error, "offline" to offline, "loading" to loading)) {
            assertFalse(branch.contains("KmkEmptyStateIllustration("), "unexpected artwork during $name")
        }
        for ((name, branch) in listOf("empty profile" to emptyProfile, "no matches" to noMatches)) {
            assertTrue(Regex("""ForYouRefreshableEmpty\(\s*onRefresh""").containsMatchIn(branch), "$name must still pull to refresh")
        }
        val artwork = Regex("artwork\\s*=\\s*KmkEmptyStateArtwork\\.FOR_YOU\\b")
        assertEquals(1, artwork.findAll(emptyProfile).count(), "empty profile artwork")
        assertEquals(1, artwork.findAll(noMatches).count(), "settled no-matches artwork")
        assertEquals(2, artwork.findAll(source).count(), "For You artwork must be confined to those two branches")
    }

    @Test
    fun `Action history uses the History tab icon only when the list is empty`() {
        val source = readSource("src/main/java/exh/util/EvaluationModeActionHistoryScreen.kt")
        val historyTab = readSource("src/main/java/eu/kanade/tachiyomi/ui/history/HistoryTab.kt")
        val historyIcon = "R.drawable.anim_history_enter"

        assertTrue(historyTab.contains(historyIcon))
        val emptyBranchIndex = source.indexOf("if (rows.isEmpty()) {")
        val elseBranchIndex = source.indexOf("} else {", emptyBranchIndex)
        val iconIndex = source.indexOf(historyIcon)
        assertTrue(emptyBranchIndex >= 0 && emptyBranchIndex < iconIndex && iconIndex < elseBranchIndex)
        assertTrue(source.substring(iconIndex, elseBranchIndex).contains("contentDescription = null"))
    }

    @Test
    fun `Source Evaluation illustration is wired only into the past-evaluations-empty branch, setup and diagnostics untouched`() {
        val source = readSource("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt")

        assertTrue(source.contains("state.evaluations.isEmpty() && queueState.isIdle"))
        assertTrue(source.contains("KmkEmptyStateArtwork.SOURCE_EVALUATION"))
        // Setup/diagnostics sections must still be present, unreplaced.
        assertTrue(source.contains("run_header"))
        assertTrue(source.contains("candidate_diagnostics"))
        assertTrue(source.contains("repo_unavailable"))
        // The illustration must not appear inside the running-evaluation progress card branch.
        assertIllustrationOnlyBetween(
            source,
            artwork = "SOURCE_EVALUATION",
            mustContainMarker = "KmkEmptyStateArtwork.SOURCE_EVALUATION",
            mustNotContain = listOf("if (queueState.isRunning) {"),
        )
    }

    @Test
    fun `Find Best Version illustration is shown only after an empty staged search completes`() {
        val source = readSource("src/main/java/exh/recs/bestversion/BestVersionCompareScreen.kt")

        val completedEmptyBranch = "if (allCandidates.isEmpty() && state.searchProgress == state.searchTotal) {"
        val pendingEmptyBranch = "} else if (allCandidates.isEmpty()) {"
        assertTrue(source.contains(completedEmptyBranch))
        assertTrue(source.contains(pendingEmptyBranch))
        assertTrue(source.contains("KmkEmptyStateArtwork.FIND_BEST_VERSION_UNAVAILABLE"))
        assertTrue(source.contains("} else {"), "the non-empty candidates-rendering branch must still exist")
        val emptyBranchIndex = source.indexOf(completedEmptyBranch)
        val illustrationIndex = source.indexOf("KmkEmptyStateArtwork.FIND_BEST_VERSION_UNAVAILABLE")
        val pendingBranchIndex = source.indexOf(pendingEmptyBranch, emptyBranchIndex)
        val candidatesBranchIndex = source.indexOf("} else {", pendingBranchIndex + pendingEmptyBranch.length)
        assertTrue(emptyBranchIndex < illustrationIndex && illustrationIndex < pendingBranchIndex)
        assertTrue(pendingBranchIndex < candidatesBranchIndex)
    }

    @Test
    fun `Reader Schedule illustration is wired only into windows-isEmpty, add-window action stays present`() {
        val source = readSource("src/main/java/eu/kanade/presentation/reader/ReaderScheduleDialog.kt")

        assertTrue(source.contains("if (windows.isEmpty()) {"))
        assertTrue(source.contains("KmkEmptyStateArtwork.READER_SCHEDULE"))
        assertTrue(source.contains("openAddFlow() }"), "the add-window action must remain present and reachable")
        val emptyBranchIndex = source.indexOf("if (windows.isEmpty()) {")
        val illustrationIndex = source.indexOf("KmkEmptyStateArtwork.READER_SCHEDULE")
        val addButtonIndex = source.indexOf("openAddFlow() }")
        assertTrue(emptyBranchIndex < illustrationIndex, "illustration must be inside the isEmpty() branch")
        assertTrue(illustrationIndex < addButtonIndex, "the add-window action must remain immediately after, not buried below a large illustration")
    }

    @Test
    fun `EmptyScreen preserves the random error face fallback when no illustration is supplied`() {
        val source = readSource("../presentation-core/src/main/java/tachiyomi/presentation/core/screens/EmptyScreen.kt")

        assertTrue(source.contains("illustration: (@Composable () -> Unit)? = null"))
        assertTrue(source.contains("if (illustration != null) {"))
        assertTrue(source.contains("getRandomErrorFace()"), "the fallback face generator must be unchanged")
    }
}
// KMK <--

package exh.recs.evaluation

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.ForYouNestedVisit
import exh.recs.ForYouSearchSettings
import exh.recs.MangaTasteKey
import exh.recs.SeenMangaKey
import exh.recs.filterVisibleCandidates
import exh.recs.forYouCacheInputs
import exh.util.FakePreferenceStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.RatedMangaVisibility
import java.io.File

// KMK -->
/**
 * Source-level integration guard for the transient per-source error path.
 *
 * The JVM test suite does not provide a Compose device harness here. This assertion keeps the
 * existing queue-state field and the user-visible summary branch coupled, while the device fixture
 * verifies the actual rendered route separately.
 */
class SourceEvaluationErrorSummaryContractTest {
    @Test
    fun failureHelpDoesNotParseSourceHistoryOnTheFeedUiThread() {
        val feed = File("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt").readText()
        val section = feed.substringAfter("val sourceFitStats = if (failedSourceIds.isEmpty())").substringBefore("val canRetrySources")
        assertTrue(section.contains("emptyMap()"))
        assertTrue(section.indexOf("Dispatchers.IO") in 0 until section.indexOf("SourceFitStatsStore.parse"))
        assertEquals(1, feed.split("SourceFitStatsStore.parse").size - 1)
    }

    @Test
    fun `summary renders a bounded localized count for transient source errors`() {
        val screen = File("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt").readText()
        val plurals = File("../i18n-kmk/src/commonMain/moko-resources/base/plurals.xml").readText()

        assertTrue(screen.contains("if (queueState.errorCount > 0)"))
        assertTrue(screen.contains("KMR.plurals.source_evaluation_error_count"))
        assertTrue(screen.contains("count = queueState.errorCount"))
        assertTrue(plurals.contains("name=\"source_evaluation_error_count\""))
    }

    @Test
    fun `evaluation result row keeps primary and expanded details on shared vertical rhythm`() {
        val screen = File("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt").readText()

        assertTrue(
            screen.contains(
                """Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),""",
            ),
        )
        assertTrue(
            screen.contains(
                "Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall))",
            ),
        )
        assertTrue(
            screen.contains(
                "KMR.strings.source_evaluation_catalogue_sample_sources,",
            ) && screen.contains(
                "style = MaterialTheme.typography.bodySmall,",
            ),
        )
    }

    @Test
    fun `past evaluations use the bounded progressive reveal policy`() {
        val screen = File("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt").readText()

        assertTrue(screen.contains("TasteSuggestionVisibilityPolicy.DEFAULT_VISIBLE"))
        assertTrue(screen.contains("items = visiblePastEvaluations"))
        assertTrue(screen.contains("KMR.plurals.taste_settings_tag_group_show_n_more"))
        assertTrue(screen.contains("KMR.strings.taste_settings_tag_group_show_fewer"))
        assertTrue(!screen.contains("TasteSuggestionVisibilityPolicy.canShowAll(sortedEvaluations.size"))
        assertTrue(!screen.contains("pastEvaluationsVisibleCount = sortedEvaluations.size"))
    }

    @Test
    fun `past evaluations use the shared section header hierarchy`() {
        val screen = File("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt").readText()

        // v0.8.25: the management actions moved to Troubleshooting (see SourceEvaluationPagesSourceTest)
        assertTrue(!screen.contains("screenModel::toggleManagementSection"))
        assertTrue(screen.contains("SectionHeader(stringResource(KMR.strings.source_evaluation_past_results))"))
        assertTrue(screen.contains("screenModel::requestClearAllEvaluations"))
    }

    @Test
    fun `evaluation actions use button semantics and phases use localized labels`() {
        val screen = File("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt").readText()
        val strings = File("../i18n-kmk/src/commonMain/moko-resources/base/strings.xml").readText()

        assertTrue(screen.contains("onClickLabel = label"))
        assertTrue(screen.contains("role = Role.Button"))
        assertTrue(screen.contains("sourceEvaluationPhaseLabel(queueState.currentPhase)"))
        assertTrue(!screen.contains("queueState.currentPhase.name"))
        assertTrue(strings.contains("name=\"source_evaluation_phase_loading_sources\""))
        assertTrue(strings.contains("name=\"source_evaluation_phase_cleanup\""))
    }

    @Test
    fun `For You consumes a nested visit once even when disposal also records the push`() {
        val visit = ForYouNestedVisit()
        assertFalse(visit.consumeReturn())
        visit.leftHome()
        visit.leftHome()
        assertTrue(visit.consumeReturn())
        assertFalse(visit.consumeReturn())

        val tab = File("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt").readText()
        assertTrue(tab.contains("if (navigator.lastItem != HomeScreen) screenModel.nestedVisit.leftHome()"))
        assertTrue(tab.contains("screenModel.reloadAfterNestedVisit()"))
        val model = File("src/main/java/exh/recs/BrowsePersonalRecommendationsScreenModel.kt").readText()
        val reload = model.substringAfter("fun reloadAfterNestedVisit() {").substringBefore("private suspend fun readFeedInputs()")
        assertTrue("readFeedInputs() == shown" in reload, "a return compares the reader's choices first")
        assertTrue("if (unchanged) recheckShownCards(mutableState.value) else requestLoad(forceRefresh = false)" in reload)
    }

    @Test
    fun `unchanged inputs reuse a slate but relaxing rated visibility or changing discovery invalidates it`() {
        val preferences = SourcePreferences(FakePreferenceStore())
        val liked = MangaTaste(1L, 7L, "/a", "A", MangaRating.LIKE.value, 0L, 0L)
        val hidden = MangaTaste(2L, 7L, "/b", "B", MangaRating.NOT_INTERESTED.value, 0L, 0L)
        val ratings = listOf(liked, hidden)
        fun key(rows: List<MangaTaste> = ratings, visibility: RatedMangaVisibility = RatedMangaVisibility.HIDE_ALL_RATED) =
            ForYouSearchSettings(preferences, constrained = false).forYouCacheInputs(rows, visibility)

        val original = key()
        assertEquals(original, key(ratings.reversed()))
        assertNotEquals(original, key(visibility = RatedMangaVisibility.HIDE_DISLIKED_ONLY))
        assertNotEquals(original, key(listOf(hidden)))
        assertNotEquals(original, key(listOf(liked, hidden.copy(url = "/c"))))
        assertNotEquals(original, key(listOf(liked.copy(rating = hidden.rating), hidden.copy(rating = liked.rating))))
        val latest = preferences.recommendationLatestExplorationEnabled()
        latest.set(!latest.get())
        assertNotEquals(original, key())
        val beforePercent = key()
        val percent = preferences.recommendationLatestExplorationPercent()
        percent.set(percent.get() + 1)
        assertNotEquals(beforePercent, key())
        val beforeEffort = key()
        val effort = preferences.recommendationDiscoveryEffortLevel()
        effort.set(if (effort.get() == "extended") "standard" else "extended")
        assertNotEquals(beforeEffort, key())
    }

    @Test
    fun `offline eligibility keeps the unrelated card when other retained titles become unavailable`() {
        val cards = (1L..5L).map { Manga.create().copy(id = it, source = 7L, url = "/$it") }
        val liked = MangaTaste(1L, 7L, "/1", "A", MangaRating.LIKE.value, 0L, 0L)
        val visible = filterVisibleCandidates(
            candidates = cards,
            tasteByKey = mapOf(MangaTasteKey(7L, "/1") to liked),
            visibility = RatedMangaVisibility.HIDE_ALL_RATED,
            seenKeys = setOf(SeenMangaKey(7L, "/2")),
            knownIds = setOf(3L),
            minChapterCount = 5,
            chapterCounts = mapOf(4L to 2L, 5L to 8L),
        )
        assertEquals(listOf(cards.last()), visible)
    }
}
// KMK <--

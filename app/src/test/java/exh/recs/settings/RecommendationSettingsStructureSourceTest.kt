package exh.recs.settings

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Guards the shared section contract and the five destination navigation surfaces. */
class RecommendationSettingsStructureSourceTest {

    private fun readSource(path: String): String {
        val file = File(path)
        assertTrue(file.exists(), "expected source file at $path")
        return file.readText()
    }

    @Test
    fun `the repeating quick-access tab row is retired and the edge panel keeps the six destinations`() {
        val source = readSource("src/main/java/exh/recs/settings/RecommendationSettingsSharedComponents.kt")

        assertTrue(!source.contains("fun RecommendationSettingsQuickAccessRow("), "the tab row must not return")
        assertTrue(source.contains("RecommendationSettingsQuickAccessDestination.entries"))
    }

    @Test
    fun `detail destinations expose the shared app-bar actions and source evaluation keeps host actions`() {
        val screens = listOf(
            "RecommendationSourcePrioritySettingsScreen.kt",
            "RecommendationTasteTagsSettingsScreen.kt",
            "RecommendationNonInstalledDiscoverySettingsScreen.kt",
            "RecommendationDiagnosticsSettingsScreen.kt",
        )

        screens.forEach { name ->
            val source = readSource("src/main/java/exh/recs/settings/$name")
            assertTrue(
                !source.contains("RecommendationSettingsQuickAccessRow("),
                "$name must not carry a repeating navigation row",
            )
            assertTrue(
                source.contains("onHome = openForYou"),
                "$name must expose the shared For You app-bar action",
            )
        }

        val sourceEvaluation = readSource("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt")
        assertTrue(
            sourceEvaluation.contains("RecommendationSettingsDetailActions("),
            "SourceEvaluationScreen must keep its host/search action surface",
        )
        assertTrue(
            sourceEvaluation.contains("onHome = if (hideForYouTab) null else openForYou"),
            "SourceEvaluationScreen must keep its conditional For You app-bar action",
        )
    }

    @Test
    fun `suggestions keep their count below a single screen title`() {
        val screen = readSource("src/main/java/exh/recs/settings/RecommendationNonInstalledDiscoverySettingsScreen.kt")
        assertTrue(screen.contains("titleContent = { Text(stringResource(KMR.strings.rec_settings_index_discovery)) }"))
        assertTrue(screen.contains("KMR.plurals.rec_settings_summary_sources_to_try"))
        assertTrue(!screen.contains("KMR.strings.rec_sources_to_try_header"))
    }

    @Test
    fun `every source menu uses the shared reactions, where picking the current one clears it`() {
        val source = readSource("src/main/java/exh/recs/settings/RecommendationSettingsSharedComponents.kt")
        val extensions = readSource("src/main/java/eu/kanade/presentation/browse/ExtensionsScreen.kt")
        val menu = readSource("src/main/java/exh/recs/sourceprefs/SourceReactionMenu.kt")
        assertTrue(Regex("""SourceReactionMenuItems\(""").findAll(source).count() == 2, "both source menus use the shared reactions")
        assertTrue(extensions.contains("SourceReactionMenuItems("), "Suggested for you rows in Extensions use them too")
        assertTrue(menu.contains("onReact(if (isSelected) RecommendationSourcePreference.NEUTRAL else option)"))
        assertTrue(menu.contains("semantics { selected = isSelected }"))
        assertTrue(source.contains("exh.recs.sourceprefs.reactionLabel(reaction)"))
    }

    @Test
    fun `numeric recommendation settings use the shared bounded control and policy owners`() {
        val diagnostics = readSource("src/main/java/exh/recs/settings/RecommendationDiagnosticsSettingsScreen.kt")
        val taste = readSource("src/main/java/exh/recs/settings/RecommendationTasteTagsSettingsScreen.kt")
        val model = readSource("src/main/java/exh/recs/settings/RecommendationsSettingsScreenModel.kt")

        assertTrue(diagnostics.contains("BoundedIntPreferenceRow("))
        listOf(
            "ForYouResultBudgetPolicy.MIN",
            "GroupPreviewBudgetPolicy.MIN",
            "RecommendationEnrichmentCapPolicy.MIN",
            "SameMangaMatchSettings.MIN_RESULT_CAP",
            "SameMangaMatchSettings.MIN_SAMPLE_SIZE",
        ).forEach { owner ->
            assertTrue(diagnostics.contains(owner), "diagnostics must use policy owner $owner")
        }
        assertTrue(taste.contains("BoundedIntPreferenceRow("))
        assertTrue(taste.contains("RecommendationMinChapterCountPolicy.MIN"))
        listOf(
            "RecommendationEnrichmentCapPolicy.resolve",
            "SameMangaMatchSettings.clampResultCap",
            "SameMangaMatchSettings.clampSampleSize",
        ).forEach { resolver ->
            assertTrue(model.contains(resolver), "model must resolve through $resolver")
        }
    }

    @Test
    fun `numeric settings expose units and only editable rows have an edit action`() {
        val path = "src/main/java/exh/recs/settings"
        val diagnostics = readSource("$path/RecommendationDiagnosticsSettingsScreen.kt")
        val search = readSource("$path/RecommendationSettingsSearchScreen.kt")
        val taste = readSource("$path/RecommendationTasteTagsSettingsScreen.kt")
        val editor = readSource("$path/RecommendationSettingsSharedComponents.kt")
            .substringAfter("internal fun BoundedIntPreferenceRow(")
            .substringBefore("// KMK <--")

        assertTrue(diagnostics.contains("R.string.kmk_followup_5_for_you_results"))
        assertTrue(search.contains("R.string.kmk_followup_5_for_you_results"))
        assertTrue(!diagnostics.contains("valueLabel = { it.toString() }"))
        assertTrue(taste.contains("R.plurals.kmk_followup_5_chapters"))
        assertTrue(editor.contains("onPreferenceClick = if (enabled)"))
        assertTrue(editor.contains("if (showDialog && enabled)"))
        assertTrue(editor.contains("Icons.Default.Edit"))
        assertTrue(editor.contains("!enabled -> stringResource(MR.strings.off)"))
    }

    @Test
    fun `evaluation accounting stays in For You Sources and out of the For You feed`() {
        val feed = readSource("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt")
        val sources = readSource("src/main/java/exh/recs/settings/RecommendationSettingsSharedComponents.kt")
        val sourcePriority = readSource("src/main/java/exh/recs/settings/RecommendationSourcePrioritySettingsScreen.kt")

        assertTrue(
            !feed.contains("rec_for_you_source_evaluated_candidates"),
            "the recommendation feed must not expose diagnostic evaluation counts",
        )
        assertTrue(
            sourcePriority.contains("rec_for_you_source_evaluated_candidates"),
            "Source status ordering must retain the evaluation count",
        )
        assertTrue(
            sources.contains("overflow = TextOverflow.Ellipsis") && sources.contains("modifier = Modifier.fillMaxWidth()"),
            "source names must retain a full-width readable line above diagnostic badges",
        )
        assertTrue(
            sources.contains("val statusLine = ") && sources.contains("text = statusLine") &&
                !sources.contains("rec_for_you_source_evaluated_candidates"),
            "compact source priority status must not be crowded with diagnostic candidate counts",
        )
        assertTrue(
            sourcePriority.contains("state.sourceStatuses[src.id]?.evaluatedCount") &&
                sourcePriority.contains("rec_for_you_source_evaluated_candidates"),
            "source status ordering must expose the candidate count without changing source priority",
        )
    }
}

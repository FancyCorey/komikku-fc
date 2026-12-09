package exh.recs.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Host contract for the mounted Sources To Try route; this does not claim rendered-device proof. */
class SourcesToTryRouteContractTest {

    private fun readSource(path: String): String {
        val file = File(path)
        assertTrue(file.exists(), "expected source file at $path")
        return file.readText()
    }

    @Test
    fun `mounted route keeps search sort selection bulk recovery and navigation owners`() {
        val route = readSource("src/main/java/exh/recs/settings/RecommendationNonInstalledDiscoverySettingsScreen.kt")

        listOf(
            "SourcesToTrySearchAndSort.search",
            "SourcesToTrySearchAndSort.sort",
            "screenModel.toggleSuggestionSelected(suggestion)",
            "screenModel.installSelectedSuggestions(visibleSuggestions)",
            "screenModel.cancelSuggestionInstall(suggestion)",
            "screenModel::cancelBulkSuggestionInstall",
            "screenModel::retrySuggestionInstallFailures",
            "screenModel::dismissSuggestionInstallFeedback",
            "navigateUp = navigateUp,",
            "rememberRecommendationSettingsNavigateUp(navigator)",
        ).forEach { contract ->
            assertTrue(route.contains(contract), "Sources To Try route must retain $contract")
        }
    }

    @Test
    fun `count below the toolbar follows filtered results while searching`() {
        val route = readSource("src/main/java/exh/recs/settings/RecommendationNonInstalledDiscoverySettingsScreen.kt")
        val countRow = route.substringAfter("item(key = \"sources_to_try_header\") {", "")
            .substringBefore("state.suggestionInstallFeedback?.let")

        assertTrue(
            Regex(
                """val displayedSuggestionCount = if \(fromExtensions \|\| isSearching\) \{\s*filteredSuggestions\.size\s*\} else \{\s*state\.nonInstalledSuggestions\.size\s*\}""",
            ).containsMatchIn(route),
            "See all and search count the filtered results. Collapsing the settings list keeps its total.",
        )
        assertTrue(
            Regex(
                """pluralStringResource\(\s*KMR\.plurals\.rec_settings_summary_sources_to_try,\s*count = displayedSuggestionCount,\s*displayedSuggestionCount,?\s*\)""",
            ).containsMatchIn(countRow),
            "The visible count uses displayedSuggestionCount for both the plural and the number.",
        )
        val titleKey = "KMR.strings.rec_settings_index_discovery"
        assertTrue(route.contains("titleContent = { Text(stringResource($titleKey)) }"))
        assertEquals(1, Regex.fromLiteral(titleKey).findAll(route).count(), "The toolbar owns the only title.")
    }

    @Test
    fun `empty suggestions and unmatched searches keep distinct messages`() {
        val route = readSource("src/main/java/exh/recs/settings/RecommendationNonInstalledDiscoverySettingsScreen.kt")
        val list = route.substringAfter("LazyColumn(state = lazyListState", "")
        assertTrue(route.contains("state.nonInstalledSuggestions.any(SuggestedExtensions::isEligible)"))
        val noSuggestions = list.substringAfter("if (!hasSuggestions) {", "")
            .substringBefore("} else {")
        assertTrue(noSuggestions.contains("item(key = \"sources_to_try_empty\")"))
        assertTrue(noSuggestions.contains("stringResource(KMR.strings.rec_sources_to_try_empty)"))

        val noMatches = list.substringAfter("if (isSearching && filteredSuggestions.isEmpty()) {", "")
            .substringBefore("items(")
        assertTrue(noMatches.contains("item(key = \"sources_to_try_search_empty\")"))
        assertTrue(noMatches.contains("stringResource(MR.strings.no_results_found)"))
        assertTrue(noMatches.contains("return@LazyColumn"), "An unmatched search skips suggestion rows and bulk actions.")
    }

    @Test
    fun `suggestion cards keep generic Evaluation Mode labels and complete overflow actions`() {
        val shared = readSource("src/main/java/exh/recs/settings/RecommendationSettingsSharedComponents.kt")
        val card = shared.substringAfter("internal fun SourceSuggestionItem(", "").substringBefore("\n}")
        val overflow = card.substringAfter("DropdownMenu(expanded = showMenu,", "")

        listOf(
            "val evaluationModeEnabled = rememberEvaluationModeEnabled()",
            "text = if (evaluationModeEnabled) {",
            "EvaluationModeFormatter.sourceLabel(suggestion.evaluationSourceKey)",
            "val repoNameLabel = if (evaluationModeEnabled) {",
            "EvaluationModeFormatter.repoLabel(suggestion.displayRepoName)",
            "Button(onClick = onInstall, enabled = installEnabled && !isInstalling)",
            "if (isInstalling && onCancelInstall != null)",
            "TextButton(onClick = onCancelInstall)",
            "Icons.Outlined.MoreVert",
        ).forEach { contract ->
            assertTrue(card.contains(contract), "suggestion card must retain $contract")
        }
        listOf(
            "onDismiss()",
            "SourceReactionMenuItems(",
            "onReact(it)",
            "onMarkQualityPoor()",
            "onMarkQualityExplicit()",
            "if (isQualityDisliked || isQualityExplicit)",
        ).forEach { contract ->
            assertTrue(overflow.contains(contract), "suggestion overflow must retain $contract")
        }

        val clearMenu = overflow.substringAfter("KMR.strings.source_quality_clear_mark))", "")
            .substringBefore("if (confirmClearMark)")
        assertTrue(clearMenu.contains("confirmClearMark = true"), "the menu must ask before clearing a mark")
        assertFalse(clearMenu.contains("onClearQualityMark"), "opening the dialog must not clear the mark")
        val confirmation = overflow.substringAfter("if (confirmClearMark) {", "").substringBefore("val reactionLabel")
        listOf(
            "ClearDataConfirmationDialog(",
            "KMR.strings.source_quality_clear_mark_title",
            "onDismissRequest = { confirmClearMark = false }",
            "onClear = onClearQualityMark",
        ).forEach { contract ->
            assertTrue(confirmation.contains(contract), "the source mark confirmation must retain $contract")
        }

        val route = readSource("src/main/java/exh/recs/settings/RecommendationNonInstalledDiscoverySettingsScreen.kt")
        val mountedCard = route.substringAfter("SourceSuggestionItem(", "").substringBefore("modifier = Modifier.animateItem()")
        listOf(
            "screenModel.installSuggestion(suggestion)",
            "onCancelInstall = if (state.isBulkInstallingSuggestions)",
            "screenModel.cancelSuggestionInstall(suggestion)",
            "installEnabled = !state.isBulkInstallingSuggestions",
            "screenModel.dismissSuggestion(suggestion)",
            "reaction = reaction,",
            "onReact = { screenModel.setAvailableSourcePreference(suggestion, it) },",
            "screenModel.markAvailableSourceQualityPoor(suggestion)",
            "screenModel.markAvailableSourceQualityExplicit(suggestion)",
            "screenModel.clearAvailableSourceQualityMark(suggestion)",
        ).forEach { contract ->
            assertTrue(mountedCard.contains(contract), "mounted suggestion card must retain $contract")
        }
    }
}

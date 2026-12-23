package exh.recs.evaluation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * v0.8.25: the three jobs the Source evaluation screen used to hold now live where they belong, on the page itself and not
 * behind a row that opens another screen: trying sources (Find new sources), Source match (Your taste), and the diagnostics
 * plus Reset and clear (Troubleshooting). The evaluation screen keeps only the first job.
 */
class SourceEvaluationPagesSourceTest {

    @Test
    fun `Extensions keeps discovery and opens the refresh choices directly`() {
        val extensions = File("src/main/java/eu/kanade/presentation/browse/ExtensionsScreen.kt").readText()
        assertEquals("Suggested sources for you", value("rec_hub_suggested_sources"))
        assertTrue(extensions.contains("RecommendationNonInstalledDiscoverySettingsScreen(fromExtensions = true)"))
        assertTrue(extensions.contains("SourceEvaluationScreen(anchor = \"two_checks\")"))
        assertTrue(extensions.contains("SourceEvaluationScreen(anchor = \"two_checks\", openRefresh = true)"))
        assertTrue(screen.contains("mutableStateOf(openRefresh)"))
        assertTrue(screen.contains("refreshSuggestionsRowState(state)"))
        assertTrue(screen.contains("pendingRefresh = false"))
        assertTrue(screen.contains("val resolvedAnchor = if (fromNotification || openRefresh)"))
        assertTrue(screen.contains("queueState.isTerminal -> \"summary\""))
        assertTrue(screen.contains("showUpdateResults && state.queueState.isIdle && refreshState != RefreshSuggestionsRowState.NOTHING"))
        assertTrue(screen.contains("SourceEvaluationUpdateResultsDialog("))
    }

    private val screen = File("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt").readText()
    private val strings = File("../i18n-kmk/src/commonMain/moko-resources/base/strings.xml").readText()
    private val troubleshooting = File("src/main/java/exh/recs/settings/RecommendationDiagnosticsSettingsScreen.kt").readText()
    private val taste = File("src/main/java/exh/recs/settings/RecommendationTasteTagsSettingsScreen.kt").readText()
    private fun value(name: String) = strings.substringAfter("name=\"$name\">").substringBefore("</string>")
    private val find = File("src/main/java/exh/recs/settings/FindNewSourcesScreen.kt").readText()

    @Test
    fun `the evaluation screen has no tab row, no modes, and only the try-sources job`() {
        assertFalse(screen.contains("PrimaryTabRow"))
        assertFalse(screen.contains("SourceEvaluationMode"))
        assertFalse(screen.contains("PAGE_DIAGNOSTICS"))
        assertTrue(screen.contains("item(key = \"start_button\")"))
        assertTrue(screen.contains("item(key = \"refresh_suggestions\")"))
        assertFalse(screen.contains("item(key = \"diagnostics_header\")"))
        assertTrue(find.contains("navigator.push(SourceEvaluationScreen())"), "Find new sources opens the try-sources screen")
    }

    @Test
    fun `installer settings and Update results are on Find new sources, not at the bottom of the evaluation page`() {
        assertTrue(find.contains("sourceEvaluationUpdateItems(evalState"))
        assertTrue(find.contains("sourceEvaluationInstallerItems(evalState, evalModel)"))
        assertTrue(find.contains("SourceEvaluationUpdateResultsDialog("))
        assertTrue(find.contains("SourceCheckScreen(anchor)"), "settings search can pass its anchor to the screen")
        val content = screen.substringBefore("fun sourceEvaluationInstallerKeys")
        listOf("installer_header", "installer_mode", "shizuku_setup", "refresh_suggestions", "stale_reassess_complete")
            .forEach { assertFalse(content.contains("item(key = \"$it\")"), "$it must no longer be on the evaluation page") }
        assertTrue(content.contains("item(key = \"start_button\")"), "the run and its results stay")
        val search = File("src/main/java/exh/recs/settings/RecommendationSettingsSearchScreen.kt").readText()
        assertTrue(search.contains("FindNewSourcesScreen(anchor = \"installer_header\")"))
        assertTrue(search.contains("FindNewSourcesScreen(anchor = \"refresh_suggestions\")"))
    }

    @Test
    fun `Troubleshooting shows the diagnostics on the page itself`() {
        assertTrue(troubleshooting.contains("evalState?.let(::sourceDiagnosticsItemKeys)"))
        assertTrue(troubleshooting.contains("sourceDiagnosticsItems(evalState, evalModel, diagnosticsItemKeys)"))
        assertTrue(troubleshooting.contains("visibleKeys(section, diagnosticsRows, hasSkippedSources)"))
        assertTrue(troubleshooting.contains("SourceEvaluationDialogs(evalState, evalModel)"), "Details and the other buttons need their dialogs here")
        assertFalse(troubleshooting.contains("SourceEvaluationScreen("), "no row that opens the evaluation screen for diagnostics")
        val diagnostics = screen.substringAfter("sourceDiagnosticsItems(").substringBefore("sourceMatchItems(")
        listOf("safety_diagnostics", "runtime_health_warning", "copy_diagnostics")
            .forEach { assertTrue(diagnostics.contains("item(key = \"$it\")"), "$it is missing from the diagnostics items") }
        assertTrue(diagnostics.contains("TextPreferenceWidget"), "copy and warning are full-width rows with a line each, not small text buttons")
    }

    @Test
    fun `Your taste shows Source match on the page itself`() {
        assertTrue(taste.contains("sourceMatchItems(evalState, recQualityQueue, evalModel)"))
        assertTrue(taste.contains("SourceEvaluationDialogs(evalState, evalModel)"))
        // v0.8.25: the only way Your taste leaves for Check new sources is the empty state's own button
        assertEquals(1, Regex("SourceEvaluationScreen\\(").findAll(taste).count())
        assertTrue(taste.contains("sourceMatchItems(evalState, recQualityQueue, evalModel) {\n                        navigator.push(exh.recs.evaluation.SourceEvaluationScreen())"))
        val match = screen.substringAfter("sourceMatchItems(")
        listOf("source_match_header", "rec_quality_section", "source_match_empty")
            .forEach { assertTrue(match.contains("item(key = \"$it\")"), "$it is missing from Source match") }
    }

    @Test
    fun `item keys do not collide on the pages that embed these sections`() {
        // a LazyColumn crashes on duplicate keys; Your taste has its own section header key
        assertTrue(taste.contains("item(key = \"source_match_section\")"))
        val key = Regex("item\\(key = \"source_match_header\"\\)")
        assertEquals(1, key.findAll(screen).count(), "the shared items own this key")
        assertEquals(0, key.findAll(taste).count(), "Your taste must not add a second item with it")
    }

    @Test
    fun `the management buttons are gone from the evaluation screen and live in Troubleshooting as described rows`() {
        listOf("management_header", "management_reset_disliked", "toggleManagementSection", "requestManagementAction")
            .forEach { assertFalse(screen.contains(it), "$it must not remain on the evaluation screen") }
        assertTrue(troubleshooting.contains("ResetAndClearActions.Action.entries.forEach"))
        assertTrue(troubleshooting.contains("KMR.strings.reset_confirm_undo"), "each reset names itself and says it can't be undone")
        val names = listOf("FORGET_DISLIKED_SOURCES", "SHOW_HIDDEN_SUGGESTIONS", "CLEAR_NOT_INTERESTED", "RESET_RATINGS_BASELINE")
            .filter { File("src/main/java/exh/recs/settings/ResetAndClearActions.kt").readText().contains(it) }
        assertEquals(4, names.size, "the old five actions had two that did the same thing; there are four now")
    }

    @Test
    fun `a search result for the diagnostics header opens Troubleshooting`() {
        val search = File("src/main/java/exh/recs/settings/RecommendationSettingsSearchScreen.kt").readText()
        assertTrue(search.contains("RecommendationDiagnosticsSettingsScreen(anchor = \"source_diagnostics_header\")"))
    }

    @Test
    fun `the three reassess buttons are one Update results button with a described choice for each`() {
        assertTrue(screen.contains("KMR.strings.source_evaluation_update_results_button"))
        assertFalse(screen.contains("item(key = \"reassess_updated_button\")"))
        assertFalse(screen.contains("item(key = \"stale_reassess_button\")"))
        assertTrue(screen.contains("source_evaluation_saved_results_count"), "the current-tastes choice shows how many qualify")
        assertTrue(screen.contains("source_evaluation_no_saved_results"), "the choice explains when no saved results qualify")
        listOf(
            "source_evaluation_updated_extensions_notice",
            "source_evaluation_stale_reassess_start",
            "source_evaluation_stale_reassess_continue",
        ).forEach {
            assertTrue(screen.contains(it), "$it is shown in the dialog")
        }
    }

    // KMK v0.9.2 -->
    @Test
    fun `Find new sources puts the leftover notice first and Refresh suggestions right under Suggested for you`() {
        val list = find.substringAfter("LazyColumn(state = lazyListState")
        val order = listOf(
            "sourceEvaluationLeftoverItem(evalState, evalModel)",
            "item(key = \"check_my_sources\")",
            "item(key = \"suggested_sources\")",
            "sourceEvaluationUpdateItems(evalState, evalModel",
            "sourceEvaluationInstallerItems(evalState, evalModel)",
        ).map { list.indexOf(it) }
        assertTrue(order.all { it >= 0 } && order == order.sorted(), "page order: $order")
        val keys = find.substringAfter("val itemKeysInOrder").substringBefore("val anchorReady")
        val keyOrder = listOf("sourceEvaluationLeftoverKeys(", "\"suggested_sources\"", "sourceEvaluationUpdateKeys(", "sourceEvaluationInstallerKeys(")
            .map { keys.indexOf(it) }
        assertTrue(keyOrder.all { it >= 0 } && keyOrder == keyOrder.sorted(), "anchor keys mirror the page: $keyOrder")
        assertTrue(find.contains("onSetUpInstaller = { installerScrollRequest++ }"), "Set up installer scrolls to the installer")
        assertTrue(find.contains("resolveAnchorIndex(currentKeys, \"installer_header\")"))
        // a search anchor is resolved once the check state has loaded, so rows that appear late can't shift it
        assertTrue(find.contains("LaunchedEffect(resolvedAnchor, anchorReady, focus)"))
        assertTrue(find.contains("(!fromNotification && anchorHandled) || !anchorReady"))
    }

    @Test
    fun `the check page offers Set up installer and shows the installer in use`() {
        val reason = screen.substringAfter("item(key = \"start_button_reason\")").substringBefore("sourceEvaluationRunAllItem(")
        assertTrue(reason.contains("InstallerSetupPrompt("))
        assertTrue(reason.contains("FindNewSourcesScreen(anchor = \"installer_header\")"))
        val prompt = screen.substringAfter("private fun InstallerSetupPrompt(").substringBefore("\n}\n")
        assertTrue(prompt.contains("installerInUseLabel(state)"))
        assertTrue(prompt.contains("KMR.strings.source_evaluation_setup_installer"))
        assertTrue(screen.contains("label = installerInUseLabel(state),"))
    }

    @Test
    fun `Refresh suggestions copy names extensions, says where results go, and keeps leftover names private`() {
        assertEquals("Refresh suggestions", value("source_evaluation_update_results_button"))
        assertEquals("Recheck with my current ratings", value("source_evaluation_reassess_current_tastes"))
        assertEquals("Check newer extension versions", value("source_evaluation_reassess_updated_button"))
        assertEquals("Recheck outdated results", value("source_evaluation_update_results_check_outdated"))
        assertEquals("Continue checking outdated results", value("source_evaluation_update_results_continue_outdated"))
        assertEquals("Start over", value("source_evaluation_stale_reassess_restart"))
        assertEquals(
            "Your ratings have changed since the last check. Suggestions may be out of date.",
            value("source_evaluation_refresh_suggestions_stale"),
        )
        assertEquals("See results in Check new sources. Your suggestions may change.", value("source_evaluation_refresh_results_where"))
        assertEquals("Checks install extensions temporarily. Android may ask you to confirm removal.", value("source_evaluation_refresh_temporary_installs"))
        assertEquals("An extension from a check may still be installed.", value("source_evaluation_leftover_warning"))
        assertEquals("Request uninstall", value("source_evaluation_leftover_uninstall"))
        assertEquals("Set up installer", value("source_evaluation_setup_installer"))
        val plurals = File("../i18n-kmk/src/commonMain/moko-resources/base/plurals.xml").readText()
        listOf("source_evaluation_saved_results_count", "source_evaluation_stale_reassess_start", "source_evaluation_stale_reassess_continue").forEach {
            val body = plurals.substringAfter("name=\"$it\">").substringBefore("</plurals>")
            assertTrue(body.contains("extension"), "$it counts extensions")
            assertFalse(body.contains("source"), "$it must not call extensions sources")
        }
        assertFalse(plurals.contains("source_evaluation_reassessment_recommended"), "the reminder no longer quotes a rating count")
        val leftover = screen.substringAfter("fun androidx.compose.foundation.lazy.LazyListScope.sourceEvaluationLeftoverItem(").substringBefore("\n}\n")
        assertFalse(leftover.contains("leftoverPkgName,") || leftover.contains("leftover_warning, "), "the package name is not shown")
        assertTrue(leftover.contains("onAction = screenModel::dismissLeftoverExtension.takeIf { idle }"), "no dead button while a check runs")
        assertFalse(leftover.contains("isError = true"), "a leftover is a notice, not an error")
    }
    // KMK <--

    @Test
    fun `wording no longer sends people to a screen that does not hold the thing`() {
        assertTrue(strings.contains("name=\"rec_hub_check_sources\">Check sources against your taste<"))
        listOf("Open Source evaluation to retry", "check Source evaluation for a more detailed error", "Run Source evaluation to collect it")
            .forEach { assertFalse(strings.contains(it), it) }
        val empty = strings.substringAfter("name=\"source_match_empty\">").substringBefore("</string>")
        assertTrue(empty.contains("needs a saved source check"), "the empty state says what is actually missing")
        // v0.8.25: and gives a button that opens that page, instead of describing where it is
        val match = File("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt").readText().substringAfter("item(key = \"source_match_empty\")")
        assertTrue(match.substringBefore("// KMK <--").contains("TextButton(onClick = open) { Text(stringResource(KMR.strings.rec_hub_check_sources)) }"))
    }

    @Test
    fun `the explainer distinguishes sampling, search checks, and temporary installation`() {
        assertTrue(strings.contains("""name="source_evaluation_two_checks_try_title">Check new sources against your taste<"""))
        assertTrue(strings.contains("""name="source_evaluation_two_checks_installed_title">Check For You searches<"""))
        val installedBody = strings.substringAfter("source_evaluation_two_checks_installed_body\">").substringBefore("</string>")
        assertTrue(installedBody.contains("sources with saved results"))
        assertTrue(installedBody.contains("Private installer may temporarily install missing extensions"))
        val tryBody = strings.substringAfter("source_evaluation_two_checks_try_body\">").substringBefore("</string>")
        assertTrue(tryBody.contains("temporarily installs extensions"))
        assertTrue(tryBody.contains("Remove any extensions left over in Browse → Extensions"))
        val consent = strings.substringAfter("name=\"source_evaluation_consent_message\">").substringBefore("</string>")
        assertTrue(consent.contains("temporarily installs extensions"))
        assertTrue(consent.contains("confirm installs and removals"))
        assertTrue(consent.contains("Uninstall any leftovers in Browse → Extensions"))
        assertTrue(strings.contains("""name="rec_auto_recheck">Recheck installed sources automatically<"""))
        val summary = strings.substringAfter("name=\"rec_auto_recheck_summary\">").substringBefore("</string>")
        assertEquals("See if For You can still find manga on your installed sources.", summary)
    }

    // KMK v0.9.4 -->
    @Test
    fun `the automatic check of installed sources has its own page`() {
        assertFalse(find.contains("auto_recheck"), "Find new sources is about sources you don't have yet")
        val automatic = File("src/main/java/exh/recs/settings/AutomaticChecksScreen.kt").readText()
        listOf("auto_recheck_enabled", "auto_recheck_interval", "auto_recheck_unmetered", "auto_recheck_apply", "auto_recheck_battery")
            .forEach { assertTrue(automatic.contains("item(key = \"$it\")"), it) }
        assertTrue(automatic.contains("PreferenceJournalActionType.AUTO_RECHECK"), "changes stay undoable in Action History")
        assertTrue(automatic.contains("SourceAutoRecheckScheduler.sync(appContext, preferences)"))
        val search = File("src/main/java/exh/recs/settings/RecommendationSettingsSearchScreen.kt").readText()
        assertTrue(search.contains("AutomaticChecksScreen(anchor = \"auto_recheck_enabled\")"))
    }

    @Test
    fun `the newer versions notice opens the existing chooser`() {
        val screen = File("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt").readText()
        val notice = screen.substringAfter("item(key = \"updated_evaluated_notice\")").substringBefore("item(key = ")
        assertTrue(notice.contains("onAction = onShowUpdateResults"))
    }
    // KMK <--
}

package exh.recs.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import cafe.adriel.voyager.core.model.rememberNavigatorScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.util.system.toast
import exh.recs.ForYouResultBudgetPolicy
import exh.recs.GroupPreviewBudgetPolicy
import exh.recs.RecommendationEnrichmentCapPolicy
import exh.recs.SavedFocusMode
import exh.recs.SavedFocusModeStore
import exh.recs.evaluation.SourceEvaluationDialogs
import exh.recs.evaluation.SourceEvaluationScreenModel
import exh.recs.evaluation.sourceDiagnosticsItemKeys
import exh.recs.evaluation.sourceDiagnosticsItems
import exh.recs.links.LinkGroupManagementScreen
import exh.recs.matching.CrossSourceIdentityReviewScreen
import exh.recs.matching.SameMangaMatchSettings
import exh.recs.matching.SameMangaPreselectionMode
import exh.recs.toFocusDisplayLabel
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.ui.res.pluralStringResource as androidPluralStringResource
import androidx.compose.ui.res.stringResource as androidStringResource
import tachiyomi.core.common.i18n.stringResource as contextStringResource

// KMK v0.8.8 -->
/**
 * "Management and diagnostics" detail screen -- reset/repair/history/advanced diagnostics, plus
 * (as of v0.8.14) the former For You result budget and the former Matching-and-versions controls,
 * which are all advanced/secondary controls rather than a meaningful top-level destination on their
 * own. Sectioned into:
 *
 * - Recommendation languages: which languages are searched (moved in v0.8.14-fix1, see below).
 * - Display and performance: For You result budget, refresh hint.
 * - Manga versions and quality: same-manga matching, Best Version preview, group-preview budget.
 * - Discovery and cache: Best Version history, enrichment cap, reset discovery history.
 * - Diagnostics: local taste diagnostics.
 *
 * KMK v0.8.14: moved in from the retired `RecommendationForYouSettingsScreen`
 * (`setResultBudget`/`state.resultBudget`) and the retired `RecommendationMatchingVersionsSettingsScreen`
 * (`setSameMangaResultsPerSource`/`setSameMangaPreselectResults`/`setBestVersionPreviewSampleSize`/
 * `setBestVersionAvoidFirstPages`/`setGroupPreviewBudget`) -- every control, `screenModel` method, and
 * preference read/write is byte-for-byte identical to before; only the screen boundary and section
 * grouping changed. See the v0.8.14 implementation report.
 *
 * KMK v0.8.14-fix1: `LanguageSelectorContent` moved in from `RecommendationSourcePrioritySettingsScreen`
 * (formerly "Sources and languages", now "For You sources") -- live-device review confirmed language
 * selection affects the whole recommendation system, not just source ordering, so it does not belong
 * bundled with source priority. Same `state.recommendationLanguages`/`state.availableLanguages`/
 * `screenModel::toggleRecommendationLanguage` as before -- pure move, same preference key, every
 * previously-available language remains selectable.
 */
class RecommendationDiagnosticsSettingsScreen(
    // KMK v0.8.10: see former RecommendationForYouSettingsScreen.anchor.
    val anchor: String? = null,
    // KMK v0.8.24: which task page of the split list this instance shows.
    section: RecommendationDiagnosticsSection = RecommendationDiagnosticsSection.ALL,
) : Screen() {

    // KMK v0.8.24: a deep link that only names an anchor (settings search) opens the task page that owns it.
    val section: RecommendationDiagnosticsSection = RecommendationDiagnosticsSection.resolve(section, anchor)

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val navigateUp = rememberRecommendationSettingsNavigateUp(navigator)
        val openForYou = rememberOpenForYouFromRecommendationSettings(navigator)
        // KMK v0.9.4: read once, like Source Evaluation does; the For You tab can't change while this screen is open
        val forYouTabHidden = remember { Injekt.get<eu.kanade.domain.ui.UiPreferences>().hideForYouTab().get() }
        // KMK EC-04 2026-09-04: Navigator-scoped, shared with the other three Recommendation
        // Settings destination screens -- see RecommendationSourcePrioritySettingsScreen.Content().
        val screenModel = navigator.rememberNavigatorScreenModel { RecommendationsSettingsScreenModel() }
        val state by screenModel.state.collectAsState()
        var focusRenameTarget by remember { mutableStateOf<SavedFocusMode?>(null) }
        var focusDeleteTarget by remember { mutableStateOf<SavedFocusMode?>(null) }
        var showPreselectionModeDialog by remember { mutableStateOf(false) }
        // KMK v0.8.25: Reset and clear actions (moved here from the bottom of Source evaluation)
        val resetActions = remember { ResetAndClearActions() }
        val evalContext = LocalContext.current
        val isCurrentScreen = navigator.lastItem == this
        var diagnosticsRetry by remember { mutableIntStateOf(0) }
        if (section.includes("taste_diagnostics_content")) {
            LaunchedEffect(screenModel, isCurrentScreen, state.tagPreferences, state.disabledSourceIds, diagnosticsRetry) {
                if (isCurrentScreen) screenModel.refreshTasteDiagnostics()
            }
        }
        if (section.includes("clear_discovery_history")) {
            LaunchedEffect(screenModel, evalContext) {
                screenModel.discoveryHistoryResetMessages.collect { evalContext.toast(it) }
            }
        }
        val evalModel = if (section.includes("source_diagnostics_header")) {
            navigator.rememberNavigatorScreenModel(tag = "source-evaluation-embedded") { SourceEvaluationScreenModel(evalContext) }
        } else {
            null
        }
        val evalState = evalModel?.state?.collectAsState()?.value
        val resetScope = rememberCoroutineScope()
        var pendingResetAction by remember { mutableStateOf<ResetAndClearActions.Action?>(null) }
        // KMK v0.8.24: source loading problems are listed here (and counted on the hub), not as a permanent banner.
        val healthIssues by rememberSourceHealthIssues()
        val skippedSourceNames by rememberAutoCheckSkippedSourceNames()
        val lazyListState = rememberLazyListState()
        // KMK v0.9.4: the scroll target is an index into this list, so it must mirror the rows below in their exact
        // order, including the ones that only appear in some states. RecommendationDiagnosticsAnchorOrderTest checks it.
        val diagnosticsItemKeys = evalState?.let(::sourceDiagnosticsItemKeys)
        val showNoSourceIssues = evalState != null && healthIssues.isEmpty() &&
            evalState.unsafeSources.isEmpty() && evalState.blockedPackages.isEmpty()
        val diagnosticsRows = diagnosticsItemKeys?.let { keys ->
            if (showNoSourceIssues) listOf("source_diagnostics_no_issues") + keys else keys
        }
        val hasSkippedSources = skippedSourceNames.isNotEmpty()
        val itemKeysInOrder = remember(section, diagnosticsRows, hasSkippedSources) {
            RecommendationDiagnosticsAnchorOrder.visibleKeys(section, diagnosticsRows, hasSkippedSources)
        }
        ScrollToAnchorEffect(lazyListState, itemKeysInOrder, anchor)

        // KMK v0.8.18-fix1: the right-edge quick-access panel was removed from this and every other
        // Recommendation Settings detail screen -- see exh.recs.settings shared components for its new
        // home (For You / Loved / Liked / Disliked only).
        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(section.titleRes),
                    navigateUp = navigateUp,
                    actions = {
                        RecommendationSettingsDetailActions(
                            onSearch = { navigator.push(RecommendationSettingsSearchScreen()) },
                            onHome = openForYou,
                        )
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            val layoutDirection = LocalLayoutDirection.current
            val listContentPadding = PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDirection),
                end = contentPadding.calculateEndPadding(layoutDirection),
                bottom = contentPadding.calculateBottomPadding(),
            )
            Column(modifier = Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
                LazyColumn(state = lazyListState, contentPadding = listContentPadding, modifier = Modifier.weight(1f)) {
                    // KMK v0.8.24: the language selector moved to the Your taste page.

                    // KMK --> v0.8.24 For You data saving. KMK v0.9.4: first on Speed and data, the setting its summary reports.
                    if (section.includes("data_saving_header")) {
                        item(key = "data_saving_header") {
                            SectionHeader(
                                stringResource(KMR.strings.rec_data_saving_title),
                                summary = stringResource(KMR.strings.rec_data_saving_summary),
                            )
                        }
                    }
                    if (section.includes("data_saving_content")) {
                        item(key = "data_saving_content") {
                            DataSavingContent(
                                current = state.dataSaving,
                                onSelect = screenModel::setDataSaving,
                            )
                        }
                    }
                    // KMK <--

                    // KMK v0.8.14: moved in from the retired For You screen.
                    if (section.includes("display_performance_header")) {
                        item(key = "display_performance_header") {
                            SectionHeader(stringResource(KMR.strings.rec_settings_display_performance_header))
                        }
                    }
                    if (section.includes("refresh_hint")) {
                        item(key = "refresh_hint") {
                            Text(
                                text = stringResource(KMR.strings.rec_settings_refresh_hint_short),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.extraSmall,
                                ),
                            )
                        }
                    }
                    if (section.includes("result_budget")) {
                        item(key = "result_budget") {
                            BoundedIntPreferenceRow(
                                title = androidStringResource(R.string.kmk_followup_5_for_you_results),
                                summary = stringResource(KMR.strings.rec_result_budget_summary),
                                valueTitle = androidStringResource(R.string.kmk_followup_5_for_you_results),
                                current = ForYouResultBudgetPolicy.validate(state.resultBudget),
                                enabled = true,
                                min = ForYouResultBudgetPolicy.MIN,
                                max = ForYouResultBudgetPolicy.MAX,
                                valueLabel = { androidPluralStringResource(R.plurals.kmk_followup_5_manga_per_source, it, it) },
                                onValueChange = screenModel::setResultBudget,
                            )
                        }
                    }

                    // KMK v0.8.14: moved in from the retired Matching and versions screen. The former
                    // section header summary combined the results-per-source count and preselect on/off
                    // state; that detail is still visible on the "Results per source" row itself below,
                    // so this section header now reads as a plain, stable description instead.
                    if (section.includes("versions_quality_header")) {
                        item(key = "versions_quality_header") {
                            SectionHeader(
                                stringResource(KMR.strings.rec_settings_versions_quality_header),
                                summary = stringResource(KMR.strings.rec_settings_versions_quality_summary),
                            )
                        }
                    }
                    if (section.includes("same_manga_results_per_source")) {
                        item(key = "same_manga_results_per_source") {
                            BoundedIntPreferenceRow(
                                title = stringResource(KMR.strings.same_manga_match_results_per_source_title),
                                summary = stringResource(KMR.strings.same_manga_match_results_per_source_summary),
                                valueTitle = stringResource(KMR.strings.same_manga_match_results_per_source_title),
                                current = SameMangaMatchSettings.clampResultCap(state.sameMangaResultsPerSource),
                                enabled = true,
                                min = SameMangaMatchSettings.MIN_RESULT_CAP,
                                max = SameMangaMatchSettings.MAX_RESULT_CAP,
                                valueLabel = { androidPluralStringResource(R.plurals.kmk_followup_5_matches_per_source, it, it) },
                                onValueChange = screenModel::setSameMangaResultsPerSource,
                            )
                        }
                    }
                    if (section.includes("same_manga_preselect")) {
                        item(key = "same_manga_preselect") {
                            TextPreferenceWidget(
                                title = stringResource(KMR.strings.same_manga_match_preselect_title),
                                subtitle = stringResource(KMR.strings.same_manga_match_preselect_summary) + " " + when (state.sameMangaPreselectionMode) {
                                    SameMangaPreselectionMode.ALL -> stringResource(KMR.strings.same_manga_match_preselect_all)
                                    SameMangaPreselectionMode.NONE -> stringResource(KMR.strings.same_manga_match_preselect_none)
                                    SameMangaPreselectionMode.EXACT_NAME -> stringResource(KMR.strings.same_manga_match_preselect_exact_name)
                                },
                                onPreferenceClick = { showPreselectionModeDialog = true },
                            )
                        }
                    }
                    if (section.includes("chapter_completion_rating_prompt")) {
                        item(key = "chapter_completion_rating_prompt") {
                            SameMangaSwitchRow(
                                title = stringResource(KMR.strings.chapter_completion_rating_prompt_title),
                                summary = stringResource(KMR.strings.chapter_completion_rating_prompt_summary),
                                enabled = state.chapterCompletionRatingPromptEnabled,
                                onToggle = { screenModel.setChapterCompletionRatingPromptEnabled(!state.chapterCompletionRatingPromptEnabled) },
                            )
                        }
                    }
                    if (section.includes("rated_manga_action_placement")) {
                        item(key = "rated_manga_action_placement") {
                            SameMangaSwitchRow(
                                title = stringResource(KMR.strings.rated_manga_action_placement_title),
                                summary = stringResource(KMR.strings.rated_manga_action_placement_summary),
                                enabled = state.ratedMangaActionsUseSelection,
                                onToggle = {
                                    screenModel.setRatedMangaActionsUseSelection(!state.ratedMangaActionsUseSelection)
                                },
                            )
                        }
                    }
                    if (section.includes("chapter_completion_rating_other_versions_prompt")) {
                        item(key = "chapter_completion_rating_other_versions_prompt") {
                            SameMangaSwitchRow(
                                title = stringResource(KMR.strings.chapter_completion_rating_other_versions_prompt_title),
                                summary = stringResource(KMR.strings.chapter_completion_rating_other_versions_prompt_summary),
                                enabled = state.chapterCompletionRatingOtherVersionsPromptEnabled,
                                onToggle = {
                                    screenModel.setChapterCompletionRatingOtherVersionsPromptEnabled(
                                        !state.chapterCompletionRatingOtherVersionsPromptEnabled,
                                    )
                                },
                            )
                        }
                    }
                    if (section.includes("confirmed_tracked_version_rating_propagation")) {
                        item(key = "confirmed_tracked_version_rating_propagation") {
                            SameMangaSwitchRow(
                                title = stringResource(KMR.strings.confirmed_tracked_version_rating_propagation_title),
                                summary = stringResource(KMR.strings.confirmed_tracked_version_rating_propagation_summary),
                                enabled = state.confirmedTrackedVersionRatingPropagationEnabled,
                                onToggle = {
                                    screenModel.setConfirmedTrackedVersionRatingPropagationEnabled(
                                        !state.confirmedTrackedVersionRatingPropagationEnabled,
                                    )
                                },
                            )
                        }
                    }
                    if (section.includes("confirmed_tracked_version_local_tracking_propagation")) {
                        item(key = "confirmed_tracked_version_local_tracking_propagation") {
                            SameMangaSwitchRow(
                                title = stringResource(KMR.strings.confirmed_tracked_version_local_tracking_propagation_title),
                                summary = stringResource(KMR.strings.confirmed_tracked_version_local_tracking_propagation_summary),
                                enabled = state.confirmedTrackedVersionLocalTrackingPropagationEnabled,
                                onToggle = {
                                    screenModel.setConfirmedTrackedVersionLocalTrackingPropagationEnabled(
                                        !state.confirmedTrackedVersionLocalTrackingPropagationEnabled,
                                    )
                                },
                            )
                        }
                    }
                    if (section.includes("automatic_exact_name_group_join")) {
                        item(key = "automatic_exact_name_group_join") {
                            val preference = remember { Injekt.get<SourcePreferences>().automaticExactNameGroupJoinEnabled() }
                            val enabled by remember(preference) { preference.changes() }.collectAsState(preference.get())
                            SameMangaSwitchRow(
                                title = stringResource(KMR.strings.automatic_exact_name_group_join_title),
                                summary = stringResource(KMR.strings.automatic_exact_name_group_join_summary),
                                enabled = enabled,
                                onToggle = { preference.set(!enabled) },
                            )
                        }
                    }
                    if (section.includes("automatic_local_tracking_status_inference")) {
                        item(key = "automatic_local_tracking_status_inference") {
                            SameMangaSwitchRow(
                                title = stringResource(KMR.strings.automatic_local_tracking_status_inference_title),
                                summary = stringResource(KMR.strings.automatic_local_tracking_status_inference_summary),
                                enabled = state.automaticLocalTrackingStatusInferenceEnabled,
                                onToggle = {
                                    screenModel.setAutomaticLocalTrackingStatusInferenceEnabled(
                                        !state.automaticLocalTrackingStatusInferenceEnabled,
                                    )
                                },
                            )
                        }
                    }
                    if (section.includes("automatic_rated_group_primary")) {
                        item(key = "automatic_rated_group_primary") {
                            SameMangaSwitchRow(
                                title = stringResource(KMR.strings.automatic_rated_group_primary_title),
                                summary = stringResource(KMR.strings.automatic_rated_group_primary_summary),
                                enabled = state.automaticRatedGroupPrimaryEnabled,
                                onToggle = {
                                    screenModel.setAutomaticRatedGroupPrimaryEnabled(
                                        !state.automaticRatedGroupPrimaryEnabled,
                                    )
                                },
                            )
                        }
                    }
                    // KMK v0.9.4: the other half of the group tracking settings lives in Settings › Tracking
                    if (section.includes("tracking_settings_link")) {
                        item(key = "tracking_settings_link") {
                            TextPreferenceWidget(
                                title = stringResource(MR.strings.pref_category_tracking),
                                subtitle = stringResource(KMR.strings.groups_tracking_settings_link_summary),
                                onPreferenceClick = { SettingsCrossLinks.openTracking(navigator) },
                            )
                        }
                    }
                    if (section.includes("manage_link_groups")) {
                        item(key = "manage_link_groups") {
                            TextPreferenceWidget(
                                title = stringResource(KMR.strings.link_group_management_title),
                                subtitle = androidStringResource(R.string.kmk_linked_versions_groups_summary),
                                onPreferenceClick = { navigator.push(LinkGroupManagementScreen()) },
                            )
                        }
                    }
                    if (section.includes("identity_review")) {
                        item(key = "identity_review") {
                            TextPreferenceWidget(
                                title = stringResource(KMR.strings.identity_review_title),
                                subtitle = stringResource(KMR.strings.identity_review_summary),
                                onPreferenceClick = { navigator.push(CrossSourceIdentityReviewScreen()) },
                            )
                        }
                    }
                    if (section.includes("best_version_header")) {
                        item(key = "best_version_header") {
                            SectionHeader(stringResource(KMR.strings.best_version_settings_header))
                        }
                    }
                    if (section.includes("best_version_sample_size")) {
                        item(key = "best_version_sample_size") {
                            BoundedIntPreferenceRow(
                                title = stringResource(KMR.strings.best_version_preview_pages_title),
                                summary = stringResource(KMR.strings.best_version_preview_pages_summary),
                                valueTitle = stringResource(KMR.strings.best_version_preview_pages_title),
                                current = SameMangaMatchSettings.clampSampleSize(state.bestVersionPreviewSampleSize),
                                enabled = true,
                                min = SameMangaMatchSettings.MIN_SAMPLE_SIZE,
                                max = SameMangaMatchSettings.MAX_SAMPLE_SIZE,
                                valueLabel = { androidPluralStringResource(R.plurals.kmk_followup_5_pages, it, it) },
                                onValueChange = screenModel::setBestVersionPreviewSampleSize,
                            )
                        }
                    }
                    if (section.includes("best_version_avoid_first_pages")) {
                        item(key = "best_version_avoid_first_pages") {
                            SameMangaSwitchRow(
                                title = stringResource(KMR.strings.best_version_avoid_first_pages_title),
                                summary = stringResource(KMR.strings.best_version_avoid_first_pages_summary),
                                enabled = state.bestVersionAvoidFirstPages,
                                onToggle = { screenModel.setBestVersionAvoidFirstPages(!state.bestVersionAvoidFirstPages) },
                            )
                        }
                    }
                    if (section.includes("group_preview_budget")) {
                        item(key = "group_preview_budget") {
                            BoundedIntPreferenceRow(
                                title = stringResource(KMR.strings.rec_group_preview_budget_title),
                                summary = stringResource(KMR.strings.rec_group_preview_budget_summary),
                                valueTitle = stringResource(KMR.strings.rec_group_preview_budget_title),
                                current = GroupPreviewBudgetPolicy.validate(state.groupPreviewBudget),
                                enabled = true,
                                min = GroupPreviewBudgetPolicy.MIN,
                                max = GroupPreviewBudgetPolicy.MAX,
                                valueLabel = { androidPluralStringResource(R.plurals.kmk_followup_5_manga_per_source, it, it) },
                                onValueChange = screenModel::setGroupPreviewBudget,
                            )
                        }
                    }

                    // KMK v0.8.25: the diagnostics are on this page itself, not behind a row that opens another screen
                    if (evalModel != null && evalState != null && diagnosticsItemKeys != null &&
                        section.includes("source_diagnostics_header")
                    ) {
                        item(key = "source_diagnostics_header") {
                            SectionHeader(stringResource(KMR.strings.rec_hub_source_diagnostics_title), summary = null)
                        }
                        if (showNoSourceIssues) {
                            item(key = "source_diagnostics_no_issues") {
                                TextPreferenceWidget(
                                    title = stringResource(KMR.strings.rec_hub_no_issues_title),
                                    subtitle = stringResource(KMR.strings.rec_hub_no_issues_summary),
                                )
                            }
                        }
                        sourceDiagnosticsItems(evalState, evalModel, diagnosticsItemKeys)
                    }

                    if (section.includes("auto_check_skipped_sources") && skippedSourceNames.isNotEmpty()) {
                        item(key = "auto_check_skipped_sources") {
                            TextPreferenceWidget(
                                title = stringResource(KMR.strings.rec_hub_skipped_row_title),
                                subtitle = stringResource(
                                    KMR.strings.rec_hub_skipped_row_summary,
                                    skippedSourceNames.joinToString(", "),
                                ),
                            )
                        }
                    }

                    // KMK v0.8.25 -->
                    if (section.includes("reset_and_clear_header")) {
                        item(key = "reset_and_clear_header") {
                            SectionHeader(stringResource(KMR.strings.reset_and_clear_header), summary = null)
                        }
                        ResetAndClearActions.Action.entries.forEach { action ->
                            item(key = RecommendationDiagnosticsAnchorOrder.resetActionKey(action)) {
                                TextPreferenceWidget(
                                    title = stringResource(action.titleRes()),
                                    subtitle = action.summary(),
                                    onPreferenceClick = { pendingResetAction = action },
                                )
                            }
                        }
                    }
                    // KMK <--

                    // KMK v0.8.24: on the Linked versions page the history row follows the Best Version section directly
                    if (section == RecommendationDiagnosticsSection.ALL) {
                        item(key = "management_header") {
                            SectionHeader(stringResource(KMR.strings.rec_settings_management_header))
                        }
                    }
                    if (section.includes("quality_signal_history_entry")) {
                        item(key = "quality_signal_history_entry") {
                            // KMK v0.8.11: official TextPreferenceWidget action row instead of a centered
                            // full-width TextButton, matching how official settings screens present
                            // navigation/action rows.
                            TextPreferenceWidget(
                                title = stringResource(KMR.strings.quality_signal_history_open_button),
                                onPreferenceClick = { navigator.push(QualitySignalHistoryScreen()) },
                            )
                        }
                    }

                    if (section.includes("discovery_cache_header")) {
                        item(key = "discovery_cache_header") {
                            SectionHeader(stringResource(KMR.strings.rec_settings_discovery_cache_header))
                        }
                    }
                    if (section.includes("enrichment_cap")) {
                        item(key = "enrichment_cap") {
                            BoundedIntPreferenceRow(
                                title = stringResource(KMR.strings.rec_enrichment_cap_title),
                                summary = stringResource(KMR.strings.rec_enrichment_cap_summary),
                                valueTitle = stringResource(KMR.strings.rec_enrichment_cap_title),
                                current = RecommendationEnrichmentCapPolicy.resolve(state.enrichmentCap),
                                enabled = true,
                                min = RecommendationEnrichmentCapPolicy.MIN,
                                max = RecommendationEnrichmentCapPolicy.MAX,
                                valueLabel = {
                                    if (it == 0) {
                                        stringResource(MR.strings.off)
                                    } else {
                                        androidPluralStringResource(R.plurals.kmk_followup_5_pages_per_source, it, it)
                                    }
                                },
                                onValueChange = screenModel::setEnrichmentCap,
                            )
                        }
                    }
                    // KMK --> EC-04 2026-09-01: configurable discovery-effort policy
                    if (section.includes("discovery_effort_header")) {
                        item(key = "discovery_effort_header") {
                            SectionHeader(
                                stringResource(KMR.strings.rec_discovery_effort_title),
                                summary = stringResource(KMR.strings.rec_discovery_effort_summary),
                            )
                        }
                    }
                    if (section.includes("discovery_effort_content")) {
                        item(key = "discovery_effort_content") {
                            DiscoveryEffortLevelContent(
                                current = state.discoveryEffortLevel,
                                onSelect = screenModel::setDiscoveryEffortLevel,
                            )
                        }
                    }
                    if (section.includes("discovery_candidate_budget")) {
                        item(key = "discovery_candidate_budget") {
                            BoundedIntPreferenceRow(
                                title = stringResource(KMR.strings.rec_discovery_candidate_budget_title),
                                summary = stringResource(KMR.strings.rec_discovery_candidate_budget_summary),
                                valueTitle = stringResource(KMR.strings.rec_discovery_candidate_budget_title),
                                current = state.discoveryCandidateBudget,
                                enabled = true,
                                min = exh.recs.memory.RecommendationDiscoveryCandidateBudgetPolicy.MIN,
                                max = exh.recs.memory.RecommendationDiscoveryCandidateBudgetPolicy.MAX,
                                valueLabel = { androidPluralStringResource(R.plurals.kmk_followup_5_manga, it, it) },
                                onValueChange = screenModel::setDiscoveryCandidateBudget,
                            )
                        }
                    }
                    // KMK <--
                    if (section.includes("clear_discovery_history")) {
                        item(key = "clear_discovery_history") {
                            // KMK v0.8.11: official TextPreferenceWidget action row.
                            TextPreferenceWidget(
                                title = stringResource(KMR.strings.rec_reset_discovery_history),
                                onPreferenceClick = if (state.isResettingDiscoveryHistory) null else screenModel::requestClearDiscoveryHistory,
                            )
                        }
                    }
                    // KMK v0.8.21-fix4: R4/AUG-14 correction -- Management and Diagnostics is the
                    // persistent management surface for saved focus modes, per the corrected AUG-14
                    // contract. Rename/delete/reorder here read and write the exact same
                    // SavedFocusModeStore-backed preference as the For You page's Focus dialog --
                    // one owner, one persistence model, not a second system.
                    if (section.includes("focus_header")) {
                        item(key = "focus_header") {
                            SectionHeader(stringResource(KMR.strings.rec_settings_focus_header))
                        }
                    }
                    // KMK v0.9.4: saving a focus happens on For You, so this page offers a way there
                    if (section.includes("focus_open_on_for_you")) {
                        item(key = "focus_open_on_for_you") {
                            TextPreferenceWidget(
                                title = stringResource(KMR.strings.rec_settings_focus_open),
                                subtitle = if (forYouTabHidden) stringResource(KMR.strings.rec_settings_focus_open_tab_hidden) else null,
                                onPreferenceClick = if (forYouTabHidden) {
                                    null
                                } else {
                                    {
                                        exh.recs.ForYouFocusRequest.request()
                                        openForYou()
                                    }
                                },
                            )
                        }
                    }
                    if (section.includes("focus_explanation")) {
                        item(key = "focus_explanation") {
                            Text(
                                text = stringResource(KMR.strings.rec_settings_focus_explanation),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.extraSmall,
                                ),
                            )
                        }
                    }
                    if (section.includes("focus_saved_modes")) {
                        item(key = "focus_saved_modes") {
                            val preference = screenModel.savedFocusModes
                            val rawModes by remember(preference) { preference.changes() }.collectAsState(preference.get())
                            val savedFocusModes = remember(rawModes) { SavedFocusModeStore.parse(rawModes) }
                            if (savedFocusModes.isEmpty()) {
                                Text(
                                    text = stringResource(KMR.strings.rec_settings_focus_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(MaterialTheme.padding.medium),
                                )
                            } else {
                                Column {
                                    savedFocusModes.forEachIndexed { index, mode ->
                                        SavedFocusModeManagementRow(
                                            mode = mode,
                                            canMoveUp = index > 0,
                                            canMoveDown = index < savedFocusModes.lastIndex,
                                            onMoveUp = {
                                                val ids = savedFocusModes.map { it.id }.toMutableList()
                                                ids.add(index - 1, ids.removeAt(index))
                                                screenModel.reorderFocusModes(ids)
                                            },
                                            onMoveDown = {
                                                val ids = savedFocusModes.map { it.id }.toMutableList()
                                                ids.add(index + 1, ids.removeAt(index))
                                                screenModel.reorderFocusModes(ids)
                                            },
                                            onRename = { focusRenameTarget = mode },
                                            onDelete = { focusDeleteTarget = mode },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // KMK v0.8.10: local, privacy-safe taste diagnostics -- see TasteDiagnosticsContent.
                    if (section.includes("taste_diagnostics_header")) {
                        item(key = "taste_diagnostics_header") {
                            SectionHeader(
                                stringResource(KMR.strings.taste_diagnostics_header),
                                summary = null,
                            )
                        }
                    }
                    if (section.includes("taste_diagnostics_content")) {
                        item(key = "taste_diagnostics_content") {
                            TasteInsightContent(
                                state = state.tasteDiagnostics,
                                loading = KMR.strings.taste_diagnostics_loading,
                                failure = KMR.strings.taste_diagnostics_load_failed,
                                onRetry = { diagnosticsRetry++ },
                            ) { diagnostics -> TasteDiagnosticsContent(diagnostics) }
                        }
                    }
                    if (section.includes("source_metadata_tag_diagnostics_header")) {
                        item(key = "source_metadata_tag_diagnostics_header") {
                            SectionHeader(
                                stringResource(KMR.strings.rec_source_metadata_tag_diagnostics_header),
                                summary = null,
                            )
                        }
                    }
                    if (section.includes("source_metadata_tag_diagnostics_content")) {
                        item(key = "source_metadata_tag_diagnostics_content") {
                            // KMK v0.8.21-fix2: no longer passes a per-row review callback -- see
                            // SourceMetadataTagDiagnostics.kt's removal note. The top-level Source
                            // Evaluation entry in Recommendation Settings remains the one route.
                            SourceMetadataTagDiagnosticsContent(
                                evaluations = state.sourceMetadataTagDiagnostics,
                            )
                        }
                    }
                }
            }
        }
        // KMK v0.8.25: name exactly what is about to be reset, instead of a generic "this will clear the selected data"
        if (evalModel != null && evalState != null) SourceEvaluationDialogs(evalState, evalModel)
        pendingResetAction?.let { action ->
            AlertDialog(
                onDismissRequest = { pendingResetAction = null },
                title = { Text(stringResource(action.titleRes())) },
                text = { Text(action.summary() + "\n\n" + stringResource(KMR.strings.reset_confirm_undo)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingResetAction = null
                            resetScope.launch { resetActions.perform(action) }
                        },
                    ) {
                        Text(stringResource(KMR.strings.reset_confirm_action))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingResetAction = null }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }
        if (showPreselectionModeDialog) {
            AlertDialog(
                onDismissRequest = { showPreselectionModeDialog = false },
                title = { Text(stringResource(KMR.strings.same_manga_match_preselect_title)) },
                text = {
                    Column {
                        SameMangaPreselectionMode.entries.forEach { mode ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                RadioButton(
                                    selected = state.sameMangaPreselectionMode == mode,
                                    onClick = {
                                        screenModel.setSameMangaPreselectionMode(mode)
                                        showPreselectionModeDialog = false
                                    },
                                )
                                Text(
                                    when (mode) {
                                        SameMangaPreselectionMode.ALL -> stringResource(KMR.strings.same_manga_match_preselect_all)
                                        SameMangaPreselectionMode.NONE -> stringResource(KMR.strings.same_manga_match_preselect_none)
                                        SameMangaPreselectionMode.EXACT_NAME -> stringResource(KMR.strings.same_manga_match_preselect_exact_name)
                                    },
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showPreselectionModeDialog = false }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        if (state.showClearDiscoveryHistoryDialog) {
            AlertDialog(
                onDismissRequest = screenModel::dismissClearDiscoveryHistoryDialog,
                title = { Text(stringResource(KMR.strings.rec_reset_discovery_history)) },
                text = { Text(stringResource(KMR.strings.rec_reset_discovery_history_confirm)) },
                confirmButton = {
                    TextButton(onClick = screenModel::confirmClearDiscoveryHistory) {
                        Text(stringResource(MR.strings.action_ok))
                    }
                },
                dismissButton = {
                    TextButton(onClick = screenModel::dismissClearDiscoveryHistoryDialog) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }

        // KMK v0.8.21-fix4: R4/AUG-14 correction -- rename/delete dialogs for the Management and
        // Diagnostics saved-focus-mode section above, mirroring the exact same dialogs the For You
        // page's Focus dialog already uses (BrowsePersonalRecommendationsTab.kt).
        focusRenameTarget?.let { target ->
            var renameName by remember(target.id) { mutableStateOf(target.name) }
            AlertDialog(
                onDismissRequest = { focusRenameTarget = null },
                title = { Text(stringResource(KMR.strings.rec_for_you_focus_rename_title)) },
                text = {
                    OutlinedTextField(
                        value = renameName,
                        onValueChange = { renameName = it },
                        label = { Text(stringResource(KMR.strings.rec_for_you_focus_save_as_hint)) },
                        singleLine = true,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            screenModel.renameFocusMode(target.id, renameName)
                            focusRenameTarget = null
                        },
                        enabled = renameName.isNotBlank(),
                    ) {
                        Text(stringResource(KMR.strings.rec_for_you_focus_rename_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { focusRenameTarget = null }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }
        focusDeleteTarget?.let { target ->
            val context = LocalContext.current
            AlertDialog(
                onDismissRequest = { focusDeleteTarget = null },
                title = { Text(stringResource(KMR.strings.rec_for_you_focus_delete_confirm_title)) },
                text = { Text(context.contextStringResource(KMR.strings.rec_for_you_focus_delete_confirm_message, target.name)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            screenModel.deleteFocusMode(target.id)
                            focusDeleteTarget = null
                        },
                    ) {
                        Text(stringResource(MR.strings.action_delete))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { focusDeleteTarget = null }) {
                        Text(stringResource(MR.strings.action_cancel))
                    }
                },
            )
        }
    }
}

// KMK v0.8.21-fix5: R4/AUG-14 completion -- Title Case, deterministic (alphabetical) include/
// exclude summary for a saved mode, shared by this screen and the For You focus dialog's own
// saved-mode list.
@Composable
private fun focusModeCriteriaSummary(mode: SavedFocusMode): String {
    val includeLabel = stringResource(
        KMR.strings.rec_for_you_focus_criteria_include_label,
        mode.includeGroups.sorted().joinToString(", ") { it.toFocusDisplayLabel() },
    )
    val excludeLabel = stringResource(
        KMR.strings.rec_for_you_focus_criteria_exclude_label,
        mode.excludeGroups.sorted().joinToString(", ") { it.toFocusDisplayLabel() },
    )
    val parts = buildList {
        if (mode.includeGroups.isNotEmpty()) add(includeLabel)
        if (mode.excludeGroups.isNotEmpty()) add(excludeLabel)
    }
    return parts.joinToString(" · ")
}

// KMK v0.8.21-fix4: R4/AUG-14 correction -- one row in Management and Diagnostics' saved-focus-mode
// list. Deliberately does not offer "Update with current selection" (unlike the For You dialog's
// equivalent row) -- this screen has no live set of currently-available recommendation groups to
// build that editor from; editing a mode's stored criteria remains a For You-page action.
@Composable
private fun SavedFocusModeManagementRow(
    mode: SavedFocusMode,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var manageMenuOpen by remember(mode.id) { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.extraSmall),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = mode.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = focusModeCriteriaSummary(mode),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onMoveUp, enabled = canMoveUp) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowUp,
                contentDescription = stringResource(KMR.strings.rec_for_you_focus_move_up),
            )
        }
        IconButton(onClick = onMoveDown, enabled = canMoveDown) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = stringResource(KMR.strings.rec_for_you_focus_move_down),
            )
        }
        Box {
            IconButton(onClick = { manageMenuOpen = true }) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = stringResource(KMR.strings.rec_for_you_focus_manage),
                )
            }
            DropdownMenu(expanded = manageMenuOpen, onDismissRequest = { manageMenuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(KMR.strings.rec_for_you_focus_rename)) },
                    onClick = {
                        manageMenuOpen = false
                        onRename()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(MR.strings.action_delete)) },
                    onClick = {
                        manageMenuOpen = false
                        onDelete()
                    },
                )
            }
        }
    }
}
// KMK <--

// KMK v0.8.25 -->
private fun ResetAndClearActions.Action.titleRes(): StringResource = when (this) {
    ResetAndClearActions.Action.FORGET_DISLIKED_SOURCES -> KMR.strings.reset_forget_disliked_title
    ResetAndClearActions.Action.SHOW_HIDDEN_SUGGESTIONS -> KMR.strings.reset_show_hidden_suggestions_title
    ResetAndClearActions.Action.CLEAR_NOT_INTERESTED -> KMR.strings.reset_clear_not_interested_title
    ResetAndClearActions.Action.RESET_RATINGS_BASELINE -> KMR.strings.reset_ratings_baseline_title
}

@Composable
private fun ResetAndClearActions.Action.summary(): String = when (this) {
    ResetAndClearActions.Action.FORGET_DISLIKED_SOURCES -> stringResource(KMR.strings.reset_forget_disliked_summary)
    ResetAndClearActions.Action.SHOW_HIDDEN_SUGGESTIONS -> stringResource(KMR.strings.reset_show_hidden_suggestions_summary)
    ResetAndClearActions.Action.CLEAR_NOT_INTERESTED -> stringResource(KMR.strings.reset_clear_not_interested_summary)
    ResetAndClearActions.Action.RESET_RATINGS_BASELINE -> androidStringResource(R.string.kmk_suggestion_reset_summary)
}
// KMK <--

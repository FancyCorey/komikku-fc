package exh.recs.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import cafe.adriel.voyager.core.model.rememberNavigatorScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.widget.flashRow
import eu.kanade.tachiyomi.R
import exh.recs.RecentReadingPolicy
import exh.recs.evaluation.SOURCE_CHECK_STATUS_ANCHOR
import exh.recs.evaluation.SourceCheckScreen
import exh.recs.evaluation.sourceMatchItems
import tachiyomi.domain.taste.model.TagPreference
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import androidx.compose.ui.res.pluralStringResource as androidPluralStringResource
import androidx.compose.ui.res.stringResource as androidStringResource
import tachiyomi.core.common.i18n.stringResource as contextStringResource

// KMK v0.8.8 -->
/**
 * "Taste and filters" detail screen -- tag preference chips, add/edit dialog, and rating-derived
 * suggestions, extracted verbatim from the former single settings screen.
 *
 * KMK v0.8.14: renamed from "Taste and tags" and now also owns the former For You visibility/filter
 * controls (rated/known-manga visibility, hide known manga, minimum chapter count) -- these are
 * general taste/filter controls that decide what counts as "already seen"/"rated" for scoring and
 * display, the same category as tag preferences, not a meaningful standalone "For You" destination.
 * Moved from the retired `RecommendationForYouSettingsScreen`: same `screenModel` methods
 * (`setRatedMangaVisibility`/`setHideKnownManga`/`setMinChapterCount`), same preference keys, same
 * `RatedVisibilityContent`/`HideKnownMangaRow`/`SameMangaListPrefRow` composables -- pure move, zero
 * preference-behavior change. See the v0.8.14 implementation report.
 */
class RecommendationTasteTagsSettingsScreen(
    // KMK v0.8.10: see former RecommendationForYouSettingsScreen.anchor.
    anchor: String? = null,
) : SourceCheckScreen(anchor) {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        // KMK v0.8.25: Source match is on this page, not behind a row that opens another screen
        val evalContext = androidx.compose.ui.platform.LocalContext.current
        val evalModel = navigator.rememberNavigatorScreenModel(tag = "source-evaluation-embedded") { exh.recs.evaluation.SourceEvaluationScreenModel(evalContext) }
        val evalState by evalModel.state.collectAsState()
        val recQualityQueue = exh.recs.evaluation.rememberRecQualityQueue(evalState)
        exh.recs.evaluation.SourceEvaluationDialogs(evalState, evalModel)
        val navigateUp = rememberRecommendationSettingsNavigateUp(navigator)
        val openForYou = rememberOpenForYouFromRecommendationSettings(navigator)
        // KMK EC-04 2026-09-04: Navigator-scoped, shared with the other three Recommendation
        // Settings destination screens -- see RecommendationSourcePrioritySettingsScreen.Content().
        val screenModel = navigator.rememberNavigatorScreenModel { RecommendationsSettingsScreenModel() }
        val state by screenModel.state.collectAsState()
        val isCurrentScreen = navigator.lastItem == this
        var suggestionsRetry by remember { mutableIntStateOf(0) }
        LaunchedEffect(screenModel, isCurrentScreen, state.tagPreferences, suggestionsRetry) {
            if (isCurrentScreen) screenModel.refreshTasteSuggestions()
        }
        val snackbarHostState = remember { SnackbarHostState() }
        LaunchedEffect(screenModel, evalContext) {
            screenModel.tagWriteFailures.collect { message ->
                snackbarHostState.showSnackbar(evalContext.contextStringResource(message))
            }
        }
        val lazyListState = rememberLazyListState()
        val showSourceMatchRun = recQualityQueue.totalPromising > 0 || evalState.recQualityRunning
        val itemKeysInOrder = remember(showSourceMatchRun) {
            listOf(
                "rated_header",
                "hide_known_manga",
                "rated_content",
                "min_chapter_count",
                "recent_reading",
                "recent_reading_influence",
                "recent_reading_min_chapters",
                "tag_header",
                "tag_content",
                "suggestions_header",
                "suggestions_content",
                "source_match_section",
                "source_match_header",
                if (showSourceMatchRun) "rec_quality_section" else "source_match_empty",
                "recommendation_languages_header",
                "recommendation_languages_content",
            )
        }
        val focus = notificationFocus
        val fromNotification = anchor == SOURCE_CHECK_STATUS_ANCHOR || focus != 0
        val resolvedAnchor = if (fromNotification) {
            if (showSourceMatchRun) "rec_quality_section" else "source_match_header"
        } else {
            anchor
        }
        ScrollToAnchorEffect(lazyListState, itemKeysInOrder, resolvedAnchor, focus)

        // KMK v0.8.18-fix1: the right-edge quick-access panel was removed from this and every other
        // Recommendation Settings detail screen -- see exh.recs.settings shared components for its new
        // home (For You / Loved / Liked / Disliked only).
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.rec_hub_your_taste),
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
                LazyColumn(
                    state = lazyListState,
                    contentPadding = listContentPadding,
                    modifier = Modifier.weight(1f).flashRow(lazyListState, resolvedAnchor, fromNotification, focus),
                ) {
                    // KMK v0.8.14: moved in from the retired For You screen -- see class doc.
                    item(key = "rated_header") {
                        // KMK v0.9.4: no summary line; it repeated the three controls right below it.
                        SectionHeader(stringResource(KMR.strings.rec_settings_ratings_known_manga_header))
                    }
                    item(key = "hide_known_manga") {
                        HideKnownMangaRow(
                            enabled = state.hideKnownManga,
                            onToggle = { screenModel.setHideKnownManga(!state.hideKnownManga) },
                        )
                    }
                    item(key = "rated_content") {
                        RatedVisibilityContent(
                            current = state.ratedMangaVisibility,
                            onSelect = screenModel::setRatedMangaVisibility,
                            coveredByHideKnown = state.hideKnownManga,
                        )
                    }
                    item(key = "min_chapter_count") {
                        val offLabel = stringResource(KMR.strings.rec_min_chapter_count_off)
                        BoundedIntPreferenceRow(
                            title = stringResource(KMR.strings.rec_min_chapter_count),
                            summary = stringResource(KMR.strings.rec_min_chapter_count_summary),
                            valueTitle = stringResource(KMR.strings.rec_min_chapter_count),
                            current = exh.recs.RecommendationMinChapterCountPolicy.resolve(state.minChapterCount),
                            enabled = true,
                            min = exh.recs.RecommendationMinChapterCountPolicy.MIN,
                            max = exh.recs.RecommendationMinChapterCountPolicy.MAX,
                            valueLabel = { if (it == exh.recs.RecommendationMinChapterCountPolicy.OFF) offLabel else androidPluralStringResource(R.plurals.kmk_followup_5_chapters, it, it) },
                            onValueChange = screenModel::setMinChapterCount,
                        )
                    }
                    // KMK --> v0.8.24 recent-reading profile
                    item(key = "recent_reading") {
                        BoundedIntPreferenceRow(
                            title = stringResource(KMR.strings.rec_recent_reading),
                            summary = stringResource(KMR.strings.rec_recent_reading_summary),
                            valueTitle = stringResource(KMR.strings.rec_recent_reading_window),
                            current = exh.recs.RecentReadingPolicy.resolveWindowDays(state.recentReadingWindowDays),
                            enabled = state.recentReadingEnabled,
                            min = exh.recs.RecentReadingPolicy.MIN_WINDOW_DAYS,
                            max = exh.recs.RecentReadingPolicy.MAX_WINDOW_DAYS,
                            valueLabel = { pluralStringResource(KMR.plurals.rec_recent_reading_days, count = it, it) },
                            onEnabledChange = screenModel::setRecentReadingEnabled,
                            onValueChange = screenModel::setRecentReadingWindowDays,
                        )
                    }
                    item(key = "recent_reading_influence") {
                        val labels = mapOf(
                            RecentReadingPolicy.OFF to stringResource(KMR.strings.rec_min_chapter_count_off),
                            RecentReadingPolicy.LOW to androidStringResource(R.string.kmk_recent_influence_low),
                            RecentReadingPolicy.BALANCED to androidStringResource(R.string.kmk_recent_influence_balanced),
                            RecentReadingPolicy.HIGH to androidStringResource(R.string.kmk_recent_influence_high),
                            RecentReadingPolicy.VERY_HIGH to androidStringResource(R.string.kmk_recent_influence_very_high),
                        )
                        SameMangaListPrefRow(
                            title = androidStringResource(R.string.kmk_recent_influence),
                            summary = androidStringResource(R.string.kmk_recent_influence_summary),
                            current = if (state.recentReadingEnabled) {
                                state.recentReadingInfluence
                            } else {
                                RecentReadingPolicy.OFF
                            },
                            options = labels.keys.toList(),
                            valueLabel = { labels.getValue(it) },
                            onSelect = screenModel::setRecentReadingInfluence,
                        )
                    }
                    item(key = "recent_reading_min_chapters") {
                        val minimum = exh.recs.RecentReadingPolicy.resolveMinChapters(state.recentReadingMinChapters)
                        val offLabel = stringResource(KMR.strings.rec_min_chapter_count_off)
                        val describe: @Composable (Int) -> String = { threshold ->
                            if (threshold <= 1) {
                                stringResource(KMR.strings.rec_short_manga_full_weight)
                            } else {
                                stringResource(KMR.strings.rec_recent_reading_min_chapters_summary, threshold)
                            }
                        }
                        BoundedIntPreferenceRow(
                            title = stringResource(KMR.strings.rec_recent_reading_min_chapters),
                            summary = describe(minimum),
                            summaryForValue = describe,
                            valueTitle = stringResource(KMR.strings.rec_recent_reading_min_chapters),
                            current = minimum,
                            enabled = state.recentReadingEnabled,
                            min = exh.recs.RecentReadingPolicy.MIN_MIN_CHAPTERS,
                            max = exh.recs.RecentReadingPolicy.MAX_MIN_CHAPTERS,
                            valueLabel = {
                                if (it == 0) offLabel else androidPluralStringResource(R.plurals.kmk_followup_5_chapters, it, it)
                            },
                            onValueChange = screenModel::setRecentReadingMinChapters,
                        )
                    }
                    // KMK <--

                    item(key = "tag_header") {
                        // Each group below shows its own count, so the header needs no summary.
                        SectionHeader(stringResource(KMR.strings.taste_settings_tag_prefs))
                    }
                    item(key = "tag_content") {
                        TagPreferencesContent(
                            tags = state.tagPreferences,
                            onAddClicked = screenModel::openAddTagDialog,
                            onEditClicked = screenModel::openEditTagDialog,
                            onDeleteClicked = screenModel::removeTagPreference,
                        )
                    }
                    // KMK v0.8.10: taste suggestions -- derived purely from the user's own rated manga,
                    // added via the exact same TagPreference mutation as the dialog above.
                    item(key = "suggestions_header") {
                        SectionHeader(stringResource(KMR.strings.taste_suggestions_header))
                    }
                    item(key = "suggestions_content") {
                        TasteInsightContent(
                            state = state.tasteSuggestions,
                            loading = KMR.strings.taste_suggestions_loading,
                            failure = KMR.strings.taste_suggestions_load_failed,
                            onRetry = { suggestionsRetry++ },
                        ) { suggestions ->
                            TasteSuggestionsContent(
                                suggestions = suggestions,
                                onAddPreferred = { screenModel.addTasteSuggestion(it, TagPreference.PREFER) },
                                onAddBlocked = { screenModel.addTasteSuggestion(it, TagPreference.BLOCK) },
                            )
                        }
                    }
                    // KMK v0.8.25: how well the sources you use match this taste lives here, next to the taste itself
                    item(key = "source_match_section") {
                        SectionHeader(stringResource(KMR.strings.source_match_title))
                    }
                    sourceMatchItems(evalState, recQualityQueue, evalModel) {
                        navigator.push(exh.recs.evaluation.SourceEvaluationScreen())
                    }
                    // KMK v0.8.24: the language selector lives with the other general preferences.
                    item(key = "recommendation_languages_header") {
                        SectionHeader(
                            stringResource(KMR.strings.rec_settings_management_languages_header),
                            summary = pluralStringResource(KMR.plurals.rec_settings_summary_languages, count = state.recommendationLanguages.size, state.recommendationLanguages.size),
                        )
                    }
                    item(key = "recommendation_languages_content") {
                        LanguageSelectorContent(
                            selectedLanguages = state.recommendationLanguages,
                            availableLanguages = state.availableLanguages,
                            onToggle = screenModel::toggleRecommendationLanguage,
                        )
                    }
                }
            }
        }

        when (val dialog = state.dialog) {
            RecommendationsSettingsScreenModel.Dialog.AddTag -> {
                TagPreferenceDialog(
                    initialName = "",
                    initialPreference = TagPreference.PREFER,
                    onDismiss = screenModel::dismissDialog,
                    saving = state.tagWriteInProgress,
                    saveFailed = state.tagDialogSaveFailed,
                    onConfirm = { name, pref -> screenModel.setTagPreference(name, pref, fromDialog = true) },
                )
            }
            is RecommendationsSettingsScreenModel.Dialog.EditTag -> {
                TagPreferenceDialog(
                    initialName = dialog.tag.displayName,
                    initialPreference = TagPreference.fromValue(dialog.tag.preference) ?: TagPreference.PREFER,
                    editing = true,
                    onDismiss = screenModel::dismissDialog,
                    saving = state.tagWriteInProgress,
                    saveFailed = state.tagDialogSaveFailed,
                    onConfirm = { name, pref -> screenModel.setTagPreference(name, pref, fromDialog = true) },
                )
            }
            null -> {}
        }
    }
}
// KMK <--

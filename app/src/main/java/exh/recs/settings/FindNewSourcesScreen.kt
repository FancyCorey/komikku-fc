package exh.recs.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.core.model.rememberNavigatorScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.more.settings.widget.SwitchPreferenceWidget
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import eu.kanade.presentation.more.settings.widget.flashRow
import exh.recs.evaluation.SOURCE_CHECK_STATUS_ANCHOR
import exh.recs.evaluation.SourceAutoRecheckPolicy
import exh.recs.evaluation.SourceAutoRecheckScheduler
import exh.recs.evaluation.SourceCheckScreen
import exh.recs.evaluation.SourceEvaluationDialogs
import exh.recs.evaluation.SourceEvaluationScreen
import exh.recs.evaluation.SourceEvaluationScreenModel
import exh.recs.evaluation.SourceEvaluationUpdateResultsDialog
import exh.recs.evaluation.sourceEvaluationInstallerItems
import exh.recs.evaluation.sourceEvaluationInstallerKeys
import exh.recs.evaluation.sourceEvaluationLeftoverItem
import exh.recs.evaluation.sourceEvaluationLeftoverKeys
import exh.recs.evaluation.sourceEvaluationUpdateItems
import exh.recs.evaluation.sourceEvaluationUpdateKeys
import exh.util.PreferenceJournalActionType
import exh.util.PreferenceUndoJournal
import exh.util.PreferenceUndoRecorder
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import tachiyomi.core.common.preference.Preference
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.DateFormat
import java.util.Date

// KMK v0.8.24 -->
/**
 * "Find new sources": the single place for judging the sources you have against your taste and discovering ones you do not.
 * It replaces two separate top-level pages (Source Evaluation and Sources to Try), which stay as the detail pages
 * behind the two rows below with unchanged controls. KMK v0.9.4: the automatic check of installed sources moved to
 * [AutomaticChecksScreen], its own page on the For You settings list.
 */
class FindNewSourcesScreen(
    // KMK v0.8.25: a settings-search result for Refresh suggestions or the installer scrolls to it
    anchor: String? = null,
) : SourceCheckScreen(anchor) {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val navigateUp = rememberRecommendationSettingsNavigateUp(navigator)
        val context = LocalContext.current
        val screenModel = navigator.rememberNavigatorScreenModel { RecommendationsSettingsScreenModel() }
        val state by screenModel.state.collectAsState()

        // KMK v0.8.25: Check older results again and Installer and cleanup are on this page, not at the bottom of the evaluation page
        val evalModel = navigator.rememberNavigatorScreenModel(tag = "source-evaluation-embedded") { SourceEvaluationScreenModel(context) }
        val evalState by evalModel.state.collectAsState()
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(evalModel, lifecycle) {
            val observer = object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = evalModel.refreshShizukuState()
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                evalModel.clearCompletionOnLeave()
            }
        }
        var showUpdateResults by rememberSaveable { mutableStateOf(false) }
        val lazyListState = rememberLazyListState()
        // KMK v0.9.2: a leftover notice first, Refresh suggestions right under Suggested for you, then the installer
        val itemKeysInOrder = remember(evalState) {
            sourceEvaluationLeftoverKeys(evalState) +
                listOf("check_my_sources", "suggested_sources") +
                sourceEvaluationUpdateKeys(evalState) +
                sourceEvaluationInstallerKeys(evalState)
        }
        val focus = notificationFocus
        val fromNotification = anchor == SOURCE_CHECK_STATUS_ANCHOR || focus != 0
        val resolvedAnchor = when {
            fromNotification -> when {
                "reassess_progress" in itemKeysInOrder -> "reassess_progress"
                "reassess_summary" in itemKeysInOrder -> "reassess_summary"
                else -> "refresh_suggestions"
            }
            else -> anchor
        }
        // KMK v0.9.2: rows such as the leftover notice and the Refresh suggestions cards appear once the check state
        // loads, so the target is looked up after that, once, with the keys as they are then.
        val anchorReady = (fromNotification && resolvedAnchor != "refresh_suggestions") ||
            (!evalState.isLoadingCandidates && evalState.installerPolicy != null)
        val currentKeys by rememberUpdatedState(itemKeysInOrder)
        var anchorHandled by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(resolvedAnchor, anchorReady, focus) {
            if ((!fromNotification && anchorHandled) || !anchorReady || resolvedAnchor == null) return@LaunchedEffect
            val index = resolveAnchorIndex(currentKeys, resolvedAnchor) ?: return@LaunchedEffect
            anchorHandled = true
            lazyListState.animateScrollToItem(index)
        }
        // Set up installer in the Refresh suggestions dialog scrolls this page to the installer
        var installerScrollRequest by remember { mutableIntStateOf(0) }
        LaunchedEffect(installerScrollRequest) {
            if (installerScrollRequest == 0) return@LaunchedEffect
            resolveAnchorIndex(currentKeys, "installer_header")?.let { lazyListState.animateScrollToItem(it) }
        }
        SourceEvaluationDialogs(evalState, evalModel, showScreenError = true)
        if (showUpdateResults) {
            SourceEvaluationUpdateResultsDialog(
                evalState,
                evalModel,
                onDismiss = { showUpdateResults = false },
                onSetUpInstaller = { installerScrollRequest++ },
            )
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.rec_hub_find_sources),
                    navigateUp = navigateUp,
                    scrollBehavior = scrollBehavior,
                    actions = {
                        AppBarActions(
                            persistentListOf(
                                AppBar.Action(
                                    title = stringResource(KMR.strings.rec_settings_search),
                                    icon = Icons.Outlined.Search,
                                    onClick = { navigator.push(RecommendationSettingsSearchScreen()) },
                                ),
                            ),
                        )
                    },
                )
            },
        ) { contentPadding ->
            LazyColumn(
                state = lazyListState,
                contentPadding = contentPadding,
                modifier = Modifier.flashRow(lazyListState, resolvedAnchor, fromNotification && anchorReady, focus),
            ) {
                sourceEvaluationLeftoverItem(evalState, evalModel)
                item(key = "check_my_sources") {
                    TextPreferenceWidget(
                        title = stringResource(KMR.strings.rec_hub_check_sources),
                        subtitle = stringResource(KMR.strings.rec_hub_check_sources_summary),
                        onPreferenceClick = { navigator.push(SourceEvaluationScreen()) },
                    )
                }
                item(key = "suggested_sources") {
                    TextPreferenceWidget(
                        title = stringResource(KMR.strings.rec_hub_suggested_sources),
                        subtitle = if (state.nonInstalledSuggestions.isEmpty()) {
                            stringResource(KMR.strings.rec_hub_suggested_sources_summary)
                        } else {
                            pluralStringResource(
                                KMR.plurals.rec_hub_suggestions_count,
                                count = state.nonInstalledSuggestions.size,
                                state.nonInstalledSuggestions.size,
                            ) + ". " + stringResource(KMR.strings.rec_hub_suggested_sources_summary)
                        },
                        onPreferenceClick = { navigator.push(RecommendationNonInstalledDiscoverySettingsScreen()) },
                    )
                }
                sourceEvaluationUpdateItems(evalState, evalModel, onShowUpdateResults = { showUpdateResults = true })

                // KMK v0.8.25: the installer the checks use
                sourceEvaluationInstallerItems(evalState, evalModel)
            }
        }
    }
}

// KMK <--

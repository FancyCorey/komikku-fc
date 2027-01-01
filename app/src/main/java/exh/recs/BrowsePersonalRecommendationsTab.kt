package exh.recs

// KMK -->
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.HideSource
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.browse.components.GlobalSearchCardRow
import eu.kanade.presentation.browse.components.GlobalSearchErrorResultItem
import eu.kanade.presentation.browse.components.GlobalSearchResultItem
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.KmkEmptyStateArtwork
import eu.kanade.presentation.components.KmkEmptyStateIllustration
import eu.kanade.presentation.components.SafArtifactCleanupDialog
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.manga.components.LocalOfflineCovers
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.more.settings.screen.SettingsDataScreen
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.sync.optional.SavedPages
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreen
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.setting.showSettingsPage
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.networkStateFlow
import eu.kanade.tachiyomi.util.system.toast
import exh.recs.bestversion.BestVersionCompareScreen
import exh.recs.links.GroupResultNotice
import exh.recs.links.groupNoticeActionColors
import exh.recs.loved.LovedMangaScreen
import exh.recs.loved.MangaPreferenceAction
import exh.recs.loved.MangaPreferencePresentationPolicy
import exh.recs.loved.RatedMangaScreen
import exh.recs.matching.CrossExtensionMatchMode
import exh.recs.matching.CrossExtensionMatchScreen
import exh.recs.matching.MangaIdentityKey
import exh.recs.settings.RecommendationSettingsIndexScreen
import exh.recs.settings.toScreen
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.normalizeTag
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.theme.active
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import androidx.compose.ui.res.pluralStringResource as androidPluralStringResource
import androidx.compose.ui.res.stringResource as androidStringResource
import tachiyomi.core.common.i18n.pluralStringResource as contextPluralStringResource
import tachiyomi.core.common.i18n.stringResource as contextStringResource

@Composable
fun Screen.personalRecommendationsTab(): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val context = LocalContext.current
    val hideSourceNamesForExport = rememberEvaluationModeEnabled()
    // KMK v0.8.24: the recent-reading interactor is passed explicitly (see the screen model's constructor).
    val sourceArranger = remember { Injekt.get<SourceAutoArrangeRunner>() }
    val screenModel = rememberScreenModel {
        ForYouStartupTrace.begin("model_construct_start")
        BrowsePersonalRecommendationsScreenModel(
            getRecentReadingTagWeights = Injekt.get(),
            isNetworkConstrained = { ForYouDataSavingPolicy.isConstrained(context) },
            getSourceRecommendationFit = Injekt.get(),
            sourceOrderQuality = sourceArranger.quality,
            // KMK v0.8.25: the load does its own work off the main thread; see the constructor
            loadDispatcher = kotlinx.coroutines.Dispatchers.Default,
            hasConnection = { context.activeNetworkState().isConnected },
        )
    }
    val trackerLists = rememberScreenModel { exh.recs.trackerlists.TrackerListsScreenModel() }
    val trackerListsState by trackerLists.state.collectAsState()
    LaunchedEffect(screenModel, context) {
        context.networkStateFlow().collect { network ->
            if (!network.isConnected) screenModel.onConnectionLost()
        }
    }
    val drawnState by remember(screenModel) { screenModel.state.drawnTogetherWhileLoading() }
        .collectAsState(initial = null)
    // Use the existing feed for the first frame. Only the batched flow drives later updates.
    val rawState = drawnState ?: screenModel.state.collectAsState().value
    val exclusionRead by screenModel.feedExclusions.collectAsState()
    val retryExclusions = screenModel.exclusionReader::retry
    val exclusions = exclusionRead.keys
    // KMK v0.9.0: identity keys; structural equality here compared every card on each update
    val state = remember(IdentityKey(rawState), IdentityKey(exclusions)) {
        // Keep retained cards private until local eligibility checks finish.
        rawState.forYouDisplayState(if (rawState.checkingEligibility) null else exclusions)
    }
    val scope = rememberCoroutineScope()
    val savedPageAccess = remember { SavedPageAccess() }
    val savedPageCapture = remember { SavedPageCapture() }
    var savedPageReview by remember { mutableStateOf<SavedPageDraft?>(null) }
    var savingPage by remember { mutableStateOf(false) }

    // The outer navigator owns HomeScreen. A completed push can dispose this composition
    // before Voyager goes idle, so keep the pending visit with the retained screen model.
    val atHome = navigator.lastItem == HomeScreen
    DisposableEffect(screenModel, navigator, atHome) {
        if (!atHome) {
            screenModel.nestedVisit.leftHome()
        } else if (screenModel.nestedVisit.consumeReturn()) {
            if (!screenModel.resumeMangaVisit()) screenModel.reloadAfterNestedVisit()
        } else if (screenModel.state.value.profileIsEmpty) {
            screenModel.refresh()
        }
        onDispose {
            if (navigator.lastItem != HomeScreen) screenModel.nestedVisit.leftHome()
        }
    }

    // KMK --> v0.7.5: source row targeted for export (null = Top Picks)
    // KMK <--

    // KMK --> v0.8.16: For You long-press selection mode -- local UI state only, no domain writes
    // until an action button is pressed. Keyed by MangaIdentityKey (source+url) rather than local id
    // since recommendation results may not all be localized identically.
    var selectedManga by remember { mutableStateOf<Map<MangaIdentityKey, Manga>>(emptyMap()) }
    LaunchedEffect(exclusions) {
        selectedManga = selectedManga.filterValues { exclusions != null && MangaTasteKey(it.source, it.url) !in exclusions }
    }
    val selectionMode = ForYouSelectionPolicy.isSelectionMode(selectedManga)
    var ratingsToClear by remember { mutableStateOf<List<Manga>?>(null) }

    // KMK v0.8.17-fix1: rate-other-versions continuation -- offered only when exactly one manga was
    // selected for a Love/Like/Dislike action, per the plan's decision not to prompt per-item during
    // a multi-select bulk rate. Holds the just-rated manga id + rating so the dialog below can route
    // into the existing CrossExtensionMatchScreen flow without inventing a new grouping mechanism.
    var pendingRateOtherVersions by remember { mutableStateOf<Pair<Long, MangaRating>?>(null) }
    // KMK <--
    // KMK v0.9.0: "Why this?" for the one selected manga
    var whyThis by remember { mutableStateOf<PersonalRecommendation?>(null) }
    var selectedRecommendationCards by remember { mutableStateOf<Map<MangaIdentityKey, PersonalRecommendation>>(emptyMap()) }
    LaunchedEffect(selectedManga.keys) {
        selectedRecommendationCards = selectedRecommendationCards.filterKeys { it in selectedManga }
    }

    // KMK v0.8.21: applied For You focus is persisted separately from taste, saved modes, backups,
    // sync, exports, and Action History. Dialog edits remain local until Apply or Clear.
    // KMK v0.8.21-fix5: R4/AUG-14 completion -- direct product correction (2026-08-25). Focus is
    // a real include/exclude filter again (see RecommendationFocusPolicy's own doc for why the
    // rerank-only design was rejected): focusInclude/focusExclude are canonical (normalizeTag()'d)
    // group keys the user marked Include/Exclude, focusMatchAll governs only focusInclude (true =
    // Match All, the default; false = Match Any). showBroaderResults is a purely transient,
    // non-persisted UI toggle -- see its own doc below.
    var focusDialogOpen by remember { mutableStateOf(false) }
    // KMK v0.9.4: Settings › For You › Focus modes can open this dialog directly
    LaunchedEffect(Unit) { ForYouFocusRequest.requests.collect { focusDialogOpen = true } }
    // KMK v0.8.25: arrange the sources on this page; the settings model it needs is only created while arranging
    var arrangingSources by rememberSaveable { mutableStateOf(false) }
    var arrangingTrackerLists by rememberSaveable { mutableStateOf(false) }
    val persistedFocus by screenModel.activeFocusCriteria.collectAsState()
    var focusInclude by remember(persistedFocus) { mutableStateOf(persistedFocus.include) }
    var focusExclude by remember(persistedFocus) { mutableStateOf(persistedFocus.exclude) }
    var focusMatchAll by remember(persistedFocus) { mutableStateOf(persistedFocus.matchAll) }
    var focusSearchQuery by remember { mutableStateOf("") }
    val showBroaderResults by screenModel.showBroaderResults.collectAsState()
    val focusCriteria = remember(focusInclude, focusExclude, focusMatchAll) {
        RecommendationFocusPolicy.FocusCriteria(focusInclude, focusExclude, focusMatchAll)
    }
    // focusOptions previously came only from genres
    // present in state.items -- the confirmed "loaded-result-only" gap. Now unions those with
    // state.focusKnownGroups (every canonical group the user's persisted tag-alias table and the
    // built-in synonym list know about, from BrowsePersonalRecommendationsScreenModel.refresh's
    // buildFocusKnownGroups -- not limited to what happens to be visible right now). Deterministic
    // ordering: alphabetical by canonical (normalizeTag()'d) key, via toSortedSet().
    // KMK v0.9.0: Focus tags, deduplicated rows and focused Top Picks are built off the main thread (ForYouDerived)
    val derived = androidx.compose.runtime.key(state.displayGeneration, state.checkingEligibility, exclusions == null) {
        rememberForYouDerived(state, focusCriteria, exclusions, screenModel.displayCache, rawState).value
    }
    LaunchedEffect(IdentityKey(state), derived, showBroaderResults) {
        val display = derived ?: return@LaunchedEffect
        val rowsReady = display.state === state && display.focus == focusCriteria
        val settled = !state.checkingEligibility && !state.isLoading && state.progress == state.total
        if (rowsReady && settled && display.focus == persistedFocus) {
            val snapshot = display.sourceOrderSnapshot(display.focus.isActive && !showBroaderResults)
            sourceArranger.recordDisplayedOrder(
                snapshot.takeIf { !state.loadFailed && !state.isOffline && !state.profileIsEmpty && it.matchScores.isNotEmpty() },
            )
        }
    }
    // KMK v0.8.21-fix2: AUG-14 slice 3 UI -- saved For You focus modes.
    // KMK v0.8.21-fix4: R4/AUG-14 completion -- rename/edit/delete/reorder and a truthful
    // malformed-preset indicator, previously deferred (see Plan D's "Saved custom modes" frozen
    // contract), are now implemented. Rename/delete/reorder read state was already fully built
    // and tested at the store layer (slice 3); this only adds the UI affordances and the two new
    // dialogs (rename, delete-confirm) below.
    var saveAsDialogOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SavedFocusMode?>(null) }
    var deleteTarget by remember { mutableStateOf<SavedFocusMode?>(null) }
    // KMK v0.8.25: the minimum chapter count from Your taste, chosen here and saved with Apply like the rest of the panel
    var pendingMinChapters by remember(focusDialogOpen) { mutableIntStateOf(screenModel.minChapterCount()) }
    if (focusDialogOpen) {
        val preference = screenModel.savedFocusModes
        val rawModes by remember(preference) { preference.changes() }.collectAsState(preference.get())
        val savedFocusModes = remember(rawModes) { SavedFocusModeStore.parse(rawModes) }
        val focusOptions = derived?.focusOptions.orEmpty()
        val visibleFocusOptions = remember(focusOptions, focusSearchQuery, state.focusAliasMap) {
            filterFocusGroups(focusOptions, focusSearchQuery, state.focusAliasMap)
        }
        // KMK v0.8.24: tags in what For You is showing now, and the picker sections built from them
        val focusShownNow = derived?.focusShownNow.orEmpty()
        val focusLayout = remember(visibleFocusOptions, state.focusPreferredGroups, focusShownNow, focusInclude, focusExclude) {
            FocusPickerLayout.build(visibleFocusOptions, state.focusPreferredGroups, focusShownNow, focusInclude + focusExclude)
        }
        AlertDialog(
            onDismissRequest = {
                // KMK v0.8.24: closing without Apply discards the unapplied selection; it used to keep filtering the
                // page while the saved focus stayed empty, so Clear focus could not remove it
                focusInclude = persistedFocus.include
                focusExclude = persistedFocus.exclude
                focusMatchAll = persistedFocus.matchAll
                focusSearchQuery = ""
                focusDialogOpen = false
            },
            title = { Text(stringResource(KMR.strings.rec_for_you_focus_title)) },
            text = {
                FocusTagPicker(
                    layout = focusLayout,
                    include = focusInclude,
                    exclude = focusExclude,
                    searching = focusSearchQuery.isNotBlank(),
                    onCycle = { group ->
                        val (newInclude, newExclude) = cycleFocusGroup(group, focusInclude, focusExclude)
                        focusInclude = newInclude
                        focusExclude = newExclude
                    },
                    beforeTags = {
                        item(key = "focus-controls") {
                            ForYouMinChapterRow(selected = pendingMinChapters, onSelect = { pendingMinChapters = it })
                            OutlinedTextField(
                                value = focusSearchQuery,
                                onValueChange = { focusSearchQuery = it },
                                label = { Text(stringResource(KMR.strings.rec_for_you_focus_search_hint)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            // KMK v0.8.24
                            Text(
                                text = stringResource(KMR.strings.rec_focus_chip_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            FocusMatchOptions(focusInclude.size, focusMatchAll, onChange = { focusMatchAll = it })
                        }
                        if (savedFocusModes.isNotEmpty()) {
                            item(key = "saved-heading") {
                                Text(text = stringResource(KMR.strings.rec_for_you_focus_saved_modes_title), style = MaterialTheme.typography.labelMedium)
                            }
                            savedFocusModes.forEachIndexed { index, mode ->
                                item(key = "saved-${mode.id}") {
                                    // KMK v0.8.21-fix4: a preset whose stored criteria no longer fully
                                    // resolve against the live focus-dialog options must say so, not
                                    // silently apply a smaller-than-saved selection or vanish -- per
                                    // SavedFocusModeStore.resolveApply's own contract.
                                    val resolved = SavedFocusModeStore.resolveApply(mode, focusOptions.toSet())
                                    val isStale = resolved.include.size < mode.includeGroups.size ||
                                        resolved.exclude.size < mode.excludeGroups.size
                                    var manageMenuOpen by remember(mode.id) { mutableStateOf(false) }
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = mode.name,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable {
                                                        focusInclude = resolved.include
                                                        focusExclude = resolved.exclude
                                                        focusMatchAll = resolved.matchAll
                                                        screenModel.setActiveFocus(resolved)
                                                        focusDialogOpen = false
                                                    }
                                                    .padding(vertical = MaterialTheme.padding.small),
                                            )
                                            IconButton(
                                                onClick = {
                                                    val ids = savedFocusModes.map { it.id }.toMutableList()
                                                    ids.add(index - 1, ids.removeAt(index))
                                                    screenModel.reorderFocusModes(ids)
                                                },
                                                enabled = index > 0,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.KeyboardArrowUp,
                                                    contentDescription = stringResource(KMR.strings.rec_for_you_focus_move_up),
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    val ids = savedFocusModes.map { it.id }.toMutableList()
                                                    ids.add(index + 1, ids.removeAt(index))
                                                    screenModel.reorderFocusModes(ids)
                                                },
                                                enabled = index < savedFocusModes.lastIndex,
                                            ) {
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
                                                            renameTarget = mode
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(KMR.strings.rec_for_you_focus_update)) },
                                                        enabled = focusCriteria.isActive,
                                                        onClick = {
                                                            manageMenuOpen = false
                                                            screenModel.updateFocusModeCriteria(mode.id, focusInclude, focusExclude, focusMatchAll)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(MR.strings.action_delete)) },
                                                        onClick = {
                                                            manageMenuOpen = false
                                                            deleteTarget = mode
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                        if (isStale) {
                                            Text(
                                                text = stringResource(KMR.strings.rec_for_you_focus_stale),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                            }
                            item(key = "saved-divider") { HorizontalDivider() }
                        }
                    },
                    afterTags = {
                        item(key = "focus-footer") {
                            if (focusOptions.isEmpty()) {
                                Text(stringResource(KMR.strings.rec_for_you_focus_empty))
                            } else if (visibleFocusOptions.isEmpty()) {
                                Text(stringResource(KMR.strings.rec_for_you_focus_search_empty))
                            }
                        }
                    },
                )
            },
            confirmButton = {
                FocusDraftActions(
                    canSave = focusCriteria.isActive,
                    onClear = {
                        focusInclude = emptySet()
                        focusExclude = emptySet()
                        focusMatchAll = true
                        focusSearchQuery = ""
                        screenModel.setActiveFocus(RecommendationFocusPolicy.FocusCriteria.EMPTY)
                        focusDialogOpen = false
                    },
                    onSaveAs = { saveAsDialogOpen = true },
                    onApply = {
                        focusSearchQuery = ""
                        screenModel.setMinChapterCount(pendingMinChapters)
                        screenModel.setActiveFocus(focusCriteria)
                        focusDialogOpen = false
                    },
                )
            },
        )
    }
    if (saveAsDialogOpen) {
        var saveAsName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saveAsDialogOpen = false },
            title = { Text(stringResource(KMR.strings.rec_for_you_focus_save_as_title)) },
            text = {
                OutlinedTextField(
                    value = saveAsName,
                    onValueChange = { saveAsName = it },
                    label = { Text(stringResource(KMR.strings.rec_for_you_focus_save_as_hint)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        screenModel.saveFocusMode(saveAsName, focusInclude, focusExclude, focusMatchAll)
                        saveAsDialogOpen = false
                    },
                    enabled = saveAsName.isNotBlank(),
                ) {
                    Text(stringResource(KMR.strings.rec_for_you_focus_save_as_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { saveAsDialogOpen = false }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
    // KMK v0.8.21-fix4: R4/AUG-14 completion -- rename dialog, mirroring the Save-as dialog's own
    // shape exactly (same OutlinedTextField/confirm-on-non-blank pattern).
    renameTarget?.let { target ->
        var renameName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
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
                        renameTarget = null
                    },
                    enabled = renameName.isNotBlank(),
                ) {
                    Text(stringResource(KMR.strings.rec_for_you_focus_rename_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
    // KMK v0.8.21-fix4: R4/AUG-14 completion -- delete requires an explicit confirmation, same as
    // every other destructive action in this feature area (RatedMangaConfirmDialog etc.).
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(KMR.strings.rec_for_you_focus_delete_confirm_title)) },
            text = { Text(context.contextStringResource(KMR.strings.rec_for_you_focus_delete_confirm_message, target.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        screenModel.deleteFocusMode(target.id)
                        deleteTarget = null
                    },
                ) {
                    Text(stringResource(MR.strings.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }

    // `screenModel.exportInputSnapshot` is captured at the
    // moment the export is requested (see the two `onClick`/`onLongClickSource` sites below), before
    // the picker opens. The snapshot keeps the visible results stable when the picker
    // returns, so the recommendation results backing the export cannot change out from under a
    // bundle that may already be mid-write. The SAF document lifecycle (register-before-write,
    // retain on stale/empty/failed/cancelled, exact-Uri-only cleanup) is owned by SafExportCoordinator.
    // the
    // coordinator now lives on BrowsePersonalRecommendationsScreenModel (screenModelScope-owned), not
    // `remember`ed here.
    // The operation is reserved at
    // the export-click, before the picker launches -- see the two export-click sites below.
    var exportPendingOperationId by rememberSaveable { mutableStateOf<String?>(null) }
    val exportCleanupOffer by screenModel.exportCoordinator.cleanupOffer.collectAsState()
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val operationId = exportPendingOperationId
        exportPendingOperationId = null
        if (operationId == null || !screenModel.exportCoordinator.ownsReservation(operationId)) {
            if (uri != null) context.toast(eu.kanade.tachiyomi.R.string.kmk_export_picker_expired)
            return@rememberLauncherForActivityResult
        }
        val snapState = screenModel.exportInputSnapshot
        val targetSource = screenModel.pendingExportSource
        val isTopPicks = screenModel.pendingExportIsTopPicks
        screenModel.exportInputSnapshot = null
        screenModel.pendingExportSource = null
        screenModel.pendingExportIsTopPicks = false
        if (uri == null) {
            screenModel.exportCoordinator.cancelReservation(operationId)
            return@rememberLauncherForActivityResult
        }
        if (!screenModel.exportRecommendationBundle(context, operationId, uri, snapState, targetSource, isTopPicks)) {
            context.toast(eu.kanade.tachiyomi.R.string.kmk_export_picker_expired)
        }
    }
    // KMK <--

    // KMK v0.8.17-fix1: rate-other-versions continuation dialog -- offered only after rating exactly
    // one selected For You manga (see onRateSelected above). Routes into the existing
    // CrossExtensionMatchScreen flow already used by manga detail and Rated Manga; no new grouping
    // system. Closing/declining never undoes the rating already committed in onRateSelected.
    whyThis?.let { scored -> WhyThisDialog(scored, onDismiss = { whyThis = null }) }

    pendingRateOtherVersions?.let { (mangaId, rating) ->
        AlertDialog(
            onDismissRequest = { pendingRateOtherVersions = null },
            title = { Text(stringResource(KMR.strings.rec_for_you_rate_other_versions_prompt)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRateOtherVersions = null
                        navigator.push(CrossExtensionMatchScreen.fromMode(mangaId, CrossExtensionMatchMode.Rating(rating)))
                    },
                ) {
                    Text(stringResource(KMR.strings.rec_for_you_rate_other_versions_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRateOtherVersions = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }

    // Exact-Uri-only Remove/Keep cleanup,
    // offered for every outcome (not only success) -- see SafExportCoordinator.
    exportCleanupOffer?.let { offer ->
        SafArtifactCleanupDialog(
            context = context,
            offer = offer,
            successTitleRes = KMR.strings.extension_export_cleanup_title,
            successBodyRes = KMR.strings.generic_export_cleanup_success_body,
            incompleteTitleRes = KMR.strings.extension_export_cleanup_incomplete_title,
            incompleteBodyRes = KMR.strings.extension_export_cleanup_incomplete_body,
            removeRes = KMR.strings.extension_export_cleanup_remove,
            keepRes = KMR.strings.extension_export_cleanup_keep,
            removedRes = KMR.strings.extension_export_cleanup_removed,
            removeFailedRes = KMR.strings.extension_export_cleanup_failed,
            onRemoved = { screenModel.exportCoordinator.clear(offer.operationId) },
            onKept = { screenModel.exportCoordinator.clear(offer.operationId) },
            onDismissed = { screenModel.exportCoordinator.clear(offer.operationId) },
        )
    }
    // KMK <--

    savedPageReview?.let { reviewed ->
        val incognito by remember(savedPageAccess) { savedPageAccess.incognitoChanges() }
            .collectAsState(savedPageAccess.incognito())
        LaunchedEffect(incognito) {
            if (incognito) savedPageReview = null
        }
        LaunchedEffect(reviewed) {
            savedPageAccess.connectionChanges().collect { (configured, accountScope) ->
                if (!configured || accountScope != reviewed.accountScope || !savedPageAccess.enabled()) {
                    savedPageReview = null
                }
            }
        }
        if (!incognito) {
            SavedPageSaveDialog(
                picks = reviewed.picks,
                evaluationMode = rememberEvaluationModeEnabled(),
                onDismiss = { savedPageReview = null },
                onConfirm = {
                    savedPageReview = null
                    savingPage = true
                    scope.launch {
                        try {
                            val success = savedPageAction {
                                check(SavedPages.scope() == reviewed.accountScope)
                                check(savedPageAccess.capture(reviewed.cards) == reviewed.picks)
                                check(savedPageAccess.enabled() && !savedPageAccess.incognito())
                                SavedPages.save(reviewed.picks, reviewed.accountScope)
                            }
                            context.toast(if (success) KMR.strings.saved_pages_saved else KMR.strings.saved_pages_error)
                        } finally {
                            savingPage = false
                        }
                    }
                },
            )
        }
    }

    return TabContent(
        titleRes = KMR.strings.taste_recommendations_tab,
        // KMK v0.8.11: Loved/Liked/Disliked were three separate always-visible top-bar icons plus
        // Refresh/Export/Settings -- six icons total, crowding phone width. Loved/Liked/Disliked are
        // now grouped under one "Rated manga" menu, and Export moved to the overflow menu; Refresh
        // and Settings remain the two always-visible primary actions. No action was removed or
        // hidden behind long-press -- every destination is still one or two taps away.
        // KMK v0.9.0: three icons a reader recognises (Focus, Settings, Your ratings); Refresh (also pull down) in the menu
        actions = persistentListOf(
            AppBar.Action(
                title = stringResource(KMR.strings.rec_for_you_focus),
                icon = Icons.Outlined.FilterList,
                iconTint = if (focusCriteria.isActive) MaterialTheme.colorScheme.active else LocalContentColor.current,
                onClick = { focusDialogOpen = true },
            ),
            // KMK v0.9.0: Recommendation Settings is one tap away, as a gear beside Focus
            AppBar.Action(
                title = stringResource(KMR.strings.taste_settings_title),
                icon = Icons.Outlined.Settings,
                // KMK v0.8.8: entry point is now the concise settings index, not the single big screen directly.
                onClick = { navigator.push(RecommendationSettingsIndexScreen) },
            ),
            AppBar.ActionCompose(
                title = stringResource(KMR.strings.rec_rated_manga_menu),
            ) {
                var showRatedMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { showRatedMenu = true }) {
                        Icon(
                            imageVector = Icons.Outlined.Favorite,
                            contentDescription = stringResource(KMR.strings.rec_rated_manga_menu),
                        )
                    }
                    DropdownMenu(
                        expanded = showRatedMenu,
                        onDismissRequest = { showRatedMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(KMR.strings.loved_manga_title)) },
                            leadingIcon = { Icon(Icons.Outlined.Favorite, contentDescription = null) },
                            onClick = {
                                showRatedMenu = false
                                navigator.push(LovedMangaScreen())
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(KMR.strings.liked_manga_title)) },
                            leadingIcon = { Icon(Icons.Outlined.ThumbUp, contentDescription = null) },
                            onClick = {
                                showRatedMenu = false
                                navigator.push(RatedMangaScreen(MangaRating.LIKE.value))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(KMR.strings.disliked_manga_title)) },
                            leadingIcon = { Icon(Icons.Outlined.ThumbDown, contentDescription = null) },
                            onClick = {
                                showRatedMenu = false
                                navigator.push(RatedMangaScreen(MangaRating.DISLIKE.value))
                            },
                        )
                        // KMK v0.8.21-fix3: R1 correction -- Not Interested now pushes the same
                        // RatedMangaScreen every other rating tier uses (structural parity: same
                        // grid, grouping, export, bulk-select, focus badges), not a separate
                        // bespoke screen built on the legacy preference store.
                        DropdownMenuItem(
                            text = { Text(stringResource(KMR.strings.not_interested_manga_title)) },
                            leadingIcon = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
                            onClick = {
                                showRatedMenu = false
                                navigator.push(RatedMangaScreen(MangaRating.NOT_INTERESTED.value))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(KMR.strings.rec_hidden_manga)) },
                            leadingIcon = { Icon(Icons.Outlined.HideSource, contentDescription = null) },
                            onClick = {
                                showRatedMenu = false
                                navigator.push(exh.recs.settings.HiddenMangaScreen())
                            },
                        )
                    }
                }
            },
            AppBar.OverflowAction(
                title = stringResource(MR.strings.action_webview_refresh),
                onClick = screenModel::userRefresh,
            ),
            // KMK v0.8.25: arrange the For You sources on the page itself
            AppBar.OverflowAction(
                title = stringResource(KMR.strings.rec_arrange_sources),
                onClick = {
                    arrangingTrackerLists = false
                    arrangingSources = true
                },
            ),
            // KMK v0.8.24: the source evaluation page, one tap from For You
            AppBar.OverflowAction(
                title = stringResource(KMR.strings.rec_hub_check_sources),
                onClick = { navigator.push(exh.recs.evaluation.SourceEvaluationScreen()) },
            ),
            AppBar.OverflowAction(
                title = stringResource(KMR.strings.saved_pages_save),
                onClick = savePage@{
                    if (savingPage || savedPageReview != null) return@savePage
                    if (savedPageAccess.incognito()) {
                        context.toast(KMR.strings.saved_pages_incognito)
                        return@savePage
                    }
                    if (!savedPageAccess.configured()) {
                        navigator.showSettingsPage(SettingsDataScreen, context.contextStringResource(SYMR.strings.pref_sync_service))
                        return@savePage
                    }
                    val accountScope = SavedPages.scope()
                    if (!savedPageAccess.enabled() || accountScope == null) {
                        navigator.push(SavedPagesScreen())
                        return@savePage
                    }
                    val cards = savedPageCapture.read?.invoke().orEmpty()
                    savingPage = true
                    scope.launch {
                        try {
                            val captured = savedPageAction {
                                val picks = savedPageAccess.capture(cards)
                                check(SavedPages.scope() == accountScope)
                                if (picks.isEmpty()) {
                                    context.toast(KMR.strings.saved_pages_no_picks)
                                } else {
                                    savedPageReview = SavedPageDraft(accountScope, cards, picks)
                                }
                            }
                            if (!captured) context.toast(KMR.strings.saved_pages_error)
                        } finally {
                            savingPage = false
                        }
                    }
                },
            ),
            AppBar.OverflowAction(
                title = stringResource(KMR.strings.saved_pages_title),
                onClick = { navigator.push(SavedPagesScreen()) },
            ),
            // KMK --> v0.7.5: Export Top Picks -- moved to overflow in v0.8.11 (Phase G).
            AppBar.OverflowAction(
                title = stringResource(KMR.strings.rec_bundle_export_top_picks),
                onClick = {
                    val operationId = screenModel.exportCoordinator.beginOperation()
                    if (operationId == null) {
                        context.toast(KMR.strings.saf_export_operation_pending)
                    } else {
                        screenModel.pendingExportIsTopPicks = true
                        screenModel.exportInputSnapshot = state
                        exportPendingOperationId = operationId
                        val launched = screenModel.exportCoordinator.launchPicker(
                            operationId = operationId,
                            clearPending = {
                                exportPendingOperationId = null
                                screenModel.exportInputSnapshot = null
                                screenModel.pendingExportSource = null
                                screenModel.pendingExportIsTopPicks = false
                            },
                        ) { exportLauncher.launch("kmk_top_picks.json") }
                        if (!launched) context.toast(eu.kanade.tachiyomi.R.string.kmk_export_picker_launch_failed)
                    }
                },
            ),
            // KMK <--
        ),
        content = { contentPadding, snackbarHostState ->
            // KMK: Back ends selection first, like the library
            BackHandler(enabled = ForYouSelectionPolicy.isSelectionMode(selectedManga)) {
                selectedManga = ForYouSelectionPolicy.clear()
            }
            ratingsToClear?.let { targets ->
                val canClear = exclusions != null && targets.all { target ->
                    MangaIdentityKey(target.source, target.url) in selectedManga &&
                        MangaTasteKey(target.source, target.url) !in exclusions
                }
                if (!canClear) {
                    LaunchedEffect(targets) { ratingsToClear = null }
                    return@let
                }
                val count = targets.size
                eu.kanade.presentation.components.ClearDataConfirmationDialog(
                    title = stringResource(KMR.strings.rated_manga_action_clear_rating),
                    message = pluralStringResource(KMR.plurals.rated_manga_confirm_clear_rating, count, count),
                    onDismissRequest = { ratingsToClear = null },
                    onClear = clear@{
                        if (!canClear) return@clear
                        selectedManga = ForYouSelectionPolicy.clear()
                        scope.launch {
                            val (outcome, cleared) = screenModel.clearSelectedRatings(targets)
                            if (outcome.isNoOp) {
                                context.toast(KMR.strings.rec_no_ratings_to_clear)
                            } else if (cleared.isEmpty()) {
                                showBulkActionFeedback(context, BulkTasteActionType.CLEAR_RATING, outcome)
                            } else {
                                val message = bulkTasteActionMessage(context, BulkTasteActionType.CLEAR_RATING, outcome) ?: return@launch
                                val choice = snackbarHostState.showSnackbar(
                                    message = message,
                                    actionLabel = context.contextStringResource(MR.strings.action_undo),
                                    withDismissAction = true,
                                    duration = SnackbarDuration.Long,
                                )
                                if (choice == SnackbarResult.ActionPerformed) {
                                    val result = screenModel.restoreClearedRatings(cleared)
                                    val feedback = when {
                                        result.allSuccess -> context.contextStringResource(KMR.strings.rec_clear_ratings_undone)
                                        result.partialFailure -> context.contextStringResource(
                                            KMR.strings.rec_bulk_action_undo_partial_failure,
                                            result.successCount,
                                            result.requestedCount,
                                        )
                                        else -> context.contextStringResource(KMR.strings.rec_clear_ratings_undo_failed)
                                    }
                                    context.toast(feedback)
                                }
                            }
                        }
                    },
                )
            }
            // KMK v0.8.25: debug-only start-up stage trace; see ForYouStartupTrace
            LaunchedEffect(Unit) { ForYouStartupTrace.mark("tab_content_composed") }
            LaunchedEffect(state.items.isNotEmpty()) {
                if (state.items.isNotEmpty()) ForYouStartupTrace.mark("rows_visible")
            }
            // KMK v0.8.18-fix1: right-edge quick-access panel overlay -- the v0.8.18-fix1 replacement
            // placement for the panel formerly on Recommendation Settings detail screens. This tab's
            // content is rendered inside BrowseTab's own shared Scaffold (TabContent, not a
            // screen-owned Scaffold), so the overlay is layered here around just this tab's content.
            val batchProgress by exh.recs.links.TrackLocallyBatchRunner.progress.collectAsState()
            val activeBatch = batchProgress.takeUnless { arrangingSources || exclusions == null }
            Column(modifier = Modifier.fillMaxSize().padding(top = if (activeBatch == null) 0.dp else contentPadding.calculateTopPadding())) {
                activeBatch?.let { batch ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (batch.running) {
                                androidStringResource(R.string.kmk_bulk_tracking_progress, batch.completed, batch.mangaIds.size)
                            } else {
                                androidStringResource(R.string.kmk_bulk_tracking_results)
                            },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = {
                            exh.recs.links.TrackLocallyBatchRunner.screen(batch.runId)?.let(navigator::push)
                        }) {
                            Text(androidStringResource(if (batch.running) R.string.kmk_bulk_tracking_view_progress else R.string.kmk_bulk_tracking_view_results))
                        }
                    }
                }
                val feedPadding = if (activeBatch == null) {
                    contentPadding
                } else {
                    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
                    androidx.compose.foundation.layout.PaddingValues(
                        start = contentPadding.calculateStartPadding(direction),
                        end = contentPadding.calculateEndPadding(direction),
                        bottom = contentPadding.calculateBottomPadding(),
                    )
                }
                if (arrangingSources) {
                    // KMK v0.8.25: same rows and model as Recommendation Settings > For You feed; Done refreshes if order or eligibility changed
                    val arrangeModel = rememberScreenModel { exh.recs.settings.RecommendationsSettingsScreenModel() }
                    ForYouArrangeSources(
                        screenModel = arrangeModel,
                        trackerLists = trackerLists,
                        showTrackerLists = arrangingTrackerLists,
                        onShowTrackerLists = { arrangingTrackerLists = it },
                        displayedSourceIds = remember(derived, showBroaderResults) {
                            derived?.let { snapshot ->
                                snapshot.visibleSourceOrder(snapshot.focus.isActive && !showBroaderResults).map { it.id }
                            }.orEmpty()
                        },
                        modifier = Modifier.padding(contentPadding),
                        onDone = { arrangementChanged ->
                            arrangingSources = false
                            if (arrangementChanged) screenModel.refresh()
                        },
                    )
                } else if (exclusions == null) {
                    ForYouExclusionStatus(exclusionRead, retryExclusions, Modifier.padding(contentPadding))
                } else {
                    val trackerListsRow: @Composable (Boolean) -> Unit = { enabled ->
                        exh.recs.trackerlists.TrackerListsRow(
                            state = trackerListsState,
                            enabled = enabled,
                            onLoad = trackerLists::load,
                            onChooseService = trackerLists::choose,
                            onChooseSort = trackerLists::choose,
                            onPlace = { place ->
                                trackerLists.place(place)
                                if (place == exh.recs.trackerlists.TrackerListsPlace.HIDDEN) {
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val choice = snackbarHostState.showSnackbar(
                                            message = context.contextStringResource(KMR.strings.for_you_tracker_lists_hidden),
                                            actionLabel = context.contextStringResource(MR.strings.action_undo),
                                            withDismissAction = true,
                                            duration = SnackbarDuration.Long,
                                        )
                                        if (choice == SnackbarResult.ActionPerformed) trackerLists.undoHide()
                                    }
                                }
                            },
                            onArrange = {
                                arrangingTrackerLists = true
                                arrangingSources = true
                            },
                            onOpen = { entry ->
                                navigator.push(entry.mangaId?.let { MangaScreen(it) } ?: GlobalSearchScreen(entry.title))
                            },
                        )
                    }
                    Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                        PersonalRecommendationsContent(
                            derived = derived,
                            savedPageCapture = savedPageCapture,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            state = state,
                            focusCriteria = focusCriteria,
                            showBroaderResults = showBroaderResults,
                            onShowBroaderResults = { screenModel.setShowBroaderResults(true) },
                            onShowFilteredOnly = { screenModel.setShowBroaderResults(false) },
                            getManga = { manga -> screenModel.getManga(manga, state.resultGeneration) },
                            onVisibleResultsRendered = { cards ->
                                screenModel.recordVisibleExposure(state, cards)
                            },
                            onGroupWhenIdle = { cards ->
                                screenModel.autoGroupDisplayedCandidates(state.resultGeneration, cards)
                            },
                            onClickItem = { manga ->
                                screenModel.openingManga()
                                navigator.push(MangaScreen(manga.id, true))
                            },
                            onClickSource = { source ->
                                val ctx = derived?.state?.searchContexts?.get(source.id)
                                navigator.push(
                                    BrowseSourceScreen(
                                        sourceId = source.id,
                                        listingQuery = ctx?.textQuery,
                                        filtersJson = ctx?.filtersJson,
                                        forYouRestrictionsJson = ctx?.restrictionsJson ?: "{}",
                                    ),
                                )
                            },
                            onClickTopPicks = {
                                val displayed = derived ?: return@PersonalRecommendationsContent
                                val detail = if (showBroaderResults || !displayed.focus.isActive) {
                                    displayed.state.combinedDetailResult
                                } else {
                                    displayed.state.focusedTopPicks(displayed.focus, detail = true)
                                }
                                if (detail is PersonalRecommendationResult.Success && detail.result.isNotEmpty()) {
                                    navigator.push(TopPicksScreen(ArrayList(detail.result.map { it.manga.id }), displayed.state.isLoading))
                                }
                            },
                            // KMK --> v0.7.5: long-press source row to export
                            onLongClickSource = { source ->
                                val operationId = screenModel.exportCoordinator.beginOperation()
                                if (operationId == null) {
                                    context.toast(KMR.strings.saf_export_operation_pending)
                                } else {
                                    screenModel.pendingExportSource = source
                                    screenModel.pendingExportIsTopPicks = false
                                    screenModel.exportInputSnapshot = state
                                    exportPendingOperationId = operationId
                                    val filename = if (hideSourceNamesForExport) {
                                        "kmk_recommendations.json"
                                    } else {
                                        "kmk_${source.name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "_")}.json"
                                    }
                                    val launched = screenModel.exportCoordinator.launchPicker(
                                        operationId = operationId,
                                        clearPending = {
                                            exportPendingOperationId = null
                                            screenModel.exportInputSnapshot = null
                                            screenModel.pendingExportSource = null
                                            screenModel.pendingExportIsTopPicks = false
                                        },
                                    ) { exportLauncher.launch(filename) }
                                    if (!launched) context.toast(eu.kanade.tachiyomi.R.string.kmk_export_picker_launch_failed)
                                }
                            },
                            // KMK <--
                            // KMK v0.8.16: For You long-press selection mode
                            selectedManga = selectedManga,
                            onSelectedRecommendation = { key, card -> selectedRecommendationCards = selectedRecommendationCards + (key to card) },
                            onLongClickManga = { manga ->
                                val key = MangaIdentityKey(manga.source, manga.url)
                                selectedManga = ForYouSelectionPolicy.longPress(selectedManga, key, manga)
                            },
                            onToggleSelectManga = { manga ->
                                val key = MangaIdentityKey(manga.source, manga.url)
                                selectedManga = ForYouSelectionPolicy.toggle(selectedManga, key, manga)
                            },
                            onCloseSelection = { selectedManga = ForYouSelectionPolicy.clear() },
                            // KMK v0.8.17-fix1: rateSelected/markSelectedNotInterested/clearSelectedRatings are
                            // now suspend functions returning a BulkTasteActionOutcome instead of fire-and-forget
                            // -- awaited here so a real success/failure toast can be shown and errors are never
                            // silently swallowed. Selection is cleared once the action is accepted (before the
                            // suspend call returns), matching the app's existing bulk-action convention.
                            onRateSelected = { rating ->
                                val targets = selectedManga.values.toList()
                                val single = targets.singleOrNull()
                                selectedManga = ForYouSelectionPolicy.clear()
                                scope.launch {
                                    val outcome = screenModel.rateSelected(targets, rating)
                                    showBulkActionFeedback(context, bulkTasteActionRatingType(rating), outcome)
                                    if (single != null && outcome.successCount > 0) {
                                        pendingRateOtherVersions = single.id to rating
                                    }
                                }
                            },
                            onNotInterestedSelected = {
                                val targets = selectedManga.values.toList()
                                selectedManga = ForYouSelectionPolicy.clear()
                                scope.launch {
                                    val outcome = screenModel.markSelectedNotInterested(targets)
                                    showBulkActionFeedback(context, BulkTasteActionType.NOT_INTERESTED, outcome)
                                }
                            },
                            onHideSelected = {
                                val targets = selectedManga.values.toList()
                                selectedManga = ForYouSelectionPolicy.clear()
                                val hidden = screenModel.hideSelected(targets)
                                if (hidden.isNotEmpty()) {
                                    scope.launch {
                                        // A second Hide replaces the first message at once.
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val choice = snackbarHostState.showSnackbar(
                                            message = context.contextPluralStringResource(KMR.plurals.rec_hidden_from_for_you, hidden.size, hidden.size),
                                            actionLabel = context.contextStringResource(MR.strings.action_undo),
                                            withDismissAction = true,
                                            duration = SnackbarDuration.Long,
                                        )
                                        if (choice == SnackbarResult.ActionPerformed) screenModel.showHiddenAgain(hidden)
                                    }
                                }
                            },
                            onClearRatingSelected = {
                                ratingsToClear = selectedManga.values.toList().takeIf { it.isNotEmpty() }
                            },
                            onFindBestVersionSelected = {
                                val target = selectedManga.values.singleOrNull()
                                selectedManga = ForYouSelectionPolicy.clear()
                                if (target != null) navigator.push(BestVersionCompareScreen(target.id))
                            },
                            onOpenSelected = {
                                val target = selectedManga.values.singleOrNull()
                                selectedManga = ForYouSelectionPolicy.clear()
                                if (target != null) {
                                    screenModel.openingManga()
                                    navigator.push(MangaScreen(target.id, true))
                                }
                            },
                            // KMK v0.9.0
                            onWhyThisSelected = {
                                val target = selectedManga.values.singleOrNull()
                                if (target != null) {
                                    whyThis = selectedManga.keys.singleOrNull()?.let(selectedRecommendationCards::get)
                                        ?: PersonalRecommendation(target, 0.0, emptyList())
                                }
                            },
                            onTrackLocallySelected = {
                                val ids = selectedManga.values.map { it.id }
                                selectedManga = ForYouSelectionPolicy.clear()
                                if (ids.isNotEmpty()) navigator.push(exh.recs.links.TrackLocallyBatchScreen(ids))
                            },
                            trackerListsSpot = trackerListsState.spot,
                            trackerListsRow = trackerListsRow.takeIf { trackerListsState.visible },
                            onRetrySource = screenModel::retrySource,
                            onRetryFailedSources = screenModel::retryFailedSources,
                            // KMK v0.8.24
                            onStopUsingSource = { source, onDone -> screenModel.stopUsingSourceInForYou(source.id, onDone) },
                            onCheckSource = screenModel::checkSource,
                            onManageExtension = { pkgName ->
                                navigator.push(eu.kanade.tachiyomi.ui.browse.extension.details.ExtensionDetailsScreen(pkgName))
                            },
                            onRefresh = screenModel::userRefresh,
                            onClearFocus = {
                                focusInclude = emptySet()
                                focusExclude = emptySet()
                                focusMatchAll = true
                                screenModel.setActiveFocus(RecommendationFocusPolicy.FocusCriteria.EMPTY)
                            },
                            // KMK <--
                            contentPadding = feedPadding,
                        )
                        // KMK v0.9.0: the side panel over the covers is gone; Recommendation settings is in the menu.
                        // One quiet summary when a refresh put the same manga from other sources into their groups
                        val autoGrouped by screenModel.autoGrouped.collectAsState()
                        val undoInProgress by screenModel.autoGroupUndoInProgress.collectAsState()
                        val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
                        AutoGroupedNotice(
                            joined = autoGrouped,
                            modifier = Modifier
                                .padding(
                                    start = feedPadding.calculateStartPadding(direction) + MaterialTheme.padding.medium,
                                    end = feedPadding.calculateEndPadding(direction) + MaterialTheme.padding.medium,
                                    bottom = feedPadding.calculateBottomPadding() + MaterialTheme.padding.small,
                                )
                                .widthIn(max = 480.dp),
                            visible = !state.isLoading && selectedManga.isEmpty() && snackbarHostState.currentSnackbarData == null,
                            undoInProgress = undoInProgress,
                            onUndo = {
                                val recovery = autoGrouped.filter { it.recoveryPending }
                                screenModel.undoAutoGrouped(recovery.ifEmpty { autoGrouped })
                            },
                            onDismiss = screenModel::autoGroupedShown,
                            onOpenGroup = { groupId ->
                                navigator.push(exh.recs.links.LinkGroupManagementScreen(focusedGroupId = groupId))
                            },
                            onSeeAll = { ids -> navigator.push(exh.recs.links.TrackLocallyBatchScreen(ids)) },
                        )
                    }
                }
            }
        },
    )
}

/**
 * An empty For You page that can still be pulled to refresh. The pull needs a scrollable child; on a plain column the
 * drag reached the Browse tab pager and turned the page instead.
 */
@Composable
private fun ForYouRefreshableEmpty(
    onRefresh: () -> Unit,
    modifier: Modifier,
    contentPadding: androidx.compose.foundation.layout.PaddingValues,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    PullToRefreshBox(isRefreshing = false, onRefresh = onRefresh, modifier = modifier) {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
            item(key = "for_you_empty") {
                Column(
                    modifier = Modifier.fillParentMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = verticalArrangement,
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun ForYouLoadFailure(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    isOffline: Boolean = false,
    onShowFocus: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(MaterialTheme.padding.medium),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            if (isOffline) {
                stringResource(KMR.strings.rec_for_you_offline)
            } else {
                androidStringResource(R.string.kmk_for_you_load_failed)
            },
        )
        TextButton(onClick = onRetry) { Text(stringResource(MR.strings.action_retry)) }
        onShowFocus?.let {
            TextButton(onClick = it) { Text(stringResource(KMR.strings.rec_for_you_focus_show_filtered)) }
        }
    }
}

@Composable
private fun ForYouLoading(modifier: Modifier) {
    // A new visit can change exclusions. Do not display old covers during this check.
    // Keep a static feed silhouette instead of alternating between cards and a blank screen.
    val tint = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(
        modifier = modifier.padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        repeat(2) {
            Spacer(Modifier.width(112.dp).height(18.dp).background(tint, MaterialTheme.shapes.small))
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f).heightIn(max = 220.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                repeat(3) {
                    Spacer(Modifier.weight(1f).fillMaxSize().background(tint, MaterialTheme.shapes.small))
                }
            }
        }
    }
}

/** Tells the cards in one feed row whether that row is on screen. */
@Composable
private fun ForYouCardRowOnScreen(key: Any, itemsOnScreen: StateFlow<Set<Any>>, content: @Composable () -> Unit) {
    val onScreen = remember(key, itemsOnScreen) { MutableStateFlow(key in itemsOnScreen.value) }
    LaunchedEffect(onScreen) { itemsOnScreen.collect { onScreen.value = key in it } }
    CompositionLocalProvider(LocalForYouRowOnScreen provides onScreen, content = content)
}

@Composable
internal fun PersonalRecommendationsContent(
    modifier: Modifier = Modifier,
    state: BrowsePersonalRecommendationsScreenModel.State,
    focusCriteria: RecommendationFocusPolicy.FocusCriteria = RecommendationFocusPolicy.FocusCriteria.EMPTY,
    derived: ForYouDerived? = rememberForYouDerived(state, focusCriteria).value,
    // KMK v0.8.21-fix5: R4/AUG-14 completion -- transient "Show Broader Results" state, owned by
    // the caller (personalRecommendationsTab) so it survives recomposition the same way
    // focusInclude/focusExclude do, but is never persisted and never mutates focusCriteria itself.
    showBroaderResults: Boolean = false,
    onShowBroaderResults: () -> Unit = {},
    onShowFilteredOnly: () -> Unit = {},
    getManga: @Composable (Manga) -> State<Manga>,
    // Reports the visible cards once the load and display derivation agree. The model deduplicates by generation.
    onVisibleResultsRendered: (List<PersonalRecommendation>) -> Unit = {},
    savedPageCapture: SavedPageCapture? = null,
    onGroupWhenIdle: (List<PersonalRecommendation>) -> Unit = {},
    onClickItem: (Manga) -> Unit,
    onClickSource: (Source) -> Unit,
    onClickTopPicks: () -> Unit,
    // KMK --> v0.7.5: export source row on long press
    onLongClickSource: ((Source) -> Unit)? = null,
    // KMK <--
    onRetrySource: (sourceId: Long, generation: Long) -> Unit,
    onRetryFailedSources: (sourceIds: Set<Long>, generation: Long) -> Unit,
    // KMK v0.8.24: "Don't use in For You", "Check source" and "Manage extension" on a failing source
    onStopUsingSource: (Source, (Boolean) -> Unit) -> Unit = { _, _ -> },
    onCheckSource: (Source) -> Unit = {},
    onManageExtension: (String) -> Unit = {},
    // Pull-to-refresh and offline recovery intentionally refresh every enabled source.
    onRefresh: () -> Unit = {},
    onClearFocus: () -> Unit = {},
    // KMK <--
    // KMK v0.8.16: For You long-press selection mode
    selectedManga: Map<MangaIdentityKey, Manga> = emptyMap(),
    onSelectedRecommendation: (MangaIdentityKey, PersonalRecommendation) -> Unit = { _, _ -> },
    onLongClickManga: (Manga) -> Unit = {},
    onToggleSelectManga: (Manga) -> Unit = {},
    onCloseSelection: () -> Unit = {},
    onRateSelected: (MangaRating) -> Unit = {},
    onNotInterestedSelected: () -> Unit = {},
    onHideSelected: () -> Unit = {},
    // KMK v0.8.17-fix1: Clear Rating for the current selection
    onClearRatingSelected: () -> Unit = {},
    onFindBestVersionSelected: () -> Unit = {},
    onOpenSelected: () -> Unit = {},
    // KMK v0.9.0
    onTrackLocallySelected: () -> Unit = {},
    // KMK v0.9.0
    onWhyThisSelected: () -> Unit = {},
    /** Public lists of trackers, above or under everything picked for the reader. */
    trackerListsRow: (@Composable (enabled: Boolean) -> Unit)? = null,
    trackerListsSpot: exh.recs.trackerlists.TrackerListsSpot =
        exh.recs.trackerlists.TrackerListsSpot(exh.recs.trackerlists.TrackerListsPlace.BOTTOM),
    contentPadding: androidx.compose.foundation.layout.PaddingValues,
) = CompositionLocalProvider(LocalOfflineCovers provides state.isOffline) {
    // Keep the viewport through eligibility checks without keeping unverified rows visible.
    val feedListState = androidx.compose.foundation.lazy.rememberLazyListState()
    // KMK: card rows register here so only cards actually on screen count as shown.
    val visibleRows = remember { ForYouVisibleRows() }
    // KMK: the feed items on screen now, updated once per change instead of once per frame.
    val itemsOnScreen = remember { MutableStateFlow(emptySet<Any>()) }
    LaunchedEffect(feedListState) {
        snapshotFlow { feedListState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key } }
            .collect { itemsOnScreen.value = it }
    }
    var feedScrolledByUser by rememberSaveable { mutableStateOf(false) }
    val selectionMode = ForYouSelectionPolicy.isSelectionMode(selectedManga)
    val selectionList = remember(selectedManga) { selectedManga.values.toList() }
    // KMK --> v0.8.19: evaluation mode source-name obfuscation
    val evaluationModeEnabled = rememberEvaluationModeEnabled()
    // KMK <--
    // KMK v0.8.16: while in selection mode, tapping a card toggles selection instead of opening it;
    // long-press always enters/adds to selection. Normal tap opens the manga when not selecting.
    val effectiveOnClick: (Manga) -> Unit = { manga ->
        if (selectionMode) onToggleSelectManga(manga) else onClickItem(manga)
    }
    fun rememberSelectionCard(manga: Manga, cards: List<PersonalRecommendation>) {
        val key = MangaIdentityKey(manga.source, manga.url)
        cards.firstOrNull { it.manga.source == manga.source && it.manga.url == manga.url }?.let {
            onSelectedRecommendation(key, it)
        }
    }
    val canReturnToFocus = showBroaderResults && focusCriteria.isActive
    when {
        // KMK --> v0.7.25: show offline error before loading spinner
        state.loadFailed && state.items.isEmpty() && state.combinedResult == null -> {
            ForYouLoadFailure(
                onRefresh,
                modifier.fillMaxSize().padding(contentPadding),
                onShowFocus = onShowFilteredOnly.takeIf { canReturnToFocus },
            )
        }
        state.isOffline && state.items.isEmpty() && state.combinedResult == null -> {
            if (canReturnToFocus) {
                ForYouLoadFailure(
                    onRefresh,
                    modifier.fillMaxSize().padding(contentPadding),
                    isOffline = true,
                    onShowFocus = onShowFilteredOnly,
                )
            } else {
                EmptyScreen(
                    message = stringResource(KMR.strings.rec_for_you_offline),
                    modifier = modifier.fillMaxSize().padding(contentPadding),
                    actions = persistentListOf(
                        EmptyScreenAction(
                            stringRes = MR.strings.action_retry,
                            icon = Icons.Outlined.Refresh,
                            onClick = onRefresh,
                        ),
                    ),
                )
            }
        }
        // KMK <--
        // Keep partial source rows once
        // batched refresh work has registered them so a slow source cannot hide completed results.
        state.isLoading && state.items.isEmpty() -> {
            ForYouLoading(modifier.fillMaxSize().padding(contentPadding))
        }
        state.profileIsEmpty -> {
            // The profile is genuinely empty here: loading and offline states were handled above.
            ForYouRefreshableEmpty(
                onRefresh,
                modifier = modifier.fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.Center,
            ) {
                KmkEmptyStateIllustration(
                    artwork = KmkEmptyStateArtwork.FOR_YOU,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(96.dp),
                )
                Spacer(Modifier.height(MaterialTheme.padding.medium))
                Text(stringResource(KMR.strings.taste_recommendations_empty))
                if (canReturnToFocus) {
                    TextButton(onClick = onShowFilteredOnly) { Text(stringResource(KMR.strings.rec_for_you_focus_show_filtered)) }
                }
            }
        }
        derived == null || derived.state.displayGeneration != state.displayGeneration -> {
            ForYouLoading(modifier.fillMaxSize().padding(contentPadding))
        }
        else -> {
            // Deduplicate after Focus filtering so a non-matching edition cannot hide a match.
            // Keep the broader rows available for the empty state and its Show Broader Results action.
            val display = derived
            val displayedFocus = display.focus
            val useFocusedResults = displayedFocus.isActive && !showBroaderResults
            val canReturnToRenderedFocus = showBroaderResults && displayedFocus.isActive
            val originalDedupedMap = display.originalDeduped
            val effectiveMap = if (useFocusedResults) display.focusedDeduped else originalDedupedMap
            val visibleOrderedSources = display.visibleSourceOrder(useFocusedResults)
            val allDone = !state.isLoading && !state.loadFailed && !state.isOffline &&
                state.queuedRetrySourceIds.isEmpty() && state.activeRetrySourceIds.isEmpty() &&
                state.total > 0 && state.progress == state.total
            // Rows are derived asynchronously. A settled load can briefly render the preceding snapshot.
            val rowsReady = display.state === state && display.focus == focusCriteria
            val combinedOriginal = display.state.combinedResult
            val combinedEffective = if (useFocusedResults) display.focusedTopPicks else combinedOriginal
            // KMK: Count a card as shown only once it has settled on screen. Loaded but unseen cards do not count.
            if (savedPageCapture != null && rowsReady) {
                DisposableEffect(savedPageCapture, feedListState, visibleRows) {
                    savedPageCapture.read = { visibleRows.visibleEntries(feedListState).orEmpty() }
                    onDispose { savedPageCapture.read = null }
                }
            }
            ReportSettledVisibleCards(
                active = allDone && rowsReady,
                restartKeys = arrayOf(state.resultGeneration, IdentityKey(display), useFocusedResults),
                feed = feedListState,
                rows = visibleRows,
                onVisible = onVisibleResultsRendered,
            )
            // KMK: Automatic grouping checks the whole settled feed, as the guide describes, gathered once off the UI thread.
            LaunchedEffect(state.resultGeneration, IdentityKey(display), useFocusedResults, allDone, rowsReady) {
                if (!allDone || !rowsReady) return@LaunchedEffect
                val settledCards = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val topPicks = (combinedEffective as? PersonalRecommendationResult.Success)?.result.orEmpty()
                    buildList {
                        addAll(topPicks)
                        visibleOrderedSources.forEach { source ->
                            addAll((effectiveMap[source] as? PersonalRecommendationResult.Success)?.result.orEmpty())
                        }
                    }
                }
                // Leave the first frames free and wait for a quiet interval before starting group writes.
                awaitFeedIdle(snapshotFlow { feedListState.isScrollInProgress })
                onGroupWhenIdle(settledCards)
            }
            val hasCombinedOriginal = combinedOriginal is PersonalRecommendationResult.Success && !combinedOriginal.isEmpty
            val hasSourceResults = visibleOrderedSources.any { source ->
                val result = originalDedupedMap[source]
                result is PersonalRecommendationResult.Success && !result.isEmpty
            }
            val failedSourceIds = visibleOrderedSources.mapNotNullTo(mutableSetOf()) { source ->
                source.id.takeIf {
                    originalDedupedMap[source] is PersonalRecommendationResult.Error &&
                        state.items[source] is PersonalRecommendationResult.Error
                }
            }
            // Only the error actions need extension metadata and saved fit history.
            val installedExtensions = if (failedSourceIds.isEmpty()) {
                emptyList()
            } else {
                remember {
                    try {
                        Injekt.get<eu.kanade.tachiyomi.extension.ExtensionManager>().installedExtensionsFlow
                    } catch (_: Exception) {
                        kotlinx.coroutines.flow.MutableStateFlow(emptyList())
                    }
                }.collectAsState().value
            }
            val sourceFitStats = if (failedSourceIds.isEmpty()) {
                emptyMap()
            } else {
                androidx.compose.runtime.key(state.resultGeneration) {
                    androidx.compose.runtime.produceState<Map<Long, SourceFitStats>>(emptyMap()) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            try {
                                SourceFitStatsStore.parse(Injekt.get<SourcePreferences>().recommendationSourceFitStats().get())
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                emptyMap()
                            }
                        }
                    }.value
                }
            }
            val canRetrySources = !state.loadFailed && !state.isOffline
            val deadlines = state.serverWaitDeadlines
            var serverWaitIds by remember(deadlines) { mutableStateOf(state.waitingForServer(System.currentTimeMillis())) }
            LaunchedEffect(deadlines) {
                while (true) {
                    val now = System.currentTimeMillis()
                    serverWaitIds = state.waitingForServer(now)
                    val nextDeadline = serverWaitIds.minOfOrNull { deadlines.getValue(it) } ?: break
                    kotlinx.coroutines.delay(nextDeadline - now)
                }
            }
            val retryableSourceIds = failedSourceIds - state.queuedRetrySourceIds - state.activeRetrySourceIds - serverWaitIds
            val displayedGeneration = state.resultGeneration
            // Classify before applying Focus so filtered lanes retain their own recovery actions.
            val settledPresentation = forYouSettledPresentation(
                isSettled = rowsReady && !state.loadFailed && !state.isOffline && !state.isLoading && state.progress == state.total,
                hasResults = hasCombinedOriginal || hasSourceResults,
                failedSourceCount = failedSourceIds.size + state.restingSources.size,
            )
            val restingAtTop = settledPresentation == ForYouSettledPresentation.SourceFailures
            val restingCard: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
                val resting = state.restingSources
                // While the page loads, the rows above are still arriving; the summary waits for them.
                if (!state.loadFailed && !state.isOffline && !state.isLoading && resting.isNotEmpty()) {
                    item(key = "resting_sources", contentType = "resting") {
                        val ids = resting.mapTo(mutableSetOf()) { it.id }
                        val retryable = ids - state.queuedRetrySourceIds - state.activeRetrySourceIds - serverWaitIds
                        ForYouRestingSources(
                            names = resting.map { if (evaluationModeEnabled) EvaluationModeFormatter.sourceLabel(it.id) else it.name },
                            siteCheckCount = resting.count { state.resting[it] == ForYouSourceFailurePolicy.Cause.SITE_CHECK },
                            nothingElse = restingAtTop,
                            retryEnabled = retryable.isNotEmpty(),
                            onRetry = { onRetryFailedSources(retryable, displayedGeneration) },
                        )
                    }
                }
            }

            if (settledPresentation == ForYouSettledPresentation.NoMatches) {
                // A no-results illustration is shown only after every source has finished.
                ForYouRefreshableEmpty(onRefresh, modifier = modifier.fillMaxSize(), contentPadding = contentPadding) {
                    if (displayedFocus.isActive) {
                        ActiveFocusSummary(
                            focusCriteria = displayedFocus,
                            onClearFocus = onClearFocus,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        KmkEmptyStateIllustration(
                            artwork = KmkEmptyStateArtwork.FOR_YOU,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(96.dp),
                        )
                        Spacer(Modifier.height(MaterialTheme.padding.medium))
                        if (useFocusedResults) {
                            FocusSectionEmptyState(onShowBroaderResults = onShowBroaderResults)
                        } else {
                            Text(stringResource(MR.strings.no_results_found))
                            if (canReturnToRenderedFocus) {
                                TextButton(onClick = onShowFilteredOnly) { Text(stringResource(KMR.strings.rec_for_you_focus_show_filtered)) }
                            }
                        }
                    }
                }
            } else {
                // KMK <--
                Column(modifier = modifier.fillMaxSize()) {
                    if (displayedFocus.isActive) {
                        ActiveFocusSummary(
                            focusCriteria = displayedFocus,
                            onClearFocus = onClearFocus,
                        )
                    }
                    // KMK v0.8.16: selection banner -- count + close, never crowds the normal top bar
                    if (selectionMode) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onCloseSelection) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(KMR.strings.rec_for_you_selection_close),
                                )
                            }
                            Text(
                                text = stringResource(KMR.strings.rec_for_you_selected_count, selectionList.size),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                    // KMK --> v0.7.29: pull-to-refresh support
                    var isRefreshing by remember { mutableStateOf(false) }
                    LaunchedEffect(state.isLoading) {
                        if (!state.isLoading) isRefreshing = false
                    }
                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = {
                            isRefreshing = true
                            onRefresh()
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        // KMK <--
                        // KMK v0.9.0: Top Picks and the failed-sources card arrive after the first source rows and are added above
                        // them. A list nobody has scrolled yet moves up to show them instead of keeping the first source row on top.
                        // KMK 0.9.6: this includes retries. A retry that fails again brings the failed-sources card back above the
                        // first row, where it would otherwise stay out of sight.
                        val feedAutoScroll = remember { booleanArrayOf(false) }
                        LaunchedEffect(feedListState) {
                            snapshotFlow {
                                val atTop = feedListState.firstVisibleItemIndex == 0 && feedListState.firstVisibleItemScrollOffset == 0
                                feedListState.isScrollInProgress to atTop
                            }.collect { (scrolling, atTop) ->
                                when {
                                    scrolling && !feedAutoScroll[0] -> feedScrolledByUser = true
                                    // KMK 0.9.6: a reader who scrolls back to the very top sees notices added above again.
                                    !scrolling && atTop -> feedScrolledByUser = false
                                }
                            }
                        }
                        val topNotices = listOf(hasCombinedOriginal, canRetrySources && failedSourceIds.isNotEmpty(), state.loadFailed || state.isOffline)
                        LaunchedEffect(topNotices) {
                            // Check after the list has placed the new notice, and once more a frame later.
                            repeat(2) {
                                androidx.compose.runtime.withFrameNanos { }
                                if (!feedScrolledByUser && feedListState.firstVisibleItemIndex in 1..3) {
                                    feedAutoScroll[0] = true
                                    try {
                                        feedListState.scrollToItem(0)
                                    } finally {
                                        feedAutoScroll[0] = false
                                    }
                                    return@LaunchedEffect
                                }
                            }
                        }
                        // Follow the tracker lists when they are moved, so it's clear where they went.
                        val shownPlace = remember { arrayOf(trackerListsSpot.place) }
                        LaunchedEffect(trackerListsSpot.place) {
                            if (shownPlace[0] == trackerListsSpot.place) return@LaunchedEffect
                            shownPlace[0] = trackerListsSpot.place
                            if (trackerListsRow == null) return@LaunchedEffect
                            androidx.compose.runtime.withFrameNanos { }
                            when (trackerListsSpot.place) {
                                exh.recs.trackerlists.TrackerListsPlace.TOP -> feedListState.scrollToItem(0)
                                exh.recs.trackerlists.TrackerListsPlace.BOTTOM ->
                                    feedListState.scrollToItem((feedListState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
                                else -> Unit
                            }
                        }
                        val trackerListsShown = trackerListsRow?.takeIf { !useFocusedResults }
                        val trackerListsSlot = trackerListsSpot.slot.takeIf { trackerListsSpot.place == exh.recs.trackerlists.TrackerListsPlace.BETWEEN }
                        LazyColumn(
                            state = feedListState,
                            contentPadding = contentPadding,
                            modifier = Modifier.trackForYouFeedInWindow(visibleRows),
                            cacheWindow = FeedCacheWindow,
                        ) {
                            if (state.loadFailed || state.isOffline) {
                                item(key = "refresh_failure") {
                                    ForYouLoadFailure(onRefresh, isOffline = state.isOffline)
                                }
                            }
                            if (canRetrySources && failedSourceIds.isNotEmpty()) {
                                item(key = "source_failures_summary") {
                                    val failedSourceCount = failedSourceIds.size
                                    val summary = if (settledPresentation == ForYouSettledPresentation.SourceFailures) {
                                        R.plurals.kmk_for_you_source_failure_summary
                                    } else {
                                        R.plurals.kmk_for_you_partial_source_failure_summary
                                    }
                                    // KMK v0.9.0: a card that names the sources, with Retry beside it
                                    val hideNames = exh.util.rememberEvaluationModeEnabled()
                                    val failedNames = state.items.keys
                                        .filter { it.id in failedSourceIds }
                                        .map { if (hideNames) exh.util.EvaluationModeFormatter.sourceLabel(it.id) else it.name }
                                    val namesLine = when {
                                        failedNames.isEmpty() -> null
                                        failedNames.size <= 2 -> failedNames.joinToString(", ")
                                        else -> androidPluralStringResource(
                                            R.plurals.kmk_for_you_failed_source_names_more,
                                            failedNames.size - 2,
                                            failedNames.take(2).joinToString(", "),
                                            failedNames.size - 2,
                                        )
                                    }
                                    androidx.compose.material3.Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                                Text(
                                                    androidPluralStringResource(summary, failedSourceCount, failedSourceCount),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                )
                                                namesLine?.let {
                                                    Text(
                                                        it,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            val retryAllLabel = androidStringResource(R.string.kmk_for_you_retry_failed_sources)
                                            TextButton(
                                                onClick = { onRetryFailedSources(retryableSourceIds, displayedGeneration) },
                                                enabled = retryableSourceIds.isNotEmpty(),
                                                // a screen reader hears which Retry this is
                                                modifier = Modifier.semantics { contentDescription = retryAllLabel },
                                            ) {
                                                Text(stringResource(MR.strings.action_retry))
                                            }
                                        }
                                    }
                                }
                            }
                            if (restingAtTop) restingCard()
                            // KMK v0.8.21-fix5: R4/AUG-14 completion -- a visible, explicit banner
                            // while "Show Broader Results" is active, so the transient, filter-
                            // bypassing view is never mistaken for the real filtered state.
                            if (showBroaderResults && displayedFocus.isActive) {
                                item(key = "broader_results_banner") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = stringResource(KMR.strings.rec_for_you_focus_show_broader),
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = onShowFilteredOnly) {
                                            Text(stringResource(KMR.strings.rec_for_you_focus_show_filtered))
                                        }
                                    }
                                }
                            }
                            if (trackerListsShown != null && trackerListsSpot.place == exh.recs.trackerlists.TrackerListsPlace.TOP) {
                                item(key = "tracker_lists", contentType = "tracker_lists") { trackerListsShown(!selectionMode) }
                            }
                            // Top Picks row — appears first, derived from all source results
                            if (hasCombinedOriginal) {
                                item(key = "top_picks", contentType = "cards") {
                                    val combinedShown = combinedEffective as? PersonalRecommendationResult.Success
                                    val subtitle = combinedShown?.reason?.let {
                                        stringResource(KMR.strings.rec_top_picks_matched, it)
                                    } ?: stringResource(KMR.strings.rec_top_picks_subtitle)
                                    GlobalSearchResultItem(
                                        title = stringResource(KMR.strings.rec_top_picks_title),
                                        subtitle = subtitle,
                                        onClick = onClickTopPicks,
                                    ) {
                                        // KMK v0.8.21-fix5: an active filter that matches nothing in
                                        // Top Picks gets an honest empty state + "Show Broader
                                        // Results", never a silently-collapsed row.
                                        if (combinedShown != null && combinedShown.isEmpty && useFocusedResults) {
                                            FocusSectionEmptyState(onShowBroaderResults = onShowBroaderResults)
                                        } else if (combinedShown != null) {
                                            // KMK -->
                                            val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
                                            TrackForYouRow(visibleRows, "top_picks", rowState, combinedShown.result)
                                            // KMK <--
                                            ForYouCardRowOnScreen("top_picks", itemsOnScreen) {
                                                GlobalSearchCardRow(
                                                    titles = remember(combinedShown.result) { combinedShown.result.map { it.manga } },
                                                    getManga = getManga,
                                                    onClick = { manga ->
                                                        if (selectionMode) rememberSelectionCard(manga, combinedShown.result)
                                                        effectiveOnClick(manga)
                                                    },
                                                    onLongClick = { manga ->
                                                        rememberSelectionCard(manga, combinedShown.result)
                                                        onLongClickManga(manga)
                                                    },
                                                    selection = selectionList,
                                                    // KMK
                                                    state = rowState,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            // Per-source rows in priority order
                            visibleOrderedSources.forEachIndexed { sourceIndex, source ->
                                if (trackerListsShown != null && sourceIndex == trackerListsSlot) {
                                    item(key = "tracker_lists", contentType = "tracker_lists") { trackerListsShown(!selectionMode) }
                                }
                                item(
                                    key = source.id,
                                    contentType = if (originalDedupedMap[source] is PersonalRecommendationResult.Success) "cards" else "status",
                                ) {
                                    val original = originalDedupedMap[source] ?: return@item
                                    val reason = (effectiveMap[source] as? PersonalRecommendationResult.Success)?.reason
                                    GlobalSearchResultItem(
                                        // KMK -->
                                        title = if (evaluationModeEnabled) {
                                            EvaluationModeFormatter.sourceLabel(source.id)
                                        } else {
                                            source.name
                                        },
                                        // KMK <--
                                        subtitle = buildList {
                                            // KMK v0.9.0: a row repeats the matched tags only when they differ from Top Picks'
                                            val topPicksReason = (combinedOriginal as? PersonalRecommendationResult.Success)?.reason
                                            if (reason != null && reason != topPicksReason) {
                                                add(stringResource(KMR.strings.taste_matched_tags, reason))
                                            }
                                            // KMK v0.8.24: say why a weaker row is there
                                            if ((effectiveMap[source] as? PersonalRecommendationResult.Success)?.isLooser == true) {
                                                add(stringResource(KMR.strings.rec_looser_matches_row))
                                            }
                                            // KMK v0.8.25: say which exploration cards the row includes
                                            (effectiveMap[source] as? PersonalRecommendationResult.Success)?.let { success ->
                                                if (success.hasBecauseLoved) add(stringResource(KMR.strings.rec_row_includes_because_loved))
                                                if (success.hasSomethingDifferent) add(stringResource(KMR.strings.rec_row_includes_something_different))
                                            }
                                            // KMK v0.9.0: the language name, as on the Sources tab, not its code
                                            if (isEmpty()) add(eu.kanade.tachiyomi.util.system.LocaleHelper.getSourceDisplayName(source.lang, LocalContext.current))
                                        }.joinToString(" • "),
                                        onClick = { onClickSource(source) },
                                        // KMK --> v0.7.5: long-press to export source row
                                        onLongClick = onLongClickSource?.let { handler -> { handler(source) } },
                                        // KMK <--
                                    ) {
                                        val effective = effectiveMap[source]
                                        when (original) {
                                            PersonalRecommendationResult.Loading -> {
                                                if (source.id in state.activeRetrySourceIds) {
                                                    SourceRetryStatus(R.string.kmk_for_you_source_retrying)
                                                } else {
                                                    // Avoid an infinite animation for every visible source during refresh.
                                                    Text(
                                                        text = stringResource(MR.strings.loading),
                                                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            is PersonalRecommendationResult.Success -> {
                                                val shown = effective as? PersonalRecommendationResult.Success
                                                if (shown != null && shown.isEmpty && useFocusedResults) {
                                                    FocusSectionEmptyState(onShowBroaderResults = onShowBroaderResults)
                                                } else if (shown != null) {
                                                    // KMK -->
                                                    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
                                                    TrackForYouRow(visibleRows, source.id, rowState, shown.result)
                                                    // KMK <--
                                                    ForYouCardRowOnScreen(source.id, itemsOnScreen) {
                                                        GlobalSearchCardRow(
                                                            titles = remember(shown.result) { shown.result.map { it.manga } },
                                                            getManga = getManga,
                                                            onClick = { manga ->
                                                                if (selectionMode) rememberSelectionCard(manga, shown.result)
                                                                effectiveOnClick(manga)
                                                            },
                                                            onLongClick = { manga ->
                                                                rememberSelectionCard(manga, shown.result)
                                                                onLongClickManga(manga)
                                                            },
                                                            selection = selectionList,
                                                            // KMK
                                                            state = rowState,
                                                        )
                                                    }
                                                }
                                            }
                                            is PersonalRecommendationResult.Error -> {
                                                GlobalSearchErrorResultItem(
                                                    message = with(LocalContext.current) {
                                                        original.throwable.formattedMessage
                                                    },
                                                    action = {
                                                        // KMK v0.8.24: suggest what to do about this failure
                                                        val extension = installedExtensions.firstOrNull { ext ->
                                                            ext.sources.any { it.id == source.id }
                                                        }
                                                        ForYouSourceFailureActions(
                                                            source = source,
                                                            advice = ForYouSourceFailurePolicy.advise(
                                                                original.throwable,
                                                                sourceFitStats[source.id],
                                                            ),
                                                            extensionObsolete = extension?.isObsolete == true,
                                                            extensionHasUpdate = extension?.hasUpdate == true,
                                                            check = state.sourceChecks[source.id],
                                                            onRetry = { onRetrySource(source.id, displayedGeneration) },
                                                            retryEnabled = canRetrySources && source.id in retryableSourceIds,
                                                            retryQueued = source.id in state.queuedRetrySourceIds || source.id in state.waitingRetrySourceIds,
                                                            onStopUsing = { onDone -> onStopUsingSource(source, onDone) },
                                                            onCheck = { onCheckSource(source) },
                                                            onManageExtension = extension?.let { ext -> { onManageExtension(ext.pkgName) } },
                                                        )
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (!restingAtTop) restingCard()
                            val trackerListsAtEnd = if (trackerListsSlot == null) {
                                trackerListsSpot.place == exh.recs.trackerlists.TrackerListsPlace.BOTTOM
                            } else {
                                trackerListsSlot >= visibleOrderedSources.size
                            }
                            if (trackerListsShown != null && trackerListsAtEnd && allDone) {
                                item(key = "tracker_lists", contentType = "tracker_lists") { trackerListsShown(!selectionMode) }
                            }
                        }
                        // KMK --> v0.7.29
                    }
                    // KMK <--
                    // KMK v0.8.16: selection bottom action bar -- real actions only, never
                    // rendered unless something is actually selected.
                    if (selectionMode) {
                        ForYouSelectionBottomBar(
                            selectedCount = selectionList.size,
                            onRate = onRateSelected,
                            onNotInterested = onNotInterestedSelected,
                            onHide = onHideSelected,
                            onClearRating = onClearRatingSelected,
                            onFindBestVersion = onFindBestVersionSelected,
                            onOpen = onOpenSelected,
                            onTrackLocally = onTrackLocallySelected,
                            onWhyThis = onWhyThisSelected,
                            isSingleSelection = ForYouSelectionPolicy.isSingleSelection(selectedManga),
                        )
                    }
                }
            }
        }
    }
}

/** Sources that kept failing, in one place instead of an error row each. For You checks them quietly on later visits. */
@Composable
internal fun ForYouRestingSources(
    names: List<String>,
    siteCheckCount: Int,
    nothingElse: Boolean,
    retryEnabled: Boolean,
    onRetry: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    androidx.compose.material3.OutlinedCard(
        onClick = { expanded = !expanded },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    pluralStringResource(
                        if (nothingElse) KMR.plurals.for_you_resting_sources_only else KMR.plurals.for_you_resting_sources,
                        names.size,
                        names.size,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    names.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (expanded || nothingElse) {
                    Text(
                        stringResource(KMR.strings.for_you_resting_sources_explanation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (siteCheckCount > 0) {
                    Text(
                        pluralStringResource(KMR.plurals.for_you_resting_sources_site_check, siteCheckCount, siteCheckCount),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            val retryLabel = stringResource(KMR.strings.for_you_resting_sources_retry)
            TextButton(
                onClick = onRetry,
                enabled = retryEnabled,
                modifier = Modifier.semantics { contentDescription = retryLabel },
            ) {
                Text(stringResource(MR.strings.action_retry))
            }
        }
    }
}

@Composable
internal fun ForYouSelectionBottomBar(
    selectedCount: Int,
    onRate: (MangaRating) -> Unit,
    onNotInterested: () -> Unit,
    // KMK v0.8.17-fix1: Clear Rating direct/overflow action
    onClearRating: () -> Unit,
    onFindBestVersion: () -> Unit,
    onOpen: () -> Unit,
    onTrackLocally: () -> Unit,
    isSingleSelection: Boolean,
    // KMK v0.9.0: one manga only, always in More
    onWhyThis: () -> Unit = {},
    onHide: () -> Unit = {},
) {
    // Keep every selection action directly visible when width permits. Compact layouts move the
    // less-common actions into "More" so the primary actions remain usable without crowding.
    BottomAppBar {
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.small),
        ) {
            val layout = ForYouSelectionActionLayoutPolicy.layoutFor(maxWidth.value.toInt())
            val overflow = ForYouSelectionActionLayoutPolicy.overflowActions(layout, isSingleSelection)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                ForYouActionButton(
                    icon = Icons.Outlined.Sync,
                    label = stringResource(KMR.strings.track_locally),
                    onClick = onTrackLocally,
                    enabled = selectedCount > 0,
                )
                var showRatings by remember { mutableStateOf(false) }
                Box {
                    ForYouActionButton(
                        icon = Icons.Outlined.Favorite,
                        label = androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.kmk_for_you_rate_selection),
                        onClick = { showRatings = true },
                        enabled = selectedCount > 0,
                    )
                    DropdownMenu(expanded = showRatings, onDismissRequest = { showRatings = false }) {
                        MangaPreferencePresentationPolicy.dropdownActions().filterIsInstance<MangaPreferenceAction.Rating>().forEach { action ->
                            DropdownMenuItem(
                                text = { Text(stringResource(MangaPreferencePresentationPolicy.labelFor(action))) },
                                onClick = {
                                    showRatings = false
                                    if (action.value == MangaRating.NOT_INTERESTED) onNotInterested() else onRate(action.value)
                                },
                            )
                        }
                    }
                }
                // Passing on a manga is the quickest choice, so it stays in sight at every width.
                ForYouActionButton(
                    icon = Icons.Outlined.HideSource,
                    label = stringResource(KMR.strings.rec_hide_from_for_you),
                    onClick = onHide,
                    enabled = selectedCount > 0,
                )
                if (!overflow.notInterested) {
                    ForYouActionButton(
                        icon = Icons.Outlined.VisibilityOff,
                        label = stringResource(KMR.strings.rec_mark_seen),
                        onClick = onNotInterested,
                        enabled = selectedCount > 0,
                    )
                }
                if (!overflow.clearRating) {
                    ForYouActionButton(
                        icon = Icons.Outlined.DeleteOutline,
                        label = stringResource(KMR.strings.rec_for_you_selection_clear_rating),
                        onClick = onClearRating,
                        enabled = selectedCount > 0,
                    )
                }
                if (isSingleSelection && !overflow.findBestVersion) {
                    ForYouActionButton(
                        icon = Icons.AutoMirrored.Outlined.CompareArrows,
                        label = stringResource(KMR.strings.rec_for_you_selection_find_best_version),
                        onClick = onFindBestVersion,
                        enabled = true,
                    )
                }
                if (isSingleSelection && !overflow.open) {
                    ForYouActionButton(
                        icon = Icons.AutoMirrored.Outlined.OpenInNew,
                        label = stringResource(KMR.strings.rec_for_you_selection_open),
                        onClick = onOpen,
                        enabled = true,
                    )
                }
                run {
                    var showMore by remember { mutableStateOf(false) }
                    Box {
                        ForYouActionButton(
                            icon = Icons.Outlined.MoreVert,
                            label = stringResource(KMR.strings.rec_for_you_selection_more),
                            onClick = { showMore = true },
                            enabled = selectedCount > 0,
                        )
                        DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                            if (overflow.notInterested) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(KMR.strings.rec_mark_seen)) },
                                    leadingIcon = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
                                    onClick = {
                                        showMore = false
                                        onNotInterested()
                                    },
                                )
                            }
                            if (overflow.clearRating) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(KMR.strings.rec_for_you_selection_clear_rating)) },
                                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                                    onClick = {
                                        showMore = false
                                        onClearRating()
                                    },
                                )
                            }
                            if (overflow.findBestVersion) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(KMR.strings.rec_for_you_selection_find_best_version)) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.CompareArrows, contentDescription = null) },
                                    onClick = {
                                        showMore = false
                                        onFindBestVersion()
                                    },
                                )
                            }
                            if (overflow.open) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(KMR.strings.rec_for_you_selection_open)) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null) },
                                    onClick = {
                                        showMore = false
                                        onOpen()
                                    },
                                )
                            }
                            // KMK v0.9.0
                            if (isSingleSelection) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(KMR.strings.rec_why_this)) },
                                    leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                                    onClick = {
                                        showMore = false
                                        onWhyThis()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// KMK v0.8.17-fix1: shared direct-action button for the For You selection bottom bar -- fixes the
// plan's alignment complaint by giving every direct action the same icon size, spacing, label style,
// minimum touch height, and icon-above-label layout (rather than mixed raw `TextButton` Row content
// whose icon/text baselines drift depending on label length). A `Column` layout keeps every button's
// height identical regardless of whether its label wraps.
@Composable
private fun ForYouActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    androidx.compose.material3.TextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = MaterialTheme.padding.extraSmall),
        modifier = Modifier
            .defaultMinSize(minHeight = 56.dp)
            .widthIn(min = 56.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

// KMK v0.9.0 -->
/** KMK v0.9.0: says what raised and lowered one manga's place in For You, in the words the settings use. */
@Composable
internal fun WhyThisDialog(card: PersonalRecommendation, onDismiss: () -> Unit) {
    val scored = card.scoreSnapshot
    fun List<String>.names() = joinToString(", ") { tag -> tag.replaceFirstChar { it.uppercaseChar() } }
    val lines = buildList {
        when {
            card.looser -> add(stringResource(KMR.strings.rec_looser_matches_row))
            card.lane == RecommendationDiscoveryLane.BECAUSE_LOVED -> add(stringResource(KMR.strings.rec_why_this_loved_search))
            card.lane == RecommendationDiscoveryLane.SOMETHING_DIFFERENT -> add(stringResource(KMR.strings.rec_why_this_variety))
            card.lane == RecommendationDiscoveryLane.LATEST_CATALOGUE -> add(stringResource(KMR.strings.rec_why_this_latest))
            card.lane == RecommendationDiscoveryLane.POPULAR_CATALOGUE -> add(stringResource(KMR.strings.rec_why_this_popular))
        }
        val placement = card.sourcePlacement
        val topPicks = card.topPicksPlacement
        if (topPicks != null) {
            if (topPicks.occurrenceBonus > 0.0) add(stringResource(KMR.strings.rec_why_this_multiple_sources))
            if (topPicks.boostedSourceBonus > 0.0) add(stringResource(KMR.strings.rec_why_this_priority_source))
        } else if (placement != null && placement.exposurePosition < placement.scorePosition) {
            add(stringResource(KMR.strings.rec_why_this_less_seen))
        }
        val tagCount = scored?.canonicalTagCount ?: 0
        when {
            scored == null -> if (!card.looser) add(stringResource(KMR.strings.rec_why_this_unavailable))
            scored.blocked -> add(stringResource(KMR.strings.rec_why_this_blocked, scored.matchedGroups.names()))
            tagCount == 0 -> add(stringResource(KMR.strings.rec_why_this_no_tags))
            else -> {
                scored.closeToLoved?.let { add(stringResource(KMR.strings.rec_why_this_close_to_loved, it)) }
                val matches = scored.matchedGroups.filter { it !in scored.loweredBy }
                add(
                    if (matches.isEmpty()) {
                        stringResource(KMR.strings.rec_why_this_no_matches)
                    } else {
                        stringResource(KMR.strings.rec_why_this_matches, matches.names())
                    },
                )
                if (scored.loweredBy.isNotEmpty()) add(stringResource(KMR.strings.rec_why_this_lowered_by, scored.loweredBy.names()))
                if (scored.tagCountFactor < 1.0) add(pluralStringResource(KMR.plurals.rec_why_this_many_tags, tagCount, tagCount))
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(KMR.strings.rec_why_this)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MangaCover.Book(data = card.manga.asMangaCover(), modifier = Modifier.width(36.dp))
                    Text(card.manga.title.trim(), style = MaterialTheme.typography.titleSmall)
                }
                lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_ok)) } },
    )
}

@OptIn(kotlinx.coroutines.FlowPreview::class)
internal suspend fun awaitFeedIdle(scrolling: Flow<Boolean>) {
    scrolling.debounce(350L).first { !it }
}

/** One receipt for the current automatic joins, with group review and Undo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AutoGroupedNotice(
    joined: List<BrowsePersonalRecommendationsScreenModel.AutoGrouped>,
    modifier: Modifier,
    onUndo: () -> Unit,
    onDismiss: (Set<String>) -> Unit,
    onOpenGroup: (String) -> Unit,
    undoInProgress: Boolean = false,
    onSeeAll: (List<Long>) -> Unit = {},
    visible: Boolean = true,
) {
    fun acknowledge(entries: List<BrowsePersonalRecommendationsScreenModel.AutoGrouped>) {
        onDismiss(entries.mapTo(mutableSetOf()) { it.entryId })
    }

    GroupResultNotice(
        // Recovery takes over the notice. Close must acknowledge only the entries it shows.
        result = joined.takeIf { visible && it.isNotEmpty() }?.let { entries ->
            entries.filter { it.recoveryPending }.ifEmpty { entries }
        },
        modifier = modifier,
        enabled = !undoInProgress,
        onDismiss = ::acknowledge,
        leading = { entries ->
            entries.singleJoinedGroup()?.cover?.let { cover ->
                MangaCover.Book(data = cover, modifier = Modifier.width(32.dp))
            }
        },
        message = { entries, enabled ->
            val group = entries.singleJoinedGroup()
            val recoveryPending = entries.any { it.recoveryPending }
            val undoFailed = entries.any { it.undoFailed }
            if (recoveryPending || undoFailed || entries.size != 1 || group == null) {
                Text(
                    text = when {
                        recoveryPending -> stringResource(KMR.strings.automatic_exact_name_group_join_undo_pending)
                        undoFailed -> stringResource(KMR.strings.rated_manga_group_undo_failed)
                        else -> pluralStringResource(KMR.plurals.for_you_auto_grouped, entries.size, entries.size)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = MaterialTheme.padding.extraSmall),
                )
            }
            if (group != null) {
                val label = stringResource(KMR.strings.for_you_auto_grouped_into, group.title)
                val groupId = group.groupId
                if (groupId != null) {
                    TextButton(
                        colors = groupNoticeActionColors(),
                        onClick = {
                            onOpenGroup(groupId)
                            acknowledge(entries)
                        },
                        enabled = enabled,
                    ) {
                        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
    ) { entries, enabled ->
        val recoveryPending = entries.any { it.recoveryPending }
        val joinedIds = entries.mapNotNull { it.mangaId }.distinct()
        if (!recoveryPending && joinedIds.isNotEmpty()) {
            TextButton(
                colors = groupNoticeActionColors(),
                onClick = {
                    onSeeAll(joinedIds)
                    acknowledge(entries)
                },
                enabled = enabled,
            ) {
                Text(stringResource(KMR.strings.for_you_auto_grouped_see_all))
            }
        }
        TextButton(onClick = onUndo, enabled = enabled, colors = groupNoticeActionColors()) {
            Text(
                if (recoveryPending) {
                    stringResource(KMR.strings.group_undo_recovery_retry)
                } else {
                    stringResource(MR.strings.action_undo)
                },
            )
        }
    }
}

private fun List<BrowsePersonalRecommendationsScreenModel.AutoGrouped>.singleJoinedGroup() =
    if (any { it.recoveryPending }) null else distinctBy { it.groupId ?: it.title }.singleOrNull()
// KMK <--

private fun showBulkActionFeedback(context: android.content.Context, action: BulkTasteActionType, outcome: BulkTasteOutcome) {
    val message = bulkTasteActionMessage(context, action, outcome) ?: return
    context.toast(message)
}

@Composable
private fun ActiveFocusSummary(
    focusCriteria: RecommendationFocusPolicy.FocusCriteria,
    onClearFocus: () -> Unit,
) {
    val summaryParts = buildList {
        if (focusCriteria.include.isNotEmpty()) {
            add(
                stringResource(
                    KMR.strings.rec_for_you_focus_criteria_include_label,
                    focusCriteria.include.joinToString(", "),
                ),
            )
        }
        if (focusCriteria.exclude.isNotEmpty()) {
            add(
                stringResource(
                    KMR.strings.rec_for_you_focus_criteria_exclude_label,
                    focusCriteria.exclude.joinToString(", "),
                ),
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(
                KMR.strings.rec_for_you_focus_active_summary,
                summaryParts.joinToString("; "),
            ),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onClearFocus) {
            Text(stringResource(KMR.strings.rec_for_you_focus_clear))
        }
    }
}

// KMK v0.8.21-fix5: R4/AUG-14 completion -- honest per-section empty state for a section a real
// focus filter has genuinely emptied out (the original, pre-filter result was non-empty). Offers
// "Show Broader Results" as the one explicit escape hatch, never a spinner (this is not a loading
// state) and never a silent collapse of the row (which would look indistinguishable from "no data
// loaded").
@Composable
private fun FocusSectionEmptyState(onShowBroaderResults: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
    ) {
        Text(
            text = stringResource(KMR.strings.rec_for_you_focus_section_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onShowBroaderResults) {
            Text(stringResource(KMR.strings.rec_for_you_focus_show_broader))
        }
    }
}
// KMK <--

// KMK --> v0.8.24
/**
 * Suggestions under a failed source row: a plain hint for the likely cause, the extension's state, how often the source
 * failed when it keeps failing, and only the buttons that fit (see ForYouSourceFailurePolicy and the 0.8.24
 * FAILING-SOURCES design rules). "Check source" tells a source that only fails in For You from one that does not work
 * at all; removing or updating the extension happens on its own screen, never from here.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ForYouSourceFailureActions(
    source: Source,
    advice: ForYouSourceFailurePolicy.Advice,
    extensionObsolete: Boolean,
    extensionHasUpdate: Boolean,
    check: ForYouSourceFailurePolicy.Check?,
    onRetry: () -> Unit,
    onStopUsing: ((Boolean) -> Unit) -> Unit,
    onCheck: () -> Unit,
    onManageExtension: (() -> Unit)?,
    retryEnabled: Boolean = true,
    retryQueued: Boolean = false,
) {
    val context = LocalContext.current
    val displaySourceName = if (rememberEvaluationModeEnabled()) EvaluationModeFormatter.sourceLabel(source.id) else source.name
    val hint = when (advice.cause) {
        ForYouSourceFailurePolicy.Cause.CONNECTION -> KMR.strings.rec_source_failure_hint_connection
        ForYouSourceFailurePolicy.Cause.SITE_CHECK -> KMR.strings.rec_source_failure_hint_site_check
        ForYouSourceFailurePolicy.Cause.SITE_PROBLEM -> KMR.strings.rec_source_failure_hint_site_problem
        ForYouSourceFailurePolicy.Cause.EXTENSION -> KMR.strings.rec_source_failure_hint_extension
        ForYouSourceFailurePolicy.Cause.UNKNOWN -> null
    }
    val extensionNote = when {
        extensionObsolete -> KMR.strings.rec_source_failure_extension_obsolete
        extensionHasUpdate -> KMR.strings.rec_source_failure_extension_update
        else -> null
    }
    val checkNote = when (check) {
        ForYouSourceFailurePolicy.Check.CHECKING -> KMR.strings.rec_source_failure_checking
        ForYouSourceFailurePolicy.Check.WORKS -> KMR.strings.rec_source_failure_check_works
        ForYouSourceFailurePolicy.Check.EMPTY -> KMR.strings.rec_source_failure_check_empty
        ForYouSourceFailurePolicy.Check.BROKEN -> KMR.strings.rec_source_failure_check_broken
        null -> null
    }
    val showManage = onManageExtension != null &&
        (extensionObsolete || extensionHasUpdate || check == ForYouSourceFailurePolicy.Check.BROKEN)
    val siteUrl = (source as? eu.kanade.tachiyomi.source.online.HttpSource)?.baseUrl?.takeIf { it.isNotBlank() }
    androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // At most a few short notes: once "Check source" has an answer it replaces the generic hint and the count.
        if (checkNote == null) {
            hint?.let { FailureNote(stringResource(it)) }
        }
        extensionNote?.let { FailureNote(stringResource(it)) }
        if (checkNote == null && advice.keepsFailing) {
            FailureNote(stringResource(KMR.strings.rec_source_failure_keeps_failing, advice.failedRuns, advice.totalRuns))
        }
        checkNote?.let { FailureNote(stringResource(it)) }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
            TextButton(
                onClick = onRetry,
                enabled = retryEnabled && !retryQueued,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(
                    if (retryQueued) {
                        androidStringResource(R.string.kmk_for_you_source_retry_queued)
                    } else {
                        stringResource(KMR.strings.rec_source_failure_try_again)
                    },
                    color = if (retryQueued) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current,
                )
            }
            if (advice.suggestsOpenSite && siteUrl != null) {
                TextButton(
                    onClick = {
                        context.startActivity(
                            eu.kanade.tachiyomi.ui.webview.WebViewActivity.newIntent(context, siteUrl, source.id, displaySourceName),
                        )
                    },
                ) { Text(text = stringResource(KMR.strings.rec_source_failure_open_site)) }
            }
            if (advice.keepsFailing && check == null) {
                TextButton(onClick = onCheck) { Text(text = stringResource(KMR.strings.rec_source_failure_check)) }
            }
            if (showManage) {
                TextButton(onClick = { onManageExtension?.invoke() }) {
                    Text(text = stringResource(KMR.strings.rec_source_failure_manage_extension))
                }
            }
            if (advice.keepsFailing || check == ForYouSourceFailurePolicy.Check.BROKEN) {
                TextButton(
                    onClick = {
                        onStopUsing { saved ->
                            val message = if (saved) {
                                context.contextStringResource(KMR.strings.rec_source_failure_stopped, displaySourceName)
                            } else {
                                context.contextStringResource(KMR.strings.wording_source_stop_failed)
                            }
                            context.toast(message)
                        }
                    },
                ) { Text(text = stringResource(KMR.strings.rec_source_failure_stop_using)) }
            }
        }
    }
}

@Composable
private fun SourceRetryStatus(@androidx.annotation.StringRes label: Int) {
    Text(
        text = androidStringResource(label),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium)
            .semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

@Composable
private fun FailureNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}
// KMK <--

// KMK -->
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FocusDraftActions(canSave: Boolean, onClear: () -> Unit, onSaveAs: () -> Unit, onApply: () -> Unit) {
    // The dialog actions stay visible while its single tag list scrolls and can wrap at large text sizes.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
    ) {
        TextButton(onClick = onClear) { Text(stringResource(KMR.strings.rec_for_you_focus_clear)) }
        TextButton(onClick = onSaveAs, enabled = canSave) { Text(stringResource(KMR.strings.rec_for_you_focus_save_as)) }
        TextButton(onClick = onApply) { Text(stringResource(KMR.strings.rec_for_you_focus_apply)) }
    }
}

@Composable
internal fun FocusMatchOptions(includeCount: Int, matchAll: Boolean, onChange: (Boolean) -> Unit) {
    if (includeCount < 2) return
    Column(Modifier.selectableGroup()) {
        for (all in listOf(true, false)) {
            val selected = matchAll == all
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onChange(all) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected, onClick = null)
                Text(
                    stringResource(if (all) KMR.strings.rec_for_you_focus_match_all else KMR.strings.rec_for_you_focus_match_any),
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
    }
}
// KMK <--

// KMK v0.8.25 -->
/** The For You chapter minimum: the same setting as Your taste > Minimum chapter count, shown where For You is narrowed. */
@Composable
internal fun ForYouMinChapterRow(selected: Int, onSelect: (Int) -> Unit) {
    Text(
        text = stringResource(KMR.strings.rec_min_chapter_count),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = MaterialTheme.padding.small),
    ) {
        val options = (FOR_YOU_MIN_CHAPTER_CHOICES + selected).distinct().sorted()
        options.forEach { value ->
            androidx.compose.material3.FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = {
                    Text(
                        if (value == RecommendationMinChapterCountPolicy.OFF) {
                            stringResource(KMR.strings.rec_min_chapter_count_off)
                        } else {
                            value.toString()
                        },
                    )
                },
            )
        }
    }
}

/** A few common choices; a different value set in Your taste is shown too, so the current one is always visible. */
internal val FOR_YOU_MIN_CHAPTER_CHOICES = listOf(0, 5, 10, 20, 30, 50)
// KMK <--

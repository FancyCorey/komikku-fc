package exh.recs.loved

// KMK -->
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.core.preference.asState
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.browse.components.MangaItem
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.SafArtifactCleanupDialog
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.util.system.toast
import exh.recs.BulkTasteActionType
import exh.recs.RecommendsScreen
import exh.recs.bulkTasteActionMessage
import exh.recs.bulkTasteActionRatingType
import exh.recs.links.GroupUndoNotice
import exh.recs.links.LinkGroupManagementScreen
import exh.recs.links.LinkedVersionListScreen
import exh.recs.links.toGroupUndoNotice
import exh.recs.matching.CrossExtensionMatchMode
import exh.recs.matching.CrossExtensionMatchScreen
import exh.recs.settings.EdgeQuickAccessPanelLayoutPolicy
import exh.recs.settings.toScreen
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import tachiyomi.core.common.i18n.stringResource as contextStringResource

/**
 * Full-featured rated manga collection screen for LIKE and DISLIKE rating tiers.
 * LOVE uses [LovedMangaScreen] which delegates to [RatedMangaCollectionContent] with the same behavior.
 *
 * Long-press enters bulk selection mode instead of opening recommendations. Recommendations remain
 * available through each item's action menu.
 */
// KMK --> v0.7.36
data class RatedMangaScreen(val ratingValue: Int) : Screen() {

    @Composable
    override fun Content() {
        val rating = MangaRating.fromValue(ratingValue) ?: MangaRating.LIKE
        val screenModel = rememberScreenModel(tag = "rated_$ratingValue") {
            LovedMangaScreenModel(filterRating = rating)
        }
        RatedMangaCollectionContent(rating = rating, screenModel = screenModel)
    }
}
// KMK <--

// KMK C2 (HR-2026-08-26-RATED-COLLECTIONS-AND-BEST-VERSION-CORRECTIONS, E1) -->
/**
 * Compact switcher between the four rated-manga collections (Love/Like/Dislike/Not Interested),
 * reached from inside any one of them without backing out to For You first. Reuses the single
 * shared rating-family owner ([RatedMangaCollectionContent] itself renders whichever tier is
 * currently open) -- switching tiers is a [Navigator.replace] of the current screen for a sibling
 * [LovedMangaScreen]/[RatedMangaScreen], never a second concurrent screen model and never a growth
 * of the back stack. `replace` (not `push`) is deliberate: Back from any tier must keep going to
 * wherever the user actually came from (For You, Library, a deep link) in exactly one step,
 * regardless of how many times they switched tiers first -- the same contract as switching a
 * bottom-nav tab, not a drill-down.
 *
 * Implemented as a compact icon-triggered [DropdownMenu] (the same trigger-Icon-then-DropdownMenu
 * shape [AppBar]'s own overflow menu already uses) rather than a
 * [androidx.compose.material3.TabRow]/[androidx.compose.foundation.pager.HorizontalPager] pair:
 * a tab strip would require keeping all four [LovedMangaScreenModel] instances (and their own
 * independent DB queries/selection state) alive concurrently to page between them, which is neither
 * "compact" nor necessary just to jump to a sibling tier. Never shown while selection mode is
 * active (the caller only reaches this composable from the non-selection AppBar branch), so it can
 * never race with in-flight bulk-selection state.
 */
@Composable
private fun RatedCollectionSwitcher(current: MangaRating, navigator: cafe.adriel.voyager.navigator.Navigator) {
    var expanded by remember { mutableStateOf(false) }
    val options = remember {
        listOf(
            MangaRating.LOVE to KMR.strings.rated_manga_rating_love,
            MangaRating.LIKE to KMR.strings.rated_manga_rating_like,
            MangaRating.DISLIKE to KMR.strings.rated_manga_rating_dislike,
            MangaRating.NOT_INTERESTED to KMR.strings.not_interested_manga_title,
        )
    }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                Icons.Outlined.SwapHoriz,
                contentDescription = stringResource(KMR.strings.rated_manga_switch_collection),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (targetRating, labelRes) ->
                val label = stringResource(labelRes)
                DropdownMenuItem(
                    text = {
                        Text(
                            if (targetRating == current) {
                                stringResource(KMR.strings.rated_manga_switch_collection_current, label)
                            } else {
                                label
                            },
                        )
                    },
                    onClick = {
                        expanded = false
                        if (targetRating != current) {
                            navigator.replace(
                                if (targetRating == MangaRating.LOVE) {
                                    LovedMangaScreen()
                                } else {
                                    RatedMangaScreen(targetRating.value)
                                },
                            )
                        }
                    },
                )
            }
        }
    }
}
// KMK <--

// KMK --> v0.8.0: which confirmation dialog (if any) is currently shown, and what it acts on.
private sealed interface RatedMangaConfirmAction {
    data object ClearRatings : RatedMangaConfirmAction
    data object NotInterested : RatedMangaConfirmAction
    data object MergeIntoGroup : RatedMangaConfirmAction
    data object RemoveFromGroup : RatedMangaConfirmAction
    data class Ungroup(val groupId: String) : RatedMangaConfirmAction
}
// KMK <--

/**
 * Shared composable implementing the full rated manga collection UI.
 * Called by both [RatedMangaScreen] and [LovedMangaScreen].
 */
// KMK --> v0.7.36
@Composable
internal fun RatedMangaCollectionContent(
    rating: MangaRating,
    screenModel: LovedMangaScreenModel,
) {
    val navigator = LocalNavigator.currentOrThrow
    // KMK: rated collections are root-pushed; For You navigation goes through HomeScreen.openTab.
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by screenModel.state.collectAsState()
    LaunchedEffect(screenModel) {
        if (screenModel.state.value != LovedMangaScreenModel.State.Loading) screenModel.refreshGroups()
    }

    // KMK C2 (HR-2026-08-26-RATED-COLLECTIONS-AND-BEST-VERSION-CORRECTIONS, E1) correction: the
    // previous comment here claimed NOT_INTERESTED "has its own dedicated NotInterestedMangaScreen"
    // -- that screen does not exist. NOT_INTERESTED is routed through this exact same shared
    // RatedMangaScreen(ratingValue)/RatedMangaCollectionContent path as Like/Dislike (see
    // BrowsePersonalRecommendationsTab.kt's `navigator.push(RatedMangaScreen(MangaRating
    // .NOT_INTERESTED.value))`). Every `when` below stays exhaustive over all four tiers because all
    // four genuinely reach this function -- LOVE via LovedMangaScreen's thin delegation, the other
    // three directly via RatedMangaScreen(ratingValue).
    val titleRes = when (rating) {
        MangaRating.LOVE -> KMR.strings.loved_manga_title
        MangaRating.LIKE -> KMR.strings.liked_manga_title
        MangaRating.DISLIKE -> KMR.strings.disliked_manga_title
        MangaRating.NOT_INTERESTED -> KMR.strings.not_interested_manga_title
    }
    val emptyRes = when (rating) {
        MangaRating.LOVE -> KMR.strings.loved_manga_empty
        MangaRating.LIKE -> KMR.strings.liked_manga_empty
        MangaRating.DISLIKE -> KMR.strings.disliked_manga_empty
        MangaRating.NOT_INTERESTED -> KMR.strings.not_interested_manga_empty
    }
    val errorRes = when (rating) {
        MangaRating.LOVE -> KMR.strings.loved_manga_error
        MangaRating.LIKE -> KMR.strings.liked_manga_error
        MangaRating.DISLIKE -> KMR.strings.disliked_manga_error
        MangaRating.NOT_INTERESTED -> KMR.strings.not_interested_manga_error
    }
    val exportActionRes = when (rating) {
        MangaRating.LOVE -> KMR.strings.rec_bundle_export_loved_manga
        MangaRating.LIKE -> KMR.strings.rec_bundle_export_liked_manga
        MangaRating.DISLIKE -> KMR.strings.rec_bundle_export_disliked_manga
        MangaRating.NOT_INTERESTED -> KMR.strings.not_interested_manga_title
    }
    val exportFilename = when (rating) {
        MangaRating.LOVE -> "kmk_loved_manga.json"
        MangaRating.LIKE -> "kmk_liked_manga.json"
        MangaRating.DISLIKE -> "kmk_disliked_manga.json"
        MangaRating.NOT_INTERESTED -> "kmk_not_interested_manga.json"
    }

    // The export input is snapshotted at the
    // moment the export action is pressed (before the picker even opens), not re-read from live
    // `screenModel.state.value` after the picker returns -- the previous version discarded a
    // non-null picker Uri (orphaning the SAF document it already created) whenever the screen state
    // was no longer `Success` by the time the callback ran. The SAF document lifecycle (register-
    // before-write, retain on stale/failed/cancelled, exact-Uri-only cleanup) is owned by
    // SafExportCoordinator.
    // the
    // coordinator now lives on LovedMangaScreenModel (screenModelScope-owned), not `remember`ed here.
    // The operation is reserved at
    // the export-click, before the picker launches -- see the export action's onClick below.
    var exportPendingOperationId by rememberSaveable { mutableStateOf<String?>(null) }
    val exportCleanupOffer by screenModel.exportCoordinator.cleanupOffer.collectAsState()
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val operationId = exportPendingOperationId
        exportPendingOperationId = null
        if (operationId == null || !screenModel.exportCoordinator.ownsReservation(operationId)) {
            if (uri != null) context.toast(context.getString(eu.kanade.tachiyomi.R.string.kmk_export_picker_expired))
            return@rememberLauncherForActivityResult
        }
        val snapState = screenModel.exportSnapshot
        screenModel.exportSnapshot = null
        if (uri == null) {
            screenModel.exportCoordinator.cancelReservation(operationId)
            return@rememberLauncherForActivityResult
        }
        if (!screenModel.exportRatedManga(context, operationId, uri, snapState)) {
            context.toast(context.getString(eu.kanade.tachiyomi.R.string.kmk_export_picker_expired))
        }
    }

    // KMK --> v0.8.0: selection mode + item menu + confirmation dialogs
    var confirmAction by remember { mutableStateOf<RatedMangaConfirmAction?>(null) }
    var changeRatingTarget by remember { mutableStateOf(false) }
    val successState = state as? LovedMangaScreenModel.State.Success
    val selectionMode = successState?.selectionMode == true
    val selectedCount = successState?.selectedKeys?.size ?: 0
    // KMK <--

    // KMK v0.8.10 -->
    // Local search over the already-loaded display items -- never a network search. `null` means
    // the search field isn't shown at all (matches SearchToolbar's own null-means-inactive
    // contract); "" means the field is open but empty (shows every item, same as no search).
    // rememberSaveable so the query survives recomposition/rotation; it naturally clears when this
    // screen leaves composition (navigating away), matching the plan's clear-on-navigation policy.
    var searchQuery by rememberSaveable { mutableStateOf<String?>(null) }
    val sourceManager = remember { Injekt.get<SourceManager>() }
    val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
    var useSelectionActions by remember { sourcePreferences.ratedMangaActionsUseSelection().asState(scope) }
    // KMK --> v0.8.19: evaluation mode source-name obfuscation
    val evaluationModeEnabled = rememberEvaluationModeEnabled()
    val sourceNameById = remember(successState?.entries, evaluationModeEnabled) {
        successState?.entries.orEmpty()
            .map { it.taste.source }
            .distinct()
            .associateWith { sourceId ->
                if (evaluationModeEnabled) {
                    EvaluationModeFormatter.sourceLabel(sourceId)
                } else {
                    runCatching { sourceManager.getOrStub(sourceId).name }.getOrNull()
                }
            }
    }
    // KMK <--
    // KMK v0.8.7: Snackbar-based Undo for Clear Rating and Mark Not Interested — the two bulk
    // actions cheap/safe to restore exactly (re-apply the previous MangaTaste rows, or remove
    // exactly the "not interested" keys that were just added).
    // KMK v0.8.20: Merge/Remove From Group/Ungroup are now also undoable, via the typed
    // GroupUndoJournal/GroupUndoService (see exh/util/GroupUndoJournal.kt) -- Undo is offered on the
    // Snackbar only when Evaluation Mode is on and the mutation returned a committed journal entry id.
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = stringResource(MR.strings.action_undo)
    // KMK v0.8.19: clear-rating/not-interested Snackbar text is now built from the real outcome via
    // bulkTasteActionMessage() (BulkTasteActionFeedback.kt) at the point the action completes, not
    // pre-resolved here from the pre-action selection count -- see the ClearRatings/NotInterested
    // confirm-dialog branches below.
    // KMK v0.8.11: explicit merge success/failure feedback -- see MergeIntoGroup below.
    val mergeSuccessMessage = pluralStringResource(KMR.plurals.rated_manga_merge_success, count = selectedCount, selectedCount)
    val mergeFailedMessage = stringResource(KMR.strings.rated_manga_merge_failed)
    val sharingIncompleteMessage = stringResource(KMR.strings.link_group_sharing_incomplete)
    val sharingDoneMessage = stringResource(KMR.strings.link_group_sharing_complete)
    var incompleteSharing by remember { mutableStateOf<LovedMangaScreenModel.MergeResult.PartialSharing?>(null) }
    var retryingSharing by remember { mutableStateOf(false) }
    // KMK v0.8.20: group-action Undo — same Snackbar-with-action-label convention as Clear
    // Rating/Not Interested above, wired to GroupUndoService via LovedMangaScreenModel.undoLastGroupAction().
    val removeFromGroupSuccessMessage = pluralStringResource(KMR.plurals.rated_manga_remove_from_group_success, count = selectedCount, selectedCount)
    val ungroupSuccessMessage = stringResource(KMR.strings.rated_manga_ungroup_success)
    val groupUndoRestoredMessage = stringResource(KMR.strings.rated_manga_group_undo_restored)
    val groupUndoConflictMessage = stringResource(KMR.strings.rated_manga_group_undo_conflict)
    val groupUndoFailedMessage = stringResource(KMR.strings.rated_manga_group_undo_failed)
    val groupActionFailedMessage = stringResource(KMR.strings.link_group_management_operation_failed)
    val groupUndoPendingMessage = stringResource(KMR.strings.group_undo_recovery_pending)
    val groupUndoRecoveryConflictMessage = stringResource(KMR.strings.group_undo_recovery_conflict)
    val retryGroupUndoLabel = stringResource(KMR.strings.group_undo_recovery_retry)
    val groupUndoUnavailableMessage = stringResource(KMR.strings.group_undo_recovery_unavailable)

    fun undoGroupAction(entryId: String, wasRecovery: Boolean = false) {
        screenModel.undoLastGroupAction(entryId) { outcome ->
            val notice = outcome.result.toGroupUndoNotice(wasRecovery)
            if (notice.membershipRestored && incompleteSharing?.undoEntryId == entryId) {
                incompleteSharing = null
            }
            scope.launch {
                val undoResultMessage = when (notice) {
                    GroupUndoNotice.RESTORED -> groupUndoRestoredMessage
                    GroupUndoNotice.CONFLICT -> groupUndoConflictMessage
                    GroupUndoNotice.FAILED -> groupUndoFailedMessage
                    GroupUndoNotice.PENDING -> "$groupUndoRestoredMessage\n$groupUndoPendingMessage"
                    GroupUndoNotice.RECOVERY_CONFLICT -> "$groupUndoRestoredMessage\n$groupUndoRecoveryConflictMessage"
                    GroupUndoNotice.RECOVERY_UNAVAILABLE -> "$groupUndoRestoredMessage\n$groupUndoUnavailableMessage"
                }
                val retry = notice == GroupUndoNotice.PENDING
                val result = snackbarHostState.showSnackbar(
                    message = undoResultMessage,
                    actionLabel = retryGroupUndoLabel.takeIf { retry },
                    withDismissAction = retry,
                )
                if (result == SnackbarResult.ActionPerformed && retry) undoGroupAction(entryId, wasRecovery = true)
            }
        }
    }

    fun showGroupActionResult(message: String, entryId: String?) {
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (entryId != null) undoLabel else null,
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed && entryId != null) {
                undoGroupAction(entryId)
            }
        }
    }

    fun showMergeResult(result: LovedMangaScreenModel.MergeResult) {
        val wasRetry = retryingSharing
        retryingSharing = false
        when (result) {
            is LovedMangaScreenModel.MergeResult.Success -> {
                incompleteSharing = null
                showGroupActionResult(if (wasRetry) sharingDoneMessage else mergeSuccessMessage, result.undoEntryId)
            }
            is LovedMangaScreenModel.MergeResult.PartialSharing -> {
                incompleteSharing = result
                showGroupActionResult(sharingIncompleteMessage, result.undoEntryId)
            }
            LovedMangaScreenModel.MergeResult.Failed ->
                scope.launch { snackbarHostState.showSnackbar(mergeFailedMessage) }
            LovedMangaScreenModel.MergeResult.TooFewSelected -> Unit
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = { scrollBehavior ->
                if (selectionMode) {
                    // KMK --> v0.8.0: selection app bar — count + close
                    AppBar(
                        title = stringResource(KMR.strings.rated_manga_selected_count, selectedCount),
                        navigateUp = screenModel::clearSelection,
                        navigationIcon = Icons.Outlined.Close,
                        scrollBehavior = scrollBehavior,
                        actions = {
                            if (useSelectionActions) {
                                RatedSelectionActionsMenu(
                                    selectedItems = successState?.displayItems.orEmpty().filter { it.key in successState?.selectedKeys.orEmpty() },
                                    selectedCount = selectedCount,
                                    selectedGroupId = RatedSelectionGroupResolver.resolveSingleGroup(
                                        successState?.displayItems.orEmpty(),
                                        successState?.selectedKeys.orEmpty(),
                                    ),
                                    rating = rating,
                                    navigator = navigator,
                                    isBulkRatingActionInProgress = successState?.isBulkRatingActionInProgress == true,
                                    onClearSelection = screenModel::clearSelection,
                                    onChange = { changeRatingTarget = true },
                                    onClear = { confirmAction = RatedMangaConfirmAction.ClearRatings },
                                    onMarkNotInterested = { confirmAction = RatedMangaConfirmAction.NotInterested },
                                    onMerge = { confirmAction = RatedMangaConfirmAction.MergeIntoGroup },
                                    onManageGroup = { navigator.push(LinkGroupManagementScreen(it)) },
                                    onViewLinkedVersions = { navigator.push(LinkedVersionListScreen(it)) },
                                    onSelectAllInGroup = screenModel::selectAllInGroup,
                                    onRemoveFromGroup = { confirmAction = RatedMangaConfirmAction.RemoveFromGroup },
                                    onUngroup = { confirmAction = RatedMangaConfirmAction.Ungroup(it) },
                                )
                            }
                        },
                    )
                    // KMK <--
                } else {
                    // KMK v0.8.10: SearchToolbar is the same search affordance the Library tab and
                    // other collection screens already use (search icon -> inline field -> reset/close
                    // icon), reused here rather than building a bespoke search bar. searchQuery == null
                    // shows the normal title + actions row; non-null shows the search field in its place.
                    SearchToolbar(
                        titleContent = {
                            Text(
                                text = stringResource(titleRes),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        },
                        searchQuery = searchQuery,
                        onChangeSearchQuery = { searchQuery = it },
                        placeholderText = stringResource(KMR.strings.rated_manga_search_hint),
                        navigateUp = navigator::pop,
                        scrollBehavior = scrollBehavior,
                        actions = {
                            // KMK C2 (E1): compact switcher between the four rated collections
                            // without backing out to For You -- see RatedCollectionSwitcher's own
                            // doc comment. Hidden here in selectionMode (the branch above never
                            // reaches this actions slot at all while selectionMode is true, since
                            // the AppBar is swapped for the selection-count bar), so it can never
                            // conflict with bulk-selection state.
                            RatedCollectionSwitcher(current = rating, navigator = navigator)
                            RatedMangaActionPlacementMenu(
                                actions = persistentListOf<AppBar.OverflowAction>().builder().apply {
                                    // Keep secondary actions in one menu so the collection title stays readable.
                                    // KMK v0.8.1-fix1: enters selection mode without auto-selecting the
                                    // first item — silently selecting an unintended manga was a safety
                                    // gap since bulk actions (clear rating, mark not interested, etc.)
                                    // would then apply to it. Long-press still selects the pressed item.
                                    if (useSelectionActions) {
                                        add(
                                            AppBar.OverflowAction(
                                                title = stringResource(KMR.strings.rated_manga_select),
                                                onClick = { screenModel.enterSelectionMode() },
                                            ),
                                        )
                                    }
                                    // KMK <--
                                    add(
                                        AppBar.OverflowAction(
                                            title = stringResource(KMR.strings.link_group_management_title),
                                            onClick = { navigator.push(LinkGroupManagementScreen()) },
                                        ),
                                    )
                                    add(
                                        AppBar.OverflowAction(
                                            title = stringResource(exportActionRes),
                                            onClick = {
                                                val s = screenModel.state.value
                                                if (s is LovedMangaScreenModel.State.Success && s.displayItems.isNotEmpty()) {
                                                    val operationId = screenModel.exportCoordinator.beginOperation()
                                                    if (operationId == null) {
                                                        scope.launch { withUIContext { context.toast(KMR.strings.saf_export_operation_pending) } }
                                                    } else {
                                                        screenModel.exportSnapshot = s
                                                        exportPendingOperationId = operationId
                                                        val launched = screenModel.exportCoordinator.launchPicker(
                                                            operationId = operationId,
                                                            clearPending = {
                                                                exportPendingOperationId = null
                                                                screenModel.exportSnapshot = null
                                                            },
                                                        ) { exportLauncher.launch(exportFilename) }
                                                        if (!launched) {
                                                            context.toast(context.getString(eu.kanade.tachiyomi.R.string.kmk_export_picker_launch_failed))
                                                        }
                                                    }
                                                } else {
                                                    scope.launch { withUIContext { context.toast(KMR.strings.rec_bundle_export_empty) } }
                                                }
                                            },
                                        ),
                                    )
                                }.build(),
                                useSelectionActions = useSelectionActions,
                                onUseSelectionActionsChanged = { useSelectionActions = it },
                            )
                        },
                    )
                }
            },
            // KMK --> v0.8.0: phone-friendly bottom action bar while in selection mode
            bottomBar = {
                if (successState != null && successState.selectionMode) {
                    RatedSelectionBottomBar(
                        selectedCount = selectedCount,
                        selectedItems = successState.displayItems.filter { it.key in successState.selectedKeys },
                        rating = rating,
                        navigator = navigator,
                        onClearSelection = screenModel::clearSelection,
                        onChange = { changeRatingTarget = true },
                        isBulkRatingActionInProgress = successState.isBulkRatingActionInProgress,
                        onClear = { confirmAction = RatedMangaConfirmAction.ClearRatings },
                        onMerge = {
                            // "Merge selected into group" merges the selection when 2+ are selected; with a
                            // single confirmed-group selection it offers Select All In Group instead.
                            if (selectedCount >= 2) {
                                confirmAction = RatedMangaConfirmAction.MergeIntoGroup
                            } else {
                                val groupId = successState.displayItems
                                    .firstOrNull { it.key in successState.selectedKeys }
                                    ?.confirmedGroupId
                                if (groupId != null) screenModel.selectAllInGroup(groupId)
                            }
                        },
                        onMarkNotInterested = { confirmAction = RatedMangaConfirmAction.NotInterested },
                        onRemoveFromGroup = { confirmAction = RatedMangaConfirmAction.RemoveFromGroup },
                        onManageGroup = { navigator.push(LinkGroupManagementScreen(it)) },
                        onViewLinkedVersions = { navigator.push(LinkedVersionListScreen(it)) },
                        onUngroup = { confirmAction = RatedMangaConfirmAction.Ungroup(it) },
                        // KMK v0.8.7: "Select All In Group" surfaced in the bulk-selection bottom bar's
                        // More menu too (plan section 3.4), not only the per-item overflow menu. Only
                        // offered when every currently selected item shares the same confirmed group —
                        // see RatedSelectionGroupResolver for the exact conflict rule (empty selection,
                        // any ungrouped item, or 2+ distinct groups all resolve to null/hidden).
                        selectedGroupId = RatedSelectionGroupResolver.resolveSingleGroup(successState.displayItems, successState.selectedKeys),
                        onSelectAllInGroup = { groupId -> screenModel.selectAllInGroup(groupId) },
                    )
                }
            },
            // KMK <--
            // KMK v0.8.7: Undo for reversible bulk actions (plan section 3.4), reusing this repo's
            // existing Snackbar-with-action-label undo convention (see LibraryTab.kt's merge-undo
            // Snackbar for the precedent this mirrors) rather than inventing a new mechanism.
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(data, actionOnNewLine = data.visuals.actionLabel == retryGroupUndoLabel)
                }
            },
        ) { contentPadding ->
            when (val s = state) {
                is LovedMangaScreenModel.State.Loading -> Box(
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }

                is LovedMangaScreenModel.State.Empty -> Box(
                    modifier = Modifier.fillMaxSize().padding(contentPadding)
                        .padding(end = EdgeQuickAccessPanelLayoutPolicy.MIN_TOUCH_TARGET_DP.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(emptyRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                    )
                }

                is LovedMangaScreenModel.State.Error -> Box(
                    modifier = Modifier.fillMaxSize().padding(contentPadding)
                        .padding(end = EdgeQuickAccessPanelLayoutPolicy.MIN_TOUCH_TARGET_DP.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(errorRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                    )
                }

                is LovedMangaScreenModel.State.Success -> {
                    // KMK v0.8.10: local, in-memory filter only -- never a network search, never
                    // changes s.displayItems itself (sort/grouping/selection/bulk actions/export/group
                    // management all keep operating on the full underlying state regardless of the
                    // active query).
                    val items = RatedMangaSearchFilter.filter(
                        items = s.displayItems,
                        query = searchQuery.orEmpty(),
                        sourceNameOf = { sourceId -> sourceNameById[sourceId] },
                    )
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(96.dp + MaterialTheme.padding.small),
                        contentPadding = contentPadding,
                    ) {
                        incompleteSharing?.let { pending ->
                            item(key = "incomplete-sharing", span = { GridItemSpan(maxLineSpan) }) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(sharingIncompleteMessage, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                                    TextButton(
                                        enabled = !retryingSharing,
                                        onClick = {
                                            retryingSharing = true
                                            screenModel.retryGroupSharing(pending.groupId, pending.undoEntryId, ::showMergeResult)
                                        },
                                    ) { Text(stringResource(MR.strings.action_retry)) }
                                }
                            }
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            RatedGroupDuplicatesToggleRow(
                                checked = s.groupDuplicates,
                                onToggle = screenModel::toggleGroupDuplicates,
                            )
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            RatedSortRow(
                                current = s.sortMode,
                                onSelect = screenModel::setSortMode,
                            )
                        }
                        if (s.groupDuplicates && s.entries.isNotEmpty() && s.displayItems.size == s.entries.size) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = stringResource(KMR.strings.loved_manga_no_clear_duplicates),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                )
                            }
                        }
                        // KMK v0.8.10: a search that matches nothing is distinct from "no rated manga at
                        // all" (State.Empty, a different branch entirely) -- shown only when a non-blank
                        // query is active and every loaded item was filtered out by it.
                        if (!searchQuery.isNullOrBlank() && items.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = stringResource(MR.strings.no_results_found),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(MaterialTheme.padding.medium),
                                )
                            }
                        }
                        items(items, key = { "${it.taste.source}|${it.taste.url}" }) { item ->
                            var showItemMenu by rememberSaveable(item.key) { mutableStateOf(false) }
                            // KMK HR-2026-08-26-SMALL-PHONE-RATED-COLLECTION-LAYOUT: the versionCount
                            // badge (TopEnd) and the per-item overflow menu trigger (TopStart) are both
                            // absolutely positioned over the same grid cell. On a narrow adaptive-grid
                            // cell (GridCells.Adaptive(96.dp + padding) below settles near its ~96-120dp
                            // floor on most phone widths, not just small ones), combined with a long
                            // localized plural count string or increased system font scale (both
                            // explicitly required validation per this gate's contract), the version
                            // badge's natural width can exceed the space left after the corner menu
                            // button, overlapping or visually obscuring it. BoxWithConstraints exposes
                            // this cell's real measured width so the badge can be capped relative to it
                            // -- a structural fix (correct at any width/locale/font-scale), not a fixed
                            // dp guess that would only happen to work for today's data.
                            androidx.compose.foundation.layout.BoxWithConstraints {
                                val cellWidth = maxWidth
                                val coverSelection = rememberRatedCover(item)
                                val displayedCover = coverSelection.current
                                Box {
                                    MangaItem(
                                        // KMK v0.8.19: evaluation mode never changes manga titles -- only
                                        // source/repo names are obfuscated (see sourceNameById above).
                                        title = item.manga?.title ?: item.taste.title,
                                        cover = displayedCover,
                                        onCoverError = { coverSelection.onError(displayedCover) },
                                        isFavorite = item.manga?.favorite ?: false,
                                        isSelected = item.key in s.selectedKeys,
                                        onClick = {
                                            // KMK --> v0.8.0: tap toggles selection in selection mode;
                                            // otherwise opens the manga as before.
                                            if (s.selectionMode) {
                                                screenModel.toggleSelection(item.key)
                                            } else {
                                                navigator.push(MangaScreen(item.taste.mangaId, true))
                                            }
                                            // KMK <--
                                        },
                                        onLongClick = {
                                            // KMK --> v0.8.0: long-press enters selection mode; no longer
                                            // opens recommendations directly (see plan §UX Contract).
                                            screenModel.enterSelection(item.key)
                                            // KMK <--
                                        },
                                        // Rated/version cards use their own explicit version-count badge.
                                        // Do not reuse Browse's in-library bookmark/dimming treatment here:
                                        // alternate-source history must not permanently alter this surface.
                                        showLibraryState = false,
                                    )
                                    if (item.versionCount > 1) {
                                        // KMK HR-2026-08-26-SMALL-PHONE-RATED-COLLECTION-LAYOUT: capped
                                        // relative to the real measured cell width (see BoxWithConstraints
                                        // above) rather than a fixed dp guess, reserving the corner menu
                                        // button's own footprint -- see RatedMangaVersionBadgeLayoutPolicy's
                                        // doc comment for the full reasoning. A long localized plural count
                                        // or an increased system font scale truncates with an ellipsis
                                        // instead of visually overlapping/obscuring the overflow trigger.
                                        // The full untruncated count remains available to screen readers via
                                        // this Text's own accessible value -- only the visual glyph is capped.
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = MaterialTheme.shapes.extraSmall,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(4.dp)
                                                .widthIn(max = RatedMangaVersionBadgeLayoutPolicy.maxBadgeWidth(cellWidth)),
                                        ) {
                                            Text(
                                                text = pluralStringResource(
                                                    KMR.plurals.loved_manga_versions,
                                                    count = item.versionCount,
                                                    item.versionCount,
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    // KMK --> v0.8.0: item action menu trigger, replacing the old Explore
                                    // overlay (recommendation actions moved into the grouped menu below).
                                    if (!s.selectionMode && !useSelectionActions) {
                                        Box(modifier = Modifier.align(Alignment.TopStart)) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                                                shape = MaterialTheme.shapes.extraSmall,
                                                modifier = Modifier.padding(2.dp),
                                            ) {
                                                IconButton(
                                                    onClick = { showItemMenu = true },
                                                    modifier = Modifier.size(28.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.MoreVert,
                                                        contentDescription = stringResource(KMR.strings.rated_manga_item_menu),
                                                        modifier = Modifier.size(16.dp),
                                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    )
                                                }
                                            }
                                            RatedMangaItemMenu(
                                                expanded = showItemMenu,
                                                onDismiss = { showItemMenu = false },
                                                item = item,
                                                rating = rating,
                                                navigator = navigator,
                                                onChangeRating = {
                                                    screenModel.enterSelection(item.key)
                                                    changeRatingTarget = true
                                                },
                                                onClearRating = {
                                                    screenModel.enterSelection(item.key)
                                                    confirmAction = RatedMangaConfirmAction.ClearRatings
                                                },
                                                onMarkNotInterested = {
                                                    screenModel.enterSelection(item.key)
                                                    confirmAction = RatedMangaConfirmAction.NotInterested
                                                },
                                                onManageGroup = { groupId -> navigator.push(LinkGroupManagementScreen(groupId)) },
                                                onViewLinkedVersions = { groupId -> navigator.push(LinkedVersionListScreen(groupId)) },
                                                onSelectAllInGroup = { groupId -> screenModel.selectAllInGroup(groupId) },
                                                onRemoveFromGroup = {
                                                    screenModel.enterSelection(item.key)
                                                    confirmAction = RatedMangaConfirmAction.RemoveFromGroup
                                                },
                                                onUngroup = { groupId -> confirmAction = RatedMangaConfirmAction.Ungroup(groupId) },
                                            )
                                        }
                                    }
                                    // KMK <--
                                }
                            }
                        }
                    }
                }
            }
        }

        // KMK --> v0.8.0: confirmation dialogs for destructive/broad actions
        when (val action = confirmAction) {
            RatedMangaConfirmAction.ClearRatings -> RatedMangaConfirmDialog(
                titleRes = KMR.strings.rated_manga_action_clear_rating,
                message = pluralStringResource(KMR.plurals.rated_manga_confirm_clear_rating, count = selectedCount, selectedCount),
                onConfirm = {
                    // KMK v0.8.7: snapshot exactly the taste rows about to be cleared, before clearing,
                    // so Undo can re-apply them verbatim (title/rating/mangaId/source/url).
                    // KMK v0.8.19: the Snackbar now reflects the *actual* outcome (awaited from the
                    // now-suspend clearSelectedRatings()) instead of always showing the "cleared"
                    // message whenever the pre-action snapshot was non-empty -- a partial or total
                    // failure previously looked identical to full success. Undo is only offered for
                    // items that were durably cleared (snapshot filtered to successful keys only).
                    scope.launch {
                        val (outcome, successSnapshot) = screenModel.clearSelectedRatings()
                        val message = bulkTasteActionMessage(context, BulkTasteActionType.CLEAR_RATING, outcome)
                            ?: return@launch
                        if (outcome.successCount > 0) {
                            val result = snackbarHostState.showSnackbar(
                                message = message,
                                actionLabel = undoLabel,
                                withDismissAction = true,
                            )
                            if (result == SnackbarResult.ActionPerformed) {
                                val undoOutcome = screenModel.restoreClearedRatings(successSnapshot)
                                if (undoOutcome.partialFailure || undoOutcome.allFailed) {
                                    snackbarHostState.showSnackbar(
                                        context.contextStringResource(
                                            KMR.strings.rec_bulk_action_undo_partial_failure,
                                            undoOutcome.successCount,
                                            undoOutcome.requestedCount,
                                        ),
                                    )
                                }
                            }
                        } else {
                            snackbarHostState.showSnackbar(message)
                        }
                    }
                },
                onDismiss = { confirmAction = null },
            )
            RatedMangaConfirmAction.NotInterested -> RatedMangaConfirmDialog(
                titleRes = KMR.strings.rated_manga_action_mark_not_interested,
                message = pluralStringResource(KMR.plurals.rated_manga_confirm_not_interested, count = selectedCount, selectedCount),
                onConfirm = {
                    scope.launch {
                        val (outcome, successSnapshot) = screenModel.markSelectedNotInterested()
                        val message = bulkTasteActionMessage(context, BulkTasteActionType.NOT_INTERESTED, outcome)
                            ?: return@launch
                        if (successSnapshot.isNotEmpty()) {
                            val result = snackbarHostState.showSnackbar(
                                message = message,
                                actionLabel = undoLabel,
                                withDismissAction = true,
                            )
                            if (result == SnackbarResult.ActionPerformed) {
                                val undoOutcome = screenModel.restoreRatingWrites(successSnapshot)
                                if (undoOutcome.partialFailure || undoOutcome.allFailed) {
                                    snackbarHostState.showSnackbar(
                                        context.contextStringResource(
                                            KMR.strings.rec_bulk_action_undo_partial_failure,
                                            undoOutcome.successCount,
                                            undoOutcome.requestedCount,
                                        ),
                                    )
                                }
                            }
                        } else {
                            snackbarHostState.showSnackbar(message)
                        }
                    }
                },
                onDismiss = { confirmAction = null },
            )
            RatedMangaConfirmAction.MergeIntoGroup -> RatedMangaConfirmDialog(
                titleRes = KMR.strings.rated_manga_action_merge_selected_into_group,
                message = pluralStringResource(KMR.plurals.rated_manga_confirm_merge, count = selectedCount, selectedCount),
                onConfirm = {
                    // KMK v0.8.11: previously fired with no feedback at all -- a plain failure (or the
                    // stale-display bug fixed in LovedMangaScreenModel) looked identical to success. Now
                    // shows an explicit non-fatal message either way.
                    // KMK v0.8.20: on success, also offers Undo when the action was journaled (Evaluation
                    // Mode on) via the entry id MergeResult.Success now carries.
                    screenModel.mergeSelectedIntoGroup(::showMergeResult)
                },
                onDismiss = { confirmAction = null },
            )
            RatedMangaConfirmAction.RemoveFromGroup -> RatedMangaConfirmDialog(
                titleRes = KMR.strings.rated_manga_action_remove_from_group,
                message = pluralStringResource(KMR.plurals.rated_manga_confirm_remove_from_group, count = selectedCount, selectedCount),
                onConfirm = {
                    // KMK v0.8.20: now reports a real result and offers Undo (previously fired with no
                    // feedback at all, unlike every other bulk action on this screen).
                    screenModel.removeSelectedFromGroup { result ->
                        showGroupActionResult(
                            if (result.succeeded) removeFromGroupSuccessMessage else groupActionFailedMessage,
                            result.undoEntryId,
                        )
                    }
                },
                onDismiss = { confirmAction = null },
            )
            is RatedMangaConfirmAction.Ungroup -> RatedMangaConfirmDialog(
                titleRes = KMR.strings.rated_manga_action_ungroup,
                message = stringResource(KMR.strings.rated_manga_confirm_ungroup),
                onConfirm = {
                    // KMK v0.8.20: now reports a real result and offers Undo (previously silent).
                    screenModel.ungroup(action.groupId) { result ->
                        showGroupActionResult(
                            if (result.succeeded) ungroupSuccessMessage else groupActionFailedMessage,
                            result.undoEntryId,
                        )
                    }
                },
                onDismiss = { confirmAction = null },
            )
            null -> {}
        }

        if (changeRatingTarget) {
            RatedMangaChangeRatingDialog(
                onSelect = { newRating ->
                    changeRatingTarget = false
                    screenModel.changeSelectedRating(newRating) { outcome ->
                        val message = bulkTasteActionMessage(context, bulkTasteActionRatingType(newRating), outcome)
                        if (message != null) scope.launch { snackbarHostState.showSnackbar(message) }
                    }
                },
                onDismiss = { changeRatingTarget = false },
            )
        }
        // KMK <--
        // KMK --> v0.8.19: this panel now jumps to Recommendation Settings sections (its
        // originally-stated purpose) instead of switching between For You/Loved/Liked/Disliked.
        exh.recs.settings.RecommendationSettingsQuickAccessPanel(
            current = null,
            onNavigate = { destination ->
                navigator.replace(destination.toScreen())
            },
        )
        // KMK <--

        // Exact-Uri-only Remove/Keep
        // cleanup, offered for every outcome (not only success) -- see SafExportCoordinator.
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
    }
}
// KMK <--

// KMK --> v0.8.0
@Composable
private fun RatedSelectionBottomBar(
    selectedCount: Int,
    selectedItems: List<LovedDisplayItem>,
    rating: MangaRating,
    navigator: cafe.adriel.voyager.navigator.Navigator,
    onClearSelection: () -> Unit,
    onChange: () -> Unit,
    onClear: () -> Unit,
    onMerge: () -> Unit,
    onMarkNotInterested: () -> Unit,
    onManageGroup: (String) -> Unit,
    onViewLinkedVersions: (String) -> Unit,
    onUngroup: (String) -> Unit,
    onRemoveFromGroup: () -> Unit,
    // KMK v0.8.7: null when the current selection doesn't unambiguously belong to one confirmed
    // group (empty selection, mixed groups, or no group at all) — the action is hidden rather than
    // shown-but-disabled in that case, since there is no single group it could mean.
    selectedGroupId: String? = null,
    onSelectAllInGroup: (String) -> Unit = {},
    // AUG-06: true while a prior changeSelectedRating batch is still writing -- disables Change so
    // a second tap cannot launch a concurrent batch over the same selection.
    isBulkRatingActionInProgress: Boolean = false,
) {
    var showMoreMenu by remember { mutableStateOf(false) }
    val actions = ratedSelectionActions(selectedItems, selectedCount, selectedGroupId, isBulkRatingActionInProgress)
    val selectedItem = selectedItems.singleOrNull()
    BottomAppBar {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.small),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            TextButton(onClick = onChange, enabled = selectedCount > 0 && !isBulkRatingActionInProgress) {
                Text(stringResource(KMR.strings.rated_manga_selection_bar_change))
            }
            TextButton(onClick = onClear, enabled = selectedCount > 0) {
                Text(stringResource(KMR.strings.rated_manga_selection_bar_clear))
            }
            TextButton(onClick = onMerge, enabled = selectedCount >= 2) {
                Text(stringResource(KMR.strings.rated_manga_action_merge_selected_into_group))
            }
            Box {
                TextButton(onClick = { showMoreMenu = true }, enabled = selectedCount > 0) {
                    Text(stringResource(KMR.strings.rated_manga_selection_bar_more))
                }
                DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                    actions.forEach { action ->
                        val label = when (action.kind) {
                            RatedSelectionActionKind.ChangeRating -> KMR.strings.rated_manga_action_change_rating
                            RatedSelectionActionKind.ClearRating -> KMR.strings.rated_manga_action_clear_rating
                            RatedSelectionActionKind.MarkNotInterested -> KMR.strings.rated_manga_action_mark_not_interested
                            RatedSelectionActionKind.MergeGroups -> KMR.strings.rated_manga_action_merge_selected_into_group
                            RatedSelectionActionKind.ManageGroup -> KMR.strings.rated_manga_action_manage_group
                            RatedSelectionActionKind.ViewLinkedVersions -> KMR.strings.rated_manga_action_view_linked_versions
                            RatedSelectionActionKind.SelectAllInGroup -> KMR.strings.rated_manga_action_select_all_in_group
                            RatedSelectionActionKind.RemoveFromGroup -> KMR.strings.rated_manga_action_remove_from_group
                            RatedSelectionActionKind.Ungroup -> KMR.strings.rated_manga_action_ungroup
                            RatedSelectionActionKind.SeeRecommendations -> KMR.strings.rated_manga_action_see_recommendations
                            RatedSelectionActionKind.SeeGroupRecommendations -> KMR.strings.rated_manga_action_see_group_recommendations
                            RatedSelectionActionKind.FindOtherVersions -> KMR.strings.rated_manga_action_find_other_versions
                            RatedSelectionActionKind.FavoriteOtherVersions -> KMR.strings.rated_manga_action_favorite_other_versions
                            RatedSelectionActionKind.TrackLocally -> KMR.strings.track_locally
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            enabled = action.enabled,
                            onClick = {
                                showMoreMenu = false
                                when (action.kind) {
                                    RatedSelectionActionKind.ChangeRating -> onChange()
                                    RatedSelectionActionKind.ClearRating -> onClear()
                                    RatedSelectionActionKind.MarkNotInterested -> onMarkNotInterested()
                                    RatedSelectionActionKind.MergeGroups -> onMerge()
                                    RatedSelectionActionKind.ManageGroup -> selectedGroupId?.let(onManageGroup)
                                    RatedSelectionActionKind.ViewLinkedVersions -> selectedGroupId?.let(onViewLinkedVersions)
                                    RatedSelectionActionKind.SelectAllInGroup -> selectedGroupId?.let(onSelectAllInGroup)
                                    RatedSelectionActionKind.RemoveFromGroup -> onRemoveFromGroup()
                                    RatedSelectionActionKind.Ungroup -> selectedGroupId?.let(onUngroup)
                                    RatedSelectionActionKind.SeeRecommendations -> selectedItem?.let { navigator.push(RecommendsScreen(RecommendsScreen.Args.SingleSourceManga(it.taste.mangaId, it.taste.source))) }
                                    RatedSelectionActionKind.SeeGroupRecommendations -> selectedItem?.let { item -> navigator.push(RecommendsScreen(RecommendsScreen.Args.CrossSourceGroupSeed(item.taste.source, item.taste.url, item.manga?.title ?: item.taste.title))) }
                                    RatedSelectionActionKind.FindOtherVersions -> selectedItem?.let {
                                        onClearSelection()
                                        navigator.push(CrossExtensionMatchScreen.fromMode(it.taste.mangaId, CrossExtensionMatchMode.Rating(rating)))
                                    }
                                    RatedSelectionActionKind.FavoriteOtherVersions -> selectedItem?.let {
                                        onClearSelection()
                                        navigator.push(CrossExtensionMatchScreen.fromMode(it.taste.mangaId, CrossExtensionMatchMode.Favorite))
                                    }
                                    RatedSelectionActionKind.TrackLocally -> {
                                        val ids = selectedItems.map { it.taste.mangaId }
                                        onClearSelection()
                                        navigator.push(exh.recs.links.TrackLocallyBatchScreen(ids))
                                    }
                                    else -> Unit
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RatedMangaActionPlacementMenu(
    actions: List<AppBar.OverflowAction>,
    useSelectionActions: Boolean,
    onUseSelectionActionsChanged: (Boolean) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = stringResource(KMR.strings.rated_manga_item_menu),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.title) },
                    onClick = {
                        expanded = false
                        action.onClick()
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.rated_manga_actions_in_selection)) },
                leadingIcon = { RadioButton(selected = useSelectionActions, onClick = null) },
                onClick = {
                    onUseSelectionActionsChanged(true)
                    expanded = false
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.rated_manga_actions_on_cards)) },
                leadingIcon = { RadioButton(selected = !useSelectionActions, onClick = null) },
                onClick = {
                    onUseSelectionActionsChanged(false)
                    expanded = false
                },
            )
        }
    }
}

/**
 * The selection action contract shared by the top-right overflow and the bottom-bar More menu.
 * Keeping eligibility here prevents the two placement options from drifting apart.
 */
internal enum class RatedSelectionActionKind {
    ChangeRating,
    ClearRating,
    MarkNotInterested,
    MergeGroups,
    ManageGroup,
    ViewLinkedVersions,
    SelectAllInGroup,
    RemoveFromGroup,
    Ungroup,
    SeeRecommendations,
    SeeGroupRecommendations,
    FindOtherVersions,
    FavoriteOtherVersions,

    // KMK v0.9.0
    TrackLocally,
}

internal data class RatedSelectionAction(
    val kind: RatedSelectionActionKind,
    val enabled: Boolean = true,
)

internal fun ratedSelectionActions(
    selectedItems: List<LovedDisplayItem>,
    selectedCount: Int,
    selectedGroupId: String?,
    isBulkRatingActionInProgress: Boolean,
): List<RatedSelectionAction> = buildList {
    if (selectedItems.isEmpty()) return@buildList
    add(RatedSelectionAction(RatedSelectionActionKind.ChangeRating, enabled = !isBulkRatingActionInProgress))
    add(RatedSelectionAction(RatedSelectionActionKind.ClearRating))
    add(RatedSelectionAction(RatedSelectionActionKind.MarkNotInterested))
    if (selectedCount >= 2) add(RatedSelectionAction(RatedSelectionActionKind.MergeGroups))
    if (selectedGroupId != null) {
        add(RatedSelectionAction(RatedSelectionActionKind.ManageGroup))
        add(RatedSelectionAction(RatedSelectionActionKind.ViewLinkedVersions))
        add(RatedSelectionAction(RatedSelectionActionKind.SelectAllInGroup))
        add(RatedSelectionAction(RatedSelectionActionKind.RemoveFromGroup))
        add(RatedSelectionAction(RatedSelectionActionKind.Ungroup))
    }
    selectedItems.singleOrNull()?.let { item ->
        add(RatedSelectionAction(RatedSelectionActionKind.SeeRecommendations))
        if (item.hasConfirmedGroup) add(RatedSelectionAction(RatedSelectionActionKind.SeeGroupRecommendations))
        add(RatedSelectionAction(RatedSelectionActionKind.FindOtherVersions))
        if (item.hasConfirmedGroup) add(RatedSelectionAction(RatedSelectionActionKind.FavoriteOtherVersions))
    }
    // KMK v0.9.0: Track locally works on one or many
    add(RatedSelectionAction(RatedSelectionActionKind.TrackLocally))
}

/** The top-right placement exposes the same action model as the bottom-bar More entrypoint. */
@Composable
private fun RatedSelectionActionsMenu(
    selectedItems: List<LovedDisplayItem>,
    selectedCount: Int,
    selectedGroupId: String?,
    rating: MangaRating,
    navigator: cafe.adriel.voyager.navigator.Navigator,
    onClearSelection: () -> Unit,
    isBulkRatingActionInProgress: Boolean,
    onChange: () -> Unit,
    onClear: () -> Unit,
    onMarkNotInterested: () -> Unit,
    onMerge: () -> Unit,
    onManageGroup: (String) -> Unit,
    onViewLinkedVersions: (String) -> Unit,
    onSelectAllInGroup: (String) -> Unit,
    onRemoveFromGroup: () -> Unit,
    onUngroup: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedItem = selectedItems.singleOrNull()
    val actions = ratedSelectionActions(selectedItems, selectedCount, selectedGroupId, isBulkRatingActionInProgress)
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = stringResource(KMR.strings.rated_manga_item_menu),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { action ->
                val label = when (action.kind) {
                    RatedSelectionActionKind.ChangeRating -> KMR.strings.rated_manga_action_change_rating
                    RatedSelectionActionKind.ClearRating -> KMR.strings.rated_manga_action_clear_rating
                    RatedSelectionActionKind.MarkNotInterested -> KMR.strings.rated_manga_action_mark_not_interested
                    RatedSelectionActionKind.MergeGroups -> KMR.strings.rated_manga_action_merge_selected_into_group
                    RatedSelectionActionKind.ManageGroup -> KMR.strings.rated_manga_action_manage_group
                    RatedSelectionActionKind.ViewLinkedVersions -> KMR.strings.rated_manga_action_view_linked_versions
                    RatedSelectionActionKind.SelectAllInGroup -> KMR.strings.rated_manga_action_select_all_in_group
                    RatedSelectionActionKind.RemoveFromGroup -> KMR.strings.rated_manga_action_remove_from_group
                    RatedSelectionActionKind.Ungroup -> KMR.strings.rated_manga_action_ungroup
                    RatedSelectionActionKind.SeeRecommendations -> KMR.strings.rated_manga_action_see_recommendations
                    RatedSelectionActionKind.SeeGroupRecommendations -> KMR.strings.rated_manga_action_see_group_recommendations
                    RatedSelectionActionKind.FindOtherVersions -> KMR.strings.rated_manga_action_find_other_versions
                    RatedSelectionActionKind.FavoriteOtherVersions -> KMR.strings.rated_manga_action_favorite_other_versions
                    RatedSelectionActionKind.TrackLocally -> KMR.strings.track_locally
                }
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    enabled = action.enabled,
                    onClick = {
                        expanded = false
                        when (action.kind) {
                            RatedSelectionActionKind.ChangeRating -> onChange()
                            RatedSelectionActionKind.ClearRating -> onClear()
                            RatedSelectionActionKind.MarkNotInterested -> onMarkNotInterested()
                            RatedSelectionActionKind.MergeGroups -> onMerge()
                            RatedSelectionActionKind.ManageGroup -> selectedGroupId?.let(onManageGroup)
                            RatedSelectionActionKind.ViewLinkedVersions -> selectedGroupId?.let(onViewLinkedVersions)
                            RatedSelectionActionKind.SelectAllInGroup -> selectedGroupId?.let(onSelectAllInGroup)
                            RatedSelectionActionKind.RemoveFromGroup -> onRemoveFromGroup()
                            RatedSelectionActionKind.Ungroup -> selectedGroupId?.let(onUngroup)
                            RatedSelectionActionKind.SeeRecommendations -> selectedItem?.let { navigator.push(RecommendsScreen(RecommendsScreen.Args.SingleSourceManga(it.taste.mangaId, it.taste.source))) }
                            RatedSelectionActionKind.SeeGroupRecommendations -> selectedItem?.let { item -> navigator.push(RecommendsScreen(RecommendsScreen.Args.CrossSourceGroupSeed(item.taste.source, item.taste.url, item.manga?.title ?: item.taste.title))) }
                            RatedSelectionActionKind.FindOtherVersions -> selectedItem?.let {
                                onClearSelection()
                                navigator.push(CrossExtensionMatchScreen.fromMode(it.taste.mangaId, CrossExtensionMatchMode.Rating(rating)))
                            }
                            RatedSelectionActionKind.FavoriteOtherVersions -> selectedItem?.let {
                                onClearSelection()
                                navigator.push(CrossExtensionMatchScreen.fromMode(it.taste.mangaId, CrossExtensionMatchMode.Favorite))
                            }
                            RatedSelectionActionKind.TrackLocally -> {
                                val ids = selectedItems.map { it.taste.mangaId }
                                onClearSelection()
                                navigator.push(exh.recs.links.TrackLocallyBatchScreen(ids))
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun RatedMangaConfirmDialog(
    titleRes: dev.icerock.moko.resources.StringResource,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) {
                Text(stringResource(KMR.strings.rated_manga_confirm_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(KMR.strings.rated_manga_confirm_cancel)) }
        },
    )
}

@Composable
private fun RatedMangaChangeRatingDialog(
    onSelect: (MangaRating) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(KMR.strings.rated_manga_change_rating_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                listOf(
                    MangaRating.LOVE to KMR.strings.rated_manga_rating_love,
                    MangaRating.LIKE to KMR.strings.rated_manga_rating_like,
                    MangaRating.DISLIKE to KMR.strings.rated_manga_rating_dislike,
                ).forEach { (r, labelRes) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = false, role = Role.RadioButton, onClick = { onSelect(r) }),
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = false, onClick = null)
                        Text(stringResource(labelRes))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(KMR.strings.rated_manga_confirm_cancel)) }
        },
    )
}

@Composable
private fun RatedMangaItemMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    item: LovedDisplayItem,
    rating: MangaRating,
    navigator: cafe.adriel.voyager.navigator.Navigator,
    onChangeRating: () -> Unit,
    onClearRating: () -> Unit,
    onMarkNotInterested: () -> Unit,
    onManageGroup: (String) -> Unit,
    onViewLinkedVersions: (String) -> Unit,
    onSelectAllInGroup: (String) -> Unit,
    onRemoveFromGroup: () -> Unit,
    onUngroup: (String) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        // --- Recommendation Actions ---
        DropdownMenuItem(
            text = { Text(stringResource(KMR.strings.rated_manga_action_see_recommendations)) },
            onClick = {
                onDismiss()
                navigator.push(
                    RecommendsScreen(RecommendsScreen.Args.SingleSourceManga(item.taste.mangaId, item.taste.source)),
                )
            },
        )
        if (item.hasConfirmedGroup) {
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.rated_manga_action_see_group_recommendations)) },
                onClick = {
                    onDismiss()
                    navigator.push(
                        RecommendsScreen(
                            RecommendsScreen.Args.CrossSourceGroupSeed(
                                sourceId = item.taste.source,
                                url = item.taste.url,
                                primaryTitle = item.manga?.title ?: item.taste.title,
                            ),
                        ),
                    )
                },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(KMR.strings.rated_manga_action_find_other_versions)) },
            onClick = {
                onDismiss()
                navigator.push(
                    CrossExtensionMatchScreen.fromMode(item.taste.mangaId, CrossExtensionMatchMode.Rating(rating)),
                )
            },
        )
        if (item.hasConfirmedGroup) {
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.rated_manga_action_favorite_other_versions)) },
                onClick = {
                    onDismiss()
                    navigator.push(
                        CrossExtensionMatchScreen.fromMode(item.taste.mangaId, CrossExtensionMatchMode.Favorite),
                    )
                },
            )
        }

        // --- Rating Actions ---
        DropdownMenuItem(
            text = { Text(stringResource(KMR.strings.rated_manga_action_change_rating)) },
            onClick = {
                onDismiss()
                onChangeRating()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(KMR.strings.rated_manga_action_clear_rating)) },
            onClick = {
                onDismiss()
                onClearRating()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(KMR.strings.rated_manga_action_mark_not_interested)) },
            onClick = {
                onDismiss()
                onMarkNotInterested()
            },
        )

        // --- Group Actions ---
        if (item.hasConfirmedGroup && item.confirmedGroupId != null) {
            val groupId = item.confirmedGroupId
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.rated_manga_action_manage_group)) },
                onClick = {
                    onDismiss()
                    onManageGroup(groupId)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.rated_manga_action_view_linked_versions)) },
                onClick = {
                    onDismiss()
                    onViewLinkedVersions(groupId)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.rated_manga_action_select_all_in_group)) },
                onClick = {
                    onDismiss()
                    onSelectAllInGroup(groupId)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.rated_manga_action_remove_from_group)) },
                onClick = {
                    onDismiss()
                    onRemoveFromGroup()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(KMR.strings.rated_manga_action_ungroup)) },
                onClick = {
                    onDismiss()
                    onUngroup(groupId)
                },
            )
        }
    }
}
// KMK <--

@Composable
private fun RatedGroupDuplicatesToggleRow(
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = { onToggle() },
        )
        Text(
            text = stringResource(KMR.strings.loved_manga_group_toggle),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun RatedSortRow(
    current: LoveSortMode,
    onSelect: (LoveSortMode) -> Unit,
) {
    val scrollState = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            LoveSortMode.RECENT to KMR.strings.loved_manga_sort_recent,
            LoveSortMode.OLDEST to KMR.strings.loved_manga_sort_oldest,
            LoveSortMode.TITLE_AZ to KMR.strings.loved_manga_sort_title,
            LoveSortMode.SOURCE to KMR.strings.loved_manga_sort_source,
        ).forEach { (mode, labelRes) ->
            FilterChip(
                selected = current == mode,
                onClick = { onSelect(mode) },
                label = { Text(stringResource(labelRes)) },
            )
        }
    }
}

/**
 * KMK v0.8.25: the cover shown for a rated item. With linked versions, the shown version's cover is tried first and, if it does
 * not load (its source is down, orphaned or gone), the next version's, so one dead source does not leave a blank picture.
 * Loads go through the app's image loader, so a cover that already loaded comes from its cache.
 */
@Composable
private fun rememberRatedCover(item: LovedDisplayItem): RatedCoverSelection {
    val candidates = remember(item.key, item.coverCandidates) {
        item.coverCandidates.map { it.asMangaCover() }.ifEmpty { listOf(item.manga?.asMangaCover() ?: ratedFallbackCover(item)) }
    }
    return remember(candidates) { RatedCoverSelection(candidates) }
}

private fun ratedFallbackCover(item: LovedDisplayItem): MangaCover = MangaCover(
    mangaId = item.taste.mangaId,
    sourceId = item.taste.source,
    isMangaFavorite = false,
    ogUrl = null,
    lastModified = 0L,
)
// KMK <--

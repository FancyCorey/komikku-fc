package exh.recs.links

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.util.system.activeNetworkState
import exh.debug.DebugToggles
import exh.recs.CoverGridCacheWindow
import exh.recs.FeedCacheWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.ui.res.stringResource as androidString

internal fun selectedGroupsForMerge(loaded: List<CatalogueName>, picked: List<String>): List<CatalogueName>? {
    if (picked.size < 2) return null
    val byId = loaded.associateBy { it.groupId }
    return picked.map { byId[it] ?: return null }
}

class LinkGroupManagementScreen(private val focusedGroupId: String? = null) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val model = rememberScreenModel(tag = "link_group_management_${focusedGroupId.orEmpty()}") {
            LinkGroupManagementScreenModel(focusedGroupId = focusedGroupId, catalogueMode = true)
        }
        val state by model.state.collectAsState()
        val pendingEdits by model.pendingEdits.collectAsState()
        val creating = rememberScreenModel(tag = "new_group_draft") { NewGroupDraftModel(model) }
        var createOpen by remember { mutableStateOf(false) }
        var newGroupNotice by rememberSaveable { mutableStateOf<Int?>(null) }
        var newGroupNoticeNames by rememberSaveable { mutableStateOf("") }
        var trackingRecoveryGroup by rememberSaveable { mutableStateOf<String?>(null) }
        var trackingStatusName by rememberSaveable { mutableStateOf<String?>(null) }
        var showGroupTracking by remember { mutableStateOf(false) }
        var startingGroupTracking by remember { mutableStateOf(false) }
        val wideLayout = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840
        // KMK v0.9.0: back from Group library automatically or Groups with the same name, read the groups again
        LaunchedEffect(model) { model.onCatalogueShown() }
        var dialog by remember { mutableStateOf<GroupDialog?>(null) }
        var undoId by rememberSaveable { mutableStateOf<String?>(null) }
        var operationFailed by rememberSaveable { mutableStateOf(false) }
        var undoResult by rememberSaveable { mutableStateOf<GroupUndoNotice?>(null) }
        // KMK v0.8.25: the link is saved but sharing did not finish; this group can be retried
        var sharingIncompleteGroup by rememberSaveable { mutableStateOf<String?>(null) }
        // KMK v0.8.25: "Not the same manga" decisions that stopped an action, and the action to repeat if the user says they are
        var conflict by remember { mutableStateOf<Pair<List<LinkGroupConflict>, () -> Unit>?>(null) }

        var selectedId by rememberSaveable { mutableStateOf(focusedGroupId) }
        var query by rememberSaveable { mutableStateOf("") }
        var searchOpen by rememberSaveable { mutableStateOf(false) }
        // KMK v0.9.0: Manga groups works like the library: a cover grid or a list, status filters, and long-press to select
        val gridPreference = remember { Injekt.get<eu.kanade.domain.source.service.SourcePreferences>().mangaGroupsGridView() }
        val gridView by gridPreference.collectAsState()
        var filter by rememberSaveable { mutableStateOf(GroupListFilter.ALL) }
        val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
        val categoryPreferences = remember(context) {
            TrackedGroupCategoryStore.preferences(context)
        }
        val categoryStore = remember(categoryPreferences) { TrackedGroupCategoryStore(categoryPreferences) }
        var categories by remember(categoryStore) { mutableStateOf(categoryStore.read()) }
        DisposableEffect(categoryPreferences) {
            val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                categories = categoryStore.read()
            }
            categoryPreferences.registerOnSharedPreferenceChangeListener(listener)
            onDispose { categoryPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        var categoryId by rememberSaveable { mutableStateOf<String?>(null) }
        val category = categories.categories.find { it.id == categoryId }
        var sort by rememberSaveable { mutableStateOf(TrackedGroupSort.RELEVANCE) }
        var optionsOpen by rememberSaveable { mutableStateOf(false) }
        var categoryTargets by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
        var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
        var mergingPicked by remember { mutableStateOf(false) }
        // KMK 0.9.6: Select all, and one main source for the selected groups
        var selectingAll by remember { mutableStateOf<CatalogueWindow?>(null) }
        var selectAllFailed by remember { mutableStateOf(false) }
        var changingMain by rememberSaveable { mutableStateOf(false) }
        var mainSourceNotice by rememberSaveable { mutableStateOf<MainSourceNotice?>(null) }
        fun togglePicked(groupId: String) {
            picked = if (groupId in picked) picked - groupId else picked + groupId
        }
        var undoGroup by rememberSaveable { mutableStateOf<String?>(null) }
        var previousPending by rememberSaveable { mutableStateOf<String?>(null) }
        var focusUndo by remember { mutableStateOf(false) }
        val undoFocus = remember { FocusRequester() }
        var undoLabel by rememberSaveable { mutableStateOf(R.string.kmk_manage_undo) }
        var focusGroup by remember { mutableStateOf(false) }
        var focusRow by rememberSaveable { mutableStateOf<String?>(null) }
        var invokingRow by rememberSaveable { mutableStateOf<String?>(null) }
        val masked = exh.util.rememberEvaluationModeEnabled()
        var memberSheetKey by rememberSaveable(selectedId) { mutableStateOf<String?>(null) }
        val hydrateList = dialog == null && memberSheetKey == null && pendingEdits == 0
        val catalogueScroll = rememberLazyListState()
        // Keep the current results while typing. Only start a new catalogue read once typing pauses.
        var settledQuery by remember { mutableStateOf(query.trim()) }
        LaunchedEffect(query) {
            if (query.isNotBlank()) delay(175)
            settledQuery = query.trim()
        }
        val listing = listOf(settledQuery, category?.id, sort.name, filter.name)
        var previousListing by rememberSaveable { mutableStateOf(ArrayList(listing)) }
        LaunchedEffect(listing) {
            if (listing != previousListing) {
                catalogueScroll.scrollToItem(0)
                previousListing = ArrayList(listing)
            }
        }
        val groupFocus = remember { FocusRequester() }
        val snapshot = state as? LinkGroupManagementScreenModel.State.Success
        val catalogue = snapshot?.catalogue
        // KMK v0.9.6: a new list snapshot reads the open group again without dropping it back to Loading
        val selectedRead = selectedId?.let { id -> catalogueRefreshingRead(snapshot, id) { model.detail(id) } }
        val selected = (selectedRead as? CatalogueRead.Loaded)?.value
        val term = settledQuery
        // This window and its filter survive the single-pane switch to group details.
        val showCatalogue = focusedGroupId == null || selectedId == null || androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840
        val needsOrder = term.isNotEmpty() || category != null || sort == TrackedGroupSort.TITLE_DESC
        val orderRead = catalogue?.takeIf { showCatalogue && needsOrder }?.let { directory ->
            val allowed = remember(category, categories) {
                category?.let { selected -> categories.effectiveMembership.filterValues { selected.id in it }.keys }
            }
            when (val entries = catalogueRead(directory, model) { model.searchEntries(directory) }) {
                is CatalogueRead.Loaded -> catalogueRead(entries, Triple(term, sort, allowed)) {
                    withContext(Dispatchers.Default) {
                        TrackedGroupOrder(TrackedGroupSearch(term).order(entries.value, sort, allowed))
                    }
                }
                is CatalogueRead.Failed -> entries
                CatalogueRead.Loading -> CatalogueRead.Loading
            }
        }
        val order = (orderRead as? CatalogueRead.Loaded)?.value
        val window = catalogue?.takeIf { showCatalogue && (!needsOrder || order != null) }?.let {
            rememberCatalogueWindow(model, it, order = order)
        }
        val latestWindow by androidx.compose.runtime.rememberUpdatedState(window)
        LaunchedEffect(selectingAll) {
            val all = selectingAll ?: return@LaunchedEffect
            val complete = all.loadAll()
            // The selection was closed or the list changed while the rest was read.
            if (all === latestWindow && picked.isNotEmpty()) {
                selectAllFailed = !complete
                if (complete) picked = all.groups.filter { filter.accepts(it.preview) }.map { it.groupId }
            }
            selectingAll = null
        }
        val selectedNameRead = catalogue?.let { directory ->
            selectedId?.let { id ->
                val known = window?.groups?.find { it.groupId == id } ?: directory.byId[id]
                if (known != null) {
                    CatalogueRead.Loaded(known)
                } else {
                    catalogueRead(directory, id) {
                        model.window(directory, only = id).groups.singleOrNull()
                    }
                }
            }
        }
        val selectedName = (selectedNameRead as? CatalogueRead.Loaded)?.value
        val trackingManga = selected?.members?.mapNotNull { it.manga }.orEmpty()
        val groupTrackingPlan by androidx.compose.runtime.produceState<NewGroupTrackingPlan?>(null, selectedId, trackingManga, pendingEdits) {
            if (pendingEdits != 0) return@produceState
            value = trackingManga.takeIf { it.isNotEmpty() }?.let {
                try {
                    model.newGroupTrackingPlan(it)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }
        val groupTrackingChoices = trackingManga.filter {
            groupTrackingPlan?.editions?.get(it.newGroupKey())?.let { result -> result.workId == null && !result.excluded } == true
        }
        val canMove = selectedName?.hasDestinations == true
        // KMK v0.9.0: what the Tidy up card offers, counted in the background whenever the groups are read again
        var tidy by remember { mutableStateOf<ManageGroupTidyCounts?>(null) }
        // counting failed: the card still offers both reviews, without numbers
        var tidyUnknown by remember { mutableStateOf(false) }
        if (focusedGroupId == null) {
            LaunchedEffect(catalogue) {
                if (catalogue == null) return@LaunchedEffect
                try {
                    tidy = model.tidyCounts()
                    tidyUnknown = false
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    tidyUnknown = true
                }
            }
        }

        fun back() {
            newGroupNotice = null
            if (focusedGroupId == null && selectedId != null) {
                focusRow = invokingRow ?: selectedId
                invokingRow = null
                selectedId = null
            } else {
                navigator.pop()
            }
        }
        BackHandler(enabled = focusedGroupId == null && selectedId != null, onBack = ::back)
        BackHandler(enabled = picked.isNotEmpty() && selectedId == null) { picked = emptyList() }
        fun handle(result: LinkGroupMutationResult, repeat: () -> Unit) {
            if (result.conflicts.isNotEmpty()) {
                conflict = result.conflicts to repeat
                operationFailed = false
                return
            }
            operationFailed = !result.succeeded
            undoResult = null
            selectAllFailed = false
            if (result.succeeded) mainSourceNotice = null
            if (result.succeeded && result.undoEntryId != null) {
                previousPending = sharingIncompleteGroup
                undoId = result.undoEntryId
                focusUndo = true
            }
            if (result.succeeded && result.sharing == LinkGroupSharing.INCOMPLETE) sharingIncompleteGroup = result.groupId
            if (result.succeeded && result.sharing == LinkGroupSharing.COMPLETE && result.groupId == sharingIncompleteGroup) {
                sharingIncompleteGroup = null
            }
        }

        if (optionsOpen) {
            TrackedGroupsOptions(
                categories.categories,
                category?.id,
                filter,
                sort,
                onCategory = { categoryId = it },
                onFilter = { filter = it },
                onSort = { sort = it },
                onManage = {
                    optionsOpen = false
                    categoryTargets = arrayListOf()
                },
                onDismiss = { optionsOpen = false },
            )
        }
        categoryTargets?.let { targets ->
            TrackedGroupsCategoriesDialog(
                categories,
                targets,
                onChange = { change -> categories = categoryStore.update(change) },
                onDismiss = {
                    categoryTargets = null
                    if (targets.isNotEmpty()) picked = emptyList()
                },
            )
        }

        if (mergingPicked) {
            val loaded = window?.groups
            val pickedGroups = remember(loaded, picked) {
                selectedGroupsForMerge(loaded.orEmpty(), picked)
            }
            if (pickedGroups == null) {
                // A reload can move selected groups to later pages. Never offer a subset on failure.
                if (picked.size >= 2 && window != null && window.hasMore && window.status !is CatalogueRead.Failed) {
                    LaunchedEffect(window) { window.loadAll() }
                } else {
                    mergingPicked = false
                    if (picked.size >= 2) operationFailed = true
                }
            } else {
                MergeSelectedGroupsDialog(
                    groups = pickedGroups,
                    total = (catalogueRead(picked, model) { model.sourceCount(picked) } as? CatalogueRead.Loaded)?.value,
                    onDismiss = { mergingPicked = false },
                    onMerge = { keep, others ->
                        mergingPicked = false
                        undoLabel = R.string.kmk_manage_undo_merge
                        val absorbedIds = others.map { it.groupId }
                        fun merge() {
                            model.mergeGroups(absorbedIds, keep.groupId) { result ->
                                handle(result, ::merge)
                                if (result.succeeded) {
                                    picked = emptyList()
                                    // The list reloads after the merge; return to the group that was kept instead of the top
                                    focusRow = keep.groupId
                                }
                            }
                        }
                        merge()
                    },
                )
            }
        }

        if (changingMain) {
            if (picked.isEmpty()) {
                changingMain = false
            } else {
                ChangeMainSourceDialog(
                    read = catalogueRead(picked, catalogue) { model.mainSourceChoices(picked) },
                    onDismiss = { changingMain = false },
                    onChange = { plan, sourceName ->
                        changingMain = false
                        val firstVisible = catalogueScroll.layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { item ->
                            val id = (item.key as? String)?.removePrefix("grid-")
                            window?.groups?.find { it.groupId == id }?.groupId
                        }
                        model.changeMainSources(plan) { result ->
                            handle(result) {}
                            if (result.succeeded) {
                                undoId = result.undoEntryId
                                undoLabel = R.string.kmk_manage_undo_primary
                                undoGroup = null
                                picked = plan.without
                                mainSourceNotice = MainSourceNotice(plan.changes.size, plan.without.size, plan.source, sourceName)
                                // The list reloads after the change; stay where the user was
                                focusRow = firstVisible
                            }
                        }
                    },
                )
            }
        }

        Scaffold(topBar = { scroll ->
            if (createOpen && !wideLayout) return@Scaffold
            @Composable
            fun ListActions() {
                val active = category != null || filter != GroupListFilter.ALL || sort != TrackedGroupSort.RELEVANCE
                IconButton(
                    onClick = { optionsOpen = true },
                    modifier = Modifier.semantics { this.selected = active },
                ) {
                    Icon(
                        Icons.Outlined.FilterList,
                        contentDescription = androidString(R.string.kmk_groups_options),
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { gridPreference.set(!gridView) }) {
                    Icon(
                        if (gridView) {
                            androidx.compose.material.icons.Icons.AutoMirrored.Outlined.ViewList
                        } else {
                            androidx.compose.material.icons.Icons.Outlined.GridView
                        },
                        contentDescription = stringResource(
                            if (gridView) KMR.strings.manga_groups_view_list else KMR.strings.manga_groups_view_grid,
                        ),
                    )
                }
            }
            // KMK 0.9.6: the list searches from the toolbar, as the library does, instead of a box of its own
            // (with the new-group form open beside the list, the list keeps its own field instead)
            if (focusedGroupId == null && selectedId == null && !createOpen && catalogue != null && picked.isEmpty()) {
                eu.kanade.presentation.components.SearchToolbar(
                    titleContent = {
                        eu.kanade.presentation.components.AppBarTitle(
                            if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) {
                                stringResource(KMR.strings.group_picker_results)
                            } else {
                                androidString(R.string.kmk_manage_catalogue)
                            },
                        )
                    },
                    searchQuery = query.takeIf { searchOpen || it.isNotEmpty() },
                    onChangeSearchQuery = {
                        searchOpen = it != null
                        query = it.orEmpty()
                        picked = emptyList()
                        focusRow = null
                    },
                    navigateUp = ::back,
                    placeholderText = androidString(R.string.kmk_groups_search),
                    actions = { ListActions() },
                    scrollBehavior = scroll,
                )
                return@Scaffold
            }
            AppBar(
                title = when {
                    selectedId != null -> stringResource(KMR.strings.rated_manga_action_manage_group)
                    androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f -> stringResource(KMR.strings.group_picker_results)
                    else -> androidString(R.string.kmk_manage_catalogue)
                },
                navigateUp = ::back,
                actionModeCounter = if (selectedId == null) picked.size else 0,
                onCancelActionMode = { picked = emptyList() },
                actionModeActions = {
                    GroupSelectionActions(
                        canSelectAll = window != null && selectingAll == null,
                        canMerge = picked.size >= 2,
                        canChangeMain = pendingEdits == 0,
                        onSelectAll = {
                            selectAllFailed = false
                            selectingAll = window
                        },
                        onCategories = { categoryTargets = ArrayList(picked) },
                        onMerge = { mergingPicked = true },
                        onChangeMain = { changingMain = true },
                    )
                },
                actions = {
                    if (focusedGroupId == null && selectedId == null && catalogue != null) ListActions()
                    selected?.takeIf { selectedName != null }?.let { group ->
                        OverflowMenu(stringResource(KMR.strings.link_group_management_group_actions)) { close ->
                            DropdownMenuItem(
                                text = { Text(androidString(R.string.kmk_groups_assign_categories)) },
                                onClick = {
                                    close()
                                    categoryTargets = arrayListOf(group.groupId)
                                },
                            )
                            DropdownMenuItem(enabled = pendingEdits == 0, text = { Text(androidString(R.string.new_group_sync)) }, onClick = {
                                close()
                                fun sync() {
                                    model.syncGroup(group.groupId, preserveLocalTracking = true) { result ->
                                        handle(result, ::sync)
                                        newGroupNotice = if (result.sharing == LinkGroupSharing.COMPLETE) R.string.new_group_synced else R.string.new_group_sync_failed
                                    }
                                }
                                sync()
                            })
                            if (groupTrackingChoices.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text(androidString(R.string.new_group_start_tracking)) },
                                    onClick = {
                                        close()
                                        showGroupTracking = true
                                    },
                                )
                            }
                            if (canMove) {
                                DropdownMenuItem(text = { Text(stringResource(KMR.strings.link_group_management_merge_groups)) }, onClick = {
                                    close()
                                    dialog = GroupDialog.Merge(group)
                                })
                            }
                            DropdownMenuItem(text = { Text(stringResource(KMR.strings.link_group_management_ungroup)) }, onClick = {
                                close()
                                dialog = GroupDialog.ConfirmUngroup(group)
                            })
                        }
                    }
                },
                scrollBehavior = scroll,
            )
        }, floatingActionButton = {
            // KMK v0.9.0: a new group starts from the list, not from a text link above it
            if (!createOpen && focusedGroupId == null && selectedId == null && catalogue != null && picked.isEmpty()) {
                ExtendedFloatingActionButton(
                    text = { Text(stringResource(KMR.strings.link_group_management_create_group)) },
                    icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                    onClick = {
                        creating.open()
                        createOpen = true
                    },
                )
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                val notices: @Composable () -> Unit = {
                    Column(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium)) {
                        val runUndo = {
                            undoId?.takeIf { model.pendingEdits.value == 0 }?.let { id ->
                                val wasRecovery = undoResult == GroupUndoNotice.PENDING
                                model.undo(id) { outcome ->
                                    val notice = outcome.result.toGroupUndoNotice(wasRecovery)
                                    undoId = id.takeIf { notice == GroupUndoNotice.PENDING }
                                    mainSourceNotice = null
                                    if (notice.membershipRestored) sharingIncompleteGroup = previousPending
                                    operationFailed = false
                                    if (notice.membershipRestored) {
                                        selectedId = undoGroup
                                        focusGroup = true
                                    }
                                    undoResult = notice
                                }
                            }
                            Unit
                        }
                        val recovery = undoResult?.takeIf { it.membershipRestored && it != GroupUndoNotice.RESTORED }
                        val undoButton: @Composable (Boolean) -> Unit = { enabled ->
                            TextButton(
                                onClick = runUndo,
                                enabled = enabled,
                                colors = if (mainSourceNotice != null) groupNoticeActionColors() else ButtonDefaults.textButtonColors(),
                                modifier = Modifier.focusRequester(undoFocus),
                            ) {
                                Text(androidString(undoLabel))
                            }
                            LaunchedEffect(undoId, focusUndo, enabled) {
                                if (focusUndo && enabled) {
                                    undoFocus.requestFocus()
                                    focusUndo = false
                                }
                            }
                        }
                        GroupResultNotice(
                            result = mainSourceNotice?.takeIf { recovery == null },
                            enabled = pendingEdits == 0,
                            onDismiss = {
                                mainSourceNotice = null
                                undoId = null
                                focusUndo = false
                            },
                            message = { notice, _ ->
                                Text(mainSourceNoticeText(notice), style = MaterialTheme.typography.bodyMedium)
                            },
                        ) { _, enabled ->
                            if (undoId != null && mainSourceNotice != null && recovery == null) undoButton(enabled)
                        }
                        if (recovery != null) {
                            GroupUndoRecoveryNotice(recovery, onRetry = runUndo, enabled = pendingEdits == 0)
                        } else if (undoId != null && mainSourceNotice == null) {
                            undoButton(pendingEdits == 0)
                        }
                        undoResult?.takeIf { recovery == null }?.let { result ->
                            val message = when (result) {
                                GroupUndoNotice.RESTORED -> KMR.strings.rated_manga_group_undo_restored
                                GroupUndoNotice.CONFLICT -> KMR.strings.rated_manga_group_undo_conflict
                                else -> KMR.strings.rated_manga_group_undo_failed
                            }
                            Text(
                                stringResource(message),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = if (result == GroupUndoNotice.RESTORED) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                        }
                        if (selectAllFailed) {
                            Text(
                                androidString(R.string.main_source_select_failed),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (operationFailed) {
                            Text(
                                stringResource(KMR.strings.link_group_management_operation_failed),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        sharingIncompleteGroup?.let { groupId ->
                            Text(
                                listOfNotNull(
                                    catalogue?.let { directory ->
                                        val name = window?.groups?.find { it.groupId == groupId } ?: directory.byId[groupId] ?: run {
                                            val read = catalogueRead(directory, groupId) { model.window(directory, only = groupId).groups.singleOrNull() }
                                            (read as? CatalogueRead.Loaded)?.value
                                        }
                                        name?.let { managedGroupLabel(catalogueCaption(it)) }
                                    },
                                    stringResource(KMR.strings.link_group_sharing_incomplete),
                                ).joinToString(" · "),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = {
                                model.syncGroup(groupId, preserveLocalTracking = true) { result ->
                                    handle(result) {}
                                    newGroupNotice = if (result.sharing == LinkGroupSharing.COMPLETE) R.string.new_group_synced else R.string.new_group_sync_failed
                                }
                            }, enabled = pendingEdits == 0) { Text(androidString(R.string.new_group_sync)) }
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val twoPane = maxWidth >= 840.dp
                    // KMK v0.9.0: split only once a group is open; until then the list uses the full width (landscape report)
                    val splitView = twoPane && (selectedId != null || createOpen)
                    val availableWidth = maxWidth
                    val catalogueVisible = showCatalogue && (twoPane || (selectedId == null && !createOpen))
                    val s = state
                    var standaloneRequested by remember { mutableStateOf(false) }
                    val standalone = if (category == null && snapshot != null && window != null && !window.hasMore && (standaloneRequested || term.isNotEmpty())) {
                        rememberCatalogueStandalone(snapshot, model)
                    } else {
                        StandaloneTrackedMangaList(emptyList(), StandaloneTrackedMangaLoad.LOADING) {}
                    }
                    val filteredStandalone = remember(standalone, term, filter, category, sort) {
                        if (category != null) {
                            StandaloneTrackedMangaList(emptyList(), StandaloneTrackedMangaLoad.LOADED) {}
                        } else {
                            standalone.filtered(term, filter, sort)
                        }
                    }
                    when (s) {
                        LinkGroupManagementScreenModel.State.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        is LinkGroupManagementScreenModel.State.Error -> Column(Modifier.padding(MaterialTheme.padding.medium)) {
                            Text(stringResource(KMR.strings.link_group_management_error))
                            TextButton(onClick = model::reload) { Text(stringResource(MR.strings.action_retry)) }
                        }
                        is LinkGroupManagementScreenModel.State.Success -> {
                            Row(Modifier.fillMaxSize()) {
                                if (catalogueVisible) {
                                    val matches = remember(window?.groups, filter) {
                                        val groups = window?.groups.orEmpty()
                                        if (filter == GroupListFilter.ALL) groups else groups.filter { filter.accepts(it.preview) }
                                    }
                                    val columns = if (gridView) {
                                        (((if (splitView) 320.dp else availableWidth) - 24.dp) / 112.dp).toInt().coerceIn(2, 8)
                                    } else {
                                        1
                                    }
                                    val anchor = focusRow
                                    val anchorIndex = if (anchor == null) -1 else matches.indexOfFirst { it.groupId == anchor }
                                    val restore = if (anchor != null && anchorIndex == -1 && catalogue != null) {
                                        catalogueRead(catalogue, Triple(anchor, order, filter)) {
                                            (order == null || anchor in order.positions) &&
                                                model.window(catalogue, only = anchor).groups.any { filter.accepts(it.preview) }
                                        }
                                    } else {
                                        null
                                    }
                                    LaunchedEffect(anchor, anchorIndex, restore, window?.after) {
                                        if (anchor == null) return@LaunchedEffect
                                        if (anchorIndex >= 0) {
                                            if (catalogueScroll.layoutInfo.visibleItemsInfo.none { it.key == anchor }) {
                                                catalogueScroll.scrollToItem(anchorIndex / columns + 1)
                                            }
                                            // Grid tiles do not take focus the way list rows do, so the scroll is the whole job
                                            if (gridView) focusRow = null
                                        } else if (restore is CatalogueRead.Loaded) {
                                            if (window != null) {
                                                if (restore.value && window.hasMore) window.next() else focusRow = null
                                            }
                                        }
                                    }
                                    // KMK v0.9.0: the Tidy up card is counted after the list shows. A list still at its top
                                    // scrolls up to reveal it, instead of keeping the first group at the top with the card hidden above.
                                    val showTidy = focusedGroupId == null && filter == GroupListFilter.ALL && category == null && term.isEmpty() &&
                                        picked.isEmpty() && (tidyUnknown || tidy?.isEmpty == false)
                                    LaunchedEffect(showTidy) {
                                        if (showTidy && catalogueScroll.firstVisibleItemIndex == 1 && catalogueScroll.firstVisibleItemScrollOffset == 0) {
                                            catalogueScroll.scrollToItem(0)
                                        }
                                    }
                                    Column(if (splitView) Modifier.width(320.dp) else Modifier.fillMaxWidth()) {
                                        // KMK 0.9.6: with a group open beside the list, the toolbar belongs to the group,
                                        // so the list keeps its own search field there
                                        if (splitView) {
                                            OutlinedTextField(
                                                value = query,
                                                onValueChange = {
                                                    query = it
                                                    picked = emptyList()
                                                    focusRow = null
                                                },
                                                singleLine = true,
                                                label = { Text(androidString(R.string.kmk_groups_search)) },
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                            )
                                        }
                                        if (focusedGroupId == null) {
                                            GroupFilterChips(
                                                filter,
                                                onSelect = {
                                                    filter = it
                                                    picked = emptyList()
                                                    focusRow = null
                                                },
                                                Modifier.padding(vertical = 4.dp),
                                            )
                                        }
                                        category?.let {
                                            Text(it.name, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), maxLines = 1)
                                        }
                                        if (window == null && orderRead != null) CatalogueReadNotice(orderRead)
                                        val gridRows = remember(matches, columns, gridView) { if (gridView) matches.chunked(columns) else emptyList() }
                                        LazyColumn(
                                            state = catalogueScroll,
                                            // room for the New group button over the last row
                                            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 88.dp),
                                            cacheWindow = if (gridView) CoverGridCacheWindow else FeedCacheWindow,
                                        ) {
                                            item(key = "tidy") {
                                                if (showTidy) {
                                                    TidyUpCard(
                                                        tidy.takeUnless { tidyUnknown },
                                                        onMatches = { navigator.push(BulkGroupSuggestionsScreen()) },
                                                        onSameName = { navigator.push(SameNameGroupsScreen()) },
                                                    )
                                                }
                                            }
                                            if (matches.isEmpty() && window?.hasMore == false && filteredStandalone.hasNoMatches) {
                                                item {
                                                    val message = if (term.isEmpty() && category == null && filter == GroupListFilter.ALL) {
                                                        stringResource(KMR.strings.link_group_management_empty)
                                                    } else {
                                                        androidString(R.string.kmk_manage_no_matches)
                                                    }
                                                    Text(message, Modifier.padding(16.dp))
                                                }
                                            }
                                            if (gridView) {
                                                items(gridRows, key = { row -> "grid-" + row.first().groupId }, contentType = { "grid" }) { row ->
                                                    GroupGridRow(
                                                        groups = row,
                                                        columns = columns,
                                                        rowKey = "grid-" + row.first().groupId,
                                                        list = catalogueScroll,
                                                        picked = picked,
                                                        openId = selectedId.takeIf { twoPane },
                                                        masked = masked || DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR.enabled,
                                                        recovery = model.editionRecovery,
                                                        hydrate = hydrateList,
                                                        onOpen = { group ->
                                                            invokingRow = group.groupId
                                                            selectedId = group.groupId
                                                            focusGroup = true
                                                        },
                                                        onToggle = { group -> togglePicked(group.groupId) },
                                                    )
                                                }
                                            } else {
                                                itemsIndexed(matches, key = { _, group -> group.groupId }, contentType = { _, _ -> "group" }) { index, group ->
                                                    val requester = remember { FocusRequester() }
                                                    LaunchedEffect(focusRow) {
                                                        if (focusRow == group.groupId) {
                                                            requester.requestFocus()
                                                            focusRow = null
                                                        }
                                                    }
                                                    val active = twoPane && group.groupId == selectedId
                                                    val selectLabel = stringResource(KMR.strings.manga_groups_select)
                                                    val markerColor = MaterialTheme.colorScheme.primary
                                                    ListItem(
                                                        headlineContent = { Text(managedGroupLabel(catalogueCaption(group))) },
                                                        leadingContent = {
                                                            VisibleEditionThumbnail(
                                                                catalogueScroll,
                                                                group.groupId,
                                                                group.primary,
                                                                group.preview.cover,
                                                                masked || DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR.enabled,
                                                                model.editionRecovery,
                                                                hydrate = hydrateList,
                                                                fallbacks = group.preview.fallbackCovers,
                                                                coverSources = group.preview.coverSources,
                                                            )
                                                        },
                                                        supportingContent = { Text(groupRowSummary(group.preview)) },
                                                        trailingContent = if (picked.isNotEmpty()) {
                                                            { androidx.compose.material3.Checkbox(checked = group.groupId in picked, onCheckedChange = null) }
                                                        } else {
                                                            null
                                                        },
                                                        colors = if (active) {
                                                            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                                                        } else {
                                                            ListItemDefaults.colors()
                                                        },
                                                        modifier = Modifier
                                                            .drawWithContent {
                                                                drawContent()
                                                                if (active) {
                                                                    val width = 4.dp.toPx()
                                                                    val start = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - width
                                                                    drawRect(markerColor, Offset(start, 0f), Size(width, size.height))
                                                                }
                                                            }
                                                            .focusRequester(requester)
                                                            .semantics { this.selected = active || group.groupId in picked }
                                                            .combinedClickable(
                                                                role = if (twoPane) Role.Tab else null,
                                                                onLongClickLabel = selectLabel,
                                                                onLongClick = { togglePicked(group.groupId) },
                                                            ) {
                                                                if (picked.isNotEmpty()) {
                                                                    togglePicked(group.groupId)
                                                                } else {
                                                                    invokingRow = group.groupId
                                                                    selectedId = group.groupId
                                                                    focusGroup = true
                                                                }
                                                            }
                                                            .semantics {
                                                                customActions = listOf(
                                                                    androidx.compose.ui.semantics.CustomAccessibilityAction(selectLabel) {
                                                                        togglePicked(group.groupId)
                                                                        true
                                                                    },
                                                                )
                                                            },
                                                    )
                                                }
                                            }
                                            if (window?.hasMore == true) {
                                                item(key = "catalogue-next") { CatalogueNextPage(window) }
                                            } else if (window != null && category == null && !standaloneRequested) {
                                                item(key = "load-standalone") { LaunchedEffect(Unit) { standaloneRequested = true } }
                                            }
                                            if (window?.hasMore == false && category == null) {
                                                standaloneTrackedMangaItems(filteredStandalone) { navigator.push(TrackedMangaGroupActionsScreen(it)) }
                                            }
                                        }
                                    }
                                    if (splitView) VerticalDivider()
                                }
                                if (createOpen) {
                                    NewGroupFlow(
                                        creating,
                                        model,
                                        onClose = {
                                            creating.discard()
                                            createOpen = false
                                        },
                                        onSaved = { result, status ->
                                            val pickedManga = creating.state.value.reviewed
                                            selectedId = result.groupId
                                            focusRow = result.groupId
                                            focusGroup = true
                                            query = ""
                                            searchOpen = false
                                            filter = GroupListFilter.ALL
                                            categoryId = null
                                            sharingIncompleteGroup = result.groupId.takeIf { result.sharing == LinkGroupSharing.INCOMPLETE }
                                            trackingRecoveryGroup = result.groupId.takeIf { result.trackingIncomplete.isNotEmpty() }
                                            trackingStatusName = status.name
                                            newGroupNotice = when {
                                                result.trackingIncomplete.isNotEmpty() -> R.string.new_group_saved_partial
                                                result.trackingStarted.isNotEmpty() -> R.string.new_group_saved_tracking
                                                result.trackingInherited.size == 1 -> R.string.new_group_saved_inherited_one
                                                result.trackingInherited.isNotEmpty() -> R.string.new_group_saved_inherited
                                                else -> R.string.new_group_saved
                                            }
                                            newGroupNoticeNames = pickedManga
                                                .filter { it.key in result.trackingStarted || it.key in result.trackingInherited }
                                                .joinToString { it.manga.title }
                                            creating.discard()
                                            createOpen = false
                                        },
                                        modifier = Modifier.weight(1f).consumeWindowInsets(padding),
                                    )
                                } else if (selected != null && catalogue != null && selectedName != null) {
                                    val group = selected
                                    val detailState = androidx.compose.runtime.key(group.groupId) { rememberLazyListState() }
                                    LaunchedEffect(detailState, focusGroup) { if (focusGroup) detailState.scrollToItem(0) }
                                    val hideArtwork = masked || DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR.enabled
                                    val orderedMembers = group.members
                                    val editions = remember(orderedMembers) { orderedMembers.map { it.managedEdition() } }
                                    val labels = managedEditionLabels(editions)
                                    // KMK 0.9.6: a source that lists this manga more than once takes one row; the rest open below it
                                    val bySource = remember(group) { group.bySource() }
                                    var openSources by rememberSaveable(group.groupId) { mutableStateOf(listOf<Long>()) }
                                    val rows = remember(bySource, openSources) {
                                        bySource.flatMap { entry ->
                                            val opened = entry.shown.link.source in openSources
                                            buildList<GroupRow> {
                                                add(GroupRow.Entry(entry.shown, repeated = entry.repeats.isNotEmpty()))
                                                if (entry.repeats.isNotEmpty()) add(GroupRow.More(entry.shown, entry.repeats.size, opened))
                                                if (opened) entry.repeats.forEach { add(GroupRow.Entry(it, repeatOf = entry.shown)) }
                                            }
                                        }
                                    }
                                    LazyColumn(state = detailState) {
                                        item(key = "group-header") {
                                            LaunchedEffect(group.groupId, focusGroup) {
                                                if (focusGroup) {
                                                    groupFocus.requestFocus()
                                                    focusGroup = false
                                                }
                                            }
                                            // KMK v0.9.0: the group at a glance: what it is, what its sources share, and the way to read it
                                            val openId = group.primary?.manga?.id?.takeIf { it >= 0 }
                                                ?: orderedMembers.firstNotNullOfOrNull { member -> member.manga?.id?.takeIf { it >= 0 } }
                                            GroupHeader(
                                                title = managedGroupLabel(catalogueCaption(selectedName)),
                                                artwork = {
                                                    VisibleEditionThumbnail(
                                                        list = detailState,
                                                        rowKey = "group-header",
                                                        edition = selectedName.primary,
                                                        savedCover = selectedName.preview.cover,
                                                        masked = hideArtwork,
                                                        recovery = model.editionRecovery,
                                                        hydrate = hydrateList,
                                                        fallbacks = selectedName.preview.fallbackCovers + orderedMembers.mapNotNull { member ->
                                                            member.manga?.takeIf { model.editionRecovery.sourceAvailable(it.source) }?.asMangaCover()
                                                        },
                                                        modifier = Modifier.width(72.dp),
                                                        coverSources = selectedName.preview.coverSources,
                                                    )
                                                },
                                                shared = groupSharedState(selectedName.preview),
                                                sources = bySource.size,
                                                titleModifier = Modifier.focusRequester(groupFocus).focusable().semantics { heading() },
                                                onOpen = openId?.let { id -> { navigator.push(MangaScreen(id)) } },
                                            )
                                            HorizontalDivider()
                                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(androidString(R.string.kmk_manage_versions), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                                                TextButton(onClick = { dialog = GroupDialog.Add(group.groupId) }) {
                                                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                                                    Text(androidString(R.string.kmk_manage_add))
                                                }
                                            }
                                        }
                                        items(rows, key = { it.key }) { row ->
                                            if (row is GroupRow.More) {
                                                val source = row.shown.link.source
                                                RepeatedEntriesRow(
                                                    count = row.count,
                                                    source = if (masked) {
                                                        exh.util.EvaluationModeFormatter.sourceLabel(source)
                                                    } else {
                                                        row.shown.sourceName.ifBlank { stringResource(KMR.strings.linked_version_list_missing) }
                                                    },
                                                    opened = row.opened,
                                                    onToggle = { openSources = if (row.opened) openSources - source else openSources + source },
                                                )
                                                HorizontalDivider()
                                                return@items
                                            }
                                            row as GroupRow.Entry
                                            val member = row.member
                                            val key = row.key
                                            val label = labels.getValue(member.managedEdition().key)
                                            val rowTitle = member.managedEdition().title ?: androidString(R.string.manage_group_unnamed_version)
                                            val sourceLabel = if (masked) {
                                                exh.util.EvaluationModeFormatter.sourceLabel(member.link.source)
                                            } else {
                                                member.sourceName.ifBlank { stringResource(KMR.strings.linked_version_list_missing) }
                                            }
                                            // the label's detail tells entries apart that share a title and source
                                            val detail = label.removePrefix(androidString(R.string.manage_group_label_detail, rowTitle, ""))
                                                .takeIf { it != label && it.isNotBlank() } ?: sourceLabel
                                            val repeat = row.repeatOf?.let { shown ->
                                                val cue = detail.removePrefix(androidString(R.string.manage_group_label_detail, sourceLabel, ""))
                                                    .takeIf { it != sourceLabel }
                                                val chapters = savedChaptersText(member.savedChapters)
                                                if (cue != null && rowTitle.equals(shown.managedEdition().title, ignoreCase = true)) {
                                                    cue to chapters
                                                } else {
                                                    rowTitle to (cue?.let { androidString(R.string.manage_group_label_detail, it, chapters) } ?: chapters)
                                                }
                                            }
                                            ManageVersionRow(
                                                label,
                                                title = repeat?.first ?: rowTitle,
                                                // The row below counts the repeats, so the shown entry needs only its source
                                                sourceLabel = repeat?.second
                                                    ?: if (row.repeated) sourceLabel else detail,
                                                group.primary == member,
                                                canMove,
                                                member = member,
                                                listState = detailState,
                                                recovery = model.editionRecovery,
                                                hydrate = hydrateList,
                                                showActions = memberSheetKey == key,
                                                setShowActions = { memberSheetKey = if (it) key else null },
                                                hideArtwork = hideArtwork,
                                                modifier = if (repeat != null) Modifier.padding(start = 24.dp) else Modifier,
                                                onOpen = { id -> navigator.push(MangaScreen(id, fromSource = true, inspectExactEdition = true)) },
                                                onPrimary = {
                                                    if (model.pendingEdits.value == 0) {
                                                        model.setPrimaryVersion(group.groupId, member.link.source, member.link.url) {
                                                            if (it.undoEntryId != null) {
                                                                undoGroup = group.groupId
                                                                undoLabel = R.string.kmk_manage_undo_primary
                                                            }
                                                            handle(it) {}
                                                        }
                                                    }
                                                },
                                                onMove = { dialog = GroupDialog.Move(member) },
                                                onRemove = { dialog = GroupDialog.ConfirmRemove(member) },
                                            )
                                            HorizontalDivider()
                                        }
                                    }
                                } else if (selectedNameRead != null && selectedNameRead !is CatalogueRead.Loaded) {
                                    CatalogueReadNotice(selectedNameRead)
                                } else if (selectedRead != null && selectedRead !is CatalogueRead.Loaded) {
                                    CatalogueReadNotice(selectedRead)
                                } else if (selectedId != null) {
                                    Text(androidString(R.string.kmk_manage_gone), Modifier.padding(16.dp))
                                }
                            }
                        }
                    }
                }
                if (!createOpen) {
                    notices()
                    if (selectedId != null) {
                        newGroupNotice?.let { notice ->
                            val message = if (notice == R.string.new_group_saved_tracking || notice == R.string.new_group_started ||
                                notice == R.string.new_group_saved_inherited || notice == R.string.new_group_saved_inherited_one
                            ) {
                                androidString(notice, newGroupNoticeNames)
                            } else {
                                androidString(notice)
                            }
                            Row(Modifier.fillMaxWidth().padding(MaterialTheme.padding.medium), verticalAlignment = Alignment.CenterVertically) {
                                Text(message, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                                if (trackingRecoveryGroup == selectedId && groupTrackingChoices.isNotEmpty()) {
                                    TextButton(onClick = { showGroupTracking = true }) { Text(androidString(R.string.new_group_start_tracking)) }
                                } else {
                                    TextButton(onClick = { newGroupNotice = null }) { Text(androidString(R.string.new_group_dismiss)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (showGroupTracking && selectedId != null && groupTrackingChoices.isNotEmpty()) {
            val groupId = requireNotNull(selectedId)
            var status by remember(groupId) {
                mutableStateOf(
                    tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.entries.firstOrNull {
                        groupId == trackingRecoveryGroup && it.name == trackingStatusName
                    } ?: tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.READING,
                )
            }
            AlertDialog(
                onDismissRequest = { if (!startingGroupTracking) showGroupTracking = false },
                title = { Text(androidString(R.string.new_group_start_tracking)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        groupTrackingChoices.forEach { Text(it.title) }
                        NewGroupStatusChoice(status, pendingEdits == 0) { status = it }
                    }
                },
                confirmButton = {
                    TextButton(enabled = pendingEdits == 0, onClick = {
                        startingGroupTracking = true
                        model.startTrackingForGroup(groupId, groupTrackingChoices, status) { result ->
                            startingGroupTracking = false
                            showGroupTracking = false
                            trackingRecoveryGroup = groupId.takeIf { result.trackingIncomplete.isNotEmpty() || !result.succeeded }
                            trackingStatusName = status.name
                            newGroupNotice = if (trackingRecoveryGroup != null) R.string.new_group_saved_partial else R.string.new_group_started
                            newGroupNoticeNames = groupTrackingChoices.filter { it.newGroupKey() in result.trackingStarted }.joinToString { it.title }
                        }
                    }) {
                        Text(androidString(if (startingGroupTracking) R.string.new_group_starting_tracking else R.string.new_group_start_tracking))
                    }
                },
                dismissButton = {
                    TextButton(enabled = !startingGroupTracking, onClick = { showGroupTracking = false }) { Text(stringResource(MR.strings.action_cancel)) }
                },
            )
        }
        if (pendingEdits > 0 && !createOpen) {
            AlertDialog(
                onDismissRequest = {},
                properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
                title = { Text(stringResource(MR.strings.loading)) },
                text = { CircularProgressIndicator() },
                confirmButton = {},
            )
        } else {
            dialog?.takeIf { snapshot != null && catalogue != null && (it is GroupDialog.Create || (selected != null && selectedName != null)) }?.let { active ->
                // KMK v0.9.0: search other sources from a source of this group that is on the device
                val searchFromId = (active as? GroupDialog.Add)?.let {
                    selected?.primary?.manga?.id?.takeIf { id -> id >= 0 }
                        ?: selected?.members?.firstNotNullOfOrNull { member -> member.manga?.id?.takeIf { id -> id >= 0 } }
                }
                ManageGroupDialog(
                    active, model, requireNotNull(snapshot), requireNotNull(catalogue), selected, selectedName, onDismiss = { dialog = null },
                    onSearchOtherSources = searchFromId?.let { id ->
                        {
                            dialog = null
                            navigator.push(exh.recs.matching.CrossExtensionMatchScreen.fromMode(id, exh.recs.matching.CrossExtensionMatchMode.Group))
                        }
                    },
                    onResult = { result, repeat ->
                        if (result.undoEntryId != null) {
                            undoGroup = selectedId
                            undoLabel = when (active) {
                                is GroupDialog.Create -> R.string.kmk_manage_undo_create
                                is GroupDialog.Add -> R.string.kmk_manage_undo_add
                                is GroupDialog.Move -> R.string.kmk_manage_undo_move
                                is GroupDialog.Merge -> R.string.kmk_manage_undo_merge
                                is GroupDialog.ConfirmRemove -> R.string.kmk_manage_undo_remove
                                is GroupDialog.ConfirmUngroup -> R.string.kmk_manage_undo_ungroup
                            }
                        }
                        handle(result, repeat)
                        if (result.succeeded && result.conflicts.isEmpty()) {
                            if (active is GroupDialog.Create || active is GroupDialog.Merge) {
                                result.groupId?.let {
                                    selectedId = it
                                    focusGroup = true
                                }
                            }
                            if (active is GroupDialog.ConfirmUngroup) selectedId = null
                            if (active is GroupDialog.ConfirmRemove && selected?.members?.size == 1) selectedId = null
                            if (active is GroupDialog.Move && selected?.members?.size == 1) selectedId = result.groupId
                        }
                        dialog = null
                    },
                )
            }
        }
        conflict?.let { (pairs, repeat) ->
            ConflictDialog(
                pairs,
                snapshot?.let { catalogueRead(it, pairs) { model.conflictGroups(pairs) } } ?: CatalogueRead.Loading,
                onSameManga = {
                    conflict = null
                    model.confirmSameManga(pairs, repeat)
                },
                onKeepApart = { conflict = null },
            )
        }
    }

    @Composable
    private fun ConflictDialog(conflicts: List<LinkGroupConflict>, groups: CatalogueRead<ManagedConflictContext>, onSameManga: () -> Unit, onKeepApart: () -> Unit) {
        AlertDialog(
            onDismissRequest = onKeepApart,
            title = { Text(stringResource(KMR.strings.link_group_conflict_title)) },
            text = {
                Column {
                    Text(stringResource(KMR.strings.link_group_conflict_message))
                    if (groups !is CatalogueRead.Loaded) {
                        CatalogueReadNotice(groups)
                        return@Column
                    }
                    LazyColumn(Modifier.heightIn(max = 240.dp).padding(top = MaterialTheme.padding.small)) {
                        items(conflicts) { item ->
                            Text(
                                managedGroupConflictDescription(item, conflicts, groups.value.groups, groups.value.sourceNames),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = MaterialTheme.padding.extraSmall),
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onSameManga, enabled = groups is CatalogueRead.Loaded) { Text(stringResource(KMR.strings.identity_review_confirm)) } },
            dismissButton = { TextButton(onClick = onKeepApart) { Text(stringResource(KMR.strings.link_group_conflict_keep_apart)) } },
        )
    }

    @Composable
    private fun ManageVersionRow(
        name: String,
        title: String,
        sourceLabel: String,
        primary: Boolean,
        canMove: Boolean,
        member: LinkGroupMember,
        listState: androidx.compose.foundation.lazy.LazyListState,
        recovery: GroupEditionRecovery,
        hydrate: Boolean,
        showActions: Boolean,
        setShowActions: (Boolean) -> Unit,
        hideArtwork: Boolean,
        modifier: Modifier,
        onOpen: (Long) -> Unit,
        onPrimary: () -> Unit,
        onMove: () -> Unit,
        onRemove: () -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val context = androidx.compose.ui.platform.LocalContext.current
        var opening by remember { mutableStateOf(false) }
        var openError by remember { mutableStateOf<Int?>(null) }
        val mangaId = member.manga?.id?.takeIf { it >= 0 }
        val actionsLabel = stringResource(KMR.strings.link_group_management_member_actions, name)
        ListItem(
            leadingContent = {
                VisibleEditionThumbnail(
                    listState,
                    "${member.link.source}|${member.link.url}",
                    member.managedEdition(),
                    member.manga?.asMangaCover(),
                    hideArtwork,
                    recovery,
                    hydrate,
                )
            },
            headlineContent = { Text(title, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
            supportingContent = {
                if (opening) {
                    Text(androidString(R.string.manage_group_opening))
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(sourceLabel, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (primary) MainSourceBadge(Modifier.padding(start = 8.dp))
                    }
                }
            },
            trailingContent = {
                IconButton(enabled = !opening, onClick = {
                    openError = null
                    setShowActions(true)
                }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = actionsLabel)
                }
            },
            modifier = modifier.clickable(
                role = Role.Button,
                enabled = !opening,
                onClickLabel = stringResource(KMR.strings.manage_group_open_manga),
            ) {
                if (mangaId != null) {
                    onOpen(mangaId)
                } else if (!opening) {
                    opening = true
                    scope.launch {
                        try {
                            val id = recovery.recover(member.managedEdition().key, member.link.title, member.manga)?.id
                            if (id != null) {
                                onOpen(id)
                            } else {
                                openError = if (recovery.sourceAvailable(member.link.source)) {
                                    // KMK: Online, the failure may be the site or a stale address, so mention both.
                                    if (context.activeNetworkState().isValidated) {
                                        R.string.manage_group_address_failed
                                    } else {
                                        R.string.manage_group_open_failed
                                    }
                                } else {
                                    R.string.manage_group_source_missing
                                }
                                setShowActions(true)
                            }
                        } finally {
                            opening = false
                        }
                    }
                }
            },
        )
        if (showActions) {
            ModalBottomSheet(
                onDismissRequest = { setShowActions(false) },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                ) {
                    Text(name, style = MaterialTheme.typography.titleLarge)
                    openError?.let { message ->
                        Text(androidString(message), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (!primary) {
                        ListItem(
                            headlineContent = { Text(stringResource(KMR.strings.linked_version_list_set_primary)) },
                            supportingContent = { Text(androidString(R.string.kmk_manage_primary_hint)) },
                            modifier = Modifier.clickable {
                                setShowActions(false)
                                onPrimary()
                            },
                        )
                    }
                    if (canMove) {
                        ListItem(
                            headlineContent = { Text(androidString(R.string.kmk_manage_move)) },
                            modifier = Modifier.clickable {
                                setShowActions(false)
                                onMove()
                            },
                        )
                    }
                    ListItem(
                        headlineContent = { Text(androidString(R.string.kmk_manage_remove), color = MaterialTheme.colorScheme.error) },
                        modifier = Modifier.clickable {
                            setShowActions(false)
                            onRemove()
                        },
                    )
                    TextButton(onClick = { setShowActions(false) }, modifier = Modifier.align(Alignment.End)) { Text(stringResource(KMR.strings.link_group_management_cancel)) }
                }
            }
        }
    }
}

// KMK 0.9.6-fix1
@Composable
private fun GroupSelectionActions(
    canSelectAll: Boolean,
    canMerge: Boolean,
    canChangeMain: Boolean,
    onSelectAll: () -> Unit,
    onCategories: () -> Unit,
    onMerge: () -> Unit,
    onChangeMain: () -> Unit,
) {
    val width = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val compact = width < 360 || (fontScale > 1.3f && width < 600)
    val categories = androidString(R.string.kmk_groups_assign_categories)
    val merge = stringResource(KMR.strings.same_name_groups_bulk_confirm)
    val changeMain = androidString(R.string.main_source_change)
    IconButton(enabled = canSelectAll, onClick = onSelectAll) {
        Icon(Icons.Outlined.SelectAll, contentDescription = stringResource(MR.strings.action_select_all))
    }
    if (width >= 600 && fontScale <= 1.3f) {
        TextButton(enabled = canChangeMain, onClick = onChangeMain) { Text(changeMain) }
    } else {
        IconButton(enabled = canChangeMain, onClick = onChangeMain) {
            Icon(Icons.Outlined.SwapHoriz, contentDescription = changeMain)
        }
    }
    if (width >= 360) {
        IconButton(onClick = onCategories) { Icon(Icons.Outlined.Folder, contentDescription = categories) }
    }
    if (compact) {
        OverflowMenu(stringResource(MR.strings.action_menu_overflow_description)) { close ->
            if (width < 360) {
                DropdownMenuItem(
                    text = { Text(categories) },
                    onClick = {
                        close()
                        onCategories()
                    },
                )
            }
            DropdownMenuItem(
                enabled = canMerge,
                text = { Text(merge) },
                onClick = {
                    close()
                    onMerge()
                },
            )
        }
    } else {
        TextButton(enabled = canMerge, onClick = onMerge) { Text(merge) }
    }
}

@Composable
private fun OverflowMenu(description: String, items: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.MoreVert, contentDescription = description)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items { open = false }
        }
    }
}

// KMK 0.9.6 -->
private sealed interface GroupRow {
    val key: String

    /** @param repeatOf the entry shown for this source, when this one is behind it. */
    data class Entry(
        val member: LinkGroupMember,
        val repeated: Boolean = false,
        val repeatOf: LinkGroupMember? = null,
    ) : GroupRow {
        override val key get() = "${member.link.source}|${member.link.url}"
    }

    data class More(val shown: LinkGroupMember, val count: Int, val opened: Boolean) : GroupRow {
        override val key get() = "more-${shown.link.source}"
    }
}

/** Opens and closes the other entries of a source that the group lists more than once. */
@Composable
private fun RepeatedEntriesRow(count: Int, source: String, opened: Boolean, onToggle: () -> Unit) {
    val state = stringResource(if (opened) MR.strings.manga_info_collapse else MR.strings.manga_info_expand)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = state, onClick = onToggle)
            .heightIn(min = 48.dp)
            .padding(start = 24.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            androidx.compose.ui.res.pluralStringResource(R.plurals.main_source_more, count, count, source),
            Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Icon(
            if (opened) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
private fun savedChaptersText(count: Long): String = if (count == 0L) {
    androidString(R.string.main_source_no_chapters)
} else {
    androidx.compose.ui.res.pluralStringResource(R.plurals.main_source_chapters, count.toInt(), count.toInt())
}
// KMK <--

private val DIALOG_LIST_MAX_HEIGHT = 360.dp

// KMK v0.9.0 -->
/** The source whose title and cover represent the group. */
@Composable
internal fun MainSourceBadge(modifier: Modifier = Modifier) {
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = modifier,
    ) {
        Text(
            stringResource(KMR.strings.group_main_source),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** The top of a group: cover, title, what its sources share, and Open manga. */
@Composable
private fun GroupHeader(
    title: String,
    artwork: @Composable () -> Unit,
    shared: String,
    sources: Int,
    titleModifier: Modifier,
    onOpen: (() -> Unit)?,
) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.Top) {
        artwork()
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(title, titleModifier, style = MaterialTheme.typography.titleLarge)
            if (shared.isNotEmpty()) {
                Text(shared, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                pluralStringResource(KMR.plurals.group_shared_by_sources, sources, sources),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (onOpen != null) {
                androidx.compose.material3.FilledTonalButton(onClick = onOpen, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(KMR.strings.group_open_manga))
                }
            }
        }
    }
}

/** Library manga that match a group, and groups that share a name: shown only when there is something to review. */
@Composable
private fun TidyUpCard(counts: ManageGroupTidyCounts?, onMatches: () -> Unit, onSameName: () -> Unit) {
    androidx.compose.material3.Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            stringResource(KMR.strings.group_tidy_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp).semantics { heading() },
        )
        if (counts == null) {
            TidyRow(Icons.Outlined.Add, stringResource(KMR.strings.bulk_group_open), stringResource(KMR.strings.group_tidy_matches_summary), onMatches)
            TidyRow(Icons.Outlined.ContentCopy, stringResource(KMR.strings.same_name_groups_title), stringResource(KMR.strings.group_tidy_same_name_summary), onSameName)
            androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
            return@Card
        }
        if (counts.libraryMatches > 0) {
            val sure = counts.sureMatches > 0
            TidyRow(
                icon = Icons.Outlined.Add,
                title = if (sure) {
                    pluralStringResource(KMR.plurals.group_tidy_matches, counts.sureMatches, counts.sureMatches)
                } else {
                    pluralStringResource(KMR.plurals.group_tidy_possible, counts.possibleMatches, counts.possibleMatches)
                },
                summary = stringResource(if (sure) KMR.strings.group_tidy_matches_summary else KMR.strings.group_tidy_possible_summary),
                onClick = onMatches,
            )
        }
        if (counts.sameNameSets > 0) {
            TidyRow(
                icon = Icons.Outlined.ContentCopy,
                title = pluralStringResource(KMR.plurals.group_tidy_same_name, counts.sameNameSets, counts.sameNameSets),
                summary = stringResource(KMR.strings.group_tidy_same_name_summary),
                onClick = onSameName,
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun TidyRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, summary: String, onClick: () -> Unit) {
    ListItem(
        leadingContent = { Icon(icon, contentDescription = null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = { Text(stringResource(KMR.strings.group_tidy_review), color = MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}
// KMK <--

/** KMK v0.8.25: one destination group per row, with its cover and name; the chosen one is marked and announced as selected. */
@Composable
internal fun LinkGroupDestinationList(
    destinations: List<LinkGroup>,
    chosen: String?,
    editionLabel: ((LinkGroupMember) -> String)? = null,
    onChoose: (String) -> Unit,
) {
    LazyColumn(Modifier.heightIn(max = DIALOG_LIST_MAX_HEIGHT)) {
        items(destinations, key = { it.groupId }) { group ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .selectable(selected = group.groupId == chosen, role = Role.RadioButton) { onChoose(group.groupId) }
                    .padding(vertical = MaterialTheme.padding.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = group.groupId == chosen, onClick = null)
                group.primary?.manga?.let { manga ->
                    MangaCover.Book(data = manga.asMangaCover(), modifier = Modifier.padding(start = MaterialTheme.padding.small).width(32.dp).height(46.dp))
                }
                Column(Modifier.weight(1f).padding(start = MaterialTheme.padding.small)) {
                    Text(group.primaryTitle)
                    group.primary?.let { editionLabel?.invoke(it) }?.let { label ->
                        Text(label, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        pluralStringResource(KMR.plurals.link_group_management_source_count, group.links.size, group.links.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

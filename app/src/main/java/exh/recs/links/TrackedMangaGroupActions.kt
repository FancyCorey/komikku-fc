package exh.recs.links

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.track.model.LocalTrackingActionPolicy
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import exh.util.rememberEvaluationModeEnabled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.ui.res.stringResource as androidStringResource

internal data class StandaloneTrackedManga(
    val id: Long,
    val title: String,
    val edition: ManagedEdition,
    val status: LocalTrackedWorkStatus,
    val rating: Int? = null,
)

internal enum class StandaloneTrackedMangaLoad { LOADING, LOADED, FAILED }

internal data class StandaloneTrackedMangaList(
    val entries: List<StandaloneTrackedManga>,
    val load: StandaloneTrackedMangaLoad,
    val retry: () -> Unit,
) {
    fun filtered(
        query: String,
        filter: GroupListFilter,
        sort: TrackedGroupSort = TrackedGroupSort.RELEVANCE,
    ): StandaloneTrackedMangaList {
        val matches = entries.filter { filter.accepts(it.status, it.rating) }
        if (query.isBlank() && sort == TrackedGroupSort.RELEVANCE) return copy(entries = matches)
        val byId = matches.associateBy { it.id.toString() }
        val ordered = TrackedGroupSearch(query).order(
            matches.map { TrackedGroupSearchEntry(it.id.toString(), it.title, listOfNotNull(it.edition.title)) },
            sort,
            allowed = null,
        )
        return copy(entries = ordered.mapNotNull(byId::get))
    }

    val hasNoMatches: Boolean get() = load == StandaloneTrackedMangaLoad.LOADED && entries.isEmpty()
}

@Composable
internal fun rememberCatalogueStandalone(state: LinkGroupManagementScreenModel.State.Success, model: LinkGroupManagementScreenModel): StandaloneTrackedMangaList {
    var lastLoaded by remember { mutableStateOf(emptyList<StandaloneTrackedManga>()) }
    var visible by remember(state) { mutableStateOf(emptyList<StandaloneTrackedManga>()) }
    val result = catalogueRead(state, model) {
        if (lastLoaded.isNotEmpty()) {
            val grouped = model.groupedIds(lastLoaded.map { it.id })
            visible = lastLoaded.filterNot { it.id in grouped }
        }
        model.standalone().also {
            lastLoaded = it
            visible = it
        }
    }
    return when (result) {
        is CatalogueRead.Loaded -> StandaloneTrackedMangaList(result.value, StandaloneTrackedMangaLoad.LOADED) {}
        is CatalogueRead.Failed -> StandaloneTrackedMangaList(visible, StandaloneTrackedMangaLoad.FAILED, result.retry)
        CatalogueRead.Loading -> StandaloneTrackedMangaList(visible, StandaloneTrackedMangaLoad.LOADING) {}
    }
}

internal fun LazyListScope.standaloneTrackedMangaItems(
    standalone: StandaloneTrackedMangaList,
    onOpen: (Long) -> Unit,
) {
    if (standalone.hasNoMatches) return
    item(key = "standalone-tracked-manga-heading") {
        Text(
            androidStringResource(R.string.tracking_manga_groups_tracked),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
    }
    if (standalone.load != StandaloneTrackedMangaLoad.LOADED) {
        item(key = "standalone-tracked-manga-load") {
            Column(Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                if (standalone.load == StandaloneTrackedMangaLoad.FAILED) {
                    Text(androidStringResource(R.string.tracking_manga_groups_read_failed))
                    TextButton(onClick = standalone.retry) { Text(stringResource(MR.strings.action_retry)) }
                } else {
                    Text(androidStringResource(R.string.tracking_manga_groups_loading))
                }
            }
        }
    }
    items(standalone.entries, key = { "standalone-tracked-manga-${it.id}" }) { entry ->
        val edition = entry.edition
        val label = managedEditionLabels(listOf(edition)).getValue(edition.key)
        val masked = rememberEvaluationModeEnabled()
        val manga by produceState<Manga?>(null, entry.id, masked) {
            value = if (masked) null else Injekt.get<GetManga>().await(entry.id)
        }
        ListItem(
            leadingContent = { ManageGroupThumbnail(masked = masked) { manga?.asMangaCover() } },
            headlineContent = { Text(label) },
            supportingContent = { Text(stringResource(LocalTrackingActionPolicy.statusLabel(entry.status))) },
            modifier = Modifier.clickable(role = Role.Button) { onOpen(entry.id) },
        )
    }
}

/** Resolve membership only when the reader opens Manga group. A matching title alone is insufficient. */
@Composable
internal fun rememberOpenTrackedMangaGroup(mangaId: Long, navigator: Navigator): () -> Unit {
    val scope = rememberCoroutineScope()
    val caller = remember(navigator, mangaId) { navigator.lastItem }
    var opening by remember(navigator, mangaId) { mutableStateOf(false) }
    return {
        if (!opening && navigator.lastItem === caller) {
            opening = true
            scope.launch {
                try {
                    val groupId = try {
                        val manga = Injekt.get<GetManga>().await(mangaId)
                        manga?.let { Injekt.get<GetCrossSourceMangaLinks>().awaitBySourceUrl(it.source, it.url)?.groupId }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN, e) { "Could not resolve the tracked manga's group" }
                        null
                    }
                    if (isActive && navigator.lastItem === caller) {
                        navigator.push(
                            if (groupId != null) LinkGroupManagementScreen(focusedGroupId = groupId) else TrackedMangaGroupActionsScreen(mangaId),
                        )
                    }
                } finally {
                    opening = false
                }
            }
        }
    }
}

/** Group actions for the specific saved edition that opened this screen. */
internal class TrackedMangaGroupActionsScreen(private val mangaId: Long) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val model = rememberScreenModel { LinkGroupManagementScreenModel() }
        val notice = rememberScreenModel { TrackedGroupEditNotice() }
        val state by model.state.collectAsState()
        val pendingEdits by model.pendingEdits.collectAsState()
        var manga by remember { mutableStateOf<Manga?>(null) }
        var mangaLoaded by remember { mutableStateOf(false) }
        LaunchedEffect(mangaId) {
            manga = Injekt.get<GetManga>().await(mangaId)
            mangaLoaded = true
            // View group can change or remove the membership while this screen is off the stack.
            if (model.state.value is LinkGroupManagementScreenModel.State.Success) model.reload()
        }
        // KMK: New group and View group open other screens; show what they changed on the way back
        val onTop = navigator.lastItem === this
        LaunchedEffect(onTop) {
            if (onTop && mangaLoaded && model.state.value is LinkGroupManagementScreenModel.State.Success) model.reload()
        }

        Scaffold(
            topBar = { scroll ->
                AppBar(
                    title = androidStringResource(R.string.tracking_manga_groups_details),
                    navigateUp = { if (model.pendingEdits.value == 0 && !notice.retryingSharing) navigator.pop() },
                    scrollBehavior = scroll,
                )
            },
        ) { padding ->
            val item = manga
            when {
                !mangaLoaded || state == LinkGroupManagementScreenModel.State.Loading -> {
                    CircularProgressIndicator(Modifier.padding(padding).padding(16.dp))
                }
                item == null || item.source == LocalSource.ID -> {
                    Text(
                        androidStringResource(R.string.tracking_manga_groups_unavailable),
                        Modifier.padding(padding).padding(16.dp),
                    )
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = padding,
                    ) {
                        item {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(item.title, style = MaterialTheme.typography.headlineSmall)
                                TrackedMangaGroupActions(
                                    manga = item,
                                    state = state,
                                    model = model,
                                    notice = notice,
                                    busy = pendingEdits > 0 || notice.retryingSharing,
                                    onView = { navigator.push(LinkGroupManagementScreen(focusedGroupId = it)) },
                                    // KMK: search the reader's other sources for this title and tick the versions to group
                                    onCreateGroup = {
                                        navigator.push(
                                            exh.recs.matching.CrossExtensionMatchScreen.fromMode(
                                                item.id,
                                                exh.recs.matching.CrossExtensionMatchMode.Group,
                                            ),
                                        )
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

private sealed interface TrackedGroupEdit {
    val label: String

    data class Add(val destination: LinkGroup, override val label: String) : TrackedGroupEdit
}

private enum class TrackedGroupPicker { ADD }

private class TrackedGroupEditNotice : ScreenModel {
    var result by mutableStateOf<LinkGroupMutationResult?>(null)
    var label by mutableStateOf("")
    var undoResult by mutableStateOf<GroupUndoNotice?>(null)
    var retryingSharing by mutableStateOf(false)
}

@Composable
private fun TrackedMangaGroupActions(
    manga: Manga,
    state: LinkGroupManagementScreenModel.State,
    model: LinkGroupManagementScreenModel,
    notice: TrackedGroupEditNotice,
    busy: Boolean,
    onView: (String) -> Unit,
    onCreateGroup: () -> Unit,
) {
    var picker by remember { mutableStateOf<TrackedGroupPicker?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var edit by remember { mutableStateOf<TrackedGroupEdit?>(null) }
    var conflicts by remember { mutableStateOf<List<LinkGroupConflict>>(emptyList()) }
    var failure by rememberSaveable { mutableStateOf(false) }

    fun submit(action: TrackedGroupEdit) {
        if (model.pendingEdits.value > 0) return
        failure = false
        val onResult: (LinkGroupMutationResult) -> Unit = { saved ->
            conflicts = saved.conflicts
            if (saved.conflicts.isNotEmpty()) {
                edit = action
            } else {
                edit = null
                picker = null
                failure = !saved.succeeded
                if (saved.succeeded) {
                    notice.result = saved
                    notice.label = action.label
                    notice.undoResult = null
                }
            }
        }
        when (action) {
            is TrackedGroupEdit.Add -> model.placeManualMember(manga, null, action.destination, onResult)
        }
    }

    Text(androidStringResource(R.string.tracking_manga_groups_heading), style = MaterialTheme.typography.titleMedium)

    val saved = notice.result
    if (saved != null) {
        GroupAddedNotice(
            groupLabel = notice.label,
            undoResult = notice.undoResult,
            enabled = !busy,
            onUndo = {
                saved.undoEntryId?.takeIf { model.pendingEdits.value == 0 }?.let { id ->
                    val recovering = notice.undoResult == GroupUndoNotice.PENDING
                    model.undo(id) { outcome -> notice.undoResult = outcome.result.toGroupUndoNotice(recovering) }
                }
            },
            setupIncomplete = saved.sharing == LinkGroupSharing.INCOMPLETE && !saved.stale,
            membershipChanged = saved.stale,
            onRetrySetup = {
                if (model.pendingEdits.value == 0) {
                    val onRetry: (LinkGroupMutationResult) -> Unit = { retried ->
                        notice.result = saved.copy(sharing = retried.sharing, stale = retried.stale)
                    }
                    val memberSetup = saved.memberSetup
                    if (memberSetup != null) {
                        model.retryMemberSetup(memberSetup, onRetry)
                    } else {
                        saved.groupId?.takeUnless { notice.retryingSharing }?.let { id ->
                            notice.retryingSharing = true
                            model.syncGroup(id) { retried ->
                                notice.retryingSharing = false
                                onRetry(retried)
                            }
                        }
                    }
                }
            },
        )
    }
    if (failure) {
        Text(
            stringResource(KMR.strings.link_group_management_operation_failed),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    val loaded = state as? LinkGroupManagementScreenModel.State.Success
    val groups = loaded?.allGroups.orEmpty()
    val sourceNames = loaded?.sourceNames.orEmpty()
    if (loaded == null) {
        if (state is LinkGroupManagementScreenModel.State.Error) {
            Text(stringResource(KMR.strings.link_group_management_error))
            TextButton(onClick = model::reload) { Text(stringResource(MR.strings.action_retry)) }
        }
    } else {
        val group = groups.firstOrNull { owner -> owner.links.any { it.source == manga.source && it.url == manga.url } }
        if (group == null) {
            if (groups.isNotEmpty()) {
                TextButton(
                    onClick = {
                        query = ""
                        picker = TrackedGroupPicker.ADD
                    },
                    enabled = !busy,
                ) {
                    Text(androidStringResource(R.string.tracking_manga_groups_add_existing))
                }
            }
            TextButton(
                onClick = onCreateGroup,
                enabled = !busy,
            ) {
                Text(stringResource(KMR.strings.link_group_management_create_group))
            }
        } else {
            TextButton(onClick = { onView(group.groupId) }, enabled = !busy) {
                Text(androidStringResource(R.string.tracking_manga_groups_view))
            }
        }
    }

    // Use the same edition numbers in the confirmation, including the tracked subject.
    val editionLabels = if (edit != null) {
        val candidates = loaded?.addCandidates.orEmpty()
        val editions = remember(manga, candidates, sourceNames) {
            val sourceName = (sourceNames[manga.source] ?: model.fallbackSourceName(manga.source)).orEmpty()
            val subject = LinkGroupCandidate(manga, sourceName).managedEdition()
            buildList {
                add(subject)
                for (candidate in candidates) {
                    if (candidate.manga.source == LocalSource.ID) continue
                    val edition = candidate.managedEdition()
                    val sameTitle = edition.title?.trim().equals(subject.title?.trim(), ignoreCase = true)
                    if (edition.key != subject.key && sameTitle) {
                        add(edition)
                    }
                }
            }
        }
        managedEditionLabels(editions)
    } else {
        emptyMap()
    }

    BackHandler(enabled = busy) {}
    when {
        busy -> AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text(stringResource(MR.strings.loading)) },
            text = { CircularProgressIndicator() },
            confirmButton = {},
        )
        conflicts.isNotEmpty() -> {
            val action = edit
            val selectedConflicts = conflicts
            val conflictSourceNames = remember(selectedConflicts, sourceNames) {
                val ids = selectedConflicts.flatMap { listOf(it.pair.left.source, it.pair.right.source) }.distinct()
                sourceNames.withCachedSourceNames(ids, model::fallbackSourceName)
            }
            AlertDialog(
                onDismissRequest = { conflicts = emptyList() },
                title = { Text(stringResource(KMR.strings.link_group_conflict_title)) },
                text = {
                    LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            action?.let { Text(it.label, style = MaterialTheme.typography.titleSmall) }
                            Text(stringResource(KMR.strings.link_group_conflict_message))
                        }
                        items(selectedConflicts) {
                            Text(managedGroupConflictDescription(it, selectedConflicts, groups, conflictSourceNames))
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        conflicts = emptyList()
                        edit = null
                        picker = null
                    }) { Text(stringResource(KMR.strings.link_group_conflict_keep_apart)) }
                },
                confirmButton = {
                    Button(onClick = {
                        conflicts = emptyList()
                        edit = null
                        picker = null
                        if (action != null) model.confirmSameManga(selectedConflicts) { submit(action) }
                    }) { Text(stringResource(KMR.strings.identity_review_confirm)) }
                },
            )
        }
        edit != null -> {
            val action = edit ?: return
            AlertDialog(
                onDismissRequest = { edit = null },
                title = {
                    Text(androidStringResource(R.string.tracking_manga_groups_confirm_add))
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            androidStringResource(
                                R.string.tracking_manga_groups_add_description,
                                editionLabels.getValue(CrossSourceRecordKey(manga.source, manga.url)),
                                action.label,
                            ),
                        )
                        Text(androidStringResource(R.string.tracking_manga_groups_share))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { edit = null }) {
                        Text(androidStringResource(R.string.tracking_manga_groups_back))
                    }
                },
                confirmButton = {
                    Button(onClick = { submit(action) }) {
                        Text(androidStringResource(R.string.tracking_manga_groups_add_version))
                    }
                },
            )
        }
        picker == TrackedGroupPicker.ADD -> {
            val choices = groups.map { group -> group to managedGroupLabel(group, groups) }
            TrackedGroupChoiceDialog(
                title = androidStringResource(R.string.tracking_manga_groups_add_existing),
                choices = choices,
                query = query,
                onQueryChange = { query = it },
                onDismiss = { picker = null },
                onChoose = { group, label -> edit = TrackedGroupEdit.Add(group, label) },
                subtitle = { group -> managedGroupSubtitle(group) },
                confirmationLabel = { group -> managedGroupReference(group, groups) },
            )
        }
        else -> Unit
    }
}

@Composable
private fun TrackedGroupChoiceDialog(
    title: String,
    choices: List<Pair<LinkGroup, String>>,
    query: String,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onChoose: (LinkGroup, String) -> Unit,
    subtitle: @Composable (LinkGroup) -> String,
    confirmationLabel: @Composable (LinkGroup) -> String,
) {
    val masked = rememberEvaluationModeEnabled()
    val visible = choices.filter { (_, label) -> label.contains(query.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (choices.isNotEmpty()) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        label = { Text(stringResource(MR.strings.action_search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (visible.isEmpty()) {
                    Text(
                        androidStringResource(
                            if (choices.isEmpty()) R.string.tracking_manga_groups_no_choices else R.string.tracking_manga_groups_no_matches,
                        ),
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(visible) { (choice, label) ->
                            val reference = confirmationLabel(choice)
                            TextButton(onClick = { onChoose(choice, reference) }, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ManageGroupThumbnail(masked = masked) {
                                        (choice.primary?.manga ?: choice.members.firstNotNullOfOrNull { it.manga })?.asMangaCover()
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(label)
                                        Text(
                                            subtitle(choice),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_cancel)) } },
    )
}

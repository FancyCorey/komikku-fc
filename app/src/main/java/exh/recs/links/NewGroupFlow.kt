package exh.recs.links

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import eu.kanade.domain.track.model.LocalTrackingActionPolicy
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.R
import exh.debug.DebugToggles
import exh.recs.matching.SameMangaCandidateResult
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import kotlinx.coroutines.CancellationException
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@Composable
internal fun NewGroupFlow(
    draft: NewGroupDraftModel,
    management: LinkGroupManagementScreenModel,
    onClose: () -> Unit,
    onSaved: (LinkGroupMutationResult, LocalTrackedWorkStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by draft.state.collectAsState()
    var showDiscard by remember { mutableStateOf(false) }
    var groupToView by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var startTracking by remember(state.reviewed) { mutableStateOf(false) }
    var status by remember(state.reviewed) { mutableStateOf(LocalTrackedWorkStatus.READING) }
    val libraryList = rememberLazyListState()
    val searchList = rememberLazyListState()
    val matchList = rememberLazyListState()
    val largeText = LocalDensity.current.fontScale >= 1.6f
    val keyboard = LocalSoftwareKeyboardController.current
    fun search() {
        keyboard?.hide()
        if (state.step == NewGroupStep.PICKS) draft.openSearch() else draft.submit()
    }
    val tracking by produceState<NewGroupTrackingPlan?>(null, state.reviewed, state.step, state.reviewStale) {
        value = null
        if (state.step == NewGroupStep.REVIEW) {
            value = try {
                management.newGroupTrackingPlan(state.reviewed.map { it.manga })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }
    fun cancel() {
        if (state.saving) return
        if (state.selection.isNotEmpty() || state.picks.isNotEmpty()) showDiscard = true else onClose()
    }
    fun back() {
        when {
            state.saving -> Unit
            groupToView != null -> groupToView = null
            state.membershipChanges.isNotEmpty() -> draft.editAfterConflict()
            state.step == NewGroupStep.PICKS -> cancel()
            else -> draft.back()
        }
    }
    BackHandler(onBack = ::back)
    val loadedGroup by produceState<Pair<String, LinkGroup?>?>(null, groupToView) {
        value = groupToView?.let { id ->
            val group = try {
                management.detail(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            id to group
        }
    }
    val visibleGroup = loadedGroup?.takeIf { it.first == groupToView }?.second
    // Nothing has been searched yet, so the page itself says what to do and offers the way back.
    val beforeSearch = state.step == NewGroupStep.SEARCH && state.searchCount == null && !state.searching && !state.error
    val title = when {
        groupToView != null -> visibleGroup?.primaryTitle ?: stringResource(R.string.new_group_view_group)
        state.step == NewGroupStep.SEARCH -> stringResource(R.string.new_group_search_sources)
        state.step == NewGroupStep.MATCHES -> stringResource(R.string.new_group_find_versions)
        state.step == NewGroupStep.REVIEW -> stringResource(R.string.new_group_review)
        else -> stringResource(R.string.new_group_title)
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = { scroll ->
            AppBar(
                title = if (largeText) "" else title,
                navigateUp = ::back,
                actions = {
                    if (groupToView == null && state.step != NewGroupStep.REVIEW) {
                        if (largeText) {
                            Box {
                                IconButton(onClick = { menu = true }) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.new_group_more))
                                }
                                androidx.compose.material3.DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                    if (state.step == NewGroupStep.PICKS) {
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text(stringResource(R.string.new_group_search_sources)) },
                                            onClick = {
                                                menu = false
                                                search()
                                            },
                                        )
                                    }
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(stringResource(MR.strings.action_cancel)) },
                                        onClick = {
                                            menu = false
                                            cancel()
                                        },
                                    )
                                }
                            }
                        } else {
                            TextButton(onClick = ::cancel) { Text(stringResource(MR.strings.action_cancel)) }
                        }
                    }
                },
                scrollBehavior = scroll,
            )
        },
        bottomBar = {
            if (groupToView == null && !beforeSearch) {
                val label = when {
                    state.saving -> R.string.new_group_saving
                    state.step == NewGroupStep.REVIEW && startTracking -> R.string.new_group_create_track
                    state.step == NewGroupStep.REVIEW -> R.string.new_group_create
                    state.step == NewGroupStep.SEARCH -> R.string.new_group_back_library
                    state.step == NewGroupStep.PICKS && state.picks.size == 1 -> R.string.new_group_find_versions
                    state.step == NewGroupStep.PICKS && state.picks.isEmpty() -> R.string.new_group_select_title
                    else -> R.string.new_group_review
                }
                val enabled = when (state.step) {
                    NewGroupStep.PICKS -> state.picks.isNotEmpty()
                    NewGroupStep.SEARCH -> true
                    NewGroupStep.MATCHES -> state.selection.size >= 2
                    NewGroupStep.REVIEW -> tracking != null && !state.saving && state.membershipChanges.isEmpty()
                }
                NewGroupFooter(
                    count = state.selection.size,
                    label = stringResource(label),
                    enabled = enabled,
                    largeText = largeText,
                ) {
                    when (state.step) {
                        NewGroupStep.PICKS -> if (state.picks.size == 1) draft.findVersions() else draft.review()
                        NewGroupStep.SEARCH -> draft.back()
                        NewGroupStep.MATCHES -> draft.review()
                        NewGroupStep.REVIEW -> tracking?.let { plan ->
                            draft.save(plan, status.takeIf { startTracking && plan.startable.isNotEmpty() }) { result ->
                                onSaved(result, status)
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (visibleGroup != null && groupToView != null) {
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                if (largeText) item { NewGroupNote(title) }
                item { NewGroupNote(stringResource(R.string.new_group_view_only)) }
                items(visibleGroup.members, key = { "${it.link.source}|${it.link.url}" }) { member ->
                    NewGroupEditionRow(member.manga, member.managedEdition().title.orEmpty(), displayNewGroupSource(member.link.source, member.sourceName))
                }
            }
        } else if (groupToView != null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (loadedGroup?.first == groupToView) {
                    NewGroupNote(stringResource(R.string.kmk_manage_gone))
                } else {
                    CircularProgressIndicator()
                }
            }
        } else {
            val list = when (state.step) {
                NewGroupStep.PICKS -> libraryList
                NewGroupStep.SEARCH -> searchList
                NewGroupStep.MATCHES -> matchList
                NewGroupStep.REVIEW -> rememberLazyListState()
            }
            LazyColumn(Modifier.fillMaxSize().padding(padding), state = list) {
                if (largeText) item { NewGroupNote(title) }
                if (state.step != NewGroupStep.REVIEW) {
                    val query = when (state.step) {
                        NewGroupStep.PICKS -> state.libraryQuery
                        NewGroupStep.SEARCH -> state.searchQuery
                        else -> state.matchQuery
                    }
                    item(key = "query") {
                        Column(
                            Modifier.padding(MaterialTheme.padding.medium),
                            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        ) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = draft::query,
                                label = { Text(stringResource(if (state.step == NewGroupStep.PICKS) R.string.new_group_search_library else R.string.new_group_manga_title)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { search() }),
                            )
                            if (!largeText || state.step != NewGroupStep.PICKS) {
                                OutlinedButton(onClick = ::search) {
                                    Text(
                                        if (state.step == NewGroupStep.PICKS) stringResource(R.string.new_group_search_sources) else stringResource(MR.strings.action_search),
                                    )
                                }
                            }
                        }
                    }
                }
                when (state.step) {
                    NewGroupStep.PICKS -> {
                        if (state.picks.isEmpty() && state.libraryQuery.isBlank()) item { NewGroupNote(stringResource(R.string.new_group_explanation)) }
                        if (state.picks.isNotEmpty()) {
                            item {
                                NewGroupHeader(stringResource(R.string.new_group_picked), stringResource(KMR.strings.action_deselect_all), draft::clearPicks)
                            }
                        }
                        items(state.picks, key = { "picked-${it.key}" }) {
                            PickRow(it, true, null, onPick = { draft.toggle(it) }, viewGroup = { id -> groupToView = id })
                        }
                        val filtered = state.libraryMatches
                        if (state.picks.isEmpty() || filtered.isNotEmpty() || (state.libraryQuery.isNotBlank() && !state.allMatchesPicked)) {
                            item {
                                if (state.canPickAll) {
                                    NewGroupHeader(
                                        if (state.libraryQuery.isBlank()) {
                                            stringResource(R.string.new_group_library)
                                        } else {
                                            pluralStringResource(R.plurals.new_group_matches, filtered.size, filtered.size)
                                        },
                                        stringResource(MR.strings.action_select_all),
                                        draft::pickAll,
                                    )
                                } else {
                                    NewGroupNote(stringResource(R.string.new_group_library))
                                }
                            }
                            if (state.library == null) item { CircularProgressIndicator(Modifier.padding(MaterialTheme.padding.medium)) }
                            if (state.library != null && filtered.isEmpty()) {
                                item {
                                    NewGroupNote(stringResource(if (state.libraryQuery.isBlank()) R.string.new_group_empty_library else R.string.new_group_no_library_matches))
                                }
                            }
                        }
                        items(filtered, key = { it.key.toString() }) {
                            PickRow(it, false, null, onPick = { draft.toggle(it) }, viewGroup = { id -> groupToView = id })
                        }
                    }
                    NewGroupStep.SEARCH, NewGroupStep.MATCHES -> {
                        val matches = state.step == NewGroupStep.MATCHES
                        val rows = if (matches) state.matchRows else state.searchRows
                        val count = if (matches) state.matchCount else state.searchCount
                        if (matches) {
                            state.origin?.let { origin ->
                                item(key = "starting") {
                                    NewGroupNote(stringResource(R.string.new_group_starting))
                                    NewGroupEditionRow(origin.manga, origin.manga.title, displayNewGroupSource(origin.manga.source, origin.sourceName))
                                }
                            }
                        }
                        if (beforeSearch) {
                            item(key = "before_search") {
                                Column(
                                    Modifier.fillMaxWidth().padding(MaterialTheme.padding.large),
                                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(stringResource(R.string.new_group_before_search), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                                    Text(
                                        stringResource(R.string.new_group_before_search_explanation),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                    OutlinedButton(onClick = draft::back) { Text(stringResource(R.string.new_group_back_library)) }
                                }
                            }
                        }
                        if (count != null) {
                            item(key = "progress") {
                                val failed = rows.count { it.result is SameMangaCandidateResult.Error }
                                val finished = rows.count { it.result !is SameMangaCandidateResult.Loading }
                                val text = listOfNotNull(
                                    stringResource(R.string.new_group_search_progress, finished, count),
                                    (count - finished).takeIf { it > 0 }?.let { stringResource(R.string.new_group_searching_count, it) },
                                    failed.takeIf { it > 0 }?.let { stringResource(R.string.new_group_failed_count, it) },
                                ).joinToString(" · ")
                                NewGroupNote(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            }
                        }
                        val picks = if (matches) state.matches else state.picks
                        rows.forEach { row ->
                            val result = row.result
                            val sourceName = row.source.name
                            when (result) {
                                is SameMangaCandidateResult.Success -> {
                                    if (row.retried && result.results.isEmpty()) {
                                        item(key = "source-${row.source.id}") {
                                            NewGroupNote(stringResource(R.string.new_group_source_empty, displayNewGroupSource(row.source.id, sourceName)))
                                        }
                                    }
                                    items(result.results.distinctBy { it.newGroupKey() }, key = { it.newGroupKey().toString() }) { manga ->
                                        val pick = NewGroupPick(manga, sourceName)
                                        PickRow(pick, picks.any { it.key == pick.key }, state.grouped[pick.key], { draft.toggle(pick) }) {
                                            groupToView = it
                                        }
                                    }
                                }
                                SameMangaCandidateResult.Loading -> item(key = "source-${row.source.id}") {
                                    NewGroupNote(stringResource(R.string.new_group_source_retrying, displayNewGroupSource(row.source.id, sourceName)))
                                }
                                is SameMangaCandidateResult.Error -> item(key = "source-${row.source.id}") {
                                    val label = displayNewGroupSource(row.source.id, sourceName)
                                    ListItem(
                                        headlineContent = { Text(stringResource(R.string.new_group_source_failed, label)) },
                                        trailingContent = {
                                            TextButton(enabled = !state.searching, onClick = { draft.retry(row.source.id) }) {
                                                Text(if (state.searching) stringResource(R.string.new_group_retry_when_done) else stringResource(MR.strings.action_retry))
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        if (!state.searching && count != null && rows.none { (it.result as? SameMangaCandidateResult.Success)?.results?.isNotEmpty() == true }) {
                            item(key = "empty") {
                                val anyFailure = rows.any { it.result is SameMangaCandidateResult.Error }
                                val allFailed = anyFailure && rows.all { it.result is SameMangaCandidateResult.Error }
                                NewGroupNote(
                                    stringResource(
                                        when {
                                            count == 0 -> R.string.new_group_no_sources
                                            allFailed -> R.string.new_group_all_failed
                                            anyFailure -> R.string.new_group_partial_empty
                                            matches -> R.string.new_group_no_matches
                                            else -> R.string.new_group_no_results
                                        },
                                    ),
                                )
                                if (anyFailure) TextButton(onClick = { draft.retry() }) { Text(stringResource(R.string.new_group_retry_failed)) }
                            }
                        }
                    }
                    NewGroupStep.REVIEW -> {
                        item { NewGroupNote(stringResource(R.string.new_group_review_explanation)) }
                        items(state.reviewed, key = { it.key.toString() }) { pick ->
                            val scope = tracking?.editions?.get(pick.key)
                            val inherited = tracking?.inherits(pick.key)
                            val detail = when {
                                scope?.status != null -> stringResource(R.string.new_group_keeps_status, stringResource(LocalTrackingActionPolicy.statusLabel(scope.status)))
                                scope?.excluded == true -> stringResource(R.string.new_group_excluded)
                                inherited != null -> stringResource(R.string.new_group_shares_status, stringResource(LocalTrackingActionPolicy.statusLabel(inherited)))
                                startTracking && pick.key in tracking?.startable.orEmpty() -> stringResource(R.string.new_group_starts_status, stringResource(LocalTrackingActionPolicy.statusLabel(status)))
                                else -> stringResource(R.string.new_group_untracked)
                            }
                            NewGroupEditionRow(pick.manga, pick.manga.title, displayNewGroupSource(pick.manga.source, pick.sourceName) + " · " + detail)
                        }
                        item {
                            NewGroupNote(stringResource(R.string.new_group_sharing))
                            if (!tracking?.startable.isNullOrEmpty()) {
                                ListItem(
                                    headlineContent = { Text(stringResource(R.string.new_group_start_option)) },
                                    modifier = Modifier.toggleable(startTracking, enabled = !state.saving, role = Role.Switch) {
                                        startTracking = it
                                    },
                                    trailingContent = { Switch(startTracking, onCheckedChange = null, enabled = !state.saving) },
                                )
                                if (startTracking) NewGroupStatusChoice(status, enabled = !state.saving) { status = it }
                            }
                        }
                    }
                }
                if (state.error || state.reviewStale) {
                    item {
                        NewGroupNote(stringResource(if (state.reviewStale) R.string.new_group_review_changed else R.string.new_group_loading_failed))
                    }
                }
            }
        }
    }
    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text(stringResource(R.string.new_group_leave)) },
            text = { Text(stringResource(R.string.new_group_discard_explanation)) },
            dismissButton = {
                TextButton(onClick = {
                    showDiscard = false
                    onClose()
                }) { Text(stringResource(R.string.new_group_discard)) }
            },
            confirmButton = { TextButton(onClick = { showDiscard = false }) { Text(stringResource(R.string.new_group_keep_editing)) } },
        )
    }
    if (groupToView == null && state.membershipChanges.isNotEmpty()) {
        val originChanged = state.origin?.key?.let { it in state.membershipChanges } == true
        AlertDialog(
            onDismissRequest = draft::editAfterConflict,
            title = { Text(stringResource(if (originChanged) R.string.new_group_choose_starting else R.string.new_group_conflict_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    state.reviewed.filter { it.key in state.membershipChanges }.forEach {
                        val groupId = state.membershipChanges.getValue(it.key)
                        val groupName by produceState<String?>(null, groupId) { value = management.detail(groupId)?.primaryTitle }
                        // The cover tells editions with similar titles apart.
                        Row(
                            modifier = Modifier.padding(vertical = MaterialTheme.padding.extraSmall),
                            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ManageGroupThumbnail(
                                masked = rememberEvaluationModeEnabled() || DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR.enabled,
                                modifier = Modifier.size(width = 40.dp, height = 60.dp),
                            ) { it.manga.asMangaCover() }
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.new_group_edition_grouped, it.manga.title, groupName ?: stringResource(R.string.new_group_another_group)))
                                TextButton(onClick = { groupToView = groupId }) { Text(stringResource(R.string.new_group_view_group)) }
                            }
                        }
                    }
                    Text(stringResource(R.string.new_group_unsaved))
                }
            },
            confirmButton = {
                TextButton(onClick = draft::editAfterConflict) { Text(stringResource(if (originChanged) R.string.new_group_back_picks else R.string.new_group_edit_picks)) }
            },
        )
    }
}

@Composable
private fun NewGroupNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(MaterialTheme.padding.medium),
    )
}

@Composable
private fun NewGroupHeader(text: String, actionLabel: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = MaterialTheme.padding.small), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { NewGroupNote(text) }
        TextButton(onClick = action) { Text(actionLabel) }
    }
}

@Composable
private fun NewGroupFooter(count: Int, label: String, enabled: Boolean, largeText: Boolean, action: () -> Unit) {
    Column {
        HorizontalDivider()
        val text = pluralStringResource(R.plurals.new_group_editions, count, count)
        if (largeText) {
            Column(Modifier.fillMaxWidth().padding(MaterialTheme.padding.medium)) {
                Text(text)
                Button(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(label) }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(MaterialTheme.padding.medium),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text, modifier = Modifier.weight(1f))
                Button(onClick = action, enabled = enabled) { Text(label) }
            }
        }
    }
}

@Composable
private fun PickRow(pick: NewGroupPick, checked: Boolean, groupId: String?, onPick: () -> Unit, viewGroup: (String) -> Unit) {
    val source = displayNewGroupSource(pick.manga.source, pick.sourceName)
    NewGroupEditionRow(
        pick.manga,
        pick.manga.title,
        if (groupId == null) source else source + " · " + stringResource(R.string.new_group_in_group),
        modifier = if (groupId == null) Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = { onPick() }) else Modifier,
        checked = checked.takeIf { groupId == null },
        viewGroup = groupId?.let { { viewGroup(it) } },
    )
}

@Composable
private fun NewGroupEditionRow(
    manga: Manga?,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    checked: Boolean? = null,
    viewGroup: (() -> Unit)? = null,
) {
    ListItem(
        modifier = modifier.fillMaxWidth().heightIn(min = 80.dp),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                if (checked != null) Checkbox(checked, onCheckedChange = null)
                ManageGroupThumbnail(
                    masked = rememberEvaluationModeEnabled() || DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR.enabled,
                    modifier = Modifier.size(width = 48.dp, height = 72.dp),
                ) { manga?.asMangaCover() }
            }
        },
        headlineContent = { Text(title) },
        supportingContent = {
            Column {
                Text(subtitle)
                if (viewGroup != null) TextButton(onClick = viewGroup) { Text(stringResource(R.string.new_group_view_group)) }
            }
        },
    )
}

@Composable
internal fun NewGroupStatusChoice(status: LocalTrackedWorkStatus, enabled: Boolean, onStatus: (LocalTrackedWorkStatus) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled) {
            Text(stringResource(LocalTrackingActionPolicy.statusLabel(status)))
        }
        androidx.compose.material3.DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            for (option in LocalTrackedWorkStatus.entries) {
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(LocalTrackingActionPolicy.statusLabel(option))) },
                    onClick = {
                        expanded = false
                        onStatus(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun displayNewGroupSource(sourceId: Long, sourceName: String): String =
    if (rememberEvaluationModeEnabled()) EvaluationModeFormatter.sourceLabel(sourceId) else sourceName

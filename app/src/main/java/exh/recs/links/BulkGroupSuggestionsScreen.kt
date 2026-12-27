package exh.recs.links

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import exh.recs.links.LibraryGroupSuggestionPlanner.Confidence
import exh.recs.links.LibraryGroupSuggestionPlanner.GroupNames
import exh.recs.links.LibraryGroupSuggestionPlanner.Suggestion
import exh.recs.links.LibraryGroupSuggestionPlanner.Target
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.coroutines.resume

// KMK v0.8.25 -->
/**
 * "Group library automatically": every ungrouped library title next to the group it most likely belongs to, found by name the
 * way Migrate finds a title's equivalent. Exact matches are pre-checked, close ones are left for the user to choose, and
 * nothing is grouped until Group selected. Grouping goes through the same path as the group manager, so each title also
 * receives the group's rating, tracking, chapter progress and tracker entry.
 */
class BulkGroupSuggestionsScreen(
    /** Opened as "Find duplicates" from the Library menu, where the reader may not have any groups yet. */
    private val findDuplicates: Boolean = false,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val model = rememberScreenModel(tag = "bulk_group_suggestions") { LinkGroupManagementScreenModel() }
        val state by model.state.collectAsState()
        val scope = rememberCoroutineScope()
        val accepted = remember { mutableStateMapOf<Long, Boolean>() }
        val chosen = remember { mutableStateMapOf<Long, Target>() }
        var changing by remember { mutableStateOf<Suggestion?>(null) }
        var working by remember { mutableStateOf(false) }
        var saved by remember { mutableIntStateOf(0) }
        var outcome by remember { mutableStateOf<LibraryGroupingOutcome?>(null) }

        Scaffold(topBar = { scroll ->
            AppBar(
                title = stringResource(if (findDuplicates) KMR.strings.find_duplicates_title else KMR.strings.bulk_group_title),
                navigateUp = navigator::pop,
                scrollBehavior = scroll,
            )
        }) { padding ->
            when (val s = state) {
                LinkGroupManagementScreenModel.State.Loading ->
                    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                is LinkGroupManagementScreenModel.State.Error ->
                    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                        Text(stringResource(KMR.strings.link_group_management_error), color = MaterialTheme.colorScheme.error)
                    }
                is LinkGroupManagementScreenModel.State.Success -> {
                    val groupNames = remember(s.allGroups) {
                        s.allGroups.map { group ->
                            GroupNames(
                                groupId = group.groupId,
                                label = group.primaryTitle,
                                names = (
                                    group.links.map { it.title } +
                                        group.members.flatMap { member -> listOfNotNull(member.manga?.title, member.manga?.ogTitle) }
                                    ).toSet(),
                            )
                        }
                    }
                    // Comparing every name takes a while in a large library, so it stays off the main thread
                    // the same list object until its contents change
                    val candidates = remember(s.addCandidates) { s.addCandidates }
                    val planned by produceState<Planned?>(null, candidates, groupNames) {
                        value = withContext(Dispatchers.Default) {
                            Planned(
                                candidates = candidates,
                                suggestions = LibraryGroupSuggestionPlanner.plan(candidates.map { it.manga }, groupNames),
                                sameNameSets = if (findDuplicates) model.sameNameSets(s.allGroups, groupNames) else 0,
                            )
                        }
                    }
                    val current = planned
                    if (current == null) {
                        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        return@Scaffold
                    }
                    val suggestions = current.suggestions
                    // source names follow Hide technical names, like the rest of the group manager
                    val hideNames = exh.util.rememberEvaluationModeEnabled()
                    val sourceNames = remember(s.addCandidates, hideNames) {
                        s.addCandidates.associate {
                            it.manga.id to if (hideNames) exh.util.EvaluationModeFormatter.sourceLabel(it.manga.source) else it.sourceName
                        }
                    }
                    fun targetOf(suggestion: Suggestion): Target? = chosen[suggestion.manga.id] ?: suggestion.target
                    fun isChecked(suggestion: Suggestion): Boolean =
                        targetOf(suggestion) != null && (accepted[suggestion.manga.id] ?: (suggestion.confidence == Confidence.EXACT))

                    val picks = suggestions.filter(::isChecked).map { it.manga to targetOf(it)!! }
                    val joins = picks.filter { it.second is Target.Group }
                        .groupBy({ (it.second as Target.Group).groupId }, { it.first })
                    val newGroups = picks.filter { it.second is Target.NewGroup }
                        .groupBy({ (it.second as Target.NewGroup).clusterKey }, { it.first })
                    val creatable = newGroups.filterValues { it.size >= 2 }
                    val selectedCount = joins.values.sumOf { it.size } + creatable.values.sumOf { it.size }
                    val leftAlone = newGroups.values.any { it.size < 2 }

                    BulkGroupSuggestionsContent(
                        hasSuggestions = suggestions.isNotEmpty(),
                        outcome = outcome,
                        leftAlone = leftAlone,
                        selectedCount = selectedCount,
                        // a list that is still being compared again can hold manga that were just grouped
                        working = working || current.candidates !== candidates,
                        saved = saved.takeIf { working },
                        findDuplicates = findDuplicates,
                        sameNameSets = current.sameNameSets,
                        onSameName = { navigator.push(SameNameGroupsScreen()) },
                        modifier = Modifier.padding(padding),
                        onApply = {
                            working = true
                            outcome = null
                            scope.launch {
                                var batch = LibraryGroupingOutcome()
                                saved = 0
                                model.saveMany {
                                    for ((groupId, list) in joins) {
                                        val result = awaitMutation { cb -> model.addMangaToGroup(groupId, list, cb) }
                                        batch = batch.record(result, list.size)
                                        saved += list.size
                                    }
                                    for (list in creatable.values) {
                                        val result = awaitMutation { cb -> model.createGroup(list, cb) }
                                        batch = batch.record(result, list.size)
                                        saved += list.size
                                    }
                                }
                                accepted.clear()
                                chosen.clear()
                                outcome = batch
                                working = false
                            }
                        },
                    ) {
                        // KMK v0.9.0: sure matches first, then the similar names the reader should check
                        val (sure, similar) = suggestions.partition { it.confidence == Confidence.EXACT }
                        val sameHeading = if (findDuplicates) KMR.strings.find_duplicates_section_same else KMR.strings.bulk_group_section_same
                        for ((heading, part) in listOf(sameHeading to sure, KMR.strings.bulk_group_section_similar to similar)) {
                            if (part.isEmpty()) continue
                            item(key = "heading-${heading.resourceId}") {
                                Text(
                                    stringResource(heading),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small)
                                        .semantics { heading() },
                                )
                            }
                            items(part, key = { it.manga.id }) { suggestion ->
                                SuggestionRow(
                                    suggestion = suggestion,
                                    sourceName = sourceNames[suggestion.manga.id].orEmpty(),
                                    target = targetOf(suggestion),
                                    checked = isChecked(suggestion),
                                    masked = hideNames,
                                    onToggle = { accepted[suggestion.manga.id] = it },
                                    onChange = { changing = suggestion },
                                    onOpen = { navigator.push(MangaScreen(suggestion.manga.id)) },
                                )
                            }
                        }
                    }

                    changing?.takeIf { suggestions.isNotEmpty() }?.let { active ->
                        ChooseGroupDialog(
                            suggestion = active,
                            allGroups = groupNames,
                            onPick = { group ->
                                chosen[active.manga.id] = group
                                accepted[active.manga.id] = true
                                changing = null
                            },
                            onSkip = {
                                accepted[active.manga.id] = false
                                changing = null
                            },
                            onDismiss = { changing = null },
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun SuggestionRow(
        suggestion: Suggestion,
        sourceName: String,
        target: Target?,
        checked: Boolean,
        masked: Boolean,
        onToggle: (Boolean) -> Unit,
        onChange: () -> Unit,
        onOpen: () -> Unit,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, enabled = target != null, role = Role.Checkbox, onValueChange = onToggle)
                .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(checked = checked, onCheckedChange = null, enabled = target != null)
            // KMK v0.9.0: the cover lets the reader confirm the match at a glance
            eu.kanade.presentation.manga.components.MangaCover.Book(
                data = suggestion.manga.takeUnless { masked }?.let { tachiyomi.domain.manga.model.MangaCover(it.id, it.source, it.favorite, it.thumbnailUrl, it.coverLastModified) },
                modifier = Modifier.width(40.dp),
                contentDescription = stringResource(KMR.strings.find_duplicates_open_manga, suggestion.manga.title),
                onClick = onOpen,
            )
            Column(Modifier.weight(1f)) {
                Text(suggestion.manga.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                Text(sourceName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    when (target) {
                        is Target.Group -> stringResource(KMR.strings.bulk_group_row_joins, target.label)
                        is Target.NewGroup -> stringResource(
                            KMR.strings.bulk_group_row_new,
                            target.partnerTitles.take(2).joinToString(", "),
                        )
                        null -> suggestion.alternatives.firstOrNull()
                            ?.let { stringResource(KMR.strings.bulk_group_row_maybe, it.label) }
                            ?: stringResource(KMR.strings.bulk_group_row_choose)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            TextButton(onClick = onChange) { Text(stringResource(KMR.strings.bulk_group_change)) }
        }
    }

    @Composable
    private fun ChooseGroupDialog(
        suggestion: Suggestion,
        allGroups: List<GroupNames>,
        onPick: (Target.Group) -> Unit,
        onSkip: () -> Unit,
        onDismiss: () -> Unit,
    ) {
        var query by remember { mutableStateOf("") }
        val shown = remember(query, allGroups, suggestion) {
            if (query.isBlank()) {
                suggestion.alternatives +
                    listOfNotNull(suggestion.target as? Target.Group).filter { it !in suggestion.alternatives }
            } else {
                val needle = LibraryGroupSuggestionPlanner.normalize(query)
                allGroups.filter { group -> group.names.any { LibraryGroupSuggestionPlanner.normalize(it).contains(needle) } }
                    .map { Target.Group(it.groupId, it.label) }
            }
        }.take(30)
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(KMR.strings.bulk_group_dialog_title)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(KMR.strings.bulk_group_search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    shown.forEach { group ->
                        Text(
                            group.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(group) }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = onSkip) { Text(stringResource(KMR.strings.bulk_group_skip)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(KMR.strings.link_group_management_cancel)) } },
        )
    }

    private suspend fun awaitMutation(start: ((LinkGroupMutationResult) -> Unit) -> Unit): LinkGroupMutationResult =
        suspendCancellableCoroutine { continuation -> start { result -> continuation.resume(result) } }
}

private class Planned(val candidates: List<LinkGroupCandidate>, val suggestions: List<Suggestion>, val sameNameSets: Int)

internal data class LibraryGroupingOutcome(
    val grouped: Int = 0,
    val failed: Boolean = false,
    val sharingIncomplete: Boolean = false,
) {
    fun record(result: LinkGroupMutationResult, count: Int): LibraryGroupingOutcome = copy(
        grouped = grouped + if (result.succeeded) count else 0,
        failed = failed || !result.succeeded,
        sharingIncomplete = sharingIncomplete || result.sharing == LinkGroupSharing.INCOMPLETE,
    )
}

@Composable
internal fun BulkGroupSuggestionsContent(
    hasSuggestions: Boolean,
    outcome: LibraryGroupingOutcome?,
    leftAlone: Boolean,
    selectedCount: Int,
    working: Boolean,
    modifier: Modifier = Modifier,
    /** How many of the selected manga are done while they are being added. */
    saved: Int? = null,
    findDuplicates: Boolean = false,
    sameNameSets: Int = 0,
    onSameName: () -> Unit = {},
    onApply: () -> Unit,
    suggestions: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().then(modifier)) {
        if (hasSuggestions) {
            Text(
                stringResource(if (findDuplicates) KMR.strings.find_duplicates_intro else KMR.strings.bulk_group_intro),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
            )
        }
        if (sameNameSets > 0) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onSameName)
                    .padding(horizontal = MaterialTheme.padding.medium, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    pluralStringResource(KMR.plurals.group_tidy_same_name, sameNameSets, sameNameSets),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(KMR.strings.group_tidy_review),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        outcome?.let { result ->
            Text(
                stringResource(if (result.failed) KMR.strings.bulk_group_partial else KMR.strings.bulk_group_done, result.grouped),
                color = if (result.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
            )
            if (result.sharingIncomplete) {
                Text(
                    stringResource(KMR.strings.bulk_group_sharing_incomplete),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                )
            }
        }
        if (hasSuggestions) {
            if (leftAlone) {
                Text(
                    stringResource(KMR.strings.bulk_group_needs_partner),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                )
            }
            LazyColumn(Modifier.weight(1f), content = suggestions)
            Button(
                enabled = selectedCount > 0 && !working,
                onClick = onApply,
                modifier = Modifier.fillMaxWidth().padding(MaterialTheme.padding.medium),
            ) {
                Text(
                    if (saved == null) {
                        stringResource(KMR.strings.bulk_group_apply, selectedCount)
                    } else {
                        stringResource(KMR.strings.bulk_group_applying, saved, selectedCount)
                    },
                )
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(
                        when {
                            !findDuplicates -> KMR.strings.bulk_group_none
                            sameNameSets > 0 -> KMR.strings.find_duplicates_none_besides_groups
                            else -> KMR.strings.find_duplicates_none
                        },
                    ),
                    modifier = Modifier.padding(MaterialTheme.padding.large),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

// KMK <--

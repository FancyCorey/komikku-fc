package exh.recs.links

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import exh.recs.links.SameNameGroupPlanner.GroupFacts
import exh.recs.links.SameNameGroupPlanner.SameNameSet
import exh.recs.matching.GroupTrackingMembershipCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK v0.9.0 -->
/** What the review needs about each group beyond its links: rated versions, tracking and "Not the same manga" decisions. */
class SameNameGroupFactsLoader(
    private val getMangaTaste: GetMangaTaste = Injekt.get(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val getDecisions: GetCrossSourceIdentityDecisions = Injekt.get(),
) {
    data class Facts(val groups: List<GroupFacts>, val rejected: Set<CrossSourceIdentityPair>)

    suspend fun load(groups: List<LinkGroup>): Facts {
        val rated = getMangaTaste.awaitAll().mapTo(HashSet()) { it.source to it.url }
        val rejected = getDecisions.awaitAll().filter(CrossSourceIdentityDecisionPolicy::isCurrentRejection).mapTo(HashSet()) { it.pair }
        val facts = basicFacts(groups).map { group ->
            group.copy(ratedVersions = group.members.count { (it.source to it.url) in rated })
        }
        val inSets = SameNameGroupPlanner.sharedNames(facts).values.flatten().toHashSet()
        if (inSets.isEmpty()) return Facts(facts, rejected)

        val memberKeys = facts.asSequence()
            .filter { it.groupId in inSets }
            .flatMap { it.members.asSequence() }
            .map { it.source to it.url }
            .toSet()
        val trackedKeys = localTrackerRepository.getTrackedSourceKeys(memberKeys)
        val withTracking = facts.map { group ->
            if (group.groupId in inSets && group.members.any { (it.source to it.url) in trackedKeys }) {
                group.copy(tracked = true)
            } else {
                group
            }
        }
        return Facts(withTracking, rejected)
    }

    companion object {
        /** Names, versions and age of each group, without ratings or tracking: enough to find the sets. */
        fun basicFacts(groups: List<LinkGroup>): List<GroupFacts> = groups.map { group ->
            GroupFacts(
                groupId = group.groupId,
                label = group.primaryTitle,
                names = (
                    group.links.map { it.title } +
                        group.members.flatMap { listOfNotNull(it.manga?.title, it.manga?.ogTitle) }
                    ).filter { it.isNotBlank() }.toSet(),
                members = group.links.map { CrossSourceRecordKey(it.source, it.url) },
                ratedVersions = 0,
                tracked = false,
                createdAt = group.links.minOfOrNull { it.createdAt } ?: 0L,
            )
        }

        /** How many sets the review would list. */
        fun setCount(groups: List<LinkGroup>): Int = SameNameGroupPlanner.sharedNames(basicFacts(groups)).values.toSet().size
    }
}

/**
 * "Groups with the same name": the groups that use one name, each set with the group to keep and the others ticked to merge
 * into it. Merging goes through the group manager's Merge, so it can be undone, refuses titles marked "Not the same manga" and
 * shares rating and tracking with the merged versions.
 */
class SameNameGroupsScreen(private val candidateIds: List<String> = emptyList()) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val model = rememberScreenModel(tag = "same_name_groups") { LinkGroupManagementScreenModel() }
        val state by model.state.collectAsState()
        // back from a group opened here: it may have changed, so read the groups again
        androidx.compose.runtime.LaunchedEffect(Unit) {
            if (model.state.value is LinkGroupManagementScreenModel.State.Success) model.reload()
        }
        val preferences = remember { Injekt.get<SourcePreferences>() }
        val keptApartPref = remember { preferences.sameNameGroupsKeptApart() }
        val keptApart by keptApartPref.collectAsState()
        val loader = remember { SameNameGroupFactsLoader() }
        val selected = remember { mutableStateMapOf<String, Set<String>>() }
        val keepOverride = remember { mutableStateMapOf<String, String>() }
        var showKeptApart by remember { mutableStateOf(false) }
        var working by remember { mutableStateOf(false) }
        var refresh by remember { mutableIntStateOf(0) }
        var outcome by remember { mutableStateOf<Outcome?>(null) }

        Scaffold(topBar = { scroll ->
            AppBar(title = stringResource(KMR.strings.same_name_groups_title), navigateUp = navigator::pop, scrollBehavior = scroll)
        }) { padding ->
            val success = state as? LinkGroupManagementScreenModel.State.Success
            val facts by key(success?.allGroups, refresh) {
                produceState<Result<SameNameGroupFactsLoader.Facts>?>(null) {
                    if (success != null) {
                        value = try {
                            Result.success(withContext(Dispatchers.IO) { loader.load(success.allGroups) })
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                    }
                }
            }
            val current = facts?.getOrNull()
            when {
                state is LinkGroupManagementScreenModel.State.Error || facts?.isFailure == true ->
                    Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(KMR.strings.link_group_management_error), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = {
                            refresh++
                            if (state is LinkGroupManagementScreenModel.State.Error) model.reload()
                        }) { Text(stringResource(MR.strings.action_retry)) }
                    }
                current == null ->
                    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else -> {
                    val plan = remember(current, keptApart, keepOverride.toMap(), selected.toMap()) {
                        SameNameGroupPlanner.plan(current.groups, current.rejected, keptApart, keepOverride.toMap(), selected.toMap())
                            .let { plan ->
                                if (candidateIds.isEmpty()) plan else plan.forPicker(candidateIds.toSet())
                            }
                    }
                    LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                        item {
                            Text(
                                stringResource(KMR.strings.same_name_groups_intro),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
                            )
                        }
                        outcome?.let { result ->
                            item(key = "outcome") {
                                OutcomeRow(
                                    result,
                                    working,
                                    onUndo = undo@{ id ->
                                        if (working) return@undo
                                        working = true
                                        model.undo(id) { undo ->
                                            working = false
                                            val notice = undo.result.toGroupUndoNotice(result.undoNotice == GroupUndoNotice.PENDING)
                                            outcome = when {
                                                notice == GroupUndoNotice.RESTORED -> null
                                                notice.membershipRestored -> result.copy(
                                                    undoId = id.takeIf { notice == GroupUndoNotice.PENDING },
                                                    undoNotice = notice,
                                                    incomplete = false,
                                                )
                                                else -> result.copy(undoNotice = notice)
                                            }
                                        }
                                    },
                                    onRetry = {
                                        working = true
                                        model.syncGroup(result.destinationId) { retry ->
                                            working = false
                                            outcome = result.copy(incomplete = retry.sharing != LinkGroupSharing.COMPLETE)
                                        }
                                    },
                                )
                            }
                        }
                        if (plan.sets.isEmpty()) {
                            item { Text(stringResource(KMR.strings.same_name_groups_none), modifier = Modifier.padding(MaterialTheme.padding.medium)) }
                        }
                        items(plan.sets, key = { it.key }) { set ->
                            val ticked = set.ticked
                            SetCard(
                                set = set,
                                ticked = ticked,
                                working = working,
                                onToggle = { groupId, on ->
                                    selected[set.key] = if (on) ticked + groupId else ticked - groupId
                                },
                                onKeep = { groupId ->
                                    keepOverride[set.key] = groupId
                                    if (set.key in selected) selected[set.key] = ticked - groupId + set.kept.groupId
                                },
                                onOpen = { groupId -> navigator.push(LinkGroupManagementScreen(focusedGroupId = groupId)) },
                                onKeepApart = {
                                    scope.launch {
                                        GroupTrackingMembershipCoordinator.withMembershipLock {
                                            keptApartPref.set(keptApartPref.get() + set.key)
                                        }
                                    }
                                },
                                onMerge = {
                                    working = true
                                    outcome = null
                                    model.mergeGroups(ticked.toList(), set.kept.groupId) { result ->
                                        working = false
                                        val conflict = result.conflicts.firstOrNull()
                                        outcome = Outcome(
                                            merged = if (result.succeeded) ticked.size else 0,
                                            keptLabel = set.kept.label,
                                            destinationId = set.kept.groupId,
                                            undoId = result.undoEntryId,
                                            refused = conflict?.let { "${it.firstTitle} / ${it.secondTitle}" },
                                            incomplete = result.sharing == LinkGroupSharing.INCOMPLETE,
                                        )
                                        if (result.succeeded && ticked.size < set.others.size) {
                                            val remaining = set.others.map { it.groupId }.filter { it !in ticked } + set.kept.groupId
                                            val remainingKey = SameNameGroupPlanner.setKey(remaining)
                                            selected[remainingKey] = emptySet()
                                            keepOverride[remainingKey] = set.kept.groupId
                                        }
                                        if (conflict != null) refresh++
                                    }
                                },
                            )
                        }
                        if (plan.keptApart.isNotEmpty()) {
                            item(key = "kept_apart") {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        pluralStringResource(KMR.plurals.same_name_groups_kept_apart, plan.keptApart.size, plan.keptApart.size),
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { showKeptApart = !showKeptApart }) {
                                        Text(stringResource(if (showKeptApart) KMR.strings.same_name_groups_hide else KMR.strings.same_name_groups_show))
                                    }
                                }
                            }
                            if (showKeptApart) {
                                items(plan.keptApart, key = { "apart_" + it.key }) { set ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(set.name, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        TextButton(onClick = {
                                            scope.launch {
                                                GroupTrackingMembershipCoordinator.withMembershipLock {
                                                    keptApartPref.set(keptApartPref.get() - set.key)
                                                }
                                            }
                                        }) {
                                            Text(stringResource(KMR.strings.same_name_groups_review_again))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private data class Outcome(
        val merged: Int,
        val keptLabel: String,
        val destinationId: String,
        val undoId: String?,
        val refused: String?,
        val incomplete: Boolean,
        val undoNotice: GroupUndoNotice? = null,
    )

    @Composable
    private fun OutcomeRow(result: Outcome, working: Boolean, onUndo: (String) -> Unit, onRetry: () -> Unit) {
        Column(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium)) {
            if (result.merged > 0 && result.undoNotice?.membershipRestored != true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pluralStringResource(KMR.plurals.same_name_groups_merged, result.merged, result.merged, result.keptLabel),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    result.undoId?.let { id ->
                        TextButton(onClick = { onUndo(id) }, enabled = !working) { Text(stringResource(KMR.strings.link_group_management_undo)) }
                    }
                }
            }
            result.refused?.let {
                Text(stringResource(KMR.strings.same_name_groups_refused, it), color = MaterialTheme.colorScheme.error)
            }
            if (result.merged == 0 && result.refused == null) {
                Text(stringResource(KMR.strings.link_group_management_operation_failed), color = MaterialTheme.colorScheme.error)
            }
            result.undoNotice?.let { error ->
                if (error.membershipRestored) {
                    GroupUndoRecoveryNotice(error, onRetry = { result.undoId?.let(onUndo) }, enabled = !working)
                } else {
                    val message = if (error == GroupUndoNotice.CONFLICT) {
                        KMR.strings.rated_manga_group_undo_conflict
                    } else {
                        KMR.strings.rated_manga_group_undo_failed
                    }
                    Text(stringResource(message), color = MaterialTheme.colorScheme.error)
                }
            }
            if (result.incomplete) {
                Text(stringResource(KMR.strings.link_group_sharing_incomplete), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onRetry, enabled = !working) { Text(stringResource(MR.strings.action_retry)) }
            }
        }
    }

    @Composable
    private fun SetCard(
        set: SameNameSet,
        ticked: Set<String>,
        working: Boolean,
        onToggle: (String, Boolean) -> Unit,
        onKeep: (String) -> Unit,
        onOpen: (String) -> Unit,
        onKeepApart: () -> Unit,
        onMerge: () -> Unit,
    ) {
        Card(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small)) {
            Column(Modifier.padding(vertical = MaterialTheme.padding.small)) {
                Text(
                    set.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                )
                GroupLines(
                    group = set.kept,
                    setName = set.name,
                    title = stringResource(KMR.strings.same_name_groups_kept, set.kept.label),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !working) { onOpen(set.kept.groupId) }
                        .padding(horizontal = MaterialTheme.padding.medium, vertical = 6.dp),
                )
                HorizontalDivider(Modifier.padding(horizontal = MaterialTheme.padding.medium))
                set.others.forEach { other ->
                    val blocked = other.groupId in set.blocked
                    val checked = other.groupId in ticked && !blocked
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = checked, enabled = !blocked && !working, role = Role.Checkbox) { onToggle(other.groupId, it) }
                            .padding(start = MaterialTheme.padding.small, end = MaterialTheme.padding.small, top = 2.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null, enabled = !blocked && !working, modifier = Modifier.padding(top = 4.dp))
                        Column(Modifier.weight(1f).padding(start = MaterialTheme.padding.small, top = 4.dp)) {
                            GroupLines(group = other, setName = set.name, title = other.label)
                            if (blocked) {
                                Text(
                                    stringResource(KMR.strings.same_name_groups_blocked),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                                TextButton(onClick = { onOpen(other.groupId) }, enabled = !working) {
                                    Text(stringResource(KMR.strings.same_name_groups_open_group))
                                }
                                TextButton(onClick = { onKeep(other.groupId) }, enabled = !working) {
                                    Text(stringResource(KMR.strings.same_name_groups_keep_this))
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onKeepApart, enabled = !working) { Text(stringResource(KMR.strings.same_name_groups_keep_apart)) }
                    Button(onClick = onMerge, enabled = ticked.any { it !in set.blocked } && !working) {
                        val count = ticked.count { it !in set.blocked }
                        Text(pluralStringResource(KMR.plurals.same_name_groups_merge, count, count))
                    }
                }
            }
        }
    }

    /** Title, then "N versions · in your rated lists · tracked", then up to two other names. */
    @Composable
    private fun GroupLines(group: GroupFacts, setName: String, title: String, modifier: Modifier = Modifier) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        val facts = listOfNotNull(
            pluralStringResource(KMR.plurals.same_name_groups_versions, group.versions, group.versions),
            stringResource(if (group.ratedVersions > 0) KMR.strings.same_name_groups_rated else KMR.strings.same_name_groups_not_rated),
            stringResource(KMR.strings.same_name_groups_tracked).takeIf { group.tracked },
        ).joinToString(" · ")
        val wanted = LibraryGroupSuggestionPlanner.normalize(setName)
        val otherNames = group.names
            .distinctBy(LibraryGroupSuggestionPlanner::normalize)
            .filter { LibraryGroupSuggestionPlanner.normalize(it) != wanted }
            .take(2)
        Column(modifier) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(facts, style = MaterialTheme.typography.bodySmall, color = muted)
            if (otherNames.isNotEmpty()) {
                Text(
                    stringResource(KMR.strings.same_name_groups_also, otherNames.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
// KMK <--

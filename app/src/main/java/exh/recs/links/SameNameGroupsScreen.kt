package exh.recs.links

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import exh.debug.DebugToggles
import exh.recs.links.SameNameGroupPlanner.GroupFacts
import exh.recs.links.SameNameGroupPlanner.SameNameSet
import exh.recs.matching.GroupTrackingMembershipCoordinator
import exh.util.GroupUndoJournal
import exh.util.rememberEvaluationModeEnabled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.model.asMangaCover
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
import androidx.compose.ui.res.stringResource as androidStringResource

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
        val inSets = SameNameGroupPlanner.sharedNames(facts).flatMapTo(HashSet()) { it.second }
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
        fun setCount(groups: List<LinkGroup>): Int = SameNameGroupPlanner.sharedNames(basicFacts(groups)).map { it.second }.distinct().size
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
        val listState = rememberLazyListState()
        val masked = rememberEvaluationModeEnabled() || DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR.enabled
        val preferences = remember { Injekt.get<SourcePreferences>() }
        val keptApartPref = remember { preferences.sameNameGroupsKeptApart() }
        val keptApart by keptApartPref.collectAsState()
        val loader = remember { SameNameGroupFactsLoader() }
        val choices = rememberScreenModel { ReviewChoices() }
        val selected = choices.selected
        val keepOverride = choices.keepOverride
        val titleSelections = choices.titleSelections
        fun select(set: SameNameSet, keep: String, checked: Set<String>) {
            selected[set.key] = checked
            keepOverride[set.key] = keep
            SameNameGroupPlanner.titleKey(set.others + set.kept)?.let { title ->
                titleSelections[title] = SameNameGroupPlanner.TitleSelection(keep, checked)
            }
        }
        var showKeptApart by remember { mutableStateOf(true) }
        var localBusy by choices.busy
        val run by model.mergeRun.collectAsState()
        val running = run?.running == true
        val working = localBusy || running
        var refresh by remember { mutableIntStateOf(0) }
        val feedback = remember(model) { feedbackFor(model.mergeRun) }
        val outcomes = feedback.rows

        fun record(set: SameNameSet, result: LinkGroupMutationResult) {
            val destination = set.kept.groupId
            val prior = outcomes[destination]
            if (prior != null && (prior.undoNotice == GroupUndoNotice.PENDING || prior.incomplete)) {
                if (prior.undoNotice == GroupUndoNotice.PENDING) {
                    outcomes["undo:" + prior.undoId] = prior
                } else {
                    outcomes["sharing:$destination"] = prior.copy(undoId = null)
                }
            }
            val previousSharing = outcomes["sharing:$destination"]
            if (result.succeeded) outcomes.remove("sharing:$destination")
            val conflict = result.conflicts.firstOrNull()
            outcomes[destination] = Outcome(
                groups = set.ticked + destination,
                merged = if (result.succeeded) set.ticked.size else 0,
                keptLabel = set.kept.label,
                destinationId = destination,
                undoId = result.undoEntryId,
                refused = conflict?.let { "${it.firstTitle} / ${it.secondTitle}" },
                incomplete = result.sharing == LinkGroupSharing.INCOMPLETE || (result.succeeded && previousSharing != null),
                stale = result.stale,
                keptApart = result.keptApart,
            )
            if (result.succeeded && set.ticked.size < set.others.size) {
                val remaining = set.others.map { it.groupId }.filter { it !in set.ticked } + destination
                val remainingKey = SameNameGroupPlanner.setKey(remaining)
                SameNameGroupPlanner.titleKey(set.others + set.kept)?.let { title ->
                    titleSelections[title] = SameNameGroupPlanner.TitleSelection(destination, emptySet())
                }
                selected[remainingKey] = emptySet()
                keepOverride[remainingKey] = destination
            }
        }

        val latest = run
        androidx.compose.runtime.LaunchedEffect(latest?.id, latest?.running) {
            if (latest != null && !latest.running) {
                if (feedback.id != latest.id) {
                    val retained = GroupUndoJournal.snapshot().mapTo(HashSet()) { it.id }
                    feedback.rows.toMap().forEach { (id, row) ->
                        if (row.incomplete || row.undoNotice == GroupUndoNotice.PENDING) {
                            if (row.undoId !in retained) {
                                feedback.rows[id] = row.copy(
                                    undoId = null,
                                    undoNotice = if (row.undoNotice == GroupUndoNotice.PENDING) GroupUndoNotice.RECOVERY_UNAVAILABLE else row.undoNotice,
                                )
                            }
                        } else {
                            feedback.rows.remove(id)
                        }
                    }
                    latest.sets.zip(latest.results).forEach { (set, result) -> record(set, result) }
                    feedback.id = latest.id
                }
                if (choices.loadedRun != latest.id) {
                    choices.loadedRun = latest.id
                    model.reload()
                }
            }
        }
        Scaffold(topBar = { scroll ->
            AppBar(
                titleContent = {
                    val largeText = LocalDensity.current.fontScale >= 1.5f
                    Text(
                        // KMK v0.9.0: a short title keeps the whole name visible at large text sizes
                        stringResource(if (largeText) KMR.strings.same_name_groups_title_short else KMR.strings.same_name_groups_title),
                        style = if (largeText) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigateUp = navigator::pop,
                scrollBehavior = scroll,
                actions = {
                    IconButton(onClick = { model.reload() }, enabled = !working && state !is LinkGroupManagementScreenModel.State.Loading) {
                        Icon(Icons.Outlined.Refresh, contentDescription = stringResource(MR.strings.action_webview_refresh))
                    }
                },
            )
        }) { padding ->
            if (latest != null && latest.running) {
                val count = latest.results.size
                val total = latest.sets.size
                Column(
                    Modifier.fillMaxWidth().padding(padding).padding(MaterialTheme.padding.medium)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    Text(
                        stringResource(KMR.strings.same_name_groups_progress, (count + 1).coerceAtMost(total), total),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    latest.sets.getOrNull(count)?.takeIf { candidateIds.isEmpty() || candidateIds.containsAll(it.ticked + it.kept.groupId) }?.let {
                        Text(it.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    LinearProgressIndicator(progress = { count.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(KMR.strings.same_name_groups_background))
                }
                return@Scaffold
            }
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
                    val primaryMembers = remember(success?.allGroups) {
                        success?.allGroups.orEmpty().associate { it.groupId to it.primary }
                    }
                    val plan = remember(current, keptApart, keepOverride.toMap(), selected.toMap(), titleSelections.toMap()) {
                        SameNameGroupPlanner.plan(current.groups, current.rejected, keptApart, keepOverride.toMap(), selected.toMap(), titleSelections.toMap())
                            .let { plan ->
                                if (candidateIds.isEmpty()) plan else plan.forPicker(candidateIds.toSet())
                            }
                    }
                    val batch = remember(plan, keptApart) { plan.directBatch(keptApart) }
                    // KMK v0.9.0: the one-tap merge takes only titles whose groups have exactly the same name; a match through another
                    // name is merged on its own card, where the reader sees which names connect the groups
                    val matching = batch.matches.filter { it.sameDisplayTitle }
                    val aliasOnly = batch.matches.size - matching.size
                    val unavailable = when {
                        matching.isNotEmpty() -> null
                        aliasOnly > 0 -> pluralStringResource(KMR.plurals.same_name_groups_alias_only, aliasOnly, aliasOnly)
                        batch.deferred.isNotEmpty() -> stringResource(KMR.strings.same_name_groups_bulk_overlap)
                        plan.sets.any { it.ticked.isNotEmpty() && it.isKeptApart(keptApart) } ->
                            stringResource(KMR.strings.same_name_groups_separate_choice)
                        plan.sets.any { it.others.size > it.blocked.size } ->
                            stringResource(KMR.strings.same_name_groups_unchecked)
                        plan.sets.isNotEmpty() -> stringResource(KMR.strings.same_name_groups_already_separate)
                        plan.keptApart.isNotEmpty() -> stringResource(KMR.strings.same_name_groups_separate_choice)
                        else -> stringResource(KMR.strings.same_name_groups_none)
                    }
                    val rows = outcomes.toMap().entries
                        .filter { (_, row) -> candidateIds.isEmpty() || candidateIds.containsAll(row.groups) }
                        .sortedWith(compareBy<Map.Entry<String, Outcome>> { it.value.cleanSuccess }.thenBy { it.value.keptLabel })
                    val successful = rows.count { it.value.cleanSuccess }
                    var showAllResults by remember(latest?.id) { mutableStateOf(false) }
                    Column(Modifier.fillMaxSize().padding(padding)) {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                            item(key = "review_summary") {
                                Column(
                                    Modifier.fillMaxWidth().padding(MaterialTheme.padding.medium),
                                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                                ) {
                                    if (localBusy) {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        Text(stringResource(KMR.strings.same_name_groups_working))
                                    } else if (matching.isNotEmpty()) {
                                        Text(stringResource(KMR.strings.same_name_groups_intro))
                                    }
                                    latest?.deferred?.filter { candidateIds.isEmpty() || candidateIds.containsAll(it.mergeIds) }
                                        ?.takeIf { it.isNotEmpty() }?.let { deferred ->
                                            Text(stringResource(KMR.strings.same_name_groups_bulk_deferred, deferred.joinToString { it.name }))
                                        }
                                    if (rows.isNotEmpty()) {
                                        Text(
                                            stringResource(KMR.strings.same_name_groups_result_counts, rows.count { (key, row) -> key == row.destinationId && row.merged > 0 && row.undoNotice?.membershipRestored != true }, rows.count { it.value.merged == 0 }),
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        if (successful > 2) {
                                            TextButton(onClick = { showAllResults = !showAllResults }) {
                                                Text(stringResource(if (showAllResults) KMR.strings.same_name_groups_less_results else KMR.strings.same_name_groups_more_results))
                                            }
                                        }
                                    }
                                }
                            }
                            items(rows.filter { !it.value.cleanSuccess || successful <= 2 || showAllResults }, key = { "result_" + it.key }) { (key, result) ->
                                OutcomeRow(
                                    result,
                                    working,
                                    onUndo = undo@{ id ->
                                        if (working) return@undo
                                        localBusy = true
                                        model.undo(id) undoResult@{ undo ->
                                            localBusy = false
                                            val notice = undo.result.toGroupUndoNotice(result.undoNotice == GroupUndoNotice.PENDING)
                                            if (notice == GroupUndoNotice.RESTORED) {
                                                outcomes.remove(key)
                                                return@undoResult
                                            }
                                            outcomes[key] = when {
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
                                        localBusy = true
                                        model.syncGroup(result.destinationId) { retry ->
                                            localBusy = false
                                            if (retry.succeeded && retry.sharing == LinkGroupSharing.COMPLETE && key != result.destinationId) {
                                                outcomes.remove(key)
                                            } else {
                                                outcomes[key] = result.copy(incomplete = !retry.succeeded || retry.sharing != LinkGroupSharing.COMPLETE)
                                            }
                                        }
                                    },
                                )
                            }
                            if (plan.sets.isEmpty()) {
                                item { Text(stringResource(KMR.strings.same_name_groups_none), modifier = Modifier.padding(MaterialTheme.padding.medium)) }
                            }
                            plan.sets.forEach { set ->
                                val ticked = set.ticked
                                matchingGroupRows(
                                    set = set,
                                    listState = listState,
                                    primaryMembers = primaryMembers,
                                    recovery = model.editionRecovery,
                                    masked = masked,
                                    working = working,
                                    keptApart = set.isKeptApart(keptApart),
                                    onToggle = { groupId, on ->
                                        select(set, set.kept.groupId, if (on) ticked + groupId else ticked - groupId)
                                    },
                                    onKeep = { groupId ->
                                        select(set, groupId, ticked - groupId + set.kept.groupId)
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
                                        localBusy = true
                                        model.mergeReviewedSameNameSet(set) { result ->
                                            record(set, result)
                                            localBusy = false
                                            if (result.conflicts.isNotEmpty()) refresh++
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
                                    items(plan.keptApart, key = { "apart_" + it.key }) { record ->
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                                                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
                                            ) {
                                                record.groups.forEach { group ->
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        GroupThumbnail(
                                                            listState,
                                                            "apart_" + record.key,
                                                            masked,
                                                            primaryMembers[group.id],
                                                            model.editionRecovery,
                                                        )
                                                        Text(
                                                            stringResource(KMR.strings.same_name_groups_numbered, group.label, group.number),
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                    }
                                                }
                                            }
                                            TextButton(onClick = {
                                                scope.launch {
                                                    GroupTrackingMembershipCoordinator.withMembershipLock {
                                                        keptApartPref.set(keptApartPref.get() - record.key)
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
                        Surface(tonalElevation = 3.dp) {
                            Column(
                                Modifier.fillMaxWidth().padding(
                                    horizontal = MaterialTheme.padding.medium,
                                    vertical = MaterialTheme.padding.small,
                                ),
                            ) {
                                if (matching.size > GroupUndoJournal.MAX_ENTRIES) {
                                    Text(stringResource(KMR.strings.same_name_groups_bulk_undo_limit, GroupUndoJournal.MAX_ENTRIES), style = MaterialTheme.typography.bodySmall)
                                }
                                if (matching.isNotEmpty() && aliasOnly > 0) {
                                    Text(
                                        pluralStringResource(KMR.plurals.same_name_groups_alias_only, aliasOnly, aliasOnly),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                // KMK v0.9.0: the whole batch can be taken back in one step
                                val batchUndo = latest?.takeIf { !it.running }?.results?.mapNotNull { it.undoEntryId }.orEmpty()
                                    .filter { id -> outcomes.values.any { it.undoId == id } }
                                if (batchUndo.size > 1) {
                                    TextButton(
                                        onClick = {
                                            localBusy = true
                                            fun undoNext(ids: List<String>) {
                                                val id = ids.firstOrNull()
                                                if (id == null) {
                                                    localBusy = false
                                                    model.reload()
                                                    return
                                                }
                                                model.undo(id) { undo ->
                                                    if (undo.result == exh.util.GroupUndoResult.RESTORED) {
                                                        outcomes.keys.filter { outcomes[it]?.undoId == id }.forEach { outcomes.remove(it) }
                                                    }
                                                    undoNext(ids.drop(1))
                                                }
                                            }
                                            // newest first, the way the merges can be taken back without conflicts
                                            undoNext(batchUndo.asReversed())
                                        },
                                        enabled = !working,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(pluralStringResource(KMR.plurals.same_name_groups_undo_all, batchUndo.size, batchUndo.size))
                                    }
                                }
                                val inlineReason = unavailable != null && (plan.sets.isNotEmpty() || plan.keptApart.isNotEmpty())
                                if (inlineReason) {
                                    Text(
                                        checkNotNull(unavailable),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    )
                                }
                                var confirmBulk by remember { mutableStateOf(false) }
                                Button(
                                    onClick = { confirmBulk = true },
                                    enabled = unavailable == null && !working,
                                    modifier = Modifier.fillMaxWidth().semantics {
                                        if (unavailable != null && !inlineReason) stateDescription = unavailable
                                    },
                                ) {
                                    Text(
                                        if (matching.isEmpty()) {
                                            stringResource(KMR.strings.same_name_groups_bulk)
                                        } else {
                                            pluralStringResource(KMR.plurals.same_name_groups_bulk_count, matching.size, matching.size)
                                        },
                                    )
                                }
                                // KMK v0.9.0: merging many groups at once always asks first and says how to take it back
                                if (confirmBulk) {
                                    androidx.compose.material3.AlertDialog(
                                        onDismissRequest = { confirmBulk = false },
                                        title = { Text(pluralStringResource(KMR.plurals.same_name_groups_bulk_confirm_title, matching.size, matching.size)) },
                                        text = { Text(stringResource(KMR.strings.same_name_groups_bulk_confirm_message)) },
                                        confirmButton = {
                                            TextButton(onClick = {
                                                confirmBulk = false
                                                if (!model.startSameNameMerge(matching, allowNameVariants = false, deferred = batch.deferred) &&
                                                    model.mergeRun.value?.running != true
                                                ) {
                                                    model.reload()
                                                }
                                            }) { Text(stringResource(KMR.strings.same_name_groups_bulk_confirm)) }
                                        },
                                        dismissButton = {
                                            TextButton(onClick = { confirmBulk = false }) { Text(stringResource(MR.strings.action_cancel)) }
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

    /** Survives opening a group to inspect it and navigating back to the review. */
    private class ReviewChoices : ScreenModel {
        val selected = mutableStateMapOf<String, Set<String>>()
        val keepOverride = mutableStateMapOf<String, String>()
        val titleSelections = mutableStateMapOf<String, SameNameGroupPlanner.TitleSelection>()
        var loadedRun: String? = null
        val busy = mutableStateOf(false)
    }

    /** Keep recovery actions in sync when a finished batch is opened from another screen. */
    private companion object {
        private val feedbackByRunner = java.util.WeakHashMap<Any, BulkFeedback>()
        fun feedbackFor(runner: Any): BulkFeedback = feedbackByRunner.getOrPut(runner) { BulkFeedback() }
    }

    private class BulkFeedback {
        var id by mutableStateOf<String?>(null)
        val rows = mutableStateMapOf<String, Outcome>()
    }

    private data class Outcome(
        val groups: Set<String>,
        val merged: Int,
        val keptLabel: String,
        val destinationId: String,
        val undoId: String?,
        val refused: String?,
        val incomplete: Boolean,
        val stale: Boolean,
        val keptApart: Boolean,
        val undoNotice: GroupUndoNotice? = null,
    ) {
        val cleanSuccess get() = merged > 0 && !incomplete && undoNotice == null
    }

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
                        val description = stringResource(KMR.strings.same_name_groups_undo_for, result.keptLabel)
                        TextButton(onClick = { onUndo(id) }, enabled = !working, modifier = Modifier.semantics { contentDescription = description }) {
                            Text(stringResource(KMR.strings.link_group_management_undo))
                        }
                    }
                }
            }
            result.refused?.let {
                Text(stringResource(KMR.strings.same_name_groups_refused, it), color = MaterialTheme.colorScheme.error)
            }
            if (result.merged == 0 && result.refused == null) {
                Text(
                    if (result.keptApart) {
                        stringResource(KMR.strings.same_name_groups_kept_apart_result, result.keptLabel)
                    } else {
                        stringResource(if (result.stale) KMR.strings.same_name_groups_changed else KMR.strings.same_name_groups_unsaved, result.keptLabel)
                    },
                    color = MaterialTheme.colorScheme.error,
                )
            }
            result.undoNotice?.let { error ->
                if (error.membershipRestored) {
                    GroupUndoRecoveryNotice(
                        error,
                        onRetry = { result.undoId?.let(onUndo) },
                        enabled = !working && result.undoId != null,
                        retryDescription = stringResource(KMR.strings.same_name_groups_restore_for, result.keptLabel),
                    )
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
                val description = stringResource(KMR.strings.same_name_groups_retry_for, result.keptLabel)
                TextButton(onClick = onRetry, enabled = !working, modifier = Modifier.semantics { contentDescription = description }) {
                    Text(stringResource(MR.strings.action_retry))
                }
            }
        }
    }

    private fun LazyListScope.matchingGroupRows(
        set: SameNameSet,
        listState: LazyListState,
        primaryMembers: Map<String, LinkGroupMember?>,
        recovery: GroupEditionRecovery,
        masked: Boolean,
        working: Boolean,
        keptApart: Boolean,
        onToggle: (String, Boolean) -> Unit,
        onKeep: (String) -> Unit,
        onOpen: (String) -> Unit,
        onKeepApart: () -> Unit,
        onMerge: () -> Unit,
    ) {
        val numbers by lazy(LazyThreadSafetyMode.NONE) { groupNumbers(set) }
        fun rowKey(id: String) = "group_${set.key}_$id"
        item(key = "heading_${set.key}", contentType = "heading") {
            SetSection(first = true) {
                Text(
                    set.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium).semantics { heading() },
                )
            }
        }
        val keptKey = rowKey(set.kept.groupId)
        item(key = keptKey, contentType = "kept") {
            SetSection {
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !working) { onOpen(set.kept.groupId) }
                        .heightIn(min = 48.dp).padding(horizontal = MaterialTheme.padding.medium, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GroupThumbnail(listState, keptKey, masked, primaryMembers[set.kept.groupId], recovery)
                    GroupLines(
                        group = set.kept,
                        setName = set.name,
                        title = stringResource(KMR.strings.same_name_groups_kept, numberedTitle(set.kept, numbers)),
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider(Modifier.padding(horizontal = MaterialTheme.padding.medium))
            }
        }
        items(set.others, key = { rowKey(it.groupId) }, contentType = { "candidate" }) { other ->
            val blocked = other.groupId in set.blocked
            val checked = other.groupId in set.ticked && !blocked
            SetSection {
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(checked, enabled = !blocked && !working, role = Role.Checkbox) { onToggle(other.groupId, it) }
                        .heightIn(min = 48.dp).padding(horizontal = MaterialTheme.padding.small, vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = null,
                        enabled = !blocked && !working,
                        modifier = Modifier.padding(end = MaterialTheme.padding.small),
                    )
                    GroupThumbnail(listState, rowKey(other.groupId), masked, primaryMembers[other.groupId], recovery)
                    Column(Modifier.weight(1f).padding(start = MaterialTheme.padding.small)) {
                        GroupLines(group = other, setName = set.name, title = numberedTitle(other, numbers))
                        if (blocked) {
                            Text(
                                stringResource(KMR.strings.same_name_groups_blocked),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    TextButton(onClick = { onOpen(other.groupId) }, enabled = !working) {
                        Text(stringResource(KMR.strings.same_name_groups_open_group))
                    }
                    TextButton(onClick = { onKeep(other.groupId) }, enabled = !working) {
                        Text(stringResource(KMR.strings.same_name_groups_keep_this))
                    }
                }
            }
        }
        item(key = "actions_${set.key}", contentType = "actions") {
            SetSection(last = true) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small, Alignment.End),
                ) {
                    TextButton(onClick = onKeepApart, enabled = !working) { Text(stringResource(KMR.strings.same_name_groups_keep_apart)) }
                    Button(onClick = onMerge, enabled = set.ticked.isNotEmpty() && !keptApart && !working) {
                        Text(pluralStringResource(KMR.plurals.same_name_groups_merge, set.ticked.size, set.ticked.size))
                    }
                }
                if (keptApart) {
                    Text(
                        stringResource(KMR.strings.same_name_groups_separate_choice),
                        modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }

    @Composable
    private fun SetSection(first: Boolean = false, last: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
        val square = CornerSize(0.dp)
        val shape = when {
            first -> MaterialTheme.shapes.medium.copy(bottomStart = square, bottomEnd = square)
            last -> MaterialTheme.shapes.medium.copy(topStart = square, topEnd = square)
            else -> RectangleShape
        }
        val top = if (first) MaterialTheme.padding.small else 0.dp
        val bottom = if (last) MaterialTheme.padding.small else 0.dp
        Card(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium).padding(top = top, bottom = bottom), shape = shape) {
            Column(Modifier.padding(top = top, bottom = bottom), content = content)
        }
    }

    @Composable
    private fun GroupThumbnail(listState: LazyListState, rowKey: String, masked: Boolean, member: LinkGroupMember?, recovery: GroupEditionRecovery) {
        if (member == null) {
            ManageGroupThumbnail(masked) { null }
        } else {
            VisibleEditionThumbnail(listState, rowKey, member.managedEdition(), member.manga?.asMangaCover(), masked, recovery)
        }
    }

    private fun groupNumbers(set: SameNameSet): Map<String, Int> =
        SameNameGroupPlanner.groupNumbers(set.others.map { it.groupId } + set.kept.groupId)

    @Composable
    private fun numberedTitle(group: GroupFacts, numbers: Map<String, Int>) =
        stringResource(KMR.strings.same_name_groups_numbered, group.label, numbers.getValue(group.groupId))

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
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(facts, style = MaterialTheme.typography.bodySmall, color = muted)
            if (otherNames.isNotEmpty()) {
                Text(
                    stringResource(KMR.strings.same_name_groups_also, otherNames.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
            }
        }
    }
}
// KMK <--

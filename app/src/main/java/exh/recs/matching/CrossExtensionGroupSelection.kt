package exh.recs.matching

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.loved.RatedGroupMergePlanner
import exh.recs.loved.RatedMangaKey
import exh.util.GroupPrimarySnapshot
import exh.util.GroupUndoJournal
import exh.util.GroupUndoRecorder
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.repository.TasteRepository
import java.util.UUID
import kotlin.coroutines.coroutineContext

internal enum class MatchGroupWrite { SAVED, ALREADY_JOINED, MERGE_REQUIRED, REVIEW_REQUIRED, KEPT_APART, STALE, REJECTED, FAILED }

internal fun Manga.recordKey() = CrossSourceRecordKey(source, url)
internal fun CrossSourceMangaLink.recordKey() = CrossSourceRecordKey(source, url)

/** Only local membership and identity reads/writes belong under the non-reentrant membership lock. */
internal class CrossExtensionGroupSelection(
    private val links: GetCrossSourceMangaLinks,
    private val identity: CrossSourceIdentityDecisionController,
    private val save: suspend (List<CrossSourceMangaLink>) -> Unit,
) {
    suspend fun apply(
        origin: Manga,
        selected: List<Manga>,
        targets: List<Manga>,
        onSaved: (String, Set<CrossSourceRecordKey>) -> Unit = { _, _ -> },
    ): MatchGroupWrite =
        GroupTrackingMembershipCoordinator.withMembershipLock {
            val current = (selected + origin).associate { it.recordKey() to links.awaitBySourceUrl(it.source, it.url) }
            if (current.values.mapNotNull { it?.groupId }.distinct().size > 1) {
                return@withMembershipLock MatchGroupWrite.MERGE_REQUIRED
            }
            if (targets.isEmpty()) return@withMembershipLock MatchGroupWrite.SAVED
            val participants = (listOf(origin) + targets).distinctBy { it.recordKey() }
            // Already-rated candidates remain excluded from both the writes and the destination choice.
            val existingId = participants.firstNotNullOfOrNull { current[it.recordKey()]?.groupId }
            val members = existingId?.let { links.awaitByGroupId(it) }.orEmpty()
            if (identity.hasRejectedPair(members.map { it.recordKey() } + participants.map { it.recordKey() })) {
                return@withMembershipLock MatchGroupWrite.REJECTED
            }
            if (!identity.selectionCovers(members, participants.map { it.recordKey() })) {
                return@withMembershipLock MatchGroupWrite.REVIEW_REQUIRED
            }
            confirm(origin.recordKey(), targets.map { it.recordKey() })?.let { return@withMembershipLock it }

            val id = existingId ?: UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val additions = participants.filter { current[it.recordKey()] == null }
                .map { CrossSourceMangaLink(it.source, it.url, id, it.title, now, now) }
            if (additions.isNotEmpty()) save(additions)
            onSaved(id, (members.map { it.recordKey() } + participants.map { it.recordKey() }).toSet())
            MatchGroupWrite.SAVED
        }

    /** Only the neutral Group button grants admission for these concrete records and their covered peers. */
    suspend fun applyConfirmedGrouping(
        origin: Manga,
        targets: List<Manga>,
        preferences: SourcePreferences,
        repo: TasteRepository,
        inTransaction: suspend (suspend () -> Boolean) -> Boolean,
        recordConfirmations: (List<CrossSourceIdentityDecision>, String) -> Unit,
        onSaved: (String, Set<CrossSourceRecordKey>) -> Unit,
    ): MatchGroupWrite = GroupTrackingMembershipCoordinator.withMembershipLock {
        val selected = (listOf(origin) + targets).distinctBy { it.recordKey() }
        if (selected.size < 2 || selected.any { it.source <= 0 || it.url.isBlank() }) {
            return@withMembershipLock MatchGroupWrite.STALE
        }
        val current = selected.associate { it.recordKey() to links.awaitBySourceUrl(it.source, it.url) }
        val groups = current.values.mapNotNull { it?.groupId }.distinct()
        val membersByGroup = groups.associateWith { links.awaitByGroupId(it) }
        val members = membersByGroup.values.flatten()
        if (current.values.any { it != null && it !in members }) return@withMembershipLock MatchGroupWrite.STALE
        val selectedKeys = selected.map { it.recordKey() }
        val affected = (members.map { it.recordKey() } + selectedKeys).toSet()
        if (affected.any { it.source <= 0 || it.url.isBlank() }) return@withMembershipLock MatchGroupWrite.REVIEW_REQUIRED
        if (identity.hasRejectedPair(affected)) return@withMembershipLock MatchGroupWrite.REJECTED
        if (groups.size > 1 && preferences.sameNameGroupsKeptApart().get().any { savedSet ->
                savedSet.split(',').count { it in groups } > 1
            }
        ) {
            return@withMembershipLock MatchGroupWrite.KEPT_APART
        }
        if (membersByGroup.values.any { !identity.selectionCovers(it, selectedKeys) }) {
            return@withMembershipLock MatchGroupWrite.REVIEW_REQUIRED
        }

        val now = System.currentTimeMillis()
        val plan = checkNotNull(
            RatedGroupMergePlanner.plan(
                selected.map { manga ->
                    RatedGroupMergePlanner.SelectedEntry(
                        RatedMangaKey(manga.source, manga.url),
                        manga.title,
                        current[manga.recordKey()]?.groupId,
                    )
                },
                membersByGroup,
                now,
                preferredGroupId = current[origin.recordKey()]?.groupId,
            ) { UUID.randomUUID().toString() },
        )
        // The planner also emits rows for already-selected destination members. Keep those rows byte-for-byte.
        val previous = members.associateBy { it.recordKey() }
        val writes = plan.writes.filter { current[it.recordKey()]?.groupId != plan.targetGroupId }
            .map { it.copy(updatedAt = maxOf(it.updatedAt, previous[it.recordKey()]?.updatedAt ?: now)) }
        val entry = GroupUndoRecorder.buildMergeEntry(preferences, plan.copy(writes = writes), membersByGroup)
        val pairs = selectedKeys.drop(1).map { CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), it) }

        // A committed fold must always publish its undo metadata even if the screen closes mid-write.
        coroutineContext.ensureActive()
        withContext(NonCancellable) {
            var savedEntry = entry
            val confirmed = identity.confirmAndFoldGroupsLocked(pairs, inTransaction, recordUndo = entry == null) {
                val removedPrimaries = plan.mergedGroupIds.mapNotNull { repo.getCrossSourceGroupPrimary(it) }
                val keptPrimary = if (removedPrimaries.isEmpty()) null else repo.getCrossSourceGroupPrimary(plan.targetGroupId)
                val promoted = if (keptPrimary == null) {
                    removedPrimaries.firstOrNull { primary ->
                        membersByGroup.getValue(primary.groupId).any { it.source == primary.source && it.url == primary.url }
                    }?.let { it.copy(groupId = plan.targetGroupId, updatedAt = maxOf(now, it.updatedAt)) }
                } else {
                    null
                }
                if (writes.isNotEmpty()) {
                    repo.restoreCrossSourceGroupState(
                        writes,
                        emptyList(),
                        listOfNotNull(promoted),
                        removedPrimaries.map { it.groupId },
                    )
                }
                if (entry != null && removedPrimaries.isNotEmpty()) {
                    savedEntry = entry.copy(
                        touchedGroupIds = (removedPrimaries + listOfNotNull(promoted)).map { it.groupId }.toSet(),
                        previousPrimaries = removedPrimaries.associate { it.groupId to GroupPrimarySnapshot.from(it) } +
                            listOfNotNull(promoted?.let { it.groupId to null }),
                        expectedPostPrimaries = removedPrimaries.associate { it.groupId to null } +
                            listOfNotNull(promoted?.let { it.groupId to GroupPrimarySnapshot.from(it) }),
                    )
                }
            }
            when {
                confirmed.rejected.isNotEmpty() -> return@withContext MatchGroupWrite.REJECTED
                confirmed.result == CrossSourceIdentityMutationResult.CONFLICT ||
                    confirmed.result == CrossSourceIdentityMutationResult.FAILED -> return@withContext MatchGroupWrite.FAILED
            }
            savedEntry?.let {
                GroupUndoJournal.record(it)
                recordConfirmations(confirmed.written, it.id)
            }
            onSaved(plan.targetGroupId, affected)
            MatchGroupWrite.SAVED
        }
    }

    suspend fun joinSuggested(origin: Manga, groupId: String, shown: List<CrossSourceRecordKey>): MatchGroupWrite =
        GroupTrackingMembershipCoordinator.withMembershipLock {
            val current = links.awaitBySourceUrl(origin.source, origin.url)
            if (current?.groupId == groupId) return@withMembershipLock MatchGroupWrite.ALREADY_JOINED
            if (current != null) return@withMembershipLock MatchGroupWrite.STALE
            val members = links.awaitByGroupId(groupId)
            val keys = members.map { it.recordKey() }
            if (shown.isEmpty() || keys.toSet() != shown.toSet()) return@withMembershipLock MatchGroupWrite.STALE
            if (identity.hasRejectedPair(keys + origin.recordKey())) {
                return@withMembershipLock MatchGroupWrite.REJECTED
            }
            // Choosing a group authorizes one attachment. Its other members need a confirmed path to the anchor.
            val anchor = shown.first()
            if (!identity.selectionCovers(members, listOf(anchor))) return@withMembershipLock MatchGroupWrite.REVIEW_REQUIRED
            confirm(origin.recordKey(), listOf(anchor))?.let { return@withMembershipLock it }
            val now = System.currentTimeMillis()
            save(listOf(CrossSourceMangaLink(origin.source, origin.url, groupId, origin.title, now, now)))
            MatchGroupWrite.SAVED
        }

    private suspend fun confirm(origin: CrossSourceRecordKey, targets: List<CrossSourceRecordKey>): MatchGroupWrite? {
        val pairs = targets.map { CrossSourceIdentityDecisionPolicy.canonicalPair(origin, it) }
        val confirmation = identity.confirmUnlessRejected(pairs)
        return when {
            confirmation.rejected.isNotEmpty() -> MatchGroupWrite.REJECTED
            confirmation.result == CrossSourceIdentityMutationResult.CONFLICT ||
                confirmation.result == CrossSourceIdentityMutationResult.FAILED -> MatchGroupWrite.FAILED
            else -> null
        }
    }
}

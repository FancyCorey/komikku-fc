package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceGroupPrimary
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceIdentityDecision
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceMangaLink
import exh.recs.links.SameNameGroupPlanner
import exh.util.GroupJournalActionType
import exh.util.GroupJournalEntry
import exh.util.RatedLinkKey
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceIdentityReasonCode
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

/** Plans restores within one snapshot. Membership evidence is the exact source and URL. */
internal object CrossSourceGroupBackupOverlap {
    class Component(val groupIds: Set<String>, val links: List<BackupCrossSourceMangaLink>) {
        // Match the explicit group merge's stable choice of the first existing ID.
        val winner: String = groupIds.min()
    }

    class Write(
        val links: List<CrossSourceMangaLink>,
        val primary: CrossSourceGroupPrimary?,
        val primaryDeletes: List<String>,
    )

    fun components(links: List<BackupCrossSourceMangaLink>): List<Component> {
        val valid = links.filter { it.groupId.isNotBlank() && it.url.isNotBlank() }
        val byGroup = valid.groupBy { it.groupId }
        val byEdition = valid.groupBy { it.key() }
        if (byEdition.values.none { rows -> rows.any { it.groupId != rows.first().groupId } }) return emptyList()

        val seenGroups = mutableSetOf<String>()
        val seenEditions = mutableSetOf<CrossSourceRecordKey>()
        return buildList {
            for (groupId in byGroup.keys.sorted()) {
                if (!seenGroups.add(groupId)) continue
                val groups = mutableSetOf(groupId)
                val members = mutableListOf<BackupCrossSourceMangaLink>()
                val pending = ArrayDeque(listOf(groupId))
                while (pending.isNotEmpty()) {
                    for (link in byGroup.getValue(pending.removeFirst())) {
                        members += link
                        if (!seenEditions.add(link.key())) continue
                        for (other in byEdition.getValue(link.key())) {
                            if (seenGroups.add(other.groupId)) {
                                groups += other.groupId
                                pending.addLast(other.groupId)
                            }
                        }
                    }
                }
                if (groups.size > 1) add(Component(groups, members))
            }
        }
    }

    class LiveState(
        links: List<CrossSourceMangaLink>,
        primaries: List<CrossSourceGroupPrimary>,
        localDecisions: List<CrossSourceIdentityDecision>,
        backupDecisions: List<BackupCrossSourceIdentityDecision>,
        journal: List<GroupJournalEntry>,
        private val now: Long,
        private val keptApart: Set<String>,
    ) {
        private val keptApartGroups = keptApart.mapNotNull { key ->
            val ids = key.split(',').toSet()
            ids.takeIf { it.size >= 2 && it.none(String::isBlank) && SameNameGroupPlanner.setKey(it) == key }
        }
        private val byKey = links.associateBy { CrossSourceRecordKey(it.source, it.url) }
        private val byGroup = links.groupBy { it.groupId }
        private val primaryByGroup = primaries.associateBy { it.groupId }
        private val decisionsByLeft = (
            localDecisions + backupDecisions.take(CrossSourceIdentityDecisionPolicy.MAX_TRANSFER_ROWS)
                .mapNotNull { CrossSourceIdentityBackupPolicy.decode(it, now) }
            ).groupBy { it.pair }.values
            .map { it.reduce(CrossSourceIdentityDecisionPolicy::merge) }
            .groupBy { it.pair.left }
        private val removedAt = buildMap {
            for (entry in journal.asReversed()) {
                if (entry.actionType != GroupJournalActionType.REMOVE_FROM_GROUP &&
                    entry.actionType != GroupJournalActionType.UNGROUP
                ) {
                    continue
                }
                for ((key, prior) in entry.previousLinks) {
                    if (prior != null && key in entry.expectedPostLinks && entry.expectedPostLinks[key] == null) {
                        put(key, entry.timestamp)
                    }
                }
            }
        }

        /** A null plan leaves this conflicting component intact on the device. */
        fun plan(component: Component, incomingPrimaries: List<BackupCrossSourceGroupPrimary>): Write? {
            // A protected pair still blocks a component joined through a third group.
            if (keptApart.isNotEmpty() && (
                    SameNameGroupPlanner.setKey(component.groupIds) in keptApart ||
                        keptApartGroups.any { ids -> ids.count { it in component.groupIds } >= 2 }
                    )
            ) {
                return null
            }
            val winner = component.winner
            val original = component.links.groupBy { it.key() }
            val newest = original.mapValues { (_, rows) ->
                rows.minWith(
                    compareByDescending<BackupCrossSourceMangaLink> { it.updatedAt }
                        .thenBy { it.groupId }.thenBy { it.title },
                )
            }
            if (component.groupIds.any { id ->
                    byGroup[id].orEmpty().any { CrossSourceRecordKey(it.source, it.url) !in newest }
                }
            ) {
                return null
            }

            for ((key, row) in newest) {
                val live = byKey[key]
                if (live != null && (
                        live.updatedAt > row.updatedAt ||
                            (live.updatedAt == row.updatedAt && live.groupId !in component.groupIds)
                        )
                ) {
                    return null
                }
                val removed = removedAt[RatedLinkKey(key.source, key.url)]
                if (live == null && removed != null && removed >= row.updatedAt) return null
                if (decisionsByLeft[key].orEmpty().any { decision ->
                        val other = newest[decision.pair.right] ?: return@any false
                        val deletedAt = decision.deletedAt
                        if (deletedAt != null) {
                            deletedAt >= minOf(row.updatedAt, other.updatedAt)
                        } else {
                            decision.decision == CrossSourceIdentityDecisionValue.USER_REJECTED ||
                                CrossSourceIdentityReasonCode.USER_REJECTION in decision.reasonCodes
                        }
                    }
                ) {
                    return null
                }
            }

            val primaryDeletes = (component.groupIds - winner).toMutableSet()
            val linkWrites = newest.mapNotNull { (key, row) ->
                val live = byKey[key]
                if (live?.groupId == winner && live.updatedAt == row.updatedAt) return@mapNotNull null
                if (live != null && live.groupId != winner) {
                    val primary = primaryByGroup[live.groupId]
                    if (primary?.source == live.source && primary.url == live.url) primaryDeletes += live.groupId
                }
                CrossSourceMangaLink(row.source, row.url, winner, row.title, live?.createdAt ?: now, row.updatedAt)
            }
            val candidates = incomingPrimaries.asSequence()
                .filter(CrossSourceGroupPrimaryRestorePolicy::isValid)
                .filter { primary ->
                    original[CrossSourceRecordKey(primary.source, primary.url)].orEmpty().any { it.groupId == primary.groupId }
                }
                .map { CrossSourceGroupPrimary(it.groupId, it.source, it.url, it.updatedAt) } +
                component.groupIds.asSequence().mapNotNull(primaryByGroup::get)
                    .filter { byKey[CrossSourceRecordKey(it.source, it.url)]?.groupId == it.groupId }
            val primary = candidates.minWithOrNull(
                compareByDescending<CrossSourceGroupPrimary> { it.updatedAt }
                    .thenBy { it.groupId != winner }.thenBy { it.groupId }.thenBy { it.source }.thenBy { it.url },
            )?.copy(groupId = winner)
            val livePrimary = primaryByGroup[winner]
            val primaryWrite = primary?.takeIf {
                livePrimary == null || CrossSourceRecordKey(livePrimary.source, livePrimary.url) !in newest ||
                    CrossSourceGroupPrimaryRestorePolicy.shouldRestore(livePrimary.updatedAt, it.updatedAt)
            }
            return Write(linkWrites, primaryWrite, primaryDeletes.filter { it in primaryByGroup }.sorted())
        }
    }

    private fun BackupCrossSourceMangaLink.key() = CrossSourceRecordKey(source, url)
}

package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceMangaLink
import eu.kanade.tachiyomi.data.backup.models.BackupGroupUnlink
import eu.kanade.tachiyomi.data.backup.models.BackupMangaTaste
import eu.kanade.tachiyomi.data.backup.models.BackupRatingClear
import tachiyomi.domain.taste.model.MangaRating

internal object DriveTasteMerge {
    // Only a complete local capture paired with its successfully applied, taste-enabled
    // baseline can originate removals. Pass null on first sync, opt-in or uncertain coverage.
    // A missing remote row is never evidence of deletion.
    fun merge(base: Backup?, local: Backup, remote: Backup, merged: Backup): Backup {
        val clears = linkedSetOf<BackupRatingClear>()
        val unlinks = linkedSetOf<BackupGroupUnlink>()
        for (snapshot in listOfNotNull(remote, base, local, merged)) {
            clears.addAll(snapshot.backupRatingClears)
            unlinks.addAll(snapshot.backupGroupUnlinks)
        }
        retireRevisions(
            base?.backupMangaTastes.orEmpty().map { it.clear() },
            local.backupMangaTastes.map { it.clear() },
            remote.backupMangaTastes.map { it.clear() },
            base?.backupRatingClears.orEmpty(), remote.backupRatingClears, clears,
            key = { it.source to it.url },
            scope = { it.source to it.url },
            valid = { it.valid() },
            clock = { it.updatedAt },
            tie = { it.rating },
        )
        retireRevisions(
            base?.backupCrossSourceMangaLinks.orEmpty().map { it.unlink() },
            local.backupCrossSourceMangaLinks.map { it.unlink() },
            remote.backupCrossSourceMangaLinks.map { it.unlink() },
            base?.backupGroupUnlinks.orEmpty(), remote.backupGroupUnlinks, unlinks,
            key = { it.source to it.url },
            scope = { Triple(it.source, it.url, it.groupId) },
            valid = { it.valid() },
            clock = { it.updatedAt },
            tie = { it.groupId },
        )
        // Keep history across re-adds. A later edit (even with a slower device clock)
        // does not match the exact removed revision. Never compare device-local manga IDs.
        val removedRatings = clears.filterTo(hashSetOf()) { it.valid() }
        val removedLinks = unlinks.filterTo(hashSetOf()) { it.valid() }
        val ratings = survivors(
            merged.backupMangaTastes,
            local.backupMangaTastes,
            remote.backupMangaTastes,
            { it.source to it.url },
            { it.clear() in removedRatings },
        )
        val links = survivors(
            merged.backupCrossSourceMangaLinks,
            local.backupCrossSourceMangaLinks,
            remote.backupCrossSourceMangaLinks,
            { it.source to it.url },
            { it.unlink() in removedLinks },
        )
        val removedMembers = removedLinks.mapTo(hashSetOf()) { Triple(it.source, it.url, it.groupId) }
        for (link in links) removedMembers.remove(Triple(link.source, link.url, link.groupId))
        return merged.copy(
            backupMangaTastes = ratings,
            backupCrossSourceMangaLinks = links,
            backupCrossSourceGroupPrimaries = merged.backupCrossSourceGroupPrimaries.filterNot {
                Triple(it.source, it.url, it.groupId) in removedMembers
            },
            backupRatingClears = clears.toList(),
            backupGroupUnlinks = unlinks.toList(),
        )
    }

    // History contains observed revisions, never an instruction to delete everything
    // before a timestamp. Keep a predecessor as soon as it is replaced, so clearing a
    // later revision also covers offline replicas that missed the intermediate edit.
    private fun <R : Any, S, V : Comparable<V>> retireRevisions(
        base: List<R>,
        local: List<R>,
        remote: List<R>,
        known: List<R>,
        incoming: List<R>,
        history: MutableSet<R>,
        key: (R) -> Pair<Long, String>,
        scope: (R) -> S,
        valid: (R) -> Boolean,
        clock: (R) -> Long,
        tie: (R) -> V,
    ) {
        val prior = base.groupBy(key)
        val left = local.groupBy(key)
        val right = remote.groupBy(key)
        val seen = known.toHashSet()
        val newClears = incoming.asSequence().filter { valid(it) && it !in seen }
            .groupingBy(scope).fold(0L) { latest, row -> maxOf(latest, clock(row)) }

        for (id in prior.keys + left.keys) {
            // Multiple group rows are overlap evidence. Leave them to the overlap policy.
            val before = prior[id]?.singleOrNull()
            val a = left[id]?.singleOrNull()
            val b = right[id]?.singleOrNull()
            if (id in prior && (before == null || !valid(before))) continue
            if (id in left && (a == null || !valid(a))) continue
            if (id in right && (b == null || !valid(b))) continue

            if (before != null) {
                // Compatibility with snapshots that recorded only the final clear.
                // Require a still-unchanged local baseline, no remote live candidate and
                // new evidence for this exact source, URL and (for unlinks) group.
                val missedEdit = a == before && b == null &&
                    (newClears[scope(before)] ?: 0L) > clock(before)
                if (a == null || (a != before && a !in history) ||
                    (b != null && b != before && b !in history) || missedEdit
                ) {
                    history.add(before)
                }
            }

            // A one-sided edit already retired the unchanged ancestor above. For two
            // distinct live edits at the same clock use a stable value order, independent
            // of uploader, and remember the loser so exact-match replay can converge.
            if (a != null && b != null && a != b && a !in history && b !in history && clock(a) == clock(b)) {
                history.add(if (tie(a) < tie(b)) a else b)
            }
        }
    }

    // The original timestamp merge may have picked a removed revision. Recover the
    // other side's live candidate, preserving overlap evidence within that side.
    private fun <T> survivors(
        merged: List<T>,
        local: List<T>,
        remote: List<T>,
        key: (T) -> Pair<Long, String>,
        removed: (T) -> Boolean,
    ): List<T> {
        val lost = merged.filter(removed).mapTo(hashSetOf(), key)
        if (lost.isEmpty()) return merged
        val live = merged.filterNot(removed).toMutableList()
        for (row in live) lost.remove(key(row))
        for (side in listOf(local, remote)) {
            if (lost.isEmpty()) break
            val found = side.filter { key(it) in lost && !removed(it) }
            live.addAll(found)
            for (row in found) lost.remove(key(row))
        }
        return live
    }

    fun hasPendingRemovals(local: Backup, incoming: Backup): Boolean {
        if (incoming.backupRatingClears.isNotEmpty()) {
            val clears = incoming.backupRatingClears.filterTo(hashSetOf()) { it.valid() }
            if (local.backupMangaTastes.any { it.clear() in clears }) return true
        }
        if (incoming.backupGroupUnlinks.isNotEmpty()) {
            val unlinks = incoming.backupGroupUnlinks.filterTo(hashSetOf()) { it.valid() }
            if (local.backupCrossSourceMangaLinks.any { it.unlink() in unlinks }) return true
        }
        return false
    }

    // Compare live revisions only. A DB capture has no copy of Drive's removal history.
    fun hasPendingChanges(base: Backup?, local: Backup): Boolean {
        if (base == null) return true
        return liveRowsDiffer(base, local) ||
            !base.backupRatingClears.containsAll(local.backupRatingClears) ||
            !base.backupGroupUnlinks.containsAll(local.backupGroupUnlinks)
    }

    fun liveRowsDiffer(a: Backup, b: Backup): Boolean =
        a.backupMangaTastes.mapTo(hashSetOf()) { it.clear() } !=
            b.backupMangaTastes.mapTo(hashSetOf()) { it.clear() } ||
            a.backupCrossSourceMangaLinks.mapTo(hashSetOf()) { it.unlink() } !=
            b.backupCrossSourceMangaLinks.mapTo(hashSetOf()) { it.unlink() }

    private fun BackupMangaTaste.clear() = BackupRatingClear(source, url, rating, updatedAt)
    private fun BackupCrossSourceMangaLink.unlink() = BackupGroupUnlink(source, url, groupId, updatedAt)

    fun BackupRatingClear.valid() =
        source != 0L && url.isNotBlank() && updatedAt > 0L && MangaRating.fromValue(rating) != null

    fun BackupGroupUnlink.valid() =
        source != 0L && url.isNotBlank() && updatedAt > 0L && groupId.isNotBlank()
}

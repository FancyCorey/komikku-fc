package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.AlignedCategories
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.backup.models.alignCategories
import eu.kanade.tachiyomi.data.backup.models.copy
import eu.kanade.tachiyomi.data.backup.models.key
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.model.hasSameRemoteEntry
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK: a retry must see the original rows, including their original category orders.
internal fun BackupManga.snapshotRow() = BackupManga(
    source = source,
    url = url,
    title = title,
    artist = artist,
    author = author,
    description = description,
    genre = genre,
    status = status,
    thumbnailUrl = thumbnailUrl,
    dateAdded = dateAdded,
    viewer = viewer,
    chapters = chapters,
    categories = categories,
    tracking = tracking,
    favorite = favorite,
    chapterFlags = chapterFlags,
    viewer_flags = viewer_flags,
    history = history,
    updateStrategy = updateStrategy,
    lastModifiedAt = lastModifiedAt,
    favoriteModifiedAt = favoriteModifiedAt,
    excludedScanlators = excludedScanlators,
    version = version,
    notes = notes,
    initialized = initialized,
    memo = memo,
    mergedMangaReferences = mergedMangaReferences,
    flatMetadata = flatMetadata,
    customStatus = customStatus,
    customThumbnailUrl = customThumbnailUrl,
    customTitle = customTitle,
    customArtist = customArtist,
    customAuthor = customAuthor,
    customDescription = customDescription,
    customGenre = customGenre,
    hiddenChapters = hiddenChapters,
    savesChapterMarks = savesChapterMarks,
    bookmarkedPages = bookmarkedPages,
)

private class Library(snapshot: Backup?) {
    val rows = snapshot?.backupManga.orEmpty().associateBy { it.source to it.url }
    val categories = snapshot?.backupCategories.orEmpty().associateBy { it.order }
    fun memberships(row: BackupManga?) = row?.categories.orEmpty().mapNotNull { categories[it]?.key }.toSet()
}

// Older backups store the reading mode in viewer instead of viewer_flags.
internal fun BackupManga.sameDisplayFlags(other: BackupManga): Boolean =
    chapterFlags == other.chapterFlags && (viewer_flags ?: viewer) == (other.viewer_flags ?: other.viewer)

internal object DriveMerge {
    // Reading mode and chapter sort. If both devices changed one, the shared value wins, as for app
    // settings. Failing here would block every later sync until both devices happened to match.
    private fun <T> display(base: T, local: T, remote: T): T = if (remote == base) local else remote

    private fun notes(base: String, local: String, remote: String): String = when {
        local == remote || remote == base -> local
        local == base -> remote
        else -> throw DriveFailure(DriveIssue.NOTES)
    }

    private fun preferences(
        base: List<BackupPreference>,
        local: List<BackupPreference>,
        remote: List<BackupPreference>,
    ): List<BackupPreference> {
        val before = base.associateBy { it.key }
        val here = local.associateBy { it.key }
        val there = remote.associateBy { it.key }
        return (here.keys + there.keys).mapNotNull { key ->
            val a = here[key]
            val b = there[key]
            when {
                a == null -> b
                b == null || a == b || b == before[key] -> a
                a == before[key] -> b
                // Both edited the same key. The shared value wins, with the local copy in recovery.
                else -> b
            }
        }
    }

    private fun sources(base: Backup?, local: Backup, remote: Backup): List<BackupSourcePreferences> {
        val old = base?.backupSourcePreferences.orEmpty().associateBy { it.sourceKey }
        val a = local.backupSourcePreferences.associateBy { it.sourceKey }
        val b = remote.backupSourcePreferences.associateBy { it.sourceKey }
        return (a.keys + b.keys).map { key ->
            BackupSourcePreferences(key, preferences(old[key]?.prefs.orEmpty(), a[key]?.prefs.orEmpty(), b[key]?.prefs.orEmpty()))
        }
    }

    fun merge(
        base: Backup?,
        local: Backup,
        remote: Backup,
        sections: Backup,
        options: SyncSettings,
        priorLocal: Backup? = null,
        pendingBookmarks: Map<Pair<Long, String>, Set<String>> = emptyMap(),
        pendingMarks: Map<Pair<Long, String>, DriveJournal.PendingMarks> = emptyMap(),
        restartStatus: (Long, Long, Long) -> Boolean = ::isTrackerRestartStatus,
    ): Backup {
        // KMK: agree on where each category belongs, then match them by main category and name
        val aligned = if (options.categories) alignCategories(base, local, remote) else AlignedCategories(base, local, remote)
        val base = aligned.base
        val local = aligned.local
        val remote = aligned.remote
        val old = Library(base)
        val captured = Library(priorLocal)
        val a = Library(local)
        val b = Library(remote)
        val categories = if (!options.categories) {
            remote.backupCategories
        } else {
            val ids = mutableSetOf<Long>()
            var nextId = 1L
            val used = mutableSetOf<Long>()
            var next = 0L
            (remote.backupCategories + local.backupCategories).distinctBy { it.key }.map { category ->
                val order = if (used.add(category.order)) {
                    category.order
                } else {
                    while (!used.add(next)) next++
                    next
                }
                val id = if (ids.add(category.id)) {
                    category.id
                } else {
                    while (!ids.add(nextId)) nextId++
                    nextId
                }
                category.copy(order = order, id = id)
            }
        }
        // A missing category can be a local deletion or rename. Never recreate it locally or
        // use its absence to erase the other device's memberships.
        val absent = base?.backupCategories.orEmpty().map { it.key }.toSet() - local.backupCategories.map { it.key }.toSet()
        val orders = categories.associate { it.key to it.order }
        val rows = if (!options.libraryEntries) {
            remote.backupManga
        } else {
            (a.rows.keys + b.rows.keys).map { key ->
                val left = a.rows[key]
                val right = b.rows[key]
                val prior = old.rows[key]
                if (left == null) return@map checkNotNull(right).snapshotRow()
                val row = if (right == null || left.version > right.version) left.snapshotRow() else right.snapshotRow()
                if (right != null) {
                    val membership = when {
                        left.favoriteModifiedAt == null && !left.favorite -> right
                        right.favoriteModifiedAt == null && !right.favorite -> left
                        prior != null && left.sameEvent(prior) -> right
                        prior != null && right.sameEvent(prior) -> left
                        (left.favoriteModifiedAt ?: 0L) > (right.favoriteModifiedAt ?: 0L) -> left
                        else -> right
                    }
                    if (prior == null) {
                        if (left.notes.isNotEmpty() && right.notes.isNotEmpty() && left.notes != right.notes) {
                            throw DriveFailure(DriveIssue.NOTES)
                        }
                        row.notes = left.notes.ifEmpty { right.notes }
                        val tiedDisplayChange = left.version == right.version && !left.sameDisplayFlags(right)
                        if ((left.notes != right.notes || tiedDisplayChange) && row.version < Long.MAX_VALUE) {
                            row.version++
                        }
                    } else {
                        row.notes = notes(prior.notes, left.notes, right.notes)
                        row.chapterFlags = display(prior.chapterFlags, left.chapterFlags, right.chapterFlags)
                        row.viewer_flags = display(
                            prior.viewer_flags ?: prior.viewer,
                            left.viewer_flags ?: left.viewer,
                            right.viewer_flags ?: right.viewer,
                        )
                        row.memo = when {
                            left.memo.contentEquals(right.memo) || right.memo.contentEquals(prior.memo) -> left.memo
                            left.memo.contentEquals(prior.memo) -> right.memo
                            // The extension owns this data and can fetch it again.
                            else -> row.memo
                        }
                        if (listOf(left, right).any {
                                it.version >= row.version && (
                                    it.notes != row.notes || !it.memo.contentEquals(row.memo) ||
                                        !it.sameDisplayFlags(row)
                                    )
                            }
                        ) {
                            row.version = maxOf(left.version, right.version) + 1
                        }
                    }
                    row.favorite = membership.favorite
                    row.favoriteModifiedAt = membership.favoriteModifiedAt
                    row.dateAdded = membership.dateAdded
                }
                row.categories = if (!options.categories) {
                    right?.categories.orEmpty()
                } else {
                    val before = old.memberships(prior)
                    val here = a.memberships(left)
                    val there = b.memberships(right)
                    val selected = if (right == null) {
                        here
                    } else {
                        (here + there).filter {
                            it !in before || ((it in here || it in absent) && it in there)
                        }
                    }
                    selected.mapNotNull { orders[it] }
                }
                row.chapters = when {
                    !options.chapters -> right?.chapters.orEmpty()
                    right == null -> left.chapters
                    else -> DriveChapterMerge.merge(
                        prior?.chapters.orEmpty(),
                        left.chapters,
                        right.chapters,
                        captured.rows[key]?.chapters.orEmpty(),
                        pendingBookmarks[key].orEmpty(),
                    )
                }
                if (right != null) {
                    if (options.chapters) {
                        // Hiding a chapter, bookmarking a page or undoing that on one device counts for both. An older version says nothing.
                        fun <T> merged(pending: Set<T>, marks: (BackupManga) -> List<T>): Set<T> {
                            val before = prior?.let(marks).orEmpty().toSet()
                            val here = if (left.savesChapterMarks) marks(left).toSet() else before
                            val there = if (right.savesChapterMarks) marks(right).toSet() else before
                            val capture = captured.rows[key]?.takeIf { left.savesChapterMarks && it.savesChapterMarks }
                                ?.let(marks)?.toSet()
                            // A reversal since an interrupted upload wins only for the marks edited here.
                            return (here + there).filterTo(linkedSetOf()) { mark ->
                                if (capture != null && ((mark in capture) != (mark in here) || mark in pending)) {
                                    mark in here
                                } else {
                                    mark !in before || (mark in here && mark in there)
                                }
                            }
                        }
                        val urls = row.chapters.map { it.url }
                        val pending = pendingMarks[key]
                        val hidden = merged(pending?.hidden.orEmpty()) { it.hiddenChapters }
                        row.hiddenChapters = urls.filter { it in hidden }
                        val known = urls.toSet()
                        row.bookmarkedPages = merged(pending?.pages.orEmpty()) { it.bookmarkedPages }.filter { it.url in known }
                        row.savesChapterMarks = left.savesChapterMarks || right.savesChapterMarks
                    } else {
                        row.hiddenChapters = right.hiddenChapters
                        row.bookmarkedPages = right.bookmarkedPages
                        row.savesChapterMarks = right.savesChapterMarks
                    }
                }
                row.history = if (!options.history) {
                    right?.history.orEmpty()
                } else {
                    (left.history + right?.history.orEmpty()).groupBy { it.url }.values.map { records ->
                        records.maxBy { it.lastRead }.copy(readDuration = records.maxOf { it.readDuration })
                    }
                }
                row.tracking = if (!options.tracking) {
                    right?.tracking.orEmpty()
                } else {
                    (left.tracking + right?.tracking.orEmpty()).groupBy { it.syncId }.values.map { records ->
                        val first = records.first().getTrackImpl()
                        if (records.drop(1).any { !first.hasSameRemoteEntry(it.getTrackImpl()) }) {
                            throw DriveFailure(DriveIssue.TRACKER)
                        }
                        val localTrack = left.tracking.singleOrNull { it.syncId == first.trackerId.toInt() }
                        val remoteTrack = right?.tracking?.singleOrNull { it.syncId == first.trackerId.toInt() }
                        val selected = if (localTrack != null && remoteTrack != null) {
                            mergeTrackerProgress(
                                prior?.tracking?.singleOrNull { it.syncId == localTrack.syncId },
                                localTrack,
                                remoteTrack,
                                restartStatus,
                            )
                        } else {
                            records.maxBy { it.lastChapterRead }
                        }
                        selected.copy(
                            startedReadingDate = selected.startedReadingDate.takeIf { it > 0L }
                                ?: records.map { it.startedReadingDate }.filter { it > 0L }.minOrNull() ?: 0L,
                            finishedReadingDate = selected.finishedReadingDate.takeIf { it > 0L }
                                ?: records.map { it.finishedReadingDate }.filter { it > 0L }.minOrNull() ?: 0L,
                        )
                    }
                }
                row
            }
        }
        val app = if (options.appSettings) {
            fun normalized(snapshot: Backup) = DrivePreferences.translate(
                snapshot.backupPreferences,
                snapshot.backupCategories,
                categories,
            )
            val ordinaryPreferences = preferences(
                base?.let(::normalized).orEmpty().filterNot { DrivePreferences.isCategoryRule(it.key) },
                normalized(local).filterNot { DrivePreferences.isCategoryRule(it.key) },
                remote.backupPreferences.filterNot { DrivePreferences.isCategoryRule(it.key) },
            )
            val categoryRules = if (options.categories) {
                DrivePreferences.mergeCategoryRules(base, local, remote, categories)
            } else {
                remote.backupPreferences.filter { DrivePreferences.isCategoryRule(it.key) }
            }
            ordinaryPreferences + categoryRules
        } else {
            remote.backupPreferences
        }
        val ordinary = sections.copy(
            backupManga = rows,
            backupCategories = categories,
            backupPreferences = app,
            backupSourcePreferences = if (options.sourceSettings) sources(base, local, remote) else remote.backupSourcePreferences,
        )
        return SyncBackupPolicy.withRemoteSections(ordinary, remote, sections, options.tasteProfile)
    }

    fun forDevice(snapshot: Backup, previous: Set<String>, local: Backup): Backup {
        if (previous.isEmpty()) return snapshot
        val deleted = previous - local.backupCategories.map { it.key }.toSet()
        // A main category comes back if another device put something new in it
        val removed = deleted - snapshot.backupCategories.filterNot { it.key in deleted }.mapNotNull { it.parent }.toSet()
        if (removed.isEmpty()) return snapshot
        val hiddenOrders = snapshot.backupCategories.filter { it.key in removed }.mapTo(hashSetOf()) { it.order }
        return snapshot.copy(
            backupCategories = snapshot.backupCategories.filterNot { it.key in removed },
            backupManga = snapshot.backupManga.map { row ->
                if (row.categories.none { it in hiddenOrders }) {
                    row
                } else {
                    row.snapshotRow().apply {
                        categories = row.categories.filterNot { it in hiddenOrders }
                    }
                }
            },
        )
    }

    private fun mergeTrackerProgress(
        baseline: BackupTracking?,
        local: BackupTracking,
        remote: BackupTracking,
        restartStatus: (Long, Long, Long) -> Boolean,
    ): BackupTracking {
        fun BackupTracking.isRestartOf(completed: BackupTracking): Boolean =
            getTrackImpl().isDriveRestartOf(completed.getTrackImpl(), restartStatus)

        // The peer still has the last completed progress. Prefer the known local restart.
        if (baseline != null &&
            remote.status == baseline.status && remote.lastChapterRead == baseline.lastChapterRead &&
            remote.getTrackImpl().hasSameRemoteEntry(baseline.getTrackImpl()) && local.isRestartOf(baseline)
        ) {
            return local
        }
        // Restore can only advance an existing tracker link. Keep the shared restart and ask the stale
        // device to refresh its tracker before accepting this snapshot. Without a baseline, ordering is ambiguous.
        if (remote.isRestartOf(local) || local.isRestartOf(remote)) throw DriveFailure(DriveIssue.TRACKER)
        return if (remote.lastChapterRead > local.lastChapterRead) remote else local
    }

    private fun BackupManga.sameEvent(other: BackupManga) =
        favorite == other.favorite && favoriteModifiedAt == other.favoriteModifiedAt
}

internal fun Track.isDriveRestartOf(
    completed: Track,
    restartStatus: (Long, Long, Long) -> Boolean = ::isTrackerRestartStatus,
): Boolean =
    remoteId > 0 && lastChapterRead.isFinite() && completed.lastChapterRead.isFinite() &&
        lastChapterRead >= 0 && lastChapterRead < completed.lastChapterRead && status != completed.status &&
        hasSameRemoteEntry(completed) && restartStatus(trackerId, status, completed.status)

private fun isTrackerRestartStatus(syncId: Long, status: Long, completed: Long): Boolean {
    val tracker = Injekt.get<TrackerManager>().get(syncId) ?: return false
    if (tracker is EnhancedTracker || tracker.getCompletionStatus() != completed) return false
    val restart = tracker.getRereadingStatus().takeIf { it > 0 } ?: tracker.getReadingStatus()
    return restart == status
}

package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import tachiyomi.domain.track.model.hasSameRemoteEntry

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
)

private class Library(snapshot: Backup?) {
    val rows = snapshot?.backupManga.orEmpty().associateBy { it.source to it.url }
    val categories = snapshot?.backupCategories.orEmpty().associateBy { it.order }
    fun memberships(row: BackupManga?) = row?.categories.orEmpty().mapNotNull { categories[it]?.name }.toSet()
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
    ): Backup {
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
            (remote.backupCategories + local.backupCategories).distinctBy { it.name }.map { category ->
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
                BackupCategory(category.name, order, id, category.flags, category.hidden)
            }
        }
        // A missing category can be a local deletion or rename. Never recreate it locally or
        // use its absence to erase the other device's memberships.
        val absent = base?.backupCategories.orEmpty().map { it.name }.toSet() - local.backupCategories.map { it.name }.toSet()
        val orders = categories.associate { it.name to it.order }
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
                        row.viewer_flags = display(prior.viewer_flags, left.viewer_flags, right.viewer_flags)
                        row.memo = when {
                            left.memo.contentEquals(right.memo) || right.memo.contentEquals(prior.memo) -> left.memo
                            left.memo.contentEquals(prior.memo) -> right.memo
                            else -> throw DriveFailure(DriveIssue.CONFLICT)
                        }
                        if (listOf(left, right).any {
                                it.version >= row.version && (
                                    it.notes != row.notes || !it.memo.contentEquals(row.memo) ||
                                        it.chapterFlags != row.chapterFlags || it.viewer_flags != row.viewer_flags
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
                        records.maxBy { it.lastChapterRead }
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
            preferences(base?.let(::normalized).orEmpty(), normalized(local), remote.backupPreferences)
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
        val removed = previous - local.backupCategories.map { it.name }.toSet()
        if (removed.isEmpty()) return snapshot
        val hiddenOrders = snapshot.backupCategories.filter { it.name in removed }.mapTo(hashSetOf()) { it.order }
        return snapshot.copy(
            backupCategories = snapshot.backupCategories.filterNot { it.name in removed },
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

    private fun BackupManga.sameEvent(other: BackupManga) =
        favorite == other.favorite && favoriteModifiedAt == other.favoriteModifiedAt
}

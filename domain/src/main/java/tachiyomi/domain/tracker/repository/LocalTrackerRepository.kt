package tachiyomi.domain.tracker.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkList
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.model.LocalTrackerBackupData
import tachiyomi.domain.tracker.model.LocalTrackerBackupSnapshot

interface LocalTrackerRepository {
    fun getAllWorksAsFlow(): Flow<List<LocalTrackedWork>>

    /** Materializes the local tracker graph for backup within one database snapshot. */
    suspend fun getBackupSnapshot(): List<LocalTrackerBackupSnapshot>

    suspend fun getBackupData(): LocalTrackerBackupData = LocalTrackerBackupData(getBackupSnapshot())

    /** Imports untrack choices for unbound identities and returns all active exclusions for restore. */
    suspend fun restoreBackupExclusions(exclusions: Set<Pair<Long, String>>): Set<Pair<Long, String>> {
        check(exclusions.isEmpty()) { "Local tracking exclusion restore is not supported by this repository" }
        return emptySet()
    }

    suspend fun getWork(id: String): LocalTrackedWork?

    suspend fun upsertWork(work: LocalTrackedWork)

    /** Updates inherited progress without allowing an older snapshot to replace newer progress. */
    suspend fun upsertInheritedWork(work: LocalTrackedWork) {
        upsertWork(work)
    }

    suspend fun deleteWork(id: String)

    /**
     * Untracks one source identity and excludes it from automatic Local attachment. An explicit
     * binding to a different work makes this confirmation stale and returns false.
     */
    suspend fun untrackSource(source: Long, url: String, expectedWorkId: String): Boolean {
        error("Per-manga Local untracking is not supported by this repository")
    }

    /** An explicit source binding takes precedence over an earlier removal. */
    suspend fun isLocalTrackingExcluded(source: Long, url: String): Boolean = false

    /** Consolidates one local work into another as one atomic database operation. */
    suspend fun consolidateWork(canonicalId: String, duplicateId: String) {
        error("Local tracker work consolidation is not supported by this repository")
    }

    /**
     * Atomically gives selected versions of shared works independent trackers, preserving saved
     * aggregate and source progress, metadata and lists. Untracked and single-source works are no-ops.
     */
    suspend fun separateSources(sources: Set<Pair<Long, String>>, now: Long) {
        error("Local tracker source separation is not supported by this repository")
    }

    suspend fun getSources(workId: String): List<LocalTrackedWorkSource>

    /** Returns all source bindings in one query for read-only lookup use cases. */
    suspend fun getAllSources(): List<LocalTrackedWorkSource>

    suspend fun getWorkIdBySourceUrl(source: Long, url: String): String?

    /** Returns the requested (source, URL) pairs that have a local-tracker binding. */
    suspend fun getTrackedSourceKeys(keys: Set<Pair<Long, String>>): Set<Pair<Long, String>> =
        keys.filterTo(mutableSetOf()) { (source, url) -> getWorkIdBySourceUrl(source, url) != null }

    fun observeWorkIdBySourceUrl(source: Long, url: String): Flow<String?>

    suspend fun recordProgress(
        workId: String,
        source: Long,
        chapterNumber: Double?,
        chapterUrl: String,
        chapterLabel: String,
        progressAt: Long,
    )

    suspend fun recordPendingProgress(
        workId: String,
        source: Long,
        chapterNumber: Double,
        chapterLabel: String,
        progressAt: Long,
    )

    suspend fun upsertSource(source: LocalTrackedWorkSource)

    /** Saves one standalone Local folder and updates the same work on subsequent requests. */
    suspend fun saveStandaloneLocalTracking(work: LocalTrackedWork, source: LocalTrackedWorkSource) {
        error("Standalone Local tracking is not supported by this repository")
    }

    /** Applies a migrated source relationship and dependent progress/work update as one unit. */
    suspend fun migrateSourceRelationship(
        source: LocalTrackedWorkSource,
        progress: LocalTrackedWorkSourceProgress?,
        work: LocalTrackedWork?,
    ) {
        work?.let { upsertWork(it) }
        upsertSource(source)
        progress?.let { upsertSourceProgress(it) }
    }

    suspend fun deleteSource(workId: String, source: Long, url: String)

    suspend fun getSourceProgress(workId: String, source: Long, url: String): LocalTrackedWorkSourceProgress?

    /** Returns progress rows for every source currently attached to a local work. */
    suspend fun getSourceProgressForWork(workId: String): List<LocalTrackedWorkSourceProgress> =
        getSources(workId).mapNotNull { source ->
            getSourceProgress(workId, source.source, source.url)
        }

    suspend fun upsertSourceProgress(progress: LocalTrackedWorkSourceProgress)

    suspend fun recordSourceProgress(progress: LocalTrackedWorkSourceProgress)

    suspend fun deleteSourceProgress(workId: String, source: Long, url: String)

    suspend fun setInheritanceOptedOut(workId: String, source: Long, url: String, optedOut: Boolean, updatedAt: Long)

    suspend fun getLists(workId: String): List<String>

    suspend fun replaceLists(workId: String, lists: List<String>)

    /** Returns list membership with its original creation time for lossless backup/restore. */
    suspend fun getListEntries(workId: String): List<LocalTrackedWorkList> =
        getLists(workId).map { LocalTrackedWorkList(name = it, createdAt = System.currentTimeMillis()) }

    /** Replaces list membership while preserving each entry's creation time. */
    suspend fun replaceListEntries(workId: String, lists: List<LocalTrackedWorkList>) {
        replaceLists(workId, lists.map { it.name })
    }
}

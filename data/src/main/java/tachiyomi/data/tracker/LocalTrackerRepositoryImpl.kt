package tachiyomi.data.tracker

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkList
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.model.LocalTrackerBackupData
import tachiyomi.domain.tracker.model.LocalTrackerBackupSnapshot
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import java.util.UUID

// Keep the source and URL bind parameters below SQLite's 999-variable limit.
private const val TRACKED_SOURCE_URL_BATCH_SIZE = 500

class LocalTrackerRepositoryImpl(
    private val handler: DatabaseHandler,
) : LocalTrackerRepository {
    private val standaloneTrackingLock = Mutex()

    override fun getAllWorksAsFlow(): Flow<List<LocalTrackedWork>> = handler.subscribeToList {
        local_trackerQueries.getAllWorks(localTrackedWorkMapper)
    }

    override suspend fun getBackupSnapshot(): List<LocalTrackerBackupSnapshot> =
        handler.await(inTransaction = true) { readBackupWorks() }

    override suspend fun getBackupData(): LocalTrackerBackupData = handler.await(inTransaction = true) {
        LocalTrackerBackupData(readBackupWorks(), readActiveExclusions())
    }

    private fun Database.readBackupWorks(): List<LocalTrackerBackupSnapshot> {
        val queries = local_trackerQueries
        val works = queries.getAllWorks(localTrackedWorkMapper).executeAsList()
        val sourcesByWork = queries.getAllSources(localTrackedWorkSourceMapper).executeAsList().groupBy { it.workId }
        val progressByWork = queries.getAllAttachedSourceProgress(localTrackedWorkSourceProgressMapper)
            .executeAsList()
            .groupBy { it.workId }
        val listsByWork = queries.getAllListEntries().executeAsList().groupBy { it.work_id }
        return works.map { work ->
            LocalTrackerBackupSnapshot(
                work = work,
                sources = sourcesByWork[work.id].orEmpty(),
                sourceProgress = progressByWork[work.id].orEmpty(),
                lists = listsByWork[work.id].orEmpty().map { LocalTrackedWorkList(it.list_name, it.created_at) },
            )
        }
    }

    override suspend fun restoreBackupExclusions(exclusions: Set<Pair<Long, String>>): Set<Pair<Long, String>> =
        handler.await(inTransaction = true) {
            val queries = local_trackerQueries
            exclusions.forEach { (source, url) -> queries.restoreLocalTrackingExclusion(source, url) }
            readActiveExclusions()
        }

    private fun Database.readActiveExclusions(): Set<Pair<Long, String>> =
        local_trackerQueries.getActiveLocalTrackingExclusions { source, url -> source to url }.executeAsList().toSet()

    override suspend fun getWork(id: String): LocalTrackedWork? = handler.awaitOneOrNull {
        local_trackerQueries.getWork(id, localTrackedWorkMapper)
    }

    override suspend fun upsertWork(work: LocalTrackedWork) {
        require(work.id.isNotBlank())
        require(work.title.isNotBlank())
        require(work.normalizedTitle.isNotBlank())
        require(work.createdAt > 0L && work.updatedAt >= work.createdAt)
        handler.await {
            local_trackerQueries.upsertWork(
                id = work.id,
                title = work.title,
                normalizedTitle = work.normalizedTitle,
                status = work.status.name,
                lastChapterSource = work.lastChapterSource,
                lastChapterNumber = work.lastChapterNumber,
                lastChapterUrl = work.lastChapterUrl,
                lastChapterLabel = work.lastChapterLabel,
                lastProgressAt = work.lastProgressAt,
                score = work.score,
                startDate = work.startDate,
                finishDate = work.finishDate,
                createdAt = work.createdAt,
                updatedAt = work.updatedAt,
            )
        }
    }

    override suspend fun upsertInheritedWork(work: LocalTrackedWork) {
        require(work.id.isNotBlank())
        require(work.title.isNotBlank())
        require(work.normalizedTitle.isNotBlank())
        require(work.createdAt > 0L && work.updatedAt >= work.createdAt)
        handler.await(inTransaction = true) {
            local_trackerQueries.upsertInheritedWork(
                id = work.id,
                title = work.title,
                normalizedTitle = work.normalizedTitle,
                status = work.status.name,
                lastChapterSource = work.lastChapterSource,
                lastChapterUrl = work.lastChapterUrl,
                lastChapterNumber = work.lastChapterNumber,
                lastChapterLabel = work.lastChapterLabel,
                lastProgressAt = work.lastProgressAt,
                score = work.score,
                startDate = work.startDate,
                finishDate = work.finishDate,
                createdAt = work.createdAt,
                updatedAt = work.updatedAt,
            )
        }
    }

    override suspend fun isLocalTrackingExcluded(source: Long, url: String): Boolean = handler.awaitOne {
        local_trackerQueries.isLocalTrackingExcluded(source, url)
    }

    override suspend fun untrackSource(source: Long, url: String, expectedWorkId: String): Boolean =
        handler.await(inTransaction = true) {
            val workId = local_trackerQueries.getWorkIdBySourceUrl(source, url).executeAsOneOrNull()
            if (workId != null && workId != expectedWorkId) return@await false
            local_trackerQueries.excludeLocalTracking(source, url)
            if (workId != null) {
                local_trackerQueries.deleteSourceProgress(workId, source, url)
                local_trackerQueries.deleteSource(workId, source, url)
                if (local_trackerQueries.getSources(workId).executeAsList().isEmpty()) {
                    local_trackerQueries.deleteWorkSourceProgress(workId)
                    local_trackerQueries.deleteLists(workId)
                    local_trackerQueries.deleteWork(workId)
                }
            }
            true
        }

    override suspend fun deleteWork(id: String) {
        handler.await(inTransaction = true) {
            // Keep deletion deterministic even when a test/restore SQLite driver does not enable
            // foreign-key enforcement; the local tracker owns all three tables together.
            local_trackerQueries.deleteSources(id)
            local_trackerQueries.deleteWorkSourceProgress(id)
            local_trackerQueries.deleteLists(id)
            local_trackerQueries.deleteWork(id)
        }
    }

    override suspend fun consolidateWork(canonicalId: String, duplicateId: String) {
        require(canonicalId.isNotBlank() && duplicateId.isNotBlank() && canonicalId != duplicateId)
        handler.await(inTransaction = true) {
            val canonical = local_trackerQueries.getWork(canonicalId, localTrackedWorkMapper).executeAsOneOrNull()
                ?: return@await
            val duplicate = local_trackerQueries.getWork(duplicateId, localTrackedWorkMapper).executeAsOneOrNull()
                ?: return@await
            val duplicateSources = local_trackerQueries.getSources(duplicateId, localTrackedWorkSourceMapper).executeAsList()

            duplicateSources.forEach { source ->
                val canonicalWorkId = local_trackerQueries
                    .getWorkIdBySourceUrl(source.source, source.url)
                    .executeAsOneOrNull()
                val progress = local_trackerQueries
                    .getSourceProgress(duplicateId, source.source, source.url, localTrackedWorkSourceProgressMapper)
                    .executeAsOneOrNull()
                val canonicalProgress = if (canonicalWorkId == canonicalId) {
                    local_trackerQueries
                        .getSourceProgress(canonicalId, source.source, source.url, localTrackedWorkSourceProgressMapper)
                        .executeAsOneOrNull()
                } else {
                    null
                }

                // The global identity index prevents attaching the copied row while the
                // duplicate still owns it. Snapshot dependents, move the source, then restore
                // the best progress row; the surrounding transaction provides rollback.
                local_trackerQueries.deleteSourceProgress(duplicateId, source.source, source.url)
                local_trackerQueries.deleteSource(duplicateId, source.source, source.url)
                if (canonicalWorkId != canonicalId) {
                    local_trackerQueries.upsertSource(
                        workId = canonicalId,
                        source = source.source,
                        url = source.url,
                        title = source.title,
                        confidence = source.confidence.toLong(),
                        confirmation = source.confirmation.name,
                        inheritanceOptedOut = if (source.inheritanceOptedOut) 1L else 0L,
                        createdAt = source.createdAt,
                        updatedAt = source.updatedAt,
                    )
                } else if (canonicalWorkId == canonicalId && source.inheritanceOptedOut) {
                    // An opt-out is user intent; never lose it while folding duplicate rows.
                    local_trackerQueries.setInheritanceOptedOut(
                        optedOut = 1L,
                        updatedAt = maxOf(source.updatedAt, canonical.updatedAt),
                        workId = canonicalId,
                        source = source.source,
                        url = source.url,
                    )
                }

                val progressShouldWin = progress != null && (
                    canonicalProgress == null ||
                        compareProgress(progress, canonicalProgress) > 0
                    )
                if (progressShouldWin) {
                    local_trackerQueries.upsertSourceProgress(
                        workId = canonicalId,
                        source = progress.source,
                        url = progress.url,
                        chapterNumber = progress.chapterNumber,
                        chapterUrl = progress.chapterUrl,
                        chapterLabel = progress.chapterLabel,
                        progressAt = progress.progressAt,
                        inheritedFromSource = progress.inheritedFromSource,
                        inheritedFromUrl = progress.inheritedFromUrl,
                        updatedAt = progress.updatedAt,
                    )
                }
            }

            local_trackerQueries.getListEntries(duplicateId).executeAsList().forEach { entry ->
                local_trackerQueries.insertList(
                    workId = canonicalId,
                    listName = entry.list_name,
                    normalizedName = entry.list_name.lowercase(),
                    createdAt = entry.created_at,
                )
            }

            val latest = listOf(canonical, duplicate).maxBy { it.updatedAt }
            val latestProgress = listOf(canonical, duplicate)
                .filter { it.lastProgressAt != null }
                .maxWithOrNull(compareBy({ it.lastChapterNumber ?: Double.NEGATIVE_INFINITY }, { it.lastProgressAt!! }))
            val merged = latest.copy(
                id = canonicalId,
                lastChapterSource = latestProgress?.lastChapterSource,
                lastChapterNumber = latestProgress?.lastChapterNumber,
                lastChapterUrl = latestProgress?.lastChapterUrl,
                lastChapterLabel = latestProgress?.lastChapterLabel,
                lastProgressAt = latestProgress?.lastProgressAt,
                score = listOf(canonical, duplicate).filter { it.score != null }
                    .maxByOrNull { it.updatedAt }?.score,
                startDate = listOfNotNull(canonical.startDate, duplicate.startDate).minOrNull(),
                finishDate = listOfNotNull(canonical.finishDate, duplicate.finishDate).maxOrNull(),
                createdAt = minOf(canonical.createdAt, duplicate.createdAt),
                updatedAt = maxOf(canonical.updatedAt, duplicate.updatedAt),
            )
            local_trackerQueries.upsertWork(
                id = merged.id,
                title = merged.title,
                normalizedTitle = merged.normalizedTitle,
                status = merged.status.name,
                lastChapterSource = merged.lastChapterSource,
                lastChapterUrl = merged.lastChapterUrl,
                lastChapterNumber = merged.lastChapterNumber,
                lastChapterLabel = merged.lastChapterLabel,
                lastProgressAt = merged.lastProgressAt,
                score = merged.score,
                startDate = merged.startDate,
                finishDate = merged.finishDate,
                createdAt = merged.createdAt,
                updatedAt = merged.updatedAt,
            )
            local_trackerQueries.deleteSources(duplicateId)
            local_trackerQueries.deleteWorkSourceProgress(duplicateId)
            local_trackerQueries.deleteLists(duplicateId)
            earlier_tracking_valuesQueries.moveToWork(canonicalId, duplicateId)
            local_trackerQueries.deleteWork(duplicateId)
        }
    }

    override suspend fun separateSources(sources: Set<Pair<Long, String>>, now: Long) {
        if (sources.isEmpty()) return
        require(now > 0L)
        handler.await(inTransaction = true) {
            val workIds = sources.mapNotNull { (source, url) ->
                local_trackerQueries.getWorkIdBySourceUrl(source, url).executeAsOneOrNull()
            }.distinct()
            workIds.forEach { workId ->
                val attached = local_trackerQueries.getSources(workId, localTrackedWorkSourceMapper).executeAsList()
                if (attached.size <= 1) return@forEach
                val work = local_trackerQueries.getWork(workId, localTrackedWorkMapper).executeAsOne()
                val lists = local_trackerQueries.getListEntries(workId).executeAsList()
                val selected = attached.filter { (it.source to it.url) in sources }
                // Snapshot the original membership so selecting every version also splits the last one.
                selected.forEach { source ->
                    val progress = local_trackerQueries.getSourceProgress(
                        workId,
                        source.source,
                        source.url,
                        localTrackedWorkSourceProgressMapper,
                    ).executeAsOneOrNull()
                    var independentId: String
                    do {
                        independentId = UUID.randomUUID().toString()
                    } while (local_trackerQueries.getWork(independentId).executeAsOneOrNull() != null)
                    local_trackerQueries.upsertWork(
                        id = independentId,
                        title = work.title,
                        normalizedTitle = work.normalizedTitle,
                        status = work.status.name,
                        lastChapterSource = work.lastChapterSource,
                        lastChapterUrl = work.lastChapterUrl,
                        lastChapterNumber = work.lastChapterNumber,
                        lastChapterLabel = work.lastChapterLabel,
                        lastProgressAt = work.lastProgressAt,
                        score = work.score,
                        startDate = work.startDate,
                        finishDate = work.finishDate,
                        createdAt = work.createdAt,
                        updatedAt = maxOf(work.updatedAt, now),
                    )
                    // Release the globally unique source identity before inserting its new owner.
                    // Progress references the work, not the source row: remove the old row explicitly.
                    local_trackerQueries.deleteSourceProgress(workId, source.source, source.url)
                    local_trackerQueries.deleteSource(workId, source.source, source.url)
                    local_trackerQueries.upsertSource(
                        workId = independentId,
                        source = source.source,
                        url = source.url,
                        title = source.title,
                        confidence = source.confidence.toLong(),
                        confirmation = source.confirmation.name,
                        inheritanceOptedOut = if (source.inheritanceOptedOut) 1L else 0L,
                        createdAt = source.createdAt,
                        updatedAt = source.updatedAt,
                    )
                    progress?.let {
                        local_trackerQueries.upsertSourceProgress(
                            workId = independentId,
                            source = it.source,
                            url = it.url,
                            chapterNumber = it.chapterNumber,
                            chapterUrl = it.chapterUrl,
                            chapterLabel = it.chapterLabel,
                            progressAt = it.progressAt,
                            inheritedFromSource = it.inheritedFromSource,
                            inheritedFromUrl = it.inheritedFromUrl,
                            updatedAt = it.updatedAt,
                        )
                    }
                    lists.forEach { entry ->
                        local_trackerQueries.insertList(
                            workId = independentId,
                            listName = entry.list_name,
                            normalizedName = entry.list_name.lowercase(),
                            createdAt = entry.created_at,
                        )
                    }
                }
                if (selected.size == attached.size) {
                    // No version retains this work. All saved state now belongs to the new works.
                    local_trackerQueries.deleteWorkSourceProgress(workId)
                    local_trackerQueries.deleteLists(workId)
                    local_trackerQueries.deleteWork(workId)
                }
            }
        }
    }

    override suspend fun getSources(workId: String): List<LocalTrackedWorkSource> = handler.awaitList {
        local_trackerQueries.getSources(workId, localTrackedWorkSourceMapper)
    }

    override suspend fun getAllSources(): List<LocalTrackedWorkSource> = handler.awaitList {
        local_trackerQueries.getAllSources(localTrackedWorkSourceMapper)
    }

    override suspend fun getWorkIdBySourceUrl(source: Long, url: String): String? = handler.awaitOneOrNull {
        local_trackerQueries.getWorkIdBySourceUrl(source, url)
    }

    override suspend fun getTrackedSourceKeys(keys: Set<Pair<Long, String>>): Set<Pair<Long, String>> {
        if (keys.isEmpty()) return emptySet()
        val urlsBySource = keys.groupBy({ it.first }, { it.second })
        return handler.await {
            buildSet {
                for ((source, urls) in urlsBySource) {
                    for (batch in urls.chunked(TRACKED_SOURCE_URL_BATCH_SIZE)) {
                        local_trackerQueries.getTrackedUrlsBySource(source, batch).executeAsList().forEach { url ->
                            add(source to url)
                        }
                    }
                }
            }
        }
    }

    override fun observeWorkIdBySourceUrl(source: Long, url: String): Flow<String?> =
        handler.subscribeToOneOrNull {
            local_trackerQueries.observeWorkIdBySourceUrl(source, url)
        }

    override suspend fun saveStandaloneLocalTracking(work: LocalTrackedWork, source: LocalTrackedWorkSource) {
        require(source.source == 0L && source.workId == work.id)
        standaloneTrackingLock.withLock {
            handler.await(inTransaction = true) {
                val existingId = local_trackerQueries.getWorkIdBySourceUrl(source.source, source.url).executeAsOneOrNull()
                if (existingId == null) {
                    check(getWork(work.id) == null) { "The new Local tracking ID is already in use" }
                    upsertWork(work)
                    upsertSource(source)
                } else {
                    val existing = checkNotNull(getWork(existingId))
                    upsertWork(
                        existing.copy(
                            status = work.status,
                            startDate = existing.startDate ?: work.startDate,
                            finishDate = work.finishDate,
                            updatedAt = maxOf(existing.updatedAt, work.updatedAt),
                        ),
                    )
                }
            }
        }
    }

    override suspend fun recordProgress(
        workId: String,
        source: Long,
        chapterNumber: Double?,
        chapterUrl: String,
        chapterLabel: String,
        progressAt: Long,
    ) {
        require(workId.isNotBlank())
        require(source >= 0L)
        require(chapterUrl.isNotBlank())
        require(chapterLabel.isNotBlank())
        require(progressAt > 0L)
        handler.await {
            local_trackerQueries.recordProgress(
                workId = workId,
                source = source,
                chapterNumber = chapterNumber,
                chapterUrl = chapterUrl,
                chapterLabel = chapterLabel,
                progressAt = progressAt,
            )
        }
    }

    override suspend fun recordPendingProgress(
        workId: String,
        source: Long,
        chapterNumber: Double,
        chapterLabel: String,
        progressAt: Long,
    ) {
        require(workId.isNotBlank())
        require(source >= 0L)
        require(chapterNumber.isFinite() && chapterNumber >= 0.0)
        require(chapterLabel.isNotBlank())
        require(progressAt > 0L)
        handler.await {
            local_trackerQueries.recordPendingProgress(
                workId = workId,
                source = source,
                chapterNumber = chapterNumber,
                chapterLabel = chapterLabel,
                progressAt = progressAt,
            )
        }
    }

    override suspend fun upsertSource(source: LocalTrackedWorkSource) {
        require(source.workId.isNotBlank())
        require(source.source >= 0L && source.url.isNotBlank() && source.title.isNotBlank())
        require(source.confidence in 0..100)
        require(source.createdAt > 0L && source.updatedAt >= source.createdAt)
        handler.await {
            local_trackerQueries.upsertSource(
                workId = source.workId,
                source = source.source,
                url = source.url,
                title = source.title,
                confidence = source.confidence.toLong(),
                confirmation = source.confirmation.name,
                inheritanceOptedOut = if (source.inheritanceOptedOut) 1L else 0L,
                createdAt = source.createdAt,
                updatedAt = source.updatedAt,
            )
        }
    }

    override suspend fun migrateSourceRelationship(
        source: LocalTrackedWorkSource,
        progress: LocalTrackedWorkSourceProgress?,
        work: LocalTrackedWork?,
    ) {
        handler.await(inTransaction = true) {
            work?.let { upsertWork(it) }
            upsertSource(source)
            progress?.let { upsertSourceProgress(it) }
        }
    }

    override suspend fun deleteSource(workId: String, source: Long, url: String) {
        handler.await(inTransaction = true) {
            local_trackerQueries.deleteSourceProgress(workId, source, url)
            local_trackerQueries.deleteSource(workId, source, url)
        }
    }

    override suspend fun getSourceProgress(workId: String, source: Long, url: String): LocalTrackedWorkSourceProgress? =
        handler.awaitOneOrNull { local_trackerQueries.getSourceProgress(workId, source, url, localTrackedWorkSourceProgressMapper) }

    override suspend fun upsertSourceProgress(progress: LocalTrackedWorkSourceProgress) {
        require(progress.workId.isNotBlank())
        require(progress.source >= 0L && progress.url.isNotBlank())
        progress.inheritedFromSource?.let { require(progress.source > 0L && it > 0L) }
        require(progress.chapterUrl.isNotBlank() && progress.chapterLabel.isNotBlank())
        require(progress.progressAt > 0L && progress.updatedAt > 0L)
        require((progress.inheritedFromSource == null) == (progress.inheritedFromUrl == null))
        check(
            handler.awaitOne {
                local_trackerQueries.hasSource(progress.workId, progress.source, progress.url)
            },
        ) {
            "local tracker source progress requires a matching source"
        }
        handler.await {
            local_trackerQueries.upsertSourceProgress(
                workId = progress.workId,
                source = progress.source,
                url = progress.url,
                chapterNumber = progress.chapterNumber,
                chapterUrl = progress.chapterUrl,
                chapterLabel = progress.chapterLabel,
                progressAt = progress.progressAt,
                inheritedFromSource = progress.inheritedFromSource,
                inheritedFromUrl = progress.inheritedFromUrl,
                updatedAt = progress.updatedAt,
            )
        }
    }

    override suspend fun recordSourceProgress(progress: LocalTrackedWorkSourceProgress) {
        require(progress.workId.isNotBlank())
        require(progress.source >= 0L && progress.url.isNotBlank())
        progress.inheritedFromSource?.let { require(progress.source > 0L && it > 0L) }
        require(progress.chapterUrl.isNotBlank() && progress.chapterLabel.isNotBlank())
        require(progress.progressAt > 0L && progress.updatedAt > 0L)
        require((progress.inheritedFromSource == null) == (progress.inheritedFromUrl == null))
        check(
            handler.awaitOne {
                local_trackerQueries.hasSource(progress.workId, progress.source, progress.url)
            },
        ) {
            "local tracker source progress requires a matching source"
        }
        handler.await {
            local_trackerQueries.recordSourceProgress(
                workId = progress.workId,
                source = progress.source,
                url = progress.url,
                chapterNumber = progress.chapterNumber,
                chapterUrl = progress.chapterUrl,
                chapterLabel = progress.chapterLabel,
                progressAt = progress.progressAt,
                inheritedFromSource = progress.inheritedFromSource,
                inheritedFromUrl = progress.inheritedFromUrl,
                updatedAt = progress.updatedAt,
            )
        }
    }

    override suspend fun deleteSourceProgress(workId: String, source: Long, url: String) {
        handler.await { local_trackerQueries.deleteSourceProgress(workId, source, url) }
    }

    override suspend fun setInheritanceOptedOut(workId: String, source: Long, url: String, optedOut: Boolean, updatedAt: Long) {
        require(workId.isNotBlank() && source > 0L && url.isNotBlank() && updatedAt > 0L)
        handler.await {
            local_trackerQueries.setInheritanceOptedOut(
                optedOut = if (optedOut) 1L else 0L,
                updatedAt = updatedAt,
                workId = workId,
                source = source,
                url = url,
            )
        }
    }

    override suspend fun getLists(workId: String): List<String> = handler.awaitList {
        local_trackerQueries.getLists(workId)
    }

    override suspend fun getListEntries(workId: String): List<LocalTrackedWorkList> = handler.awaitList {
        local_trackerQueries.getListEntries(workId) { name, createdAt ->
            LocalTrackedWorkList(name = name, createdAt = createdAt)
        }
    }

    override suspend fun replaceLists(workId: String, lists: List<String>) {
        val normalized = lists.map { it.trim() }
            .filter(String::isNotEmpty)
            .distinctBy(String::lowercase)
        require(normalized.all { it.length <= 256 })
        replaceListEntries(workId, normalized.map { LocalTrackedWorkList(it, System.currentTimeMillis()) })
    }

    override suspend fun replaceListEntries(workId: String, lists: List<LocalTrackedWorkList>) {
        val normalized = lists.map { entry ->
            LocalTrackedWorkList(name = entry.name.trim(), createdAt = entry.createdAt)
        }.filter { it.name.isNotEmpty() }
            .distinctBy { it.name.lowercase() }
        require(normalized.all { it.name.length <= 256 && it.createdAt > 0L })
        handler.await(inTransaction = true) {
            local_trackerQueries.deleteLists(workId)
            normalized.forEach { entry ->
                local_trackerQueries.insertList(
                    workId = workId,
                    listName = entry.name,
                    normalizedName = entry.name.lowercase(),
                    createdAt = entry.createdAt,
                )
            }
        }
    }
}

private val localTrackedWorkMapper = {
        id: String,
        title: String,
        normalizedTitle: String,
        status: String,
        lastChapterSource: Long?,
        lastChapterNumber: Double?,
        lastChapterUrl: String?,
        lastChapterLabel: String?,
        lastProgressAt: Long?,
        score: Double?,
        startDate: Long?,
        finishDate: Long?,
        createdAt: Long,
        updatedAt: Long,
    ->
    LocalTrackedWork(
        id = id,
        title = title,
        normalizedTitle = normalizedTitle,
        status = LocalTrackedWorkStatus.valueOf(status),
        lastChapterSource = lastChapterSource,
        lastChapterNumber = lastChapterNumber,
        lastChapterUrl = lastChapterUrl,
        lastChapterLabel = lastChapterLabel,
        lastProgressAt = lastProgressAt,
        score = score,
        startDate = startDate,
        finishDate = finishDate,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

private fun compareProgress(
    left: LocalTrackedWorkSourceProgress,
    right: LocalTrackedWorkSourceProgress,
): Int = compareValuesBy(
    left,
    right,
    { it.chapterNumber ?: Double.NEGATIVE_INFINITY },
    { it.progressAt },
    { it.updatedAt },
)

private val localTrackedWorkSourceMapper = {
        workId: String,
        source: Long,
        url: String,
        title: String,
        confidence: Long,
        confirmation: String,
        inheritanceOptedOut: Long,
        createdAt: Long,
        updatedAt: Long,
    ->
    LocalTrackedWorkSource(
        workId = workId,
        source = source,
        url = url,
        title = title,
        confidence = confidence.toInt(),
        confirmation = LocalTrackedWorkSourceConfirmation.valueOf(confirmation),
        inheritanceOptedOut = inheritanceOptedOut != 0L,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

private val localTrackedWorkSourceProgressMapper = {
        workId: String,
        source: Long,
        url: String,
        chapterNumber: Double?,
        chapterUrl: String,
        chapterLabel: String,
        progressAt: Long,
        inheritedFromSource: Long?,
        inheritedFromUrl: String?,
        updatedAt: Long,
    ->
    LocalTrackedWorkSourceProgress(
        workId = workId,
        source = source,
        url = url,
        chapterNumber = chapterNumber,
        chapterUrl = chapterUrl,
        chapterLabel = chapterLabel,
        progressAt = progressAt,
        inheritedFromSource = inheritedFromSource,
        inheritedFromUrl = inheritedFromUrl,
        updatedAt = updatedAt,
    )
}

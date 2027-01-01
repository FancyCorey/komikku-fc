package eu.kanade.tachiyomi.data.sync.optional

import eu.kanade.tachiyomi.data.backup.create.creators.LocalTrackerBackupCreator
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkList
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSource
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSourceProgress
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackingExclusion
import exh.recs.matching.GroupTrackingMembershipCoordinator
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.tracker.LocalTrackerRepositoryImpl
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import java.util.UUID

internal object TrackingGraph {

    private const val MAX_WORKS = 10_000
    private const val MAX_CHILDREN = 50_000
    private const val MAX_TEXT_LENGTH = 4096
    private const val HISTORY_ARCHIVE_SCOPE = "local-tracking-history"
    private val urlScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val escapedAscii = Regex("%([0-7][0-9a-fA-F])")

    suspend fun capture(handler: DatabaseHandler): TrackingSnapshot =
        LocalTrackerBackupCreator(LocalTrackerRepositoryImpl(handler)).captureGraph()

    /**
     * Checks the complete local apply with a SQLDelight rollback. Call before upload, outside
     * the membership lock and any database transaction. Apply rechecks the preview after upload.
     */
    suspend fun preflight(handler: DatabaseHandler, expected: TrackingSnapshot, desired: TrackingSnapshot) {
        val rollback = PreflightRollback()
        try {
            apply(handler, expected, desired) { throw rollback }
        } catch (failure: PreflightRollback) {
            if (failure !== rollback || failure.suppressed.isNotEmpty()) throw failure
        }
        currentCoroutineContext().ensureActive()
    }

    private class PreflightRollback : RuntimeException()

    /**
     * The planner supplies an explicit tombstone for every retired local ID. Call from outside
     * the membership lock and any database transaction.
     * [finish] runs on the same database receiver and must only write sync metadata through it.
     */
    suspend fun apply(
        handler: DatabaseHandler,
        expected: TrackingSnapshot,
        desired: TrackingSnapshot,
        finish: suspend Database.() -> Unit,
    ) {
        validate(desired)
        require(expected.version == 1 && expected.removed.isEmpty()) { "Invalid local tracking preview" }
        val expectedGraph = expected.canonical()
        val desiredGraph = desired.forDevice(expectedGraph).canonical()
        val removed = desired.removed.toHashSet()
        val capture = LocalTrackerBackupCreator(LocalTrackerRepositoryImpl(handler))
        val callerContext = currentCoroutineContext()

        GroupTrackingMembershipCoordinator.withMembershipLock {
            handler.await(inTransaction = true) {
                callerContext.ensureActive()
                val current = capture.captureGraph().canonical()
                check(current == expectedGraph) { "Local tracking changed after preview" }
                writeDelta(current, desiredGraph, removed, SyncStore(HISTORY_ARCHIVE_SCOPE, handler))
                check(capture.captureGraph().canonical() == desiredGraph) { "Local tracking could not apply the preview" }
                callerContext.ensureActive()
                finish()
                callerContext.ensureActive()
            }
        }
    }

    fun validate(snapshot: TrackingSnapshot) {
        require(snapshot.version == 1) { "Unsupported tracking snapshot version" }
        require(snapshot.works.size <= MAX_WORKS && snapshot.removed.size <= MAX_WORKS) {
            "Too many tracking works or removals"
        }
        val childCount = snapshot.works.sumOf { it.sources.size.toLong() + it.sourceProgress.size + it.lists.size }
        require(childCount + snapshot.exclusions.size <= MAX_CHILDREN) { "Too many tracking records" }

        val workIds = mutableSetOf<String>()
        val sourceKeys = mutableSetOf<Pair<Long, String>>()
        snapshot.works.forEach { work ->
            require(validText(work.id, 128) && workIds.add(work.id)) { "Invalid or duplicate tracking work ID" }
            validateWork(work)

            val attached = mutableSetOf<Pair<Long, String>>()
            work.sources.forEach { source ->
                validateSource(source)
                val key = source.source to source.url
                require(sourceKeys.add(key)) { "Duplicate tracking source identity" }
                attached.add(key)
            }
            require(work.sources.size <= 1 || work.sources.none { it.source == 0L }) {
                "Local folders must be tracked independently"
            }

            val progressKeys = mutableSetOf<Pair<Long, String>>()
            work.sourceProgress.forEach { progress ->
                val key = progress.source to progress.url
                require(key in attached && progressKeys.add(key)) { "Orphaned or duplicate tracking progress" }
                validateProgress(progress)
            }

            val lists = mutableSetOf<String>()
            work.lists.forEach { entry ->
                val key = entry.name.trim().lowercase()
                require(
                    validText(entry.name, 256) && entry.name == entry.name.trim() &&
                        key.length <= 256 && entry.createdAt > 0 && lists.add(key),
                ) { "Invalid or duplicate tracking list entry" }
            }
        }
        snapshot.removed.forEach { id ->
            require(validText(id, 128) && workIds.add(id)) { "Invalid, duplicate or live tracking removal" }
        }
        snapshot.exclusions.forEach { (source, url) ->
            require(source >= 0 && validSourceKey(source, url) && sourceKeys.add(source to url)) {
                "Invalid, duplicate or attached tracking exclusion"
            }
        }
    }

    private fun validateWork(work: BackupLocalTrackedWork) {
        require(work.hasSources && work.hasLists && work.hasSourceProgress) { "Missing tracking graph presence markers" }
        require(
            validText(work.title) && validText(work.normalizedTitle) &&
                LocalTrackedWorkStatus.entries.any { it.name == work.status } &&
                work.createdAt > 0 && work.updatedAt >= work.createdAt,
        ) { "Invalid tracking work" }
        val localChapter = work.hasLastChapterSource && work.lastChapterSource == 0L
        require(
            (if (work.hasLastChapterSource) work.lastChapterSource >= 0 else work.lastChapterSource == 0L) &&
                validNumber(work.hasLastChapterNumber, work.lastChapterNumber) &&
                work.lastProgressAt >= 0 &&
                (work.lastChapterLabel.isEmpty() || validText(work.lastChapterLabel)) &&
                (work.lastChapterUrl.isEmpty() || safeUrl(work.lastChapterUrl, localChapter)),
        ) { "Invalid aggregate tracking progress" }
        // A zero score and finite negative/decimal chapter numbers can exist in older local rows.
        require(
            work.scoreScaleVersion == 1 && validNumber(work.hasScore, work.score) && work.score in 0.0..100.0 &&
                validDate(work.hasStartDate, work.startDate) && validDate(work.hasFinishDate, work.finishDate),
        ) { "Invalid tracking score or dates" }
    }

    private fun validateSource(source: BackupLocalTrackedWorkSource) {
        require(
            source.hasSource && source.source >= 0 && validSourceKey(source.source, source.url) &&
                validText(source.title) && source.confidence in 0..100 &&
                LocalTrackedWorkSourceConfirmation.entries.any { it.name == source.confirmation } &&
                source.createdAt > 0 && source.updatedAt >= source.createdAt,
        ) { "Invalid tracking source" }
    }

    private fun validateProgress(progress: BackupLocalTrackedWorkSourceProgress) {
        require(
            progress.hasSource && validNumber(progress.hasChapterNumber, progress.chapterNumber) &&
                safeUrl(progress.chapterUrl, progress.source == 0L) && validText(progress.chapterLabel) &&
                progress.progressAt > 0 && progress.updatedAt > 0,
        ) { "Invalid source tracking progress" }
        // Inheritance provenance may survive detaching the donor. It is not a membership edge.
        require(
            if (progress.hasInheritedFrom) {
                progress.source > 0 && progress.inheritedFromSource > 0 &&
                    validSourceKey(progress.inheritedFromSource, progress.inheritedFromUrl)
            } else {
                progress.inheritedFromSource == 0L && progress.inheritedFromUrl.isEmpty()
            },
        ) { "Invalid tracking inheritance provenance" }
    }

    private fun validDate(present: Boolean, value: Long): Boolean = if (present) value > 0 else value == 0L

    private fun validNumber(present: Boolean, value: Double): Boolean = if (present) value.isFinite() else value == 0.0

    private fun validText(value: String, limit: Int = MAX_TEXT_LENGTH): Boolean =
        value.length in 1..limit && value.isNotBlank() && '\u0000' !in value

    private fun validSourceKey(source: Long, url: String): Boolean =
        safeUrl(url, source == 0L) && (source != 0L || '/' !in url)

    private fun safeUrl(url: String, local: Boolean): Boolean {
        if (!validText(url) || url.any { it.isISOControl() || it == '\\' }) return false

        val scheme = urlScheme.find(url.trimStart())?.value
        val path = if (scheme != null) {
            if (local || (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true))) {
                return false
            }
            val authority = url.substringAfter("://").takeWhile { it !in "/?#" }
            if (authority.isEmpty() || '@' in authority || url.toHttpUrlOrNull() == null) return false
            url.substringAfter("://").drop(authority.length).substringBefore('?').substringBefore('#')
        } else {
            if (local) url else url.substringBefore('?').substringBefore('#')
        }

        var decoded = path
        // Check encoded traversal without changing the opaque source URL stored in the database.
        repeat(4) {
            val checked = decoded.trim()
            if (checked.startsWith("//") || checked.any { it.isISOControl() || it == '\\' }) return false
            if (scheme == null && urlScheme.containsMatchIn(checked)) return false
            if (checked.split('/').any { it == "." || it == ".." }) return false
            if (local && (checked.startsWith('/') || checked.split('/').any { urlScheme.containsMatchIn(it) })) {
                return false
            }
            val next = escapedAscii.replace(decoded) { it.groupValues[1].toInt(16).toChar().toString() }
            if (decoded == next) return true
            decoded = next
        }
        return false
    }

    private suspend fun LocalTrackerBackupCreator.captureGraph(): TrackingSnapshot {
        val snapshot = capture()
        return TrackingSnapshot(works = snapshot.works, exclusions = snapshot.exclusions)
    }

    private fun TrackingSnapshot.forDevice(current: TrackingSnapshot): TrackingSnapshot {
        val localCreationTimes = current.works.associate { it.id to it.createdAt }
        return copy(
            works = works.map { work ->
                // The wire can carry an ancestor's creation time while upsertWork preserves the local one.
                val createdAt = localCreationTimes[work.id] ?: work.createdAt
                work.copy(createdAt = createdAt, updatedAt = maxOf(createdAt, work.updatedAt))
            },
            removed = emptyList(),
        )
    }

    private fun TrackingSnapshot.canonical(): TrackingSnapshot = copy(
        works = works.sortedBy { it.id }.map { work ->
            work.copy(
                sources = work.sources.sortedWith(compareBy({ it.source }, { it.url })),
                sourceProgress = work.sourceProgress.sortedWith(compareBy({ it.source }, { it.url })),
                lists = work.lists.sortedBy { listKey(it) },
            )
        },
        exclusions = exclusions.sortedWith(compareBy({ it.source }, { it.url })),
    )

    private fun listKey(entry: BackupLocalTrackedWorkList): String = entry.name.lowercase()

    private fun BackupLocalTrackedWork.scalars(): BackupLocalTrackedWork =
        copy(sources = emptyList(), sourceProgress = emptyList(), lists = emptyList())

    private fun aliasReplacements(
        existingWorks: Map<String, BackupLocalTrackedWork>,
        desiredWorks: Map<String, BackupLocalTrackedWork>,
        desiredOwners: Map<Pair<Long, String>, String>,
    ): Map<String, String> {
        val destinations = existingWorks.mapValues { (_, work) ->
            work.sources.mapNotNullTo(mutableSetOf()) { desiredOwners[it.source to it.url] }
        }
        val originCounts = destinations.values.flatten().groupingBy { it }.eachCount()
        return buildMap {
            destinations.forEach { (oldId, owners) ->
                val newId = owners.singleOrNull() ?: return@forEach
                if (oldId in desiredWorks || newId in existingWorks || originCounts[newId] != 1) return@forEach

                val confirmed = desiredWorks.getValue(newId).sources.filter { it.isPortableConfirmed() }
                    .mapTo(hashSetOf()) { it.source to it.url }
                if (existingWorks.getValue(oldId).sources.any { it.isPortableConfirmed() && it.source to it.url in confirmed }) {
                    put(oldId, newId)
                }
            }
        }
    }

    private fun BackupLocalTrackedWorkSource.isPortableConfirmed(): Boolean =
        hasSource && source > 0 && confirmation == LocalTrackedWorkSourceConfirmation.USER_CONFIRMED.name

    private fun Database.writeDelta(
        current: TrackingSnapshot,
        desired: TrackingSnapshot,
        removed: Set<String>,
        archiveStore: SyncStore,
    ) {
        val queries = local_trackerQueries
        val existingWorks = current.works.associateBy { it.id }
        val desiredWorks = desired.works.associateBy { it.id }
        val desiredOwners = buildMap {
            desired.works.forEach { work ->
                work.sources.forEach { put(it.source to it.url, work.id) }
            }
        }
        val desiredExclusions = desired.exclusions.toHashSet()
        val currentExclusions = current.exclusions.toHashSet()
        require(current.works.all { it.id in desiredWorks || it.id in removed }) {
            "Missing tombstone for tracking work"
        }

        val aliases = aliasReplacements(existingWorks, desiredWorks, desiredOwners)
        // Create replacement parent rows first to satisfy the history foreign key.
        desired.works.forEach { work ->
            if (existingWorks[work.id]?.scalars() != work.scalars()) upsertWork(work)
        }

        // Release old owners before attaching sources to other works, including when two works swap sources.
        current.works.forEach { old ->
            val next = desiredWorks[old.id]
            if (next == null) {
                val replacement = aliases[old.id]
                val destinations = old.sources.mapNotNullTo(mutableSetOf()) { desiredOwners[it.source to it.url] }
                // A merge into an existing group retires this work. Archive its own history
                // without attaching earlier values to another work or guessing across a split.
                val mergedIntoExisting = destinations.singleOrNull()?.let { it in existingWorks } == true
                when {
                    replacement != null -> earlier_tracking_valuesQueries.moveToWork(replacement, old.id)
                    destinations.isEmpty() || mergedIntoExisting -> archiveHistory(old, archiveStore)
                }
                queries.deleteWorkSourceProgress(old.id)
                queries.deleteSources(old.id)
                queries.deleteLists(old.id)
                queries.deleteWorkForSync(old.id)
            } else {
                val nextSources = next.sources.map { it.source to it.url }.toHashSet()
                val nextProgress = next.sourceProgress.map { it.source to it.url }.toHashSet()
                old.sourceProgress.forEach {
                    if (it.source to it.url !in nextProgress) queries.deleteSourceProgress(old.id, it.source, it.url)
                }
                old.sources.forEach {
                    if (it.source to it.url !in nextSources) queries.deleteSource(old.id, it.source, it.url)
                }
                val nextLists = next.lists.associateBy(::listKey)
                old.lists.forEach {
                    val key = listKey(it)
                    if (it != nextLists[key]) queries.deleteList(old.id, key)
                }
            }
            // Some legacy attachment paths leave a dormant exclusion. Do not resurrect it on detach.
            old.sources.forEach {
                val exclusion = BackupLocalTrackingExclusion(it.source, it.url)
                if (it.source to it.url !in desiredOwners && exclusion !in desiredExclusions) {
                    queries.deleteLocalTrackingExclusion(it.source, it.url)
                }
            }
        }

        desired.works.forEach { work -> writeChildren(existingWorks[work.id], work) }
        current.exclusions.forEach {
            if (it !in desiredExclusions) queries.deleteLocalTrackingExclusion(it.source, it.url)
        }
        desired.exclusions.forEach {
            if (it !in currentExclusions) queries.restoreLocalTrackingExclusion(it.source, it.url)
        }
    }

    @Serializable
    private data class ArchivedHistory(
        val workId: String,
        val title: String,
        val editions: List<ArchivedEdition>,
        val values: List<ArchivedValue>,
        val version: Int = 1,
    )

    @Serializable
    private data class ArchivedEdition(val source: Long, val url: String)

    @Serializable
    private data class ArchivedValue(val field: String, val value: String, val changedAt: Long)

    private fun Database.archiveHistory(work: BackupLocalTrackedWork, store: SyncStore) {
        val values = local_trackerQueries.getWorkHistoryForSyncArchive(work.id, ::ArchivedValue).executeAsList()
        if (values.isEmpty()) return

        val archive = ArchivedHistory(
            workId = work.id,
            title = work.title,
            editions = work.sources.map { ArchivedEdition(it.source, it.url) },
            values = values,
        )
        // Each retirement gets its own entry, including when the same work is later tracked again.
        val section = UUID.randomUUID().toString()
        check(store.readFrom(this, section) == null) { "Tracking history archive already exists" }
        store.writeTo(this, section, Json.encodeToString(archive))
        local_trackerQueries.deleteArchivedWorkHistory(work.id)
    }

    private fun Database.upsertWork(work: BackupLocalTrackedWork) {
        local_trackerQueries.upsertWork(
            id = work.id,
            title = work.title,
            normalizedTitle = work.normalizedTitle,
            status = work.status,
            lastChapterSource = work.lastChapterSource.takeIf { work.hasLastChapterSource },
            lastChapterNumber = work.lastChapterNumber.takeIf { work.hasLastChapterNumber },
            lastChapterUrl = work.lastChapterUrl.takeIf(String::isNotEmpty),
            lastChapterLabel = work.lastChapterLabel.takeIf(String::isNotEmpty),
            lastProgressAt = work.lastProgressAt.takeIf { it > 0 },
            score = work.score.takeIf { work.hasScore },
            startDate = work.startDate.takeIf { work.hasStartDate },
            finishDate = work.finishDate.takeIf { work.hasFinishDate },
            createdAt = work.createdAt,
            updatedAt = work.updatedAt,
        )
    }

    private fun Database.writeChildren(old: BackupLocalTrackedWork?, work: BackupLocalTrackedWork) {
        val queries = local_trackerQueries
        val previousSources = old?.sources.orEmpty().associateBy { it.source to it.url }
        work.sources.forEach { source ->
            val previous = previousSources[source.source to source.url]
            if (previous == source) return@forEach
            if (previous == null) {
                // Older SQLite layouts can contain progress for a detached source.
                if (queries.getSourceProgress(work.id, source.source, source.url).executeAsOneOrNull() != null) {
                    queries.deleteSourceProgress(work.id, source.source, source.url)
                }
            } else if (
                previous.updatedAt > source.updatedAt || previous.createdAt != source.createdAt ||
                (previous.inheritanceOptedOut && !source.inheritanceOptedOut)
            ) {
                queries.deleteSource(work.id, source.source, source.url)
            }
            queries.upsertSource(
                workId = work.id,
                source = source.source,
                url = source.url,
                title = source.title,
                confidence = source.confidence.toLong(),
                confirmation = source.confirmation,
                inheritanceOptedOut = if (source.inheritanceOptedOut) 1L else 0L,
                createdAt = source.createdAt,
                updatedAt = source.updatedAt,
            )
        }

        val previousProgress = old?.sourceProgress.orEmpty().associateBy { it.source to it.url }
        work.sourceProgress.forEach { progress ->
            val previous = previousProgress[progress.source to progress.url]
            if (previous == progress) return@forEach
            if (previous != null && previous.updatedAt > progress.updatedAt) {
                queries.deleteSourceProgress(work.id, progress.source, progress.url)
            }
            queries.upsertSourceProgress(
                workId = work.id,
                source = progress.source,
                url = progress.url,
                chapterNumber = progress.chapterNumber.takeIf { progress.hasChapterNumber },
                chapterUrl = progress.chapterUrl,
                chapterLabel = progress.chapterLabel,
                progressAt = progress.progressAt,
                inheritedFromSource = progress.inheritedFromSource.takeIf { progress.hasInheritedFrom },
                inheritedFromUrl = progress.inheritedFromUrl.takeIf { progress.hasInheritedFrom },
                updatedAt = progress.updatedAt,
            )
        }

        val previousLists = old?.lists.orEmpty().associateBy(::listKey)
        work.lists.forEach { entry ->
            val key = listKey(entry)
            if (previousLists[key] != entry) queries.insertList(work.id, entry.name, key, entry.createdAt)
        }
    }
}

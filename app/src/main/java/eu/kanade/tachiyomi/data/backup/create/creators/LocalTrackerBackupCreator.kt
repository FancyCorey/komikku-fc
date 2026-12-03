package eu.kanade.tachiyomi.data.backup.create.creators

import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkList
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSource
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSourceProgress
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackingExclusion
import tachiyomi.domain.tracker.model.LocalTrackerBackupSnapshot
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class LocalTrackerBackupCreator(
    private val repository: LocalTrackerRepository = Injekt.get(),
) {
    internal data class Snapshot(
        val works: List<BackupLocalTrackedWork> = emptyList(),
        val exclusions: List<BackupLocalTrackingExclusion> = emptyList(),
    )

    suspend operator fun invoke(): List<BackupLocalTrackedWork> = repository.getBackupSnapshot().toBackupWorks()

    internal suspend fun capture(): Snapshot {
        val (works, exclusions) = repository.getBackupData()
        return Snapshot(works.toBackupWorks(), exclusions.map { (source, url) -> BackupLocalTrackingExclusion(source, url) })
    }

    private fun List<LocalTrackerBackupSnapshot>.toBackupWorks(): List<BackupLocalTrackedWork> =
        map { (work, sources, sourceProgress, lists) ->
            BackupLocalTrackedWork(
                id = work.id,
                title = work.title,
                normalizedTitle = work.normalizedTitle,
                status = work.status.name,
                lastChapterSource = work.lastChapterSource ?: 0L,
                hasLastChapterSource = work.lastChapterSource != null,
                lastChapterNumber = work.lastChapterNumber ?: 0.0,
                hasLastChapterNumber = work.lastChapterNumber != null,
                lastChapterUrl = work.lastChapterUrl.orEmpty(),
                lastChapterLabel = work.lastChapterLabel.orEmpty(),
                lastProgressAt = work.lastProgressAt ?: 0L,
                createdAt = work.createdAt,
                updatedAt = work.updatedAt,
                sources = sources.map { source ->
                    BackupLocalTrackedWorkSource(
                        source = source.source,
                        url = source.url,
                        title = source.title,
                        confidence = source.confidence,
                        confirmation = source.confirmation.name,
                        createdAt = source.createdAt,
                        updatedAt = source.updatedAt,
                        inheritanceOptedOut = source.inheritanceOptedOut,
                        hasSource = true,
                    )
                },
                sourceProgress = sourceProgress.map { progress ->
                    BackupLocalTrackedWorkSourceProgress(
                        source = progress.source,
                        url = progress.url,
                        chapterNumber = progress.chapterNumber ?: 0.0,
                        hasChapterNumber = progress.chapterNumber != null,
                        chapterUrl = progress.chapterUrl,
                        chapterLabel = progress.chapterLabel,
                        progressAt = progress.progressAt,
                        inheritedFromSource = progress.inheritedFromSource ?: 0L,
                        inheritedFromUrl = progress.inheritedFromUrl.orEmpty(),
                        hasInheritedFrom = progress.inheritedFromSource != null,
                        updatedAt = progress.updatedAt,
                        hasSource = true,
                    )
                },
                hasSources = true,
                hasLists = true,
                hasSourceProgress = true,
                lists = lists.map { entry ->
                    BackupLocalTrackedWorkList(name = entry.name, createdAt = entry.createdAt)
                },
                score = work.score ?: 0.0,
                hasScore = work.score != null,
                startDate = work.startDate ?: 0L,
                finishDate = work.finishDate ?: 0L,
                hasStartDate = work.startDate != null,
                hasFinishDate = work.finishDate != null,
                scoreScaleVersion = 1,
            )
        }
}

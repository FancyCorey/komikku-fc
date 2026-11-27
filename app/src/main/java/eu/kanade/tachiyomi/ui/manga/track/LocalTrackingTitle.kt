package eu.kanade.tachiyomi.ui.manga.track

import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation

internal fun List<LocalTrackedWorkSource>.confirmedTrackingSources(): List<LocalTrackedWorkSource> =
    filter { it.confirmation == LocalTrackedWorkSourceConfirmation.USER_CONFIRMED }
        .distinctBy { it.source to it.url }

internal data class LocalTrackingTitle(
    val title: String,
    val sharedVersions: Int = 0,
    val sourceName: String? = null,
    val alternateWorkTitle: String? = null,
)

internal fun localTrackingTitle(
    workTitle: String,
    mangaTitle: String,
    mangaSource: Long,
    mangaUrl: String,
    sources: List<LocalTrackedWorkSource>,
    sourceName: () -> String,
): LocalTrackingTitle {
    val confirmedSources = sources.confirmedTrackingSources()
    if (confirmedSources.size > 1) {
        return LocalTrackingTitle(workTitle, sharedVersions = confirmedSources.size)
    }
    val soleSource = confirmedSources.singleOrNull()
    if (soleSource?.source == mangaSource && soleSource.url == mangaUrl) {
        val sourceTitle = mangaTitle.ifBlank { soleSource.title }
        if (sourceTitle != workTitle) {
            return LocalTrackingTitle(
                title = sourceTitle,
                sourceName = sourceName(),
                alternateWorkTitle = workTitle,
            )
        }
    }
    return LocalTrackingTitle(workTitle)
}

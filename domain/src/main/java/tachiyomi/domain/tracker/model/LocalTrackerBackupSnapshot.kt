package tachiyomi.domain.tracker.model

data class LocalTrackerBackupSnapshot(
    val work: LocalTrackedWork,
    val sources: List<LocalTrackedWorkSource>,
    val sourceProgress: List<LocalTrackedWorkSourceProgress>,
    val lists: List<LocalTrackedWorkList>,
)

package tachiyomi.domain.tracker.model

data class LocalTrackerBackupSnapshot(
    val work: LocalTrackedWork,
    val sources: List<LocalTrackedWorkSource>,
    val sourceProgress: List<LocalTrackedWorkSourceProgress>,
    val lists: List<LocalTrackedWorkList>,
)

/** A single database snapshot of Local tracking, including active untrack choices. */
data class LocalTrackerBackupData(
    val works: List<LocalTrackerBackupSnapshot>,
    val exclusions: Set<Pair<Long, String>> = emptySet(),
)

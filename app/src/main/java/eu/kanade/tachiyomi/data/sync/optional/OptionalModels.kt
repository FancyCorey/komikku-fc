package eu.kanade.tachiyomi.data.sync.optional

import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackingExclusion
import kotlinx.serialization.Serializable

@Serializable
internal data class TrackingSnapshot(
    val works: List<BackupLocalTrackedWork> = emptyList(),
    val exclusions: List<BackupLocalTrackingExclusion> = emptyList(),
    val removed: List<String> = emptyList(),
    val version: Int = 1,
)

@Serializable
internal data class TrackingChoice(val id: String, val title: String, val local: String, val remote: String)

@Serializable
internal enum class Pick { LOCAL, REMOTE }

internal data class TrackingPlan(val snapshot: TrackingSnapshot, val conflicts: List<TrackingChoice>)

@Serializable
internal data class TrackingReview(
    val token: String,
    val conflicts: List<TrackingChoice>,
    val localCount: Int,
    val remoteCount: Int,
    val resultCount: Int,
    val first: Boolean,
    val preview: List<String> = emptyList(),
    val approved: Boolean = false,
)

@Serializable
internal data class ReviewRecord(
    val review: TrackingReview,
    val picks: Map<String, Pick>? = null,
    val priorPicks: Map<String, Pick> = emptyMap(),
)

@Serializable
internal data class TrackingWire(
    val lineage: String,
    val snapshot: TrackingSnapshot,
    val version: Int,
    val ancestors: List<String> = emptyList(),
)

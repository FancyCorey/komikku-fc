package tachiyomi.domain.tracker.repository

import tachiyomi.domain.tracker.model.EarlierTrackingValue
import tachiyomi.domain.tracker.model.SavedEarlierTrackingValue

/** KMK: reads the replaced tracking details. The database itself records them, see earlier_tracking_values.sq. */
interface EarlierTrackingValueRepository {
    /** Newest first. [workId] is the manga's local tracking, if it has one. */
    suspend fun getForManga(mangaId: Long, workId: String?): List<EarlierTrackingValue>

    suspend fun getForBackup(local: Boolean, trackers: Boolean): List<SavedEarlierTrackingValue>

    /** Adds the ones that aren't here yet. Those of a manga or local tracking that isn't on this device are left out. */
    suspend fun restore(values: List<SavedEarlierTrackingValue>)
}

package tachiyomi.data.tracker

import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.tracker.model.EarlierTrackingValue
import tachiyomi.domain.tracker.model.SavedEarlierTrackingValue
import tachiyomi.domain.tracker.repository.EarlierTrackingValueRepository

class EarlierTrackingValueRepositoryImpl(
    private val handler: DatabaseHandler,
) : EarlierTrackingValueRepository {

    override suspend fun getForManga(mangaId: Long, workId: String?): List<EarlierTrackingValue> = handler.awaitList {
        earlier_tracking_valuesQueries.getForManga(mangaId, workId, ::earlier)
    }

    override suspend fun getForBackup(local: Boolean, trackers: Boolean): List<SavedEarlierTrackingValue> =
        handler.await(inTransaction = true) {
            val fromLocal = if (local) {
                earlier_tracking_valuesQueries.getLocalForBackup { source, url, field, value, changedAt ->
                    SavedEarlierTrackingValue(source, url, earlier(null, null, field, value, changedAt))
                }.executeAsList()
            } else {
                emptyList()
            }
            val fromTrackers = if (trackers) {
                earlier_tracking_valuesQueries.getTrackersForBackup { source, url, syncId, remoteId, field, value, changedAt ->
                    SavedEarlierTrackingValue(source, url, earlier(syncId, remoteId, field, value, changedAt))
                }.executeAsList()
            } else {
                emptyList()
            }
            fromLocal + fromTrackers
        }

    override suspend fun restore(values: List<SavedEarlierTrackingValue>) = handler.await(inTransaction = true) {
        for ((source, url, earlier) in values) {
            val trackerId = earlier.trackerId
            if (trackerId == null) {
                earlier_tracking_valuesQueries.restoreLocal(
                    field = earlier.field.name,
                    value = earlier.value,
                    changedAt = earlier.changedAt,
                    source = source,
                    url = url,
                )
            } else {
                earlier_tracking_valuesQueries.restoreTracker(
                    syncId = trackerId,
                    remoteId = earlier.remoteId,
                    field = earlier.field.name,
                    value = earlier.value,
                    changedAt = earlier.changedAt,
                    source = source,
                    url = url,
                )
            }
        }
    }

    private fun earlier(trackerId: Long?, remoteId: Long?, field: String, value: String, changedAt: Long) =
        EarlierTrackingValue(trackerId, remoteId, EarlierTrackingValue.Field.valueOf(field), value, changedAt)
}

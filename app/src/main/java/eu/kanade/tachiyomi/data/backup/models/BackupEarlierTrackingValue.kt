package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import tachiyomi.domain.tracker.model.EarlierTrackingValue
import tachiyomi.domain.tracker.model.SavedEarlierTrackingValue

/** KMK: a replaced tracking detail. [trackerId] 0 is local tracking. */
@Serializable
data class BackupEarlierTrackingValue(
    @ProtoNumber(1) val source: Long = -1L,
    @ProtoNumber(2) val url: String = "",
    @ProtoNumber(3) val trackerId: Long = 0,
    @ProtoNumber(4) val remoteId: Long = 0,
    @ProtoNumber(5) val field: String = "",
    @ProtoNumber(6) val value: String = "",
    @ProtoNumber(7) val changedAt: Long = 0,
) {
    /** Null when it is damaged or has a field this version doesn't know. */
    fun toSaved(): SavedEarlierTrackingValue? {
        val known = EarlierTrackingValue.Field.entries.firstOrNull { it.name == field } ?: return null
        if (url.isEmpty() || value.isEmpty() || changedAt <= 0L) return null
        val local = trackerId == 0L
        return SavedEarlierTrackingValue(
            source,
            url,
            EarlierTrackingValue(trackerId.takeUnless { local }, remoteId.takeUnless { local }, known, value, changedAt),
        )
    }

    companion object {
        fun from(saved: SavedEarlierTrackingValue) = BackupEarlierTrackingValue(
            source = saved.source,
            url = saved.url,
            trackerId = saved.earlier.trackerId ?: 0L,
            remoteId = saved.earlier.remoteId ?: 0L,
            field = saved.earlier.field.name,
            value = saved.earlier.value,
            changedAt = saved.earlier.changedAt,
        )
    }
}

package eu.kanade.presentation.track

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

internal fun Long.toLocalTrackingDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate {
    val instant = Instant.ofEpochMilli(this)
    val utc = instant.atOffset(ZoneOffset.UTC)
    // Legacy values have no kind field. The picker stored UTC midnight, while progress stored an instant.
    return if (utc.toLocalTime() == LocalTime.MIDNIGHT) utc.toLocalDate() else LocalDate.ofInstant(instant, zone)
}

/** Trackers hold a calendar day as midnight in the phone's time zone. */
internal fun Long.toTrackerDateMillis(zone: ZoneId = ZoneId.systemDefault()): Long =
    toLocalTrackingDate(zone).atStartOfDay(zone).toInstant().toEpochMilli()

internal fun LocalDate.toTrackingPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun localTrackingDateAfterSelection(
    currentMillis: Long?,
    pickerMillis: Long,
    otherMillis: Long?,
    isStart: Boolean,
    zone: ZoneId,
): Long {
    if (currentMillis != null && currentMillis.toLocalTrackingDate(zone).toTrackingPickerMillis() == pickerMillis) {
        return currentMillis
    }
    if (otherMillis == null) return pickerMillis

    val reversesRawOrder = if (isStart) pickerMillis > otherMillis else pickerMillis < otherMillis
    // For the same calendar day, reuse the opposite endpoint only if UTC midnight would fail backup validation.
    return if (reversesRawOrder && otherMillis.toLocalTrackingDate(zone).toTrackingPickerMillis() == pickerMillis) {
        otherMillis
    } else {
        pickerMillis
    }
}

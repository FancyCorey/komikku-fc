package eu.kanade.tachiyomi.data.track.kitsu

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** Kitsu dates name a calendar day, so the day is kept as written instead of moving with the time zone. */
object KitsuDateHelper {

    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ENGLISH)

    fun convert(dateValue: Long): String? {
        if (dateValue == 0L) return null

        return LocalDateTime.ofInstant(Instant.ofEpochMilli(dateValue), ZoneId.systemDefault()).format(formatter)
    }

    fun parse(dateString: String?): Long {
        if (dateString == null) return 0L

        return try {
            LocalDateTime.parse(dateString.removeSuffix("Z")).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            0L
        }
    }
}

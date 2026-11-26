package eu.kanade.tachiyomi.ui.reader.schedule

import java.time.DayOfWeek

// KMK v0.8.5 -->
/**
 * Pure serialize/deserialize between [ReaderSchedule] and the primitive strings stored in
 * `ReaderPreferences` — matching this repo's existing `*Store` convention (e.g.
 * `RecommendationSourcePreferenceStore`). [parseWindows] never throws: any malformed window is
 * silently dropped rather than crashing schedule restoration, and [parseMode] falls back to
 * [ReaderScheduleMode.RESTRICTED] for any unrecognized value.
 *
 * Window format: `"<weekday>,<weekday>,...:<startMinute>:<endMinute>"`, optionally followed by a
 * fourth `:<allDay 0|1>` field (KMK v0.8.7 — see [ReaderScheduleWindow.allDay]), windows joined by
 * `;`. Weekdays use [DayOfWeek.getValue] (1=MONDAY..7=SUNDAY). The fourth field is always written
 * for new entries; parsing accepts either 3 fields (pre-v0.8.7 data, `allDay` defaults to false, so
 * every existing serialized window keeps its exact old meaning) or 4 fields.
 */
object ReaderScheduleStore {

    private const val WINDOW_SEP = ";"
    private const val FIELD_SEP = ":"
    private const val DAY_SEP = ","

    fun serializeWindows(windows: List<ReaderScheduleWindow>): String = windows.joinToString(WINDOW_SEP, transform = ::serializeWindow)

    internal fun serializeEditedWindows(previous: String, windows: List<ReaderScheduleWindow>): String {
        if (parseWindows(previous) == windows) return previous

        // Keep untouched legacy entries in their original format and retain entries this editor cannot display.
        val original = previous.split(WINDOW_SEP).filter(String::isNotBlank)
            .groupBy(::parseWindow)
            .mapValues { (_, entries) -> ArrayDeque(entries) }
        return buildList {
            windows.forEach { window ->
                add(original[window]?.removeFirstOrNull() ?: serializeWindow(window))
            }
            addAll(original[null].orEmpty())
        }.joinToString(WINDOW_SEP)
    }

    private fun serializeWindow(window: ReaderScheduleWindow): String =
        window.weekdays.map { it.value }.sorted().joinToString(DAY_SEP) + FIELD_SEP + window.startMinuteOfDay +
            FIELD_SEP + window.endMinuteOfDay + FIELD_SEP + (if (window.allDay) "1" else "0")

    fun parseWindows(raw: String): List<ReaderScheduleWindow> =
        raw.split(WINDOW_SEP).mapNotNull(::parseWindow)

    private fun parseWindow(entry: String): ReaderScheduleWindow? {
        val parts = entry.split(FIELD_SEP)
        if (parts.size != 3 && parts.size != 4) return null
        val weekdays = parts[0].split(DAY_SEP)
            .mapNotNull { it.trim().toIntOrNull() }
            .mapNotNull { value -> runCatching { DayOfWeek.of(value) }.getOrNull() }
            .toSet()
        val start = parts[1].toIntOrNull() ?: return null
        val end = parts[2].toIntOrNull() ?: return null
        // Pre-v0.8.7 data omits the fourth field and defaults to a timed window.
        val allDay = parts.getOrNull(3) == "1"
        if (!ReaderScheduleWindow.isValid(weekdays, start, end, allDay)) return null
        return ReaderScheduleWindow(weekdays, start, end, allDay)
    }

    fun serializeMode(mode: ReaderScheduleMode): String = mode.name

    fun parseMode(raw: String?): ReaderScheduleMode =
        raw?.let { runCatching { ReaderScheduleMode.valueOf(it) }.getOrNull() } ?: ReaderScheduleMode.RESTRICTED
}
// KMK <--

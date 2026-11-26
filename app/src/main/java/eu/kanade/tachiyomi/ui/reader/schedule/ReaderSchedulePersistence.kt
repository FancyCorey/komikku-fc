package eu.kanade.tachiyomi.ui.reader.schedule

import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import exh.util.PreferenceJournalActionType
import exh.util.PreferenceUndoEntry
import exh.util.PreferenceUndoJournal

/**
 * Persists the complete schedule as one change so Settings and the in-reader editor have the
 * same Save and Evaluation Mode undo behavior.
 */
object ReaderSchedulePersistence {
    private data class SavedSchedule(val enabled: Boolean, val mode: String, val windows: String)

    fun save(
        readerPreferences: ReaderPreferences,
        newMode: ReaderScheduleMode,
        newWindows: List<ReaderScheduleWindow>,
        newEnabled: Boolean? = null,
    ) {
        val enabledPreference = readerPreferences.readingScheduleEnabled()
        val modePreference = readerPreferences.readingScheduleMode()
        val windowsPreference = readerPreferences.readingScheduleWindows()

        fun read() = SavedSchedule(enabledPreference.get(), modePreference.get(), windowsPreference.get())

        fun write(from: SavedSchedule, to: SavedSchedule) {
            if (from.mode != to.mode) modePreference.set(to.mode)
            if (from.windows != to.windows) windowsPreference.set(to.windows)
            if (from.enabled != to.enabled) enabledPreference.set(to.enabled)
        }

        val previous = read()
        val saved = SavedSchedule(
            enabled = newEnabled ?: previous.enabled,
            mode = if (newMode == ReaderScheduleStore.parseMode(previous.mode)) {
                previous.mode
            } else {
                ReaderScheduleStore.serializeMode(newMode)
            },
            windows = ReaderScheduleStore.serializeEditedWindows(previous.windows, newWindows),
        )
        if (saved == previous) return

        write(previous, saved)
        PreferenceUndoJournal.record(
            PreferenceUndoEntry(
                id = PreferenceUndoEntry.newId(),
                timestamp = System.currentTimeMillis(),
                actionType = PreferenceJournalActionType.READING_SCHEDULE,
                identityKey = "readingSchedule",
                previousValue = previous,
                expectedPostValue = saved,
                readCurrent = ::read,
                restore = { write(saved, it) },
            ),
        )
    }
}

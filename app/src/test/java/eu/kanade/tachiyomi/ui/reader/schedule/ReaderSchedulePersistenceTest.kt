package eu.kanade.tachiyomi.ui.reader.schedule

import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import exh.util.FakePreferenceStore
import exh.util.GroupUndoResult
import exh.util.PreferenceJournalActionType
import exh.util.PreferenceUndoJournal
import exh.util.PreferenceUndoService
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReaderSchedulePersistenceTest {
    private val prefs = ReaderPreferences(FakePreferenceStore())
    private val undo = PreferenceUndoService()
    private val legacyWindows = "1:60:120;unrecognized-window"

    @AfterEach
    fun tearDown() {
        PreferenceUndoJournal.clear()
    }

    @Test
    fun `enable only Save records one undo and preserves stored windows`() = runTest {
        prefs.readingScheduleWindows().set(legacyWindows)

        save(enabled = true)

        val entry = PreferenceUndoJournal.snapshot().single()
        assertEquals(PreferenceJournalActionType.READING_SCHEDULE, entry.actionType)
        assertEquals(Triple(true, "RESTRICTED", legacyWindows), stored())
        assertEquals(GroupUndoResult.RESTORED, undo.undo(entry.id))
        assertEquals(Triple(false, "RESTRICTED", legacyWindows), stored())
        assertTrue(PreferenceUndoJournal.isEmpty())
    }

    @Test
    fun `one Undo restores enable mode and the exact window text`() = runTest {
        prefs.readingScheduleWindows().set(legacyWindows)
        val addedWindow = "2:180:240:0"

        save(enabled = true, mode = ReaderScheduleMode.ALLOWED, windows = "$legacyWindows;$addedWindow")

        val entry = PreferenceUndoJournal.snapshot().single()
        assertEquals(Triple(true, "ALLOWED", "1:60:120;$addedWindow;unrecognized-window"), stored())
        assertEquals(GroupUndoResult.RESTORED, undo.undo(entry.id))
        assertEquals(Triple(false, "RESTRICTED", legacyWindows), stored())
        assertTrue(PreferenceUndoJournal.isEmpty())
    }

    @Test
    fun `each independent settings change makes Undo conflict without overwriting it`() = runTest {
        val edits = listOf<() -> Unit>(
            { prefs.readingScheduleEnabled().set(false) },
            { prefs.readingScheduleMode().set("RESTRICTED") },
            { prefs.readingScheduleWindows().set("3:240:300:0") },
        )
        for (edit in edits) {
            prefs.readingScheduleEnabled().set(false)
            prefs.readingScheduleMode().set("RESTRICTED")
            prefs.readingScheduleWindows().set(legacyWindows)
            save(enabled = true, mode = ReaderScheduleMode.ALLOWED, windows = "2:180:240:0")
            val entry = PreferenceUndoJournal.snapshot().single()
            edit()
            val afterEdit = stored()

            assertEquals(GroupUndoResult.CONFLICT, undo.undo(entry.id))
            assertEquals(afterEdit, stored())
            assertEquals(entry.id, PreferenceUndoJournal.snapshot().single().id)
            PreferenceUndoJournal.removeById(entry.id)
        }
    }

    @Test
    fun `Settings editor Save inherits the live enable flag while its standalone switch writes immediately`() = runTest {
        assertFalse(prefs.readingScheduleEnabled().get())
        prefs.readingScheduleEnabled().set(true)
        assertTrue(prefs.readingScheduleEnabled().get())
        assertTrue(PreferenceUndoJournal.isEmpty())

        save(mode = ReaderScheduleMode.ALLOWED, windows = "2:180:240:0")

        assertEquals(Triple(true, "ALLOWED", "2:180:240:0"), stored())
        assertEquals(GroupUndoResult.RESTORED, undo.undo(PreferenceUndoJournal.snapshot().single().id))
        assertEquals(Triple(true, "RESTRICTED", ""), stored())
    }

    @Test
    fun `unchanged Save does not write defaults normalize legacy text or add history`() {
        val store = FakePreferenceStore()
        val defaultPrefs = ReaderPreferences(store)
        store.failWrites = true
        ReaderSchedulePersistence.save(defaultPrefs, ReaderScheduleMode.RESTRICTED, emptyList())

        prefs.readingScheduleMode().set("old-mode")
        prefs.readingScheduleWindows().set(legacyWindows)
        save(enabled = false)
        save()

        assertEquals(Triple(false, "old-mode", legacyWindows), stored())
        assertTrue(PreferenceUndoJournal.isEmpty())
    }

    private fun stored() = Triple(
        prefs.readingScheduleEnabled().get(),
        prefs.readingScheduleMode().get(),
        prefs.readingScheduleWindows().get(),
    )

    private fun save(
        enabled: Boolean? = null,
        mode: ReaderScheduleMode = ReaderScheduleStore.parseMode(prefs.readingScheduleMode().get()),
        windows: String = prefs.readingScheduleWindows().get(),
    ) {
        ReaderSchedulePersistence.save(prefs, mode, ReaderScheduleStore.parseWindows(windows), enabled)
    }
}

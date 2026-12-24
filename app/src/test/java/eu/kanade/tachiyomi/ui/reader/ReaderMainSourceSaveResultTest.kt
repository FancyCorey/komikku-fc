package eu.kanade.tachiyomi.ui.reader

import exh.util.GroupJournalActionType
import exh.util.GroupUndoOutcome
import exh.util.GroupUndoResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ReaderMainSourceSaveResultTest {
    @Test
    fun `primary saved and library update failed is a partial result`() = runTest {
        assertEquals(
            ReaderMainSourceSaveResult.SAVED_LIBRARY_ADD_FAILED,
            saveReaderMainSource(savePrimary = { true }, updateLibrary = { false }),
        )
        assertEquals(
            ReaderMainSourceSaveResult.SAVED_LIBRARY_ADD_FAILED,
            saveReaderMainSource(savePrimary = { true }, updateLibrary = { error("Library unavailable") }),
        )
    }

    @Test
    fun `library update runs only after the primary was saved`() = runTest {
        var libraryUpdates = 0
        val update: suspend () -> Boolean = {
            libraryUpdates++
            true
        }
        assertEquals(ReaderMainSourceSaveResult.FAILED, saveReaderMainSource({ false }, update))
        assertEquals(0, libraryUpdates)
        assertEquals(ReaderMainSourceSaveResult.SAVED, saveReaderMainSource({ true }, update))
        assertEquals(1, libraryUpdates)
    }

    private fun outcome(result: GroupUndoResult) = GroupUndoOutcome(result, GroupJournalActionType.SET_PRIMARY)

    @Test
    fun `undo touches the library only after the previous main source is back`() = runTest {
        var libraryUpdates = 0
        val library: suspend () -> Boolean = {
            libraryUpdates++
            true
        }
        assertEquals(ReaderMainSourceUndoResult.CHANGED, undoReaderMainSource({ outcome(GroupUndoResult.CONFLICT) }, library))
        assertEquals(ReaderMainSourceUndoResult.FAILED, undoReaderMainSource({ outcome(GroupUndoResult.FAILED) }, library))
        assertEquals(0, libraryUpdates)
        assertEquals(ReaderMainSourceUndoResult.UNDONE, undoReaderMainSource({ outcome(GroupUndoResult.RESTORED) }, library))
        assertEquals(1, libraryUpdates)
    }

    @Test
    fun `an entry that is already gone is not offered again`() = runTest {
        assertEquals(
            ReaderMainSourceUndoResult.CHANGED,
            undoReaderMainSource({ GroupUndoOutcome(GroupUndoResult.FAILED) }, { true }),
        )
    }

    @Test
    fun `a failed library removal still reports the restored main source`() = runTest {
        val restored: suspend () -> GroupUndoOutcome = { outcome(GroupUndoResult.RESTORED) }
        assertEquals(ReaderMainSourceUndoResult.UNDONE_LIBRARY_REMOVE_FAILED, undoReaderMainSource(restored) { false })
        assertEquals(
            ReaderMainSourceUndoResult.UNDONE_LIBRARY_REMOVE_FAILED,
            undoReaderMainSource(restored) { error("Library unavailable") },
        )
    }
}

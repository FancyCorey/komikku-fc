package eu.kanade.tachiyomi.ui.reader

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
}

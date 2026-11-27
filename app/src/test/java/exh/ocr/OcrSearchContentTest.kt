package exh.ocr

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OcrSearchContentTest {

    private val emptyIndex = OcrIndexStats(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L)
    private val indexed = OcrIndexStats(1L, 1L, 0L, 0L, 1L, 1L, 42L, 0L)

    @Test
    fun `first run keeps setup after typing and while a search resolves`() {
        val firstRun = OcrSearchScreenModel.State(indexStats = emptyIndex, isLoadingIndexStats = false)
        assertEquals(OcrSearchContent.SETUP, firstRun.searchContent())
        assertEquals(OcrSearchContent.SETUP, firstRun.copy(query = "moon").searchContent())
        assertEquals(OcrSearchContent.SETUP, firstRun.copy(query = "moon", isSearching = true).searchContent())
        assertEquals(OcrSearchContent.IDLE, firstRun.copy(query = "moon", isIndexRunning = true).searchContent())
    }

    @Test
    fun `initial stats loading does not flash setup or no matches for a returning query`() {
        val initial = OcrSearchScreenModel.State()
        assertEquals(OcrSearchContent.IDLE, initial.searchContent())
        assertEquals(OcrSearchContent.SEARCHING, initial.copy(query = "moon").searchContent())
        assertEquals(
            OcrSearchContent.NO_MATCHES,
            initial.copy(query = "moon", isLoadingIndexStats = false).searchContent(),
        )
    }

    @Test
    fun `returning searches distinguish progress no matches and retryable failure`() {
        val query = OcrSearchScreenModel.State(query = "moon", indexStats = indexed, isLoadingIndexStats = false)
        assertEquals(OcrSearchContent.SEARCHING, query.copy(isSearching = true).searchContent())
        assertEquals(OcrSearchContent.NO_MATCHES, query.searchContent())
        assertEquals(
            OcrSearchContent.IDLE,
            query.copy(errorAction = OcrSearchScreenModel.ErrorAction.RETRY_SEARCH).searchContent(),
        )
        assertEquals(
            OcrSearchContent.NO_RECOGNIZED_TEXT,
            query.copy(indexStats = indexed.copy(recognizedPages = 0L)).searchContent(),
        )
    }
}

package eu.kanade.tachiyomi.data.backup.restore.restorers

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.track.model.Track

class MangaTrackingRestoreTest {

    @Test
    fun `another title or account cannot overwrite the saved binding`() {
        val saved = track()
        val incoming = saved.copy(lastChapterRead = 50.0, title = "Other")
        assertEquals(saved, mergeRestoredTrack(saved, incoming.copy(remoteId = 81L)))
        assertEquals(saved, mergeRestoredTrack(saved, incoming.copy(libraryId = 82L)))
    }

    @Test
    fun `a legacy archive can advance progress without replacing saved metadata`() {
        val saved = track()
        val incoming = saved.copy(libraryId = null, lastChapterRead = 9.0, title = "Older title", score = 3.0)

        assertEquals(saved.copy(lastChapterRead = 9.0), mergeRestoredTrack(saved, incoming))
        assertEquals(saved, mergeRestoredTrack(saved, incoming.copy(lastChapterRead = 2.0)))
        assertEquals(saved, mergeRestoredTrack(saved, incoming.copy(lastChapterRead = Double.POSITIVE_INFINITY)))
    }

    private fun track() = Track(
        id = 1L,
        mangaId = 2L,
        trackerId = 3L,
        remoteId = 4L,
        libraryId = 5L,
        title = "Saved title",
        lastChapterRead = 6.0,
        totalChapters = 10L,
        status = 1L,
        score = 8.0,
        remoteUrl = "https://example.test/4",
        startDate = 100L,
        finishDate = 0L,
        private = true,
    )
}

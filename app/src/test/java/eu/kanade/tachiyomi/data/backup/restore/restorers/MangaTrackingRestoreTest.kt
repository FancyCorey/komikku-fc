package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.tachiyomi.data.sync.service.isDriveRestartOf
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

    @Test
    fun `Drive apply preserves a concurrent restart and accepts same-cycle fast-forward`() {
        val saved = track().copy(status = 3, lastChapterRead = 0.0)
        val stale = saved.copy(status = 2, lastChapterRead = 10.0)
        val forward = saved.copy(lastChapterRead = 2.0)
        val isRestart: (Track, Track) -> Boolean = { current, old ->
            current.isDriveRestartOf(old) { _, status, completed -> status == 3L && completed == 2L }
        }
        assertEquals(saved, mergeRestoredTrack(saved, stale, protectDriveRestart = true, isRestart = isRestart))
        assertEquals(forward, mergeRestoredTrack(saved, forward, protectDriveRestart = true, isRestart = isRestart))
        assertEquals(stale, mergeRestoredTrack(stale, saved, protectDriveRestart = true, isRestart = isRestart))
        assertEquals(saved.copy(lastChapterRead = 10.0), mergeRestoredTrack(saved, stale))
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

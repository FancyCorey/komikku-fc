package eu.kanade.tachiyomi.ui.manga.track

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.history.model.History
import java.util.Date

class LocalTrackingSeedSourceTest {

    @Test
    fun `a missing latest chapter cannot hide the newest valid history across versions`() {
        val earlier = chapter(id = 11, number = 9.0)
        val latest = chapter(id = 22, number = 4.0)
        val result = LocalTrackingHistoryProgressPolicy.seed(
            versions = listOf(
                version("A", listOf(earlier), read(earlier.id, 300), read(99, 900)),
                version("B", listOf(latest), read(98, 100), read(latest.id, 500), read(97, 800)),
            ),
            now = 1_000,
        )

        assertNotNull(result)
        assertEquals("B", result?.version)
        assertEquals(latest, result?.chapter)
        assertEquals(500L, result?.progressAt)
        assertEquals(500L, result?.firstReadAt)
    }

    @Test
    fun `a further read mark seeds from its version and preserves the first valid history date`() {
        val historyChapter = chapter(id = 11, number = 4.0)
        val markedChapter = chapter(id = 22, number = 9.0).copy(lastModifiedAt = 50)
        val result = LocalTrackingHistoryProgressPolicy.seed(
            versions = listOf(
                version("A", listOf(historyChapter), read(historyChapter.id, 500)),
                version("B", listOf(markedChapter)),
            ),
            now = 90_000,
        )

        assertNotNull(result)
        assertEquals("B", result?.version)
        assertEquals(markedChapter, result?.chapter)
        assertEquals(50_000L, result?.progressAt)
        assertEquals(500L, result?.firstReadAt)
    }

    @Test
    fun `history without a live chapter or a positive timestamp cannot seed a work`() {
        val unreadChapter = chapter(id = 11, number = 4.0).copy(read = false)
        val result = LocalTrackingHistoryProgressPolicy.seed(
            versions = listOf(
                version("A", listOf(unreadChapter), read(unreadChapter.id, 0), read(99, 900)),
            ),
            now = 1_000,
        )

        assertNull(result)
    }

    private fun chapter(id: Long, number: Double) = Chapter.create().copy(id = id, chapterNumber = number, read = true)

    private fun read(chapterId: Long, at: Long) = History(chapterId, chapterId, Date(at), 1L)

    private fun version(name: String, chapters: List<Chapter>, vararg history: History) =
        LocalTrackingHistoryProgressPolicy.VersionProgress(name, history.toList(), chapters)
}

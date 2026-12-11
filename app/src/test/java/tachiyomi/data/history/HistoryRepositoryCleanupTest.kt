package tachiyomi.data.history

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import tachiyomi.data.openInMemoryTestDriver

class HistoryRepositoryCleanupTest {
    @Test
    fun failedWritesReturnFalseAndCancellationPropagates() {
        val handler = mockk<DatabaseHandler>()
        val repository = HistoryRepositoryImpl(handler)
        val writes = listOf<suspend () -> Boolean>(
            { repository.resetHistory(listOf(1L)) },
            { repository.resetHistoryByMangaIds(listOf(2L)) },
            { repository.deleteAllHistory() },
        )
        coEvery { handler.await(block = any<suspend Database.() -> Unit>()) } throws IllegalStateException("unavailable")
        for (write in writes) assertFalse(runBlocking { write() })

        coEvery { handler.await(block = any<suspend Database.() -> Unit>()) } throws CancellationException("cancelled")
        for (write in writes) {
            assertThrows(CancellationException::class.java) { runBlocking { write() } }
        }
    }

    @Test
    fun selectedResetsKeepReadingTimeAndClearAllRemovesIt() = runBlocking {
        openInMemoryTestDriver().use { driver ->
            Database.Schema.create(driver)
            val database = Database(
                driver = driver,
                historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
                mangasAdapter = Mangas.Adapter(
                    genreAdapter = StringListColumnAdapter,
                    update_strategyAdapter = UpdateStrategyColumnAdapter,
                    memoAdapter = MemoColumnAdapter,
                ),
                chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
            )
            val repository = HistoryRepositoryImpl(AndroidDatabaseHandler(database, driver))
            driver.execute(
                null,
                """
                INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags, cover_last_modified, date_added)
                VALUES (1, 7, '/a', 'A', 0, 1, 1, 0, 0, 0, 0), (2, 7, '/b', 'B', 0, 1, 1, 0, 0, 0, 0)
                """.trimIndent(),
                0,
            )
            driver.execute(
                null,
                """
                INSERT INTO chapters(_id, manga_id, url, name, read, bookmark, last_page_read, chapter_number, source_order, date_fetch, date_upload)
                VALUES (11, 1, '/1', 'One', 1, 0, 1, 1, 0, 0, 0),
                       (12, 1, '/2', 'Two', 1, 0, 1, 2, 1, 0, 0),
                       (13, 2, '/3', 'Three', 1, 0, 1, 1, 0, 0, 0)
                """.trimIndent(),
                0,
            )
            driver.execute(
                null,
                "INSERT INTO history(_id, chapter_id, last_read, time_read) VALUES (21, 11, 1, 10), (22, 12, 2, 20), (23, 13, 3, 30)",
                0,
            )

            assertTrue(repository.resetHistory(listOf(21L)))
            assertEquals(mapOf(21L to 0L, 22L to 2L), repository.getHistoryByMangaId(1).associate { it.id to it.readAt?.time })
            assertTrue(repository.resetHistoryByMangaIds(listOf(1L)))
            assertTrue(repository.getHistoryByMangaId(1).all { it.readAt?.time == 0L })
            assertEquals(3L, repository.getHistoryByMangaId(2).single().readAt?.time)
            assertEquals(60L, repository.getTotalReadDuration())
            assertTrue(repository.deleteAllHistory())
            assertTrue(repository.getHistoryByMangaId(1).isEmpty())
            assertTrue(repository.getHistoryByMangaId(2).isEmpty())
            assertEquals(0L, repository.getTotalReadDuration())
        }
    }
}

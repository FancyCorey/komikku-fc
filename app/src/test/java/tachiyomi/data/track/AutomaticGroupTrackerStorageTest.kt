package tachiyomi.data.track

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import tachiyomi.domain.track.model.Track

class AutomaticGroupTrackerStorageTest {
    @Test
    fun fillsGapsTogetherWithoutReplacingALinkAddedDuringLookup() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver)
            val db = Database(
                driver = driver,
                historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
                mangasAdapter = Mangas.Adapter(
                    genreAdapter = StringListColumnAdapter,
                    update_strategyAdapter = UpdateStrategyColumnAdapter,
                    memoAdapter = MemoColumnAdapter,
                ),
                chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
            )
            for (id in 1..3) {
                driver.execute(
                    null,
                    """
                    INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer,
                        chapter_flags, cover_last_modified, date_added)
                    VALUES ($id, $id, '/$id', 'Title', 0, 1, 1, 0, 0, 0, 0)
                    """.trimIndent(),
                    0,
                )
            }
            val repo = TrackRepositoryImpl(AndroidDatabaseHandler(db, driver))
            val first = Track(0, 1, 2, 71, 15, "Title", 8.0, 15, 1, 0.0, "https://example.test/71", 0, 0, true)
            repo.insert(first)
            val snapshot = repo.getTracksByMangaId(1)
            val missing = listOf(first.copy(mangaId = 2), first.copy(mangaId = 3))
            repo.insert(first.copy(mangaId = 3, remoteId = 72))
            assertFalse(repo.insertGroupBindingsIfUnchanged(snapshot, missing))
            assertTrue(repo.getTracksByMangaId(2).isEmpty())
            assertEquals(72L, repo.getTracksByMangaId(3).single().remoteId)

            repo.delete(3, 2)
            repo.insert(first.copy(mangaId = 2, trackerId = 4, remoteId = 83))
            assertTrue(repo.insertGroupBindingsIfUnchanged(snapshot, missing))
            assertEquals(snapshot, repo.getTracksByMangaId(1))
            assertEquals(setOf(71L, 83L), repo.getTracksByMangaId(2).map { it.remoteId }.toSet())
            assertEquals(first.copy(mangaId = 3), repo.getTracksByMangaId(3).single().copy(id = 0L))
            assertFalse(repo.insertGroupBindingsIfUnchanged(emptyList(), listOf(first) + missing))

            val stale = snapshot.single()
            val advanced = stale.copy(lastChapterRead = 11.0)
            assertFalse(repo.updateIfUnchanged(stale, advanced.copy(remoteId = 99L)))
            assertFalse(repo.updateIfUnchanged(stale, advanced.copy(libraryId = 99L)))
            assertTrue(repo.updateIfUnchanged(stale, advanced))
            assertEquals(advanced, repo.getTrackById(stale.id))

            repo.delete(stale.mangaId, stale.trackerId)
            assertFalse(repo.updateIfUnchanged(advanced, stale))
            assertTrue(repo.getTracksByMangaId(stale.mangaId).isEmpty())

            val replacement = first.copy(remoteId = 99L)
            repo.insert(replacement)
            assertFalse(repo.updateIfUnchanged(advanced, stale))
            assertEquals(replacement, repo.getTracksByMangaId(stale.mangaId).single().copy(id = 0L))
        } finally {
            driver.close()
        }
    }
}

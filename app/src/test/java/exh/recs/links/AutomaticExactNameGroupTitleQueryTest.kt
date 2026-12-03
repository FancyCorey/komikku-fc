package exh.recs.links

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter

class AutomaticExactNameGroupTitleQueryTest {
    @Test
    fun `unrated and restored groups expose display titles without admitting nonprimary aliases`() {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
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

            fun addVersion(id: Long, title: String, group: String?, initialized: Int = 1) {
                driver.execute(
                    null,
                    """
                    INSERT INTO mangas(
                        _id, source, url, title, status, favorite, initialized, viewer,
                        chapter_flags, cover_last_modified, date_added
                    ) VALUES ($id, $id, '/$id', '$title', 0, 0, $initialized, 0, 0, 0, 0)
                    """.trimIndent(),
                    0,
                )
                if (group != null) db.manga_cross_source_linkQueries.upsert(id, "/$id", group, "Stale saved title", 1L, 1L)
            }

            val queries = db.manga_cross_source_group_primaryQueries
            fun titles() = queries.getLocalGroupTitles { group, _, _, local, saved ->
                group to (local ?: saved)
            }.executeAsList()

            addVersion(1L, "Hero!", "ordinary")
            addVersion(2L, "HERO!", "ordinary")
            addVersion(3L, "Another title", "chosen-primary")
            addVersion(4L, "Hero!", "chosen-primary")
            db.manga_cross_source_group_primaryQueries.upsert("chosen-primary", 3L, "/3", 1L)
            addVersion(5L, "Discovered", "uninitialized", initialized = 0)
            addVersion(15L, "Peer label", "uninitialized")
            queries.upsert("uninitialized", 5L, "/5", 1L)
            db.manga_cross_source_linkQueries.upsert(6L, "/absent", "missing", "Restored", 1L, 1L)
            queries.upsert("missing", 6L, "/absent", 1L)
            addVersion(9L, "After Restore", "stale-primary")
            queries.upsert("stale-primary", 10L, "/deleted", 1L)

            addVersion(11L, "Tracked on its own", group = null)
            driver.execute(
                null,
                "INSERT INTO local_tracked_work(id, title, normalized_title, status, created_at, updated_at) " +
                    "VALUES ('standalone', 'Tracked on its own', 'tracked on its own', 'READING', 1, 1)",
                0,
            )
            driver.execute(
                null,
                "INSERT INTO local_tracked_work_source(work_id, source, url, title, confidence, confirmation, created_at, updated_at) " +
                    "VALUES ('standalone', 11, '/11', 'Tracked on its own', 100, 'USER_CONFIRMED', 1, 1)",
                0,
            )

            val first = titles()
            assertNull(uniqueExactGroup("Tracked on its own", first))
            assertEquals(
                setOf(
                    "ordinary" to "Hero!",
                    "ordinary" to "HERO!",
                    "chosen-primary" to "Another title",
                    "uninitialized" to "Discovered",
                    "missing" to "Restored",
                    "stale-primary" to "After Restore",
                ),
                first.toSet(),
            )
            assertEquals("uninitialized", uniqueExactGroup("Discovered", first)?.first)
            assertEquals("missing", uniqueExactGroup("Restored", first)?.first)
            assertEquals("ordinary", uniqueExactGroup(" hero! ", first)?.first)
            assertNull(uniqueExactGroup("Hero", first))
            assertNull(uniqueExactGroup("Stale saved title", first))

            addVersion(7L, "Hero!", "second-ordinary")
            addVersion(8L, "Unrelated", "second-ordinary")
            assertNull(uniqueExactGroup("hero!", titles()))
        }
    }
}

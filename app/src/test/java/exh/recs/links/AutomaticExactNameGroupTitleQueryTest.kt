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
    fun `ordinary groups match their local versions while explicit groups match only their primary`() {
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

            fun addVersion(id: Long, title: String, group: String, initialized: Int = 1) {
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
                db.manga_cross_source_linkQueries.upsert(id, "/$id", group, "Stale saved title", 1L, 1L)
            }

            fun titles() = db.manga_cross_source_group_primaryQueries.getLocalGroupTitles { group, _, title ->
                group to title
            }.executeAsList()

            addVersion(1L, "Hero!", "ordinary")
            addVersion(2L, "HERO!", "ordinary")
            addVersion(3L, "Another title", "chosen-primary")
            addVersion(4L, "Hero!", "chosen-primary")
            db.manga_cross_source_group_primaryQueries.upsert("chosen-primary", 3L, "/3", 1L)
            addVersion(5L, "Hero!", "uninitialized", initialized = 0)
            db.manga_cross_source_linkQueries.upsert(6L, "/absent", "missing", "Hero!", 1L, 1L)

            val first = titles()
            assertEquals(setOf("ordinary" to "Hero!", "ordinary" to "HERO!", "chosen-primary" to "Another title"), first.toSet())
            assertEquals("ordinary", uniqueExactGroup(" hero! ", first)?.first)
            assertNull(uniqueExactGroup("Hero", first))
            assertNull(uniqueExactGroup("Stale saved title", first))

            addVersion(7L, "Hero!", "second-ordinary")
            addVersion(8L, "Unrelated", "second-ordinary")
            assertNull(uniqueExactGroup("hero!", titles()))
        }
    }
}

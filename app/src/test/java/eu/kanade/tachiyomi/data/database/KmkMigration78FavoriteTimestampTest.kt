package eu.kanade.tachiyomi.data.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.data.Database

class KmkMigration78FavoriteTimestampTest {

    @Test
    fun `upgrade from 78 replaces the trigger without changing existing favorites`() {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            assertTrue(Database.Schema.version >= 79L)
            Database.Schema.create(driver)
            // Keep the indexes from fresh creation to exercise the idempotent upgrade path.
            driver.execute(null, "DROP TRIGGER update_last_favorited_at_mangas", 0)
            driver.execute(
                null,
                """
                CREATE TRIGGER update_last_favorited_at_mangas
                AFTER UPDATE OF favorite ON mangas
                BEGIN
                    UPDATE mangas SET favorite_modified_at = strftime('%s', 'now') WHERE _id = new._id;
                END
                """.trimIndent(),
                0,
            )
            driver.insertManga()
            driver.execute(null, METADATA_REFRESH, 0)
            assertTrue(driver.favoriteModifiedAt() > 101L)
            driver.execute(null, "UPDATE mangas SET favorite_modified_at = 101 WHERE _id = 1", 0)

            Database.Schema.migrate(driver, 78L, 79L)

            assertEquals(1L, driver.readLong("SELECT favorite FROM mangas WHERE _id = 1"))
            assertEquals(101L, driver.favoriteModifiedAt())
            driver.assertFavoriteTimestampBehavior()
        }
    }

    @Test
    fun `upgrade from 78 creates the same indexes as a fresh schema`() {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            Database.Schema.create(driver)
            val expected = MIGRATION_INDEXES.associateWith { driver.indexKeyColumns(it) }
            assertTrue(expected.values.all { it.isNotEmpty() })
            MIGRATION_INDEXES.forEach { index -> driver.execute(null, "DROP INDEX $index", 0) }

            Database.Schema.migrate(driver, 78L, 79L)

            assertEquals(expected, MIGRATION_INDEXES.associateWith { driver.indexKeyColumns(it) })
        }
    }

    @Test
    fun `fresh schema updates the timestamp only on a favorite transition`() {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            Database.Schema.create(driver)
            driver.insertManga()
            driver.assertFavoriteTimestampBehavior()
        }
    }

    @Test
    fun `fresh and upgraded libraries stamp only favorites with no explicit event`() {
        for (upgrade in listOf(false, true)) {
            JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
                Database.Schema.create(driver)
                if (upgrade) driver.execute(null, "DROP TRIGGER insert_favorite_modified_at_mangas", 0)
                driver.execute(
                    null,
                    """
                    INSERT INTO mangas (
                        _id, source, url, title, status, favorite, initialized, viewer,
                        chapter_flags, cover_last_modified, date_added, favorite_modified_at
                    ) VALUES
                        (1, 1, '/a', 'A', 0, 1, 1, 0, 0, 0, 87000, NULL),
                        (2, 1, '/b', 'B', 0, 0, 1, 0, 0, 0, 0, 123),
                        (3, 1, '/c', 'C', 0, 1, 1, 0, 0, 0, 1000, 456),
                        (4, 1, '/d', 'D', 0, 0, 1, 0, 0, 0, 0, NULL)
                    """.trimIndent(),
                    0,
                )
                if (upgrade) Database.Schema.migrate(driver, 82L, 83L)
                assertEquals(87L, driver.favoriteModifiedAt())
                assertEquals(123L, driver.readLong("SELECT favorite_modified_at FROM mangas WHERE _id = 2"))
                assertEquals(456L, driver.readLong("SELECT favorite_modified_at FROM mangas WHERE _id = 3"))
                assertEquals(1L, driver.readLong("SELECT count(*) FROM mangas WHERE favorite_modified_at IS NULL"))
                driver.execute(null, "DELETE FROM mangas WHERE _id = 1", 0)
                driver.execute(
                    null,
                    """
                    INSERT INTO mangas (
                        _id, source, url, title, status, favorite, initialized, viewer,
                        chapter_flags, cover_last_modified, date_added
                    ) VALUES (1, 1, '/future', 'Future', 0, 1, 1, 0, 0, 0, 99999999999999)
                    """.trimIndent(),
                    0,
                )
                assertTrue(driver.favoriteModifiedAt() in 1..System.currentTimeMillis() / 1000)
            }
        }
    }

    private fun JdbcSqliteDriver.insertManga() {
        execute(
            null,
            """
            INSERT INTO mangas (
                _id, source, url, title, status, favorite, initialized, viewer,
                chapter_flags, cover_last_modified, date_added, favorite_modified_at
            ) VALUES (1, 1, '/fixture', 'Fixture', 0, 1, 1, 0, 0, 0, 0, 101)
            """.trimIndent(),
            0,
        )
    }

    private fun JdbcSqliteDriver.assertFavoriteTimestampBehavior() {
        execute(null, METADATA_REFRESH, 0)
        assertEquals(101L, favoriteModifiedAt())
        execute(null, "UPDATE mangas SET favorite = 1 WHERE _id = 1", 0)
        assertEquals(101L, favoriteModifiedAt())

        execute(null, "UPDATE mangas SET favorite = 0 WHERE _id = 1", 0)
        assertTrue(favoriteModifiedAt() > 101L)
        execute(null, "UPDATE mangas SET favorite_modified_at = 202 WHERE _id = 1", 0)
        execute(null, METADATA_REFRESH, 0)
        assertEquals(202L, favoriteModifiedAt())

        execute(null, "UPDATE mangas SET favorite = 1 WHERE _id = 1", 0)
        assertTrue(favoriteModifiedAt() > 202L)
    }

    private fun JdbcSqliteDriver.favoriteModifiedAt(): Long =
        readLong("SELECT favorite_modified_at FROM mangas WHERE _id = 1")

    private fun JdbcSqliteDriver.readLong(sql: String): Long = executeQuery(null, sql, { cursor ->
        check(cursor.next().value)
        QueryResult.Value(checkNotNull(cursor.getLong(0)))
    }, 0).value

    private fun JdbcSqliteDriver.indexKeyColumns(index: String): List<String> = executeQuery(
        null,
        """SELECT name, "desc", coll FROM pragma_index_xinfo('$index') WHERE "key" = 1 ORDER BY seqno""",
        { cursor ->
            QueryResult.Value(
                buildList {
                    while (cursor.next().value) {
                        add("${cursor.getString(0)}:${cursor.getLong(1)}:${cursor.getString(2)}")
                    }
                },
            )
        },
        0,
    ).value

    private companion object {
        val MIGRATION_INDEXES = listOf(
            "manga_source_quality_signal_origin_index",
            "manga_source_quality_signal_selected_index",
            "source_recommendation_fit_evaluation_key_index",
            "source_recommendation_fit_pkg_index",
        )

        // The shared metadata update still includes favorite in its SET list.
        const val METADATA_REFRESH = "UPDATE mangas SET title = 'Refreshed', favorite = coalesce(NULL, favorite) WHERE _id = 1"
    }
}

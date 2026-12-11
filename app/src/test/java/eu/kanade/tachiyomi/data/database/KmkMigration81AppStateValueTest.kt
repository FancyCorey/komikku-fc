package eu.kanade.tachiyomi.data.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.data.preference.AppStateValueDatabaseBackend
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter

class KmkMigration81AppStateValueTest {

    @Test
    fun `upgrade from 81 adds the saved app data table`() {
        Class.forName("org.sqlite.JDBC")
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            assertTrue(Database.Schema.version >= 82L)
            Database.Schema.create(driver)
            driver.execute(null, "DROP TABLE app_state_value", 0)

            Database.Schema.migrate(driver, 81L, 82L)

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
            val backend = AppStateValueDatabaseBackend { database }
            backend.write(mapOf("a" to "1", "b" to "2"), emptySet())
            backend.write(mapOf("a" to "3"), setOf("b"))
            assertEquals(mapOf("a" to "3"), backend.loadAll())
        }
    }
}

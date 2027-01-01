package tachiyomi.data.tracker

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupEarlierTrackingValue
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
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
import tachiyomi.domain.tracker.model.EarlierTrackingValue.Field
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus

class EarlierTrackingValuesTest {

    private class Device(driver: JdbcSqliteDriver) {
        private val database = Database(
            driver = driver,
            historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
            mangasAdapter = Mangas.Adapter(
                genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = UpdateStrategyColumnAdapter,
                memoAdapter = MemoColumnAdapter,
            ),
            chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
        )
        private val handler = AndroidDatabaseHandler(database, driver, Dispatchers.Default, Dispatchers.Default)
        val local = LocalTrackerRepositoryImpl(handler)
        val earlier = EarlierTrackingValueRepositoryImpl(handler)
        val db = driver

        suspend fun values(manga: Long = 1L, work: String? = "work") =
            earlier.getForManga(manga, work).map { Triple(it.trackerId, it.field, it.value) }.toSet()

        fun run(sql: String) {
            db.execute(null, sql, 0)
        }

        fun addManga(id: Long, url: String) = run(
            "INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags, " +
                "cover_last_modified, date_added) VALUES ($id, 7, '$url', 'Manga', 0, 1, 1, 0, 0, 0, 0)",
        )

        fun link(start: Long, chapter: Int = 40, remote: Long = 42L) = run(
            "INSERT INTO manga_sync(manga_id, sync_id, remote_id, title, last_chapter_read, total_chapters, status, score, " +
                "remote_url, start_date, finish_date) VALUES (1, 2, $remote, 'Manga', $chapter, 0, 1, 8.5, '', $start, 0)",
        )

        suspend fun track(id: String = "work", url: String = "/manga") {
            local.upsertWork(work.copy(id = id))
            local.upsertSource(
                LocalTrackedWorkSource(
                    workId = id,
                    source = 7L,
                    url = url,
                    title = "Manga",
                    confidence = 100,
                    confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
        }
    }

    private suspend fun onDevice(test: suspend Device.() -> Unit) {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            Database.Schema.create(driver)
            driver.execute(null, "PRAGMA foreign_keys = ON", 0)
            Device(driver).apply { addManga(1L, "/manga") }.test()
        }
    }

    @Test
    fun `every replaced local detail is kept, and normal reading isn't`() = runTest {
        onDevice {
            track()
            local.upsertWork(work.copy(lastChapterNumber = 43.0, updatedAt = 2L))
            assertTrue(values().isEmpty())

            local.upsertWork(
                work.copy(
                    status = LocalTrackedWorkStatus.READING,
                    lastChapterNumber = null,
                    score = 90.0,
                    startDate = null,
                    finishDate = null,
                    updatedAt = 3L,
                ),
            )
            assertEquals(
                setOf(
                    Triple(null, Field.STATUS, "COMPLETED"),
                    Triple(null, Field.CHAPTER, "43.0"),
                    Triple(null, Field.SCORE, "80.0"),
                    Triple(null, Field.START_DATE, "1000"),
                    Triple(null, Field.FINISH_DATE, "2000"),
                ),
                values(),
            )
        }
    }

    @Test
    fun `replaced tracker details are kept however the row was written`() = runTest {
        onDevice {
            link(start = 1000L)
            run("UPDATE manga_sync SET last_chapter_read = 41")
            assertTrue(values().isEmpty())
            run("UPDATE manga_sync SET start_date = 5000, last_chapter_read = 3")
            assertEquals(setOf(Triple(2L, Field.START_DATE, "1000"), Triple(2L, Field.CHAPTER, "41.0")), values())

            // Linking the same entry again replaces the row
            link(start = 0L, chapter = 3)
            assertTrue(Triple(2L, Field.START_DATE, "5000") in values())

            // Another entry's details aren't earlier values of this one
            val before = values()
            link(start = 7000L, chapter = 1, remote = 99L)
            assertEquals(before, values())
        }
    }

    @Test
    fun `only the last 20 of a detail are kept`() = runTest {
        onDevice {
            link(start = 1L)
            track()
            local.upsertWork(work.copy(score = 81.0, updatedAt = 2L))
            for (day in 2L..30L) run("UPDATE manga_sync SET start_date = $day")
            assertEquals((10L..29L).map { it.toString() }.toSet(), values().filter { it.second == Field.START_DATE }.map { it.third }.toSet())
            assertTrue(Triple(null, Field.SCORE, "80.0") in values())
        }
    }

    @Test
    fun `merging local tracking keeps both histories and removing it removes its own`() = runTest {
        onDevice {
            track()
            track("other", "/other")
            local.upsertWork(work.copy(id = "other", startDate = 500L, updatedAt = 2L))
            local.consolidateWork("work", "other")
            assertTrue(Triple(null, Field.START_DATE, "1000") in values())
            local.deleteWork("work")
            assertTrue(values().isEmpty())
        }
    }

    @Test
    fun `a backup brings them back once and Drive sync leaves them out`() = runTest {
        var backup = Backup(emptyList())
        onDevice {
            track()
            link(start = 1000L)
            local.upsertWork(work.copy(startDate = 1500L, updatedAt = 2L))
            run("UPDATE manga_sync SET start_date = 5000")
            backup = Backup(
                emptyList(),
                backupEarlierTrackingValues = earlier.getForBackup(local = true, trackers = true).map(BackupEarlierTrackingValue::from) +
                    BackupEarlierTrackingValue(7L, "/manga", field = "FROM_A_NEWER_VERSION", value = "1", changedAt = 1L),
            )
            assertEquals(1, earlier.getForBackup(local = true, trackers = false).size)
        }
        val decoded = ProtoBuf.decodeFromByteArray(Backup.serializer(), ProtoBuf.encodeToByteArray(Backup.serializer(), backup))
        assertEquals(3, decoded.backupEarlierTrackingValues.size)
        assertTrue(SyncBackupPolicy.outgoing(decoded, tasteProfile = true).backupEarlierTrackingValues.isEmpty())

        onDevice {
            track()
            link(start = 5000L)
            val saved = decoded.backupEarlierTrackingValues.mapNotNull { it.toSaved() }
            repeat(2) { earlier.restore(saved) }
            assertEquals(2, earlier.getForManga(1L, "work").size)
            assertEquals(setOf(Triple(null, Field.START_DATE, "1000"), Triple(2L, Field.START_DATE, "1000")), values())
        }
        // Without the manga there is nothing to attach them to
        onDevice {
            run("DELETE FROM mangas")
            earlier.restore(decoded.backupEarlierTrackingValues.mapNotNull { it.toSaved() })
            assertTrue(earlier.getForBackup(local = true, trackers = true).isEmpty())
        }
    }

    @Test
    fun `an upgraded database matches a new one and keeps its data`() {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            Database.Schema.create(driver)
            val fresh = driver.schema()
            assertTrue(fresh.size >= 7)
            driver.execute(null, "DROP TRIGGER earlier_local_tracking_values", 0)
            driver.execute(null, "DROP TRIGGER earlier_tracker_values", 0)
            driver.execute(null, "DROP TRIGGER earlier_replaced_tracker_values", 0)
            driver.execute(null, "DROP TABLE earlier_tracking_values", 0)
            Device(driver).apply {
                addManga(1L, "/manga")
                link(start = 1000L)
                Database.Schema.migrate(driver, 86L, 87L)
                assertEquals(fresh, driver.schema())
                run("UPDATE manga_sync SET start_date = 2000")
            }
            assertEquals(listOf("1000"), driver.column("SELECT value FROM earlier_tracking_values"))
        }
    }

    private fun JdbcSqliteDriver.schema() = column(
        "SELECT sql FROM sqlite_master WHERE name LIKE 'earlier_%' AND sql IS NOT NULL ORDER BY name",
    ).map { it.split(Regex("\\s+")).joinToString(" ") }

    private fun JdbcSqliteDriver.column(sql: String): List<String> = executeQuery(
        identifier = null,
        sql = sql,
        mapper = { cursor ->
            val found = mutableListOf<String>()
            while (cursor.next().value) found += cursor.getString(0).orEmpty()
            QueryResult.Value(found)
        },
        parameters = 0,
    ).value

    private companion object {
        val work = LocalTrackedWork(
            id = "work", title = "Manga", normalizedTitle = "manga", status = LocalTrackedWorkStatus.COMPLETED,
            lastChapterSource = 7L, lastChapterNumber = 42.0, lastChapterUrl = "/42", lastChapterLabel = "42", lastProgressAt = 1L,
            score = 80.0, startDate = 1000L, finishDate = 2000L, createdAt = 1L, updatedAt = 1L,
        )
    }
}

package eu.kanade.tachiyomi.data.backup.restore

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import exh.recs.TestInjektSupport
import exh.recs.links.catalogueTestDatabase
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.chapter.ChapterRepositoryImpl
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.manga.interactor.FetchInterval
import tachiyomi.domain.manga.interactor.GetMangaByUrlAndSourceId

class MangaRestoreSyncFlagsTest {
    @Test
    fun historyJoinKeepsChapterIdentityAndRemovalDoesNotBlockFutureEdits() {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val db = catalogueTestDatabase(driver)
            seed(driver)
            driver.execute(null, "INSERT INTO history(chapter_id,last_read,time_read) VALUES(101,105,73)", 0)
            val rows = db.historyQueries.getBackupHistory(41L) { url, readAt, duration ->
                Triple(url, readAt?.time, duration)
            }.executeAsList()
            assertEquals(Triple("/a", 105L, 73L), rows.single())
            assertEquals(0, db.historyQueries.getBackupHistory(42L).executeAsList().size)
            driver.execute(null, "UPDATE mangas SET favorite=1 WHERE _id=41", 0)
            db.mangasQueries.applySyncedRemoval(41L)
            db.mangasQueries.setFavoriteModifiedAt(101L, 41L)
            db.mangasQueries.resetIsSyncingForManga(41L)
            val after = db.mangasQueries.getMangaById(41L).executeAsOne()
            assertEquals(false, after.favorite)
            assertEquals(101L, after.favorite_modified_at)
            assertEquals(0L, after.is_syncing)
            driver.execute(null, "UPDATE mangas SET favorite=1 WHERE _id=41", 0)
            assertEquals(after.version + 1, db.mangasQueries.getMangaById(41L).executeAsOne().version)
        }
    }

    private fun seed(driver: JdbcSqliteDriver) {
        driver.execute(
            null,
            """
            INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer,
                chapter_flags, cover_last_modified, date_added, is_syncing)
            VALUES (41, 1, '/target', 'Target', 0, 0, 0, 0, 0, 0, 0, 1),
                   (42, 1, '/other', 'Other', 0, 0, 0, 0, 0, 0, 0, 1)
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO chapters(_id, manga_id, url, name, read, bookmark, last_page_read,
                chapter_number, source_order, date_fetch, date_upload, is_syncing)
            VALUES (101, 41, '/a', 'A', 0, 0, 0, 1, 1, 0, 0, 1),
                   (102, 41, '/b', 'B', 0, 0, 0, 2, 2, 0, 0, 1),
                   (103, 41, '/c', 'C', 0, 0, 0, 3, 3, 0, 0, 0),
                   (104, 42, '/a', 'A', 0, 0, 0, 1, 1, 0, 0, 1)
            """.trimIndent(),
            0,
        )
    }

    private fun restorer(handler: AndroidDatabaseHandler, sync: Boolean = true, drive: Boolean = false) = MangaRestorer(
        isSync = sync,
        resolvedDriveState = drive,
        handler = handler,
        getCategories = mockk { coEvery { await() } returns emptyList() },
        getMangaByUrlAndSourceId = GetMangaByUrlAndSourceId(MangaRepositoryImpl(handler)),
        getChaptersByMangaId = GetChaptersByMangaId(ChapterRepositoryImpl(handler)),
        updateManga = mockk(relaxed = true),
        getTracks = mockk { coEvery { await(any<Long>()) } returns emptyList() },
        insertTrack = mockk(relaxed = true),
        fetchInterval = mockk<FetchInterval> { every { getWindow(any()) } returns (0L to 0L) },
        setCustomMangaInfo = mockk(),
        insertFlatMetadata = mockk(),
        getFlatMetadataById = mockk(),
    )

    @Test
    fun `Drive sync saves the merged details when both copies have the same version`() = runTest {
        TestInjektSupport.ensureCustomMangaInfoBound()
        val memo = """{"key":"drive"}"""
        for (version in listOf(0L, 5L)) {
            JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
                val db = catalogueTestDatabase(driver)
                seed(driver)
                driver.execute(null, "UPDATE mangas SET favorite=1, version=5, notes='tablet' WHERE _id=41", 0)
                restorer(AndroidDatabaseHandler(db, driver), drive = true).restore(
                    BackupManga(
                        source = 1L,
                        url = "/target",
                        title = "Target",
                        favorite = true,
                        version = version,
                        notes = "drive",
                        chapterFlags = 2,
                        viewer_flags = 3,
                        memo = memo.toByteArray(),
                    ),
                    emptyList(),
                )
                val saved = db.mangasQueries.getMangaById(41L).executeAsOne()
                assertEquals(memo, saved.memo.toString())
                assertEquals("drive", saved.notes)
                assertEquals(2L, saved.chapter_flags)
                assertEquals(3L, saved.viewer)
                assertEquals(5L, saved.version)
            }
        }
    }

    @Test
    fun `only resolved Drive restores replace equal version display flags`() = runTest {
        TestInjektSupport.ensureCustomMangaInfoBound()
        for ((sync, drive) in listOf(false to false, true to false, true to true)) {
            JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
                val db = catalogueTestDatabase(driver)
                seed(driver)
                val saved = db.mangasQueries.getMangaById(41L).executeAsOne()
                val incoming = BackupManga(
                    source = 1L,
                    url = "/target",
                    title = "Target",
                    version = saved.version,
                    viewer_flags = 2,
                    chapterFlags = 512,
                )
                restorer(AndroidDatabaseHandler(db, driver), sync, drive).restore(incoming, emptyList())
                val restored = db.mangasQueries.getMangaById(41L).executeAsOne()
                assertEquals(if (drive) 2L else saved.viewer, restored.viewer)
                assertEquals(if (drive) 512L else saved.chapter_flags, restored.chapter_flags)
            }
        }
    }

    @Test
    fun `sync restore clears only the resolved local manga and its flagged chapters`() = runTest {
        TestInjektSupport.ensureCustomMangaInfoBound()
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val db = catalogueTestDatabase(driver)
            seed(driver)
            val handler = AndroidDatabaseHandler(db, driver)
            val restorer = restorer(handler)
            val entry = BackupManga(
                source = 1L,
                url = "/target",
                title = "Target",
                chapters = listOf(BackupChapter("/a", "A", read = true, version = 7L)),
            )
            val bytes = ProtoBuf.encodeToByteArray(BackupManga.serializer(), entry)
            restorer.restore(ProtoBuf.decodeFromByteArray(BackupManga.serializer(), bytes), emptyList())

            fun chapter(id: Long) = db.chaptersQueries.getChapterById(id).executeAsOne()
            assertEquals(0L, db.mangasQueries.getMangaById(41L).executeAsOne().is_syncing)
            assertEquals(0L, chapter(101L).is_syncing)
            assertEquals(true, chapter(101L).read)
            assertEquals(7L, chapter(101L).version)
            assertEquals(0L, chapter(102L).is_syncing)
            // Even a no-op UPDATE fires the last-modified trigger.
            assertEquals(0L, chapter(103L).last_modified_at)
            val other = db.mangasQueries.getMangaById(42L).executeAsOne()
            assertEquals(1L, other.is_syncing)
            assertEquals(0L, other.last_modified_at)
            assertEquals(1L, chapter(104L).is_syncing)
            assertEquals(0L, chapter(104L).last_modified_at)
        }
    }

    @Test
    fun `missing target leaves flags for the global recovery sweep`() {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val db = catalogueTestDatabase(driver)
            seed(driver)
            db.mangasQueries.resetIsSyncingForManga(999L)
            db.chaptersQueries.resetIsSyncingForManga(999L)
            assertEquals(1L, db.mangasQueries.getMangaById(41L).executeAsOne().is_syncing)
            assertEquals(1L, db.chaptersQueries.getChapterById(104L).executeAsOne().is_syncing)

            db.mangasQueries.resetIsSyncing()
            db.chaptersQueries.resetIsSyncing()
            assertEquals(0L, db.mangasQueries.getMangaById(41L).executeAsOne().is_syncing)
            assertEquals(0L, db.chaptersQueries.getChapterById(104L).executeAsOne().is_syncing)
        }
    }
}

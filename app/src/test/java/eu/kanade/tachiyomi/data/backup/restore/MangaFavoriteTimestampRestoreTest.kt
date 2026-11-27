package eu.kanade.tachiyomi.data.backup.restore

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import eu.kanade.tachiyomi.data.sync.service.SyncData
import eu.kanade.tachiyomi.data.sync.service.SyncRemoteSnapshot
import eu.kanade.tachiyomi.data.sync.service.SyncResult
import eu.kanade.tachiyomi.data.sync.service.SyncService
import exh.recs.TestInjektSupport
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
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
import tachiyomi.data.chapter.ChapterRepositoryImpl
import tachiyomi.data.manga.MangaMapper
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.manga.interactor.FetchInterval
import tachiyomi.domain.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.manga.model.MangaUpdate

class MangaFavoriteTimestampRestoreTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun setUpMangaDependencies() {
            TestInjektSupport.ensureCustomMangaInfoBound()
        }
    }

    @Test
    fun `file restore keeps current and legacy favorites eligible for sync across repeat restore and metadata writes`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val fixture = Fixture(driver)
            val archive = wireArchive(
                favorite("/current", favoriteModifiedAt = 1_700_000_012L, dateAdded = 1_600_000_000_000L),
                favorite("/legacy", dateAdded = 1_600_000_001_234L),
                favorite("/undated"),
            )
            val expected = mapOf("/current" to 1_700_000_012L, "/legacy" to 1_600_000_001L, "/undated" to 0L)

            fixture.restoreFile(archive)
            assertEquals(expected, fixture.syncTimestamps())

            val current = fixture.find("/current")
            fixture.handler.await(inTransaction = true) {
                mangasQueries.setFavoriteModifiedAt(1_800_000_000L, current.id)
            }
            val afterLocalChange = expected + ("/current" to 1_800_000_000L)
            fixture.restoreFile(archive)
            assertEquals(afterLocalChange, fixture.syncTimestamps())

            assertTrue(fixture.repository.update(MangaUpdate(id = current.id, title = "Refreshed title")))
            assertEquals("Refreshed title", fixture.find("/current").ogTitle)
            assertEquals(afterLocalChange, fixture.syncTimestamps())
        }
    }

    @Test
    fun `file nonfavorites stay out of sync and a sync restore keeps its archived tombstone timestamp`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val fixture = Fixture(driver)
            val tombstone = favorite("/removed", favoriteModifiedAt = 1_700_000_050L).apply { favorite = false }
            val archive = wireArchive(tombstone)

            fixture.restoreFile(archive)
            assertFalse(fixture.find("/removed").favorite)
            assertNull(fixture.find("/removed").favoriteModifiedAt)
            assertTrue(fixture.syncTimestamps().isEmpty())

            val remote = ProtoBuf.decodeFromByteArray(Backup.serializer(), archive).backupManga.single()
            fixture.restorer(isSync = true).restore(remote, emptyList())
            assertFalse(fixture.find("/removed").favorite)
            assertEquals(mapOf("/removed" to 1_700_000_050L), fixture.syncTimestamps())
        }
    }

    @Test
    fun `file restore re-add keeps its trigger timestamp over an earlier remote removal and repeat restore`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val fixture = Fixture(driver)
            val url = "/readded"
            val archive = wireArchive(favorite(url, favoriteModifiedAt = 100L))
            fixture.restoreFile(archive)

            val id = fixture.find(url).id
            assertTrue(fixture.repository.update(MangaUpdate(id = id, favorite = false)))
            fixture.handler.await(inTransaction = true) {
                mangasQueries.setFavoriteModifiedAt(200L, id)
            }
            assertFalse(fixture.find(url).favorite)
            assertEquals(200L, fixture.syncTimestamps()[url])

            fixture.restoreFile(archive)
            val readded = fixture.find(url)
            assertEquals(id, readded.id)
            assertTrue(readded.favorite)
            val restoredTimestamp = checkNotNull(fixture.syncTimestamps()[url])
            assertTrue(restoredTimestamp > 200L)

            val local = favorite(url, favoriteModifiedAt = restoredTimestamp).apply { version = readded.version }
            val remote = favorite(url, favoriteModifiedAt = 200L).apply {
                favorite = false
                version = readded.version + 1
            }
            val service = object : SyncService(mockk(), Json, SyncPreferences(FakePreferenceStore())) {
                override suspend fun doSync(syncData: SyncData, tasteProfile: Boolean): SyncResult? =
                    error("Use the fake snapshot")
            }
            val result = service.transfer(
                syncData = SyncData(deviceId = "device", backup = Backup(backupManga = listOf(local))),
                tasteProfile = false,
                remote = SyncRemoteSnapshot(Backup(backupManga = listOf(remote)), mergeOrdinary = true, revision = null),
            ) { _, _ -> }
            val merged = result.backup.backupManga.single()
            assertTrue(merged.favorite)
            assertEquals(restoredTimestamp, merged.favoriteModifiedAt)

            fixture.restorer(isSync = true).restore(merged, emptyList())
            fixture.restoreFile(archive)
            assertTrue(fixture.find(url).favorite)
            assertEquals(restoredTimestamp, fixture.syncTimestamps()[url])
        }
    }

    private fun wireArchive(vararg mangas: BackupManga): ByteArray =
        ProtoBuf.encodeToByteArray(Backup.serializer(), Backup(backupManga = mangas.toList()))

    private fun favorite(url: String, favoriteModifiedAt: Long? = null, dateAdded: Long = 0L): BackupManga =
        BackupManga(source = 1L, url = url, title = "Fixture", favorite = true).apply {
            this.favoriteModifiedAt = favoriteModifiedAt
            this.dateAdded = dateAdded
        }

    private class Fixture(driver: JdbcSqliteDriver) {
        val handler: AndroidDatabaseHandler
        val repository: MangaRepositoryImpl

        init {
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
            handler = AndroidDatabaseHandler(db, driver)
            repository = MangaRepositoryImpl(handler)
        }

        fun restorer(isSync: Boolean) = MangaRestorer(
            isSync = isSync,
            handler = handler,
            getCategories = mockk { coEvery { await() } returns emptyList() },
            getMangaByUrlAndSourceId = GetMangaByUrlAndSourceId(repository),
            getChaptersByMangaId = GetChaptersByMangaId(ChapterRepositoryImpl(handler)),
            updateManga = mockk(relaxed = true),
            getTracks = mockk { coEvery { await(any<Long>()) } returns emptyList() },
            insertTrack = mockk(relaxed = true),
            fetchInterval = mockk<FetchInterval> { every { getWindow(any()) } returns (0L to 0L) },
            setCustomMangaInfo = mockk(),
            insertFlatMetadata = mockk(),
            getFlatMetadataById = mockk(),
        )

        suspend fun restoreFile(bytes: ByteArray) {
            val backup = ProtoBuf.decodeFromByteArray(Backup.serializer(), bytes)
            val fileRestorer = restorer(isSync = false)
            backup.backupManga.forEach { fileRestorer.restore(it, backup.backupCategories) }
        }

        suspend fun find(url: String) = checkNotNull(repository.getMangaByUrlAndSourceId(url, 1L))

        suspend fun syncTimestamps(): Map<String, Long?> =
            handler.awaitList { mangasQueries.getMangasWithFavoriteTimestamp(MangaMapper::mapManga) }
                .associate { it.url to it.favoriteModifiedAt }
    }
}

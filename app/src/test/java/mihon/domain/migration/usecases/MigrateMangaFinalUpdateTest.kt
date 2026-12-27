package mihon.domain.migration.usecases

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.domain.manga.interactor.UpdateManga
import exh.recs.TestInjektSupport
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import mihon.domain.migration.models.MigrationFlag
import mihon.domain.source.interactor.UpdateMangaFromRemote
import mihon.domain.source.models.RemoteMangaUpdate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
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
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.history.interactor.UpsertHistory
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import java.time.Instant

class MigrateMangaFinalUpdateTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun bindCustomMangaInfo() {
            TestInjektSupport.ensureCustomMangaInfoBound()
        }
    }

    @Test
    fun `blank selected notes are skipped and preserve the target for copy and migrate`() = runTest {
        for (replace in listOf(false, true)) {
            for (notes in listOf("", " \t\n")) {
                withManga(notes) { repository, current, target ->
                    val flags = setOf(MigrationFlag.NOTES)
                    val useCase = useCase(repository, target)
                    val before = Instant.now().toEpochMilli()
                    assertEquals(
                        MigrationOutcome.Success(flags, emptySet(), flags),
                        useCase.invoke(current, target, replace, flags),
                    )
                    assertSuccessfulWrite(repository, current, target, replace, before, notes = null)
                }
            }
        }
    }

    @Test
    fun `selected nonblank notes and extra fields persist for copy and migrate`() = runTest {
        for (replace in listOf(false, true)) {
            withManga("  Source note  ") { repository, current, target ->
                val flags = setOf(MigrationFlag.NOTES, MigrationFlag.EXTRA)
                val useCase = useCase(repository, target)
                val before = Instant.now().toEpochMilli()
                assertEquals(
                    MigrationOutcome.Success(flags, flags, emptySet()),
                    useCase.invoke(current, target, replace, flags),
                )
                assertSuccessfulWrite(repository, current, target, replace, before, current.notes, extra = true)
            }
        }
    }

    @Test
    fun `disabled notes preserve the target without reporting a skip for copy and migrate`() = runTest {
        for (replace in listOf(false, true)) {
            withManga("Source note") { repository, current, target ->
                val useCase = useCase(repository, target)
                val before = Instant.now().toEpochMilli()
                assertEquals(
                    MigrationOutcome.Success(emptySet(), emptySet(), emptySet()),
                    useCase.invoke(current, target, replace, emptySet()),
                )
                assertSuccessfulWrite(repository, current, target, replace, before, notes = null)
            }
        }
    }

    @Test
    fun `a rejected chapter batch is reported and the rest of the migration still finishes`() = runTest {
        withManga("Source note") { repository, current, target ->
            val history = mockk<UpsertHistory>(relaxUnitFun = true)
            val useCase = useCase(repository, target, chaptersUpdated = false, history = history)
            val flags = setOf(MigrationFlag.CHAPTER, MigrationFlag.CATEGORY, MigrationFlag.NOTES)

            assertEquals(
                MigrationOutcome.Success(
                    requestedFlags = flags,
                    completedFlags = setOf(MigrationFlag.CATEGORY, MigrationFlag.NOTES),
                    skippedFlags = emptySet(),
                    failedFlags = setOf(MigrationFlag.CHAPTER),
                ),
                useCase.invoke(current, target, replace = false, presetFlags = flags),
            )
            assertEquals(1, repository.edits.size)
            assertTrue(repository.row(target.id).favorite)
            coVerify(exactly = 0) { history.awaitAll(any()) }
        }
    }

    @Test
    fun `rejected categories are reported and the rest of the migration still finishes`() = runTest {
        withManga("Source note") { repository, current, target ->
            val history = mockk<UpsertHistory>(relaxUnitFun = true)
            val useCase = useCase(repository, target, categoriesUpdated = false, history = history)
            val flags = setOf(MigrationFlag.CHAPTER, MigrationFlag.CATEGORY, MigrationFlag.NOTES)

            assertEquals(
                MigrationOutcome.Success(
                    requestedFlags = flags,
                    completedFlags = setOf(MigrationFlag.CHAPTER, MigrationFlag.NOTES),
                    skippedFlags = emptySet(),
                    failedFlags = setOf(MigrationFlag.CATEGORY),
                ),
                useCase.invoke(current, target, replace = true, presetFlags = flags),
            )
            assertEquals(1, repository.edits.size)
            assertTrue(repository.row(target.id).favorite)
            assertFalse(repository.row(current.id).favorite)
            coVerify(exactly = 1) { history.awaitAll(any()) }
        }
    }

    @Test
    fun `a failed refresh with no saved chapters keeps the old downloads and still moves the manga`() = runTest {
        withManga("") { repository, current, target ->
            val downloads = mockk<eu.kanade.tachiyomi.data.download.DownloadManager>(relaxUnitFun = true)
            val useCase = useCase(repository, target, refreshFails = true, targetChapters = emptyList(), downloads = downloads)
            val flags = setOf(MigrationFlag.CHAPTER, MigrationFlag.CATEGORY, MigrationFlag.REMOVE_DOWNLOAD)

            assertEquals(
                MigrationOutcome.Success(
                    requestedFlags = flags,
                    completedFlags = setOf(MigrationFlag.CATEGORY),
                    skippedFlags = setOf(MigrationFlag.REMOVE_DOWNLOAD),
                    failedFlags = setOf(MigrationFlag.CHAPTER),
                ),
                useCase.invoke(current, target, replace = true, presetFlags = flags),
            )
            coVerify(exactly = 0) { downloads.deleteManga(any(), any()) }
            assertTrue(repository.row(target.id).favorite)
        }
    }

    @Test
    fun `a failed refresh still copies progress onto chapters the target already has`() = runTest {
        withManga("") { repository, current, target ->
            val useCase = useCase(repository, target, refreshFails = true)
            val flags = setOf(MigrationFlag.CHAPTER)

            assertEquals(
                MigrationOutcome.Success(flags, flags, emptySet()),
                useCase.invoke(current, target, replace = false, presetFlags = flags),
            )
        }
    }

    @Test
    fun `rejected final write reports prior success but never completes notes or extra`() = runTest {
        for (replace in listOf(false, true)) {
            for (notes in listOf("Source note", " ")) {
                withManga(notes) { repository, current, target ->
                    val originalCurrent = repository.row(current.id)
                    val originalTarget = repository.row(target.id)
                    repository.write = { false }
                    val flags = setOf(MigrationFlag.CATEGORY, MigrationFlag.NOTES, MigrationFlag.EXTRA)
                    val useCase = useCase(repository, target)
                    val outcome = assertInstanceOf(
                        MigrationOutcome.PartialFailure::class.java,
                        useCase.invoke(current, target, replace, flags),
                    )
                    assertEquals(flags, outcome.requestedFlags)
                    assertEquals(setOf(MigrationFlag.CATEGORY), outcome.completedFlags)
                    val skipped = if (notes.isBlank()) setOf(MigrationFlag.NOTES) else emptySet()
                    assertEquals(skipped, outcome.skippedFlags)
                    assertNull(outcome.failedAt)
                    assertTrue(outcome.finalUpdateFailed)
                    assertEquals("Final manga update failed", outcome.cause.message)
                    assertEquals(originalCurrent, repository.row(current.id))
                    assertEquals(originalTarget, repository.row(target.id))
                }
            }
        }
    }

    @Test
    fun `cancellation propagates when the final write returns false after catching it`() = runTest {
        withManga("Source note") { repository, current, target ->
            val originalCurrent = repository.row(current.id)
            val originalTarget = repository.row(target.id)
            val cancellation = CancellationException("Aborted final write")
            repository.write = {
                requireNotNull(currentCoroutineContext()[Job]).cancel(cancellation)
                false
            }
            var returned = false
            val result = runCatching {
                withContext(Job()) {
                    useCase(repository, target).invoke(current, target, false, setOf(MigrationFlag.NOTES))
                    returned = true
                }
            }
            assertFalse(returned)
            val failure = assertInstanceOf(CancellationException::class.java, result.exceptionOrNull())
            assertEquals(cancellation.message, failure.message)
            assertEquals(1, repository.edits.size)
            assertEquals(originalCurrent, repository.row(current.id))
            assertEquals(originalTarget, repository.row(target.id))
        }
    }

    @Test
    fun `TRACK never attaches a Local folder and another title to the same work, and the rest still moves`() = runTest {
        for ((currentSource, targetSource) in listOf(0L to 42L, 41L to 0L, 0L to 0L)) {
            withManga("") { repository, current, target ->
                val from = current.copy(source = currentSource)
                val to = target.copy(source = targetSource)
                val tracker = mockk<LocalTrackerRepository> {
                    coEvery { getWorkIdBySourceUrl(from.source, from.url) } returns "existing"
                }
                val flags = setOf(MigrationFlag.TRACK)
                assertEquals(
                    MigrationOutcome.Success(flags, emptySet(), emptySet(), failedFlags = flags),
                    useCase(repository, to, localTracker = tracker)
                        .invoke(from, to, replace = false, presetFlags = flags),
                )
                coVerify(exactly = 0) { tracker.migrateSourceRelationship(any(), any(), any()) }
                assertEquals(1, repository.edits.size)
            }
        }
    }

    @Test
    fun `existing tracker bindings survive migration and an intervening manual link wins`() = runTest {
        for (alreadyLinked in listOf(true, false)) {
            withManga("") { repository, current, target ->
                val original = Track(
                    id = 1L,
                    mangaId = current.id,
                    trackerId = 2L,
                    remoteId = 3L,
                    libraryId = 4L,
                    title = "Original",
                    lastChapterRead = 5.0,
                    totalChapters = 10L,
                    status = 1L,
                    score = 0.0,
                    remoteUrl = "https://example.test/3",
                    startDate = 0L,
                    finishDate = 0L,
                    private = false,
                )
                val other = original.copy(id = 2L, mangaId = target.id, remoteId = 10L)
                val tracks = mockk<GetTracks> {
                    coEvery { getByMangaId(current.id) } returns listOf(original)
                    coEvery { getByMangaId(target.id) } returns if (alreadyLinked) listOf(other) else emptyList()
                }
                val insert = mockk<InsertTrack> {
                    coEvery { insertIfAbsent(original.copy(id = 0, mangaId = target.id)) } returns false
                }
                val local = mockk<LocalTrackerRepository> {
                    coEvery { getWorkIdBySourceUrl(current.source, current.url) } returns null
                }
                val flags = setOf(MigrationFlag.TRACK)

                val result = useCase(repository, target, localTracker = local, tracks = tracks, insert = insert)
                    .invoke(current, target, replace = false, presetFlags = flags)

                assertEquals(MigrationOutcome.Success(flags, emptySet(), emptySet(), failedFlags = flags), result)
                coVerify(exactly = if (alreadyLinked) 0 else 1) { insert.insertIfAbsent(any()) }
                coVerify(exactly = 0) { insert.awaitAll(any()) }
            }
        }
    }

    private fun useCase(
        repository: MangaRepository,
        target: Manga,
        chaptersUpdated: Boolean = true,
        categoriesUpdated: Boolean = true,
        history: UpsertHistory = mockk(relaxUnitFun = true),
        localTracker: LocalTrackerRepository = mockk(),
        refreshFails: Boolean = false,
        targetChapters: List<Chapter> = listOf(Chapter.create().copy(id = 1L, mangaId = target.id)),
        downloads: eu.kanade.tachiyomi.data.download.DownloadManager = mockk(),
        tracks: GetTracks = mockk(),
        insert: InsertTrack = mockk(),
    ): MigrateMangaUseCase = MigrateMangaUseCase(
        sourcePreferences = mockk(),
        trackerManager = mockk { every { trackers } returns emptyList() },
        sourceManager = object : SourceManager by mockk<SourceManager>() {
            override fun get(sourceKey: Long) = StubSource(sourceKey, "en", "Fixture")
        },
        downloadManager = downloads,
        updateManga = UpdateManga(repository, mockk()),
        getChaptersByMangaId = mockk {
            coEvery { await(any(), false) } returns emptyList()
            coEvery { await(target.id, false) } returns targetChapters
        },
        updateChapter = mockk { coEvery { awaitAll(any()) } returns chaptersUpdated },
        getCategories = mockk { coEvery { await(any()) } returns emptyList() },
        setMangaCategories = mockk<SetMangaCategories> { coEvery { await(any(), any()) } returns categoriesUpdated },
        getTracks = tracks,
        insertTrack = insert,
        coverCache = mockk(),
        updateMangaFromRemote = mockk<UpdateMangaFromRemote> {
            coEvery { invoke(manga = target, fetchChapters = true, throttleFunc = any()) } returns
                if (refreshFails) {
                    Result.failure(java.io.IOException("Source unreachable"))
                } else {
                    Result.success(RemoteMangaUpdate(target, emptyList()))
                }
        },
        getHistory = mockk { coEvery { await(any()) } returns emptyList() },
        upsertHistory = history,
        localTrackerRepository = localTracker,
        pageBookmarks = mockk(relaxed = true),
    )

    private suspend fun withManga(
        notes: String,
        block: suspend (RecordingRepository, Manga, Manga) -> Unit,
    ) {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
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
            val repository = RecordingRepository(AndroidDatabaseHandler(database, driver))
            val (current, target) = repository.insertNetworkManga(
                listOf(
                    Manga.create().copy(source = 41L, url = "/source", ogTitle = "Source"),
                    Manga.create().copy(source = 42L, url = "/target", ogTitle = "Target"),
                ),
                updateInfo = false,
            )
            val source = current.copy(favorite = true, dateAdded = 100L, notes = notes, chapterFlags = 32L, viewerFlags = 64L)
            val destination = target.copy(notes = "Target note", chapterFlags = 1L, viewerFlags = 2L)
            for (manga in listOf(source, destination)) {
                assertTrue(
                    repository.update(
                        MangaUpdate(
                            id = manga.id,
                            favorite = manga.favorite,
                            dateAdded = manga.dateAdded,
                            notes = manga.notes,
                            chapterFlags = manga.chapterFlags,
                            viewerFlags = manga.viewerFlags,
                        ),
                    ),
                )
            }
            block(repository, source, destination)
        }
    }

    private suspend fun assertSuccessfulWrite(
        repository: RecordingRepository,
        current: Manga,
        target: Manga,
        replace: Boolean,
        before: Long,
        notes: String?,
        extra: Boolean = false,
    ) {
        val edits = repository.edits.single()
        val targetEdit = edits.last()
        val targetDate = requireNotNull(targetEdit.dateAdded)
        if (replace) {
            assertEquals(MangaUpdate(current.id, favorite = false, dateAdded = 0L), edits.first())
            assertEquals(2, edits.size)
            assertEquals(current.dateAdded, targetDate)
        } else {
            assertEquals(1, edits.size)
            assertTrue(targetDate in before..Instant.now().toEpochMilli())
        }
        val persistedCurrent = repository.row(current.id)
        assertEquals(!replace, persistedCurrent.favorite)
        assertEquals(if (replace) 0L else current.dateAdded, persistedCurrent.date_added)
        assertEquals(current.notes, persistedCurrent.notes)
        assertEquals(
            MangaUpdate(
                target.id,
                favorite = true,
                dateAdded = targetDate,
                notes = notes,
                chapterFlags = current.chapterFlags.takeIf { extra },
                viewerFlags = current.viewerFlags.takeIf { extra },
            ),
            targetEdit,
        )
        val persisted = repository.row(target.id)
        assertEquals(notes ?: target.notes, persisted.notes)
        assertEquals(targetDate, persisted.date_added)
        assertEquals(if (extra) current.chapterFlags else target.chapterFlags, persisted.chapter_flags)
        assertEquals(if (extra) current.viewerFlags else target.viewerFlags, persisted.viewer)
        assertTrue(persisted.favorite)
    }

    private class RecordingRepository(
        private val handler: AndroidDatabaseHandler,
        delegate: MangaRepository = MangaRepositoryImpl(handler),
    ) : MangaRepository by delegate {
        val edits = mutableListOf<List<MangaUpdate>>()
        var write: suspend (List<MangaUpdate>) -> Boolean = delegate::updateAll

        suspend fun row(id: Long): Mangas = handler.awaitOne { mangasQueries.getMangaById(id) }

        override suspend fun updateAll(mangaUpdates: List<MangaUpdate>): Boolean {
            edits += mangaUpdates
            return write(mangaUpdates)
        }
    }
}

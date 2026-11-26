package tachiyomi.data.tracker

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.RecordLocalTrackedChapterProgress
import eu.kanade.domain.track.interactor.SyncLocalTrackingFromExternal
import eu.kanade.domain.track.service.TrackPreferences
import exh.recs.matching.GroupJoinConfirmations
import exh.recs.matching.GroupTrackingLifecycle
import exh.util.FakePreferenceStore
import exh.util.GroupJournalActionType
import exh.util.GroupJournalEntry
import exh.util.GroupLinkSnapshot
import exh.util.GroupPrimarySnapshot
import exh.util.GroupUndoJournal
import exh.util.GroupUndoResult
import exh.util.GroupUndoService
import exh.util.RatedLinkKey
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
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
import tachiyomi.data.taste.TasteRepositoryImpl
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.AlternateSourceBridge
import tachiyomi.domain.taste.model.AlternateSourceBridgeKey
import tachiyomi.domain.taste.model.AlternateSourceBridgeMapping
import tachiyomi.domain.taste.model.AlternateSourceBridgeMappingKey
import tachiyomi.domain.taste.model.AlternateSourceBridgeMappingRelation
import tachiyomi.domain.taste.model.AlternateSourceBridgeMappingState
import tachiyomi.domain.taste.model.CrossSourceGroupChanges
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.repository.AlternateSourceBridgeRepository
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkList
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class LocalTrackerRepositoryTest {

    private fun repository(
        driver: JdbcSqliteDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY),
    ): LocalTrackerRepositoryImpl = LocalTrackerRepositoryImpl(databaseHandler(driver))

    private fun databaseHandler(driver: SqlDriver): AndroidDatabaseHandler {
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
        return AndroidDatabaseHandler(database, driver)
    }

    private fun work(id: String = "work-1") = LocalTrackedWork(
        id = id,
        title = "Example",
        normalizedTitle = "example",
        status = LocalTrackedWorkStatus.READING,
        lastChapterSource = null,
        lastChapterNumber = null,
        lastChapterUrl = null,
        lastChapterLabel = null,
        lastProgressAt = null,
        createdAt = 1_000,
        updatedAt = 1_000,
    )

    private fun source(workId: String = "work-1", url: String = "/example") = LocalTrackedWorkSource(
        workId = workId,
        source = 1,
        url = url,
        title = "Example",
        confidence = 100,
        confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
        createdAt = 1_000,
        updatedAt = 1_000,
    )

    @Test
    fun `badge lookup bounds SQL batches and returns only requested source url pairs`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val queries = mutableListOf<Pair<String, Int>>()
            val countingDriver = object : SqlDriver by driver {
                override fun <R> executeQuery(
                    identifier: Int?,
                    sql: String,
                    mapper: (SqlCursor) -> QueryResult<R>,
                    parameters: Int,
                    binders: (SqlPreparedStatement.() -> Unit)?,
                ): QueryResult<R> {
                    queries += sql to parameters
                    return driver.executeQuery(identifier, sql, mapper, parameters, binders)
                }
            }
            val repository = repository(countingDriver)
            repository.upsertWork(work())
            repository.upsertSource(source(url = "/target-0"))
            repository.upsertSource(source(url = "/target-500"))
            repository.upsertSource(source(url = "/unrequested"))
            repository.upsertSource(source(url = "/target-1").copy(source = 2))
            queries.clear()

            assertTrue(repository.getTrackedSourceKeys(emptySet()).isEmpty())
            assertTrue(queries.isEmpty())

            val keys = (0..500).mapTo(mutableSetOf()) { 1L to "/target-$it" } + (2L to "/target-0")
            assertEquals(setOf(1L to "/target-0", 1L to "/target-500"), repository.getTrackedSourceKeys(keys))
            assertEquals(listOf(501, 2, 2), queries.map { it.second })
            assertTrue(queries.all { (sql, _) -> sql.contains("SELECT url FROM local_tracked_work_source") })
        }
    }

    @Test
    fun `work and source link survive without a manga row`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())

        assertEquals(work(), repository.getWork("work-1"))
        assertEquals(listOf(source()), repository.getSources("work-1"))
    }

    @Test
    fun `local metadata survives database round trip`() = runTest {
        val repository = repository()
        val expected = work().copy(
            score = 8.5,
            startDate = 1_100,
            finishDate = 2_100,
        )

        repository.upsertWork(expected)

        assertEquals(expected, repository.getWork(expected.id))
    }

    @Test
    fun `custom lists are trimmed case deduplicated and replace atomically`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.replaceLists("work-1", listOf(" Reading ", "reading", "Paused"))

        assertEquals(listOf("Paused", "Reading"), repository.getLists("work-1"))
    }

    @Test
    fun `custom list creation times survive entry round trip`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        val entries = listOf(
            LocalTrackedWorkList("Reading", 1_100),
            LocalTrackedWorkList("Paused", 1_200),
        )

        repository.replaceListEntries("work-1", entries)

        assertEquals(entries.sortedBy { it.name.lowercase() }, repository.getListEntries("work-1"))
    }

    @Test
    fun `one source entry cannot be attached to two local works`() = runTest {
        val repository = repository()
        repository.upsertWork(work("work-1"))
        repository.upsertWork(work("work-2"))
        repository.upsertSource(source("work-1"))

        var rejected = false
        try {
            repository.upsertSource(source("work-2"))
        } catch (_: Exception) {
            rejected = true
        }
        assertTrue(rejected)
        assertEquals(emptyList<LocalTrackedWorkSource>(), repository.getSources("work-2"))
    }

    @Test
    fun `consolidating works preserves canonical identity and dependent rows`() = runTest {
        val repository = repository()
        val canonical = work("work-1").copy(score = 7.0, startDate = 1_100)
        val duplicate = work("work-2").copy(score = 8.5, finishDate = 3_100, updatedAt = 3_000)
        repository.upsertWork(canonical)
        repository.upsertWork(duplicate)
        repository.upsertSource(source("work-1", "/canonical"))
        repository.upsertSource(source("work-2", "/duplicate").copy(inheritanceOptedOut = true))
        repository.upsertSourceProgress(
            LocalTrackedWorkSourceProgress(
                workId = "work-2",
                source = 1,
                url = "/duplicate",
                chapterNumber = 12.0,
                chapterUrl = "/duplicate/ch-12",
                chapterLabel = "Chapter 12",
                progressAt = 2_500,
                updatedAt = 2_500,
            ),
        )
        val duplicateList = LocalTrackedWorkList("Favorites", 1_500)
        repository.replaceListEntries("work-2", listOf(duplicateList))

        repository.consolidateWork("work-1", "work-2")

        val merged = repository.getWork("work-1")!!
        assertEquals(canonical.id, merged.id)
        assertEquals("Example", merged.title)
        assertEquals("example", merged.normalizedTitle)
        assertEquals(8.5, merged.score)
        assertEquals(canonical.startDate, merged.startDate)
        assertEquals(duplicate.finishDate, merged.finishDate)
        assertEquals(minOf(canonical.createdAt, duplicate.createdAt), merged.createdAt)
        assertEquals(maxOf(canonical.updatedAt, duplicate.updatedAt), merged.updatedAt)
        assertNull(repository.getWork("work-2"))
        assertEquals(setOf("/canonical", "/duplicate"), repository.getSources("work-1").map { it.url }.toSet())
        assertEquals("work-1", repository.getWorkIdBySourceUrl(1, "/duplicate"))
        val mergedSource = repository.getSources("work-1").single { it.url == "/duplicate" }
        assertEquals(100, mergedSource.confidence)
        assertEquals(LocalTrackedWorkSourceConfirmation.USER_CONFIRMED, mergedSource.confirmation)
        assertTrue(mergedSource.inheritanceOptedOut)
        assertEquals(duplicateList.createdAt, repository.getListEntries("work-1").single().createdAt)
        val mergedProgress = repository.getSourceProgress("work-1", 1, "/duplicate")!!
        assertEquals(12.0, mergedProgress.chapterNumber)
        assertEquals("/duplicate/ch-12", mergedProgress.chapterUrl)
        assertEquals("Chapter 12", mergedProgress.chapterLabel)
        assertEquals(2_500L, mergedProgress.progressAt)
        assertEquals(2_500L, mergedProgress.updatedAt)
        assertEquals(listOf(duplicateList), repository.getListEntries("work-1"))

        repository.consolidateWork("work-1", "work-2")

        assertEquals(merged, repository.getWork("work-1"))
        assertEquals(setOf("/canonical", "/duplicate"), repository.getSources("work-1").map { it.url }.toSet())
        assertEquals(listOf(duplicateList), repository.getListEntries("work-1"))
    }

    @Test
    fun `separating several sources preserves all saved fields and subsequent updates are independent`() = runTest {
        val repository = repository()
        val original = work().copy(
            status = LocalTrackedWorkStatus.COMPLETED,
            lastChapterSource = 9,
            lastChapterNumber = 42.5,
            lastChapterUrl = "/retained/ch-42",
            lastChapterLabel = "Chapter 42.5",
            lastProgressAt = 4_000,
            score = 8.5,
            startDate = 1_100,
            finishDate = 4_100,
            updatedAt = 5_000,
        )
        repository.upsertWork(original)
        val versions = listOf(
            source(url = "/a").copy(title = "Version A", confidence = 73, inheritanceOptedOut = true),
            source(url = "/b").copy(source = 2, confirmation = LocalTrackedWorkSourceConfirmation.SUGGESTED),
            source(url = "/retained").copy(source = 9),
        )
        val progress = versions.mapIndexed { index, version ->
            LocalTrackedWorkSourceProgress(
                workId = original.id,
                source = version.source,
                url = version.url,
                chapterNumber = if (index == 1) null else 12.5 + index,
                chapterUrl = "${version.url}/saved",
                chapterLabel = if (index == 1) "Special" else "Saved chapter",
                progressAt = 2_000 + index.toLong(),
                inheritedFromSource = 9,
                inheritedFromUrl = "/retained",
                updatedAt = 3_000 + index.toLong(),
            )
        }
        versions.forEach { repository.upsertSource(it) }
        progress.forEach { repository.upsertSourceProgress(it) }
        val lists = listOf(LocalTrackedWorkList("Favorites", 1_234), LocalTrackedWorkList("Finished", 2_345))
        repository.replaceListEntries(original.id, lists)
        val selected = versions.take(2).map { it.source to it.url }.toSet()

        repository.separateSources(selected, now = 6_000)

        val ids = versions.map { repository.getWorkIdBySourceUrl(it.source, it.url)!! }
        assertEquals(3, ids.toSet().size)
        assertEquals(original.id, ids.last())
        assertEquals(3, repository.getAllWorksAsFlow().first().size)
        versions.take(2).forEachIndexed { index, version ->
            val id = ids[index]
            assertEquals(original.copy(id = id, updatedAt = 6_000), repository.getWork(id))
            assertEquals(listOf(version.copy(workId = id)), repository.getSources(id))
            assertEquals(progress[index].copy(workId = id), repository.getSourceProgress(id, version.source, version.url))
            assertNull(repository.getSourceProgress(original.id, version.source, version.url))
            assertEquals(lists, repository.getListEntries(id))
        }
        assertEquals(original, repository.getWork(original.id))
        assertEquals(listOf(versions.last()), repository.getSources(original.id))
        assertEquals(progress.last(), repository.getSourceProgress(original.id, 9, "/retained"))
        assertEquals(lists, repository.getListEntries(original.id))

        val separated = repository.getAllWorksAsFlow().first()
        repository.separateSources(selected, now = 7_000)
        assertEquals(separated, repository.getAllWorksAsFlow().first())
        assertEquals(ids, versions.map { repository.getWorkIdBySourceUrl(it.source, it.url) })

        repository.recordProgress(ids[0], 1, 50.0, "/a/new", "Chapter 50", 8_000)
        repository.recordSourceProgress(
            progress[0].copy(workId = ids[0], chapterNumber = 50.0, progressAt = 8_000, updatedAt = 8_000),
        )
        repository.upsertWork(repository.getWork(ids[0])!!.copy(score = 9.0))
        repository.replaceListEntries(ids[0], emptyList())
        assertEquals(50.0, repository.getWork(ids[0])!!.lastChapterNumber)
        assertEquals(original.copy(id = ids[1], updatedAt = 6_000), repository.getWork(ids[1]))
        assertEquals(progress[1].copy(workId = ids[1]), repository.getSourceProgress(ids[1], 2, "/b"))
        assertEquals(lists, repository.getListEntries(ids[1]))
        assertEquals(original, repository.getWork(original.id))
        assertEquals(lists, repository.getListEntries(original.id))
        repository.recordProgress(original.id, 9, 60.0, "/retained/new", "Chapter 60", 9_000)
        assertEquals(50.0, repository.getWork(ids[0])!!.lastChapterNumber)
        assertEquals(42.5, repository.getWork(ids[1])!!.lastChapterNumber)
    }

    @Test
    fun `separating all sources preserves progress with foreign keys enabled or disabled`() = runTest {
        for (foreignKeys in listOf("ON", "OFF")) {
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            try {
                driver.execute(null, "PRAGMA foreign_keys = $foreignKeys", 0)
                val repository = repository(driver)
                val original = work().copy(lastChapterNumber = 25.0, lastChapterLabel = "Chapter 25", lastProgressAt = 4_000)
                repository.upsertWork(original)
                // Same provider, different URLs must still become separate works.
                val versions = listOf(source(url = "/a"), source(url = "/b"), source(url = "/c"))
                versions.forEach { repository.upsertSource(it) }
                val saved = LocalTrackedWorkSourceProgress(
                    workId = original.id,
                    source = 1,
                    url = "/a",
                    chapterNumber = 12.0,
                    chapterUrl = "/a/ch-12",
                    chapterLabel = "Chapter 12",
                    progressAt = 2_000,
                    updatedAt = 2_000,
                )
                repository.upsertSourceProgress(saved)
                val lists = listOf(LocalTrackedWorkList("Favorites", 1_234))
                repository.replaceListEntries(original.id, lists)
                val selected = versions.map { it.source to it.url }.toSet()

                repository.separateSources(selected, now = 500)

                assertNull(repository.getWork(original.id))
                assertTrue(repository.getSources(original.id).isEmpty())
                assertTrue(repository.getListEntries(original.id).isEmpty())
                assertNull(repository.getSourceProgress(original.id, 1, "/a"))
                val ids = versions.map { repository.getWorkIdBySourceUrl(it.source, it.url)!! }
                assertEquals(3, ids.toSet().size)
                assertFalse(original.id in ids)
                versions.forEachIndexed { index, version ->
                    assertEquals(original.copy(id = ids[index]), repository.getWork(ids[index]))
                    assertEquals(listOf(version.copy(workId = ids[index])), repository.getSources(ids[index]))
                    assertEquals(lists, repository.getListEntries(ids[index]))
                }
                assertEquals(saved.copy(workId = ids[0]), repository.getSourceProgress(ids[0], 1, "/a"))
                assertNull(repository.getSourceProgress(ids[1], 1, "/b"))
                assertNull(repository.getSourceProgress(ids[2], 1, "/c"))
                val works = repository.getAllWorksAsFlow().first()
                repository.separateSources(selected, now = 9_000)
                assertEquals(works, repository.getAllWorksAsFlow().first())
                assertEquals(3, works.size)
            } finally {
                driver.close()
            }
        }
    }

    @Test
    fun `separating single source untracked and empty selections is a no op`() = runTest {
        val repository = repository()
        val original = work()
        repository.upsertWork(original)
        repository.upsertSource(source())
        repository.separateSources(emptySet(), now = 2_000)
        repository.separateSources(setOf(1L to "/example", 99L to "/untracked"), now = 3_000)
        assertEquals(listOf(original), repository.getAllWorksAsFlow().first())
        assertEquals(listOf(source()), repository.getSources(original.id))
        assertNull(repository.getWorkIdBySourceUrl(99, "/untracked"))
    }

    @Test
    fun `group undo rolls back a tracker split if membership restore fails or is cancelled`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            driver.execute(null, "PRAGMA foreign_keys = ON", 0)
            val handler = databaseHandler(driver)
            val tracker = LocalTrackerRepositoryImpl(handler)
            val taste = TasteRepositoryImpl(handler)
            val links = GetCrossSourceMangaLinks(taste)
            val primaries = GetCrossSourceGroupPrimary(taste)
            val originalWork = work()
            val mover = source(url = "/move")
            val keeper = source(url = "/keep")
            val progress = LocalTrackedWorkSourceProgress(
                workId = originalWork.id,
                source = mover.source,
                url = mover.url,
                chapterNumber = 12.0,
                chapterUrl = "/chapter12",
                chapterLabel = "Chapter 12",
                progressAt = 2_000,
                updatedAt = 2_000,
            )
            val lists = listOf(LocalTrackedWorkList("Favorites", 1_234))
            tracker.upsertWork(originalWork)
            listOf(mover, keeper).forEach { tracker.upsertSource(it) }
            tracker.upsertSourceProgress(progress)
            tracker.replaceListEntries(originalWork.id, lists)
            val joined = CrossSourceMangaLink(mover.source, mover.url, "joined", mover.title, 1_000, 2_000)
            val old = joined.copy(groupId = "original", updatedAt = 1_000)
            val peer = joined.copy(url = keeper.url)
            taste.upsertCrossSourceMangaLinks(listOf(joined, peer))
            val key = RatedLinkKey(mover.source, mover.url)
            val primary = GroupPrimarySnapshot("original", mover.source, mover.url, 1_000)
            val entry = GroupJournalEntry(
                id = GroupJournalEntry.newId(),
                timestamp = 2_000,
                actionType = GroupJournalActionType.MERGE,
                touchedKeys = setOf(key),
                previousLinks = mapOf(key to GroupLinkSnapshot.from(old)),
                expectedPostLinks = mapOf(key to GroupLinkSnapshot.from(joined)),
                touchedGroupIds = setOf("original"),
                previousPrimaries = mapOf("original" to primary),
                expectedPostPrimaries = mapOf("original" to null),
            )

            var restoreFailure: Throwable? = null
            val service = GroupUndoService(links, primaries, RestoreCrossSourceGroupState(taste)) { block ->
                try {
                    handler.await(inTransaction = true) { block() }
                } catch (e: Exception) {
                    restoreFailure = e
                    throw e
                }
            }
            val lifecycle = GroupTrackingLifecycle(links, primaries, repository = lazy { tracker }, clock = { 3_000 })
            val cancellingTracker = object : LocalTrackerRepository by tracker {
                override suspend fun separateSources(sources: Set<Pair<Long, String>>, now: Long) {
                    tracker.separateSources(sources, now)
                    check(tracker.getWorkIdBySourceUrl(mover.source, mover.url) != originalWork.id)
                    throw CancellationException("cancelled after the split")
                }
            }
            val cancelled = GroupTrackingLifecycle(links, primaries, repository = lazy { cancellingTracker }, clock = { 3_000 })
            val confirmations = mockk<GroupJoinConfirmations>(relaxed = true)
            suspend fun assertOriginalState() {
                assertEquals(setOf(joined, peer), links.awaitAll().toSet())
                assertNull(primaries.awaitByGroupId("original"))
                assertEquals(listOf(originalWork), tracker.getAllWorksAsFlow().first())
                assertEquals(setOf(mover, keeper), tracker.getSources(originalWork.id).toSet())
                assertEquals(progress, tracker.getSourceProgress(originalWork.id, mover.source, mover.url))
                assertEquals(lists, tracker.getListEntries(originalWork.id))
                assertEquals(listOf(entry), GroupUndoJournal.snapshot())
                assertNull(GroupUndoJournal.recoveryFor(entry.id))
            }

            GroupUndoJournal.record(entry)
            try {
                // This trigger fires only if the tracking split is already visible inside the same transaction.
                driver.execute(
                    null,
                    """
                    CREATE TRIGGER fail_group_undo BEFORE UPDATE OF group_id ON manga_cross_source_link
                    WHEN NEW.group_id = 'original' AND EXISTS (
                        SELECT 1 FROM local_tracked_work_source
                        WHERE source = NEW.source AND url = NEW.url AND work_id != 'work-1'
                    )
                    BEGIN SELECT RAISE(ABORT, 'injected restore after split'); END
                    """.trimIndent(),
                    0,
                )
                assertEquals(GroupUndoResult.FAILED, lifecycle.undo(entry.id, service, confirmations).result)
                assertTrue(generateSequence(restoreFailure) { it.cause }.any { it.message.orEmpty().contains("injected restore after split") })
                assertOriginalState()

                driver.execute(null, "DROP TRIGGER fail_group_undo", 0)
                val failure = runCatching { cancelled.undo(entry.id, service, confirmations) }.exceptionOrNull()
                assertTrue(failure is CancellationException)
                assertOriginalState()

                assertEquals(GroupUndoResult.RESTORED, lifecycle.undo(entry.id, service, confirmations).result)
                assertEquals(setOf(old, peer), links.awaitAll().toSet())
                assertEquals(primary.toPrimary(), primaries.awaitByGroupId("original"))
                val separatedId = requireNotNull(tracker.getWorkIdBySourceUrl(mover.source, mover.url))
                assertFalse(separatedId == originalWork.id)
                assertEquals(originalWork.id, tracker.getWorkIdBySourceUrl(keeper.source, keeper.url))
                assertEquals(progress.copy(workId = separatedId), tracker.getSourceProgress(separatedId, mover.source, mover.url))
                assertEquals(lists, tracker.getListEntries(separatedId))
                assertTrue(GroupUndoJournal.isEmpty())
            } finally {
                GroupUndoJournal.removeById(entry.id)
            }
        }
    }

    @Test
    fun `primary-only undo checks the current row inside the restore transaction`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val handler = databaseHandler(driver)
            val taste = TasteRepositoryImpl(handler)
            val links = GetCrossSourceMangaLinks(taste)
            val primaries = GetCrossSourceGroupPrimary(taste)
            val previous = GroupPrimarySnapshot("group", 1L, "/previous", 1L)
            val expected = GroupPrimarySnapshot("group", 2L, "/expected", 2L)
            val later = GroupPrimarySnapshot("group", 3L, "/later", 3L)
            val entry = GroupJournalEntry(
                id = GroupJournalEntry.newId(),
                timestamp = 2L,
                actionType = GroupJournalActionType.SET_PRIMARY,
                touchedKeys = emptySet(),
                previousLinks = emptyMap(),
                expectedPostLinks = emptyMap(),
                touchedGroupIds = setOf("group"),
                previousPrimaries = mapOf("group" to previous),
                expectedPostPrimaries = mapOf("group" to expected),
            )
            val fresh = entry.copy(id = GroupJournalEntry.newId())
            var transactions = 0
            val service = GroupUndoService(links, primaries, RestoreCrossSourceGroupState(taste)) { block ->
                if (transactions++ == 0) {
                    // Model a competing write just before Undo takes the transaction, without relying on the process watch.
                    handler.await {
                        manga_cross_source_group_primaryQueries.upsert(later.groupId, later.source, later.url, later.updatedAt)
                    }
                }
                handler.await(inTransaction = true) { block() }
            }
            val lifecycle = GroupTrackingLifecycle(links, primaries, repository = lazy { error("Primary Undo does not split tracking") })
            val confirmations = mockk<GroupJoinConfirmations>(relaxed = true)
            taste.upsertCrossSourceGroupPrimary(expected.toPrimary())
            GroupUndoJournal.record(entry)
            try {
                assertEquals(GroupUndoResult.CONFLICT, lifecycle.undo(entry.id, service, confirmations).result)
                assertEquals(later.toPrimary(), primaries.awaitByGroupId("group"))
                assertEquals(listOf(entry), GroupUndoJournal.snapshot())

                GroupUndoJournal.removeById(entry.id)
                taste.upsertCrossSourceGroupPrimary(expected.toPrimary())
                GroupUndoJournal.record(fresh)
                assertEquals(GroupUndoResult.RESTORED, lifecycle.undo(fresh.id, service, confirmations).result)
                assertEquals(previous.toPrimary(), primaries.awaitByGroupId("group"))
                assertTrue(GroupUndoJournal.isEmpty())
                assertEquals(2, transactions)
            } finally {
                GroupUndoJournal.removeById(entry.id)
                GroupUndoJournal.removeById(fresh.id)
            }
        }
    }

    @Test
    fun `group observation only reads watched rows and never enumerates a bulk clear`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val queries = mutableListOf<String>()
            val countingDriver = object : SqlDriver by driver {
                override fun <R> executeQuery(
                    identifier: Int?,
                    sql: String,
                    mapper: (SqlCursor) -> QueryResult<R>,
                    parameters: Int,
                    binders: (SqlPreparedStatement.() -> Unit)?,
                ): QueryResult<R> {
                    queries += sql
                    return driver.executeQuery(identifier, sql, mapper, parameters, binders)
                }
            }
            val taste = TasteRepositoryImpl(databaseHandler(countingDriver))
            val links = (0L..79L).map { CrossSourceMangaLink(it, "/$it", "g$it", "Title", 1L, 1L) }
            val primaries = links.map { CrossSourceGroupPrimary(it.groupId, it.source, it.url, 1L) }
            suspend fun restore(from: Int = 0) {
                taste.restoreCrossSourceGroupState(links.drop(from), emptyList(), primaries.drop(from), emptyList())
            }
            fun assertObservationReads(links: Int, primaries: Int) {
                assertEquals(links, queries.count { it.contains("FROM manga_cross_source_link") }, queries.toString())
                assertEquals(primaries, queries.count { it.contains("FROM manga_cross_source_group_primary") }, queries.toString())
                assertTrue(queries.all { "WHERE" in it }, queries.toString())
                queries.clear()
            }

            queries.clear()
            restore()
            assertObservationReads(0, 0)
            taste.deleteAllCrossSourceMangaLinks()
            taste.deleteAllCrossSourceGroupPrimaries()
            assertObservationReads(0, 0)
            restore()
            CrossSourceGroupChanges.watch("count-untouched-link", setOf(CrossSourceRecordKey(0L, "/0")), emptySet())
            CrossSourceGroupChanges.watch("count-untouched-primary", emptySet(), setOf("g0"))
            CrossSourceGroupChanges.watch("count-touched-link", setOf(CrossSourceRecordKey(1L, "/1")), emptySet())
            CrossSourceGroupChanges.watch("count-touched-primary", emptySet(), setOf("g1"))
            try {
                restore(from = 2)
                assertObservationReads(0, 0)
                val refreshed = links[1].copy(title = "Refreshed", updatedAt = 2L)
                taste.restoreCrossSourceGroupState(
                    listOf(refreshed) + links.drop(2),
                    emptyList(),
                    listOf(primaries[1].copy(updatedAt = 2L)) + primaries.drop(2),
                    emptyList(),
                )
                assertObservationReads(2, 2)
                assertFalse(CrossSourceGroupChanges.hasChanged("count-touched-link"))
                assertFalse(CrossSourceGroupChanges.hasChanged("count-touched-primary"))
                assertFalse(CrossSourceGroupChanges.hasChanged("count-untouched-link"))
                assertFalse(CrossSourceGroupChanges.hasChanged("count-untouched-primary"))

                taste.restoreCrossSourceGroupState(
                    listOf(refreshed.copy(groupId = "new")),
                    emptyList(),
                    listOf(primaries[1].copy(source = 9L, url = "/9")),
                    emptyList(),
                )
                assertObservationReads(2, 2)
                assertTrue(CrossSourceGroupChanges.hasChanged("count-touched-link"))
                assertTrue(CrossSourceGroupChanges.hasChanged("count-touched-primary"))
                assertFalse(CrossSourceGroupChanges.hasChanged("count-untouched-link"))
                assertFalse(CrossSourceGroupChanges.hasChanged("count-untouched-primary"))

                taste.deleteAllCrossSourceMangaLinks()
                taste.deleteAllCrossSourceGroupPrimaries()
                assertObservationReads(2, 2)
                assertTrue(CrossSourceGroupChanges.hasChanged("count-untouched-link"))
                assertTrue(CrossSourceGroupChanges.hasChanged("count-untouched-primary"))
            } finally {
                listOf("count-touched-link", "count-touched-primary", "count-untouched-link", "count-untouched-primary")
                    .forEach(CrossSourceGroupChanges::forget)
            }
        }
    }

    @Test
    fun `nested commits notify the watches present for each write without backdating replacements`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val handler = databaseHandler(driver)
            val taste = TasteRepositoryImpl(handler)
            val original = CrossSourceMangaLink(1L, "/member", "a", "Title", 1L, 1L)
            val key = CrossSourceRecordKey(original.source, original.url)
            val earlier = "ordering-earlier"
            val replacement = "ordering-replacement"
            val later = "ordering-later"
            taste.upsertCrossSourceMangaLinks(listOf(original))
            CrossSourceGroupChanges.watch(earlier, setOf(key), emptySet())
            CrossSourceGroupChanges.watch(replacement, setOf(key), emptySet())
            try {
                handler.await(inTransaction = true) {
                    taste.upsertCrossSourceMangaLinks(listOf(original.copy(groupId = "b")))
                    assertFalse(CrossSourceGroupChanges.hasChanged(earlier))
                    CrossSourceGroupChanges.watch(replacement, setOf(key), emptySet())
                    CrossSourceGroupChanges.watch(later, setOf(key), emptySet())
                }
                assertTrue(CrossSourceGroupChanges.hasChanged(earlier))
                assertFalse(CrossSourceGroupChanges.hasChanged(replacement))
                assertFalse(CrossSourceGroupChanges.hasChanged(later))

                taste.upsertCrossSourceMangaLinks(listOf(original))
                assertTrue(CrossSourceGroupChanges.hasChanged(replacement))
                assertTrue(CrossSourceGroupChanges.hasChanged(later))
            } finally {
                listOf(earlier, replacement, later).forEach(CrossSourceGroupChanges::forget)
            }
        }
    }

    @Test
    fun `unjournaled moves supersede undo only after a semantic change commits`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            val handler = databaseHandler(driver)
            val taste = TasteRepositoryImpl(handler)
            val links = GetCrossSourceMangaLinks(taste)
            val primaries = GetCrossSourceGroupPrimary(taste)
            val original = CrossSourceMangaLink(1L, "/member", "a", "Title", 1L, 1L)
            val destination = original.copy(groupId = "b", updatedAt = 2L)
            val key = RatedLinkKey(original.source, original.url)
            val entry = GroupJournalEntry(
                id = GroupJournalEntry.newId(),
                timestamp = 2L,
                actionType = GroupJournalActionType.MOVE_MEMBER,
                touchedKeys = setOf(key),
                previousLinks = mapOf(key to GroupLinkSnapshot.from(original)),
                expectedPostLinks = mapOf(key to GroupLinkSnapshot.from(destination)),
                touchedGroupIds = emptySet(),
                previousPrimaries = emptyMap(),
                expectedPostPrimaries = emptyMap(),
            )
            taste.upsertCrossSourceMangaLinks(listOf(destination))
            GroupUndoJournal.record(entry)
            try {
                val refreshed = destination.copy(title = "Refreshed", updatedAt = 3L)
                taste.upsertCrossSourceMangaLinks(listOf(refreshed))
                assertFalse(GroupUndoJournal.isSuperseded(entry.id))
                val failure = runCatching {
                    handler.await(inTransaction = true) {
                        taste.restoreCrossSourceGroupState(listOf(refreshed.copy(groupId = "c")), emptyList(), emptyList(), emptyList())
                        error("rollback after move")
                    }
                }.exceptionOrNull()
                assertEquals("rollback after move", failure?.message)
                assertFalse(GroupUndoJournal.isSuperseded(entry.id))
                assertEquals(refreshed, links.awaitBySourceUrl(1L, "/member"))

                taste.restoreCrossSourceGroupState(listOf(refreshed.copy(groupId = "c")), emptyList(), emptyList(), emptyList())
                taste.restoreCrossSourceGroupState(listOf(refreshed), emptyList(), emptyList(), emptyList())
                assertTrue(GroupUndoJournal.isSuperseded(entry.id))
                val service = GroupUndoService(links, primaries, RestoreCrossSourceGroupState(taste)) { block ->
                    handler.await(inTransaction = true) { block() }
                }
                assertEquals(GroupUndoResult.CONFLICT, service.restore(entry.id).result)
                assertEquals(refreshed, links.awaitBySourceUrl(1L, "/member"))
            } finally {
                GroupUndoJournal.removeById(entry.id)
            }
        }
    }

    @Test
    fun `separation failure rolls back earlier work and moved progress across the entire selection`() = runTest {
        for (foreignKeys in listOf("ON", "OFF")) {
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            try {
                driver.execute(null, "PRAGMA foreign_keys = $foreignKeys", 0)
                val repository = repository(driver)
                val originals = listOf(work("work-1"), work("work-2"))
                val versions = originals.flatMap { original ->
                    listOf(source(original.id, "/${original.id}/move"), source(original.id, "/${original.id}/keep"))
                }
                originals.forEach { repository.upsertWork(it) }
                versions.forEach { repository.upsertSource(it) }
                val progress = versions.map { version ->
                    LocalTrackedWorkSourceProgress(
                        workId = version.workId,
                        source = version.source,
                        url = version.url,
                        chapterNumber = 12.0,
                        chapterUrl = "${version.url}/chapter",
                        chapterLabel = "Chapter 12",
                        progressAt = 2_000,
                        updatedAt = 2_000,
                    )
                }
                progress.forEach { repository.upsertSourceProgress(it) }
                val lists = listOf(LocalTrackedWorkList("Favorites", 1_234))
                originals.forEach { repository.replaceListEntries(it.id, lists) }
                // Fail after the first work has been separated and the second source's old rows deleted.
                driver.execute(
                    null,
                    """
                    CREATE TRIGGER fail_second_separation BEFORE INSERT ON local_tracked_work_source
                    WHEN NEW.url = '/work-2/move' AND NEW.work_id != 'work-2'
                    BEGIN SELECT RAISE(ABORT, 'injected separation failure'); END
                    """.trimIndent(),
                    0,
                )
                val failure = runCatching {
                    repository.separateSources(linkedSetOf(1L to "/work-1/move", 1L to "/work-2/move"), now = 3_000)
                }.exceptionOrNull()
                assertTrue(failure != null)
                assertTrue(
                    generateSequence(failure) { it.cause }
                        .any { it.message.orEmpty().contains("injected separation failure") },
                )
                assertEquals(originals, repository.getAllWorksAsFlow().first())
                originals.forEach { original ->
                    assertEquals(
                        versions.filter { it.workId == original.id }.toSet(),
                        repository.getSources(original.id).toSet(),
                    )
                    assertEquals(lists, repository.getListEntries(original.id))
                }
                progress.forEach {
                    assertEquals(it, repository.getSourceProgress(it.workId, it.source, it.url))
                    assertEquals(it.workId, repository.getWorkIdBySourceUrl(it.source, it.url))
                }
                driver.execute(null, "DROP TRIGGER fail_second_separation", 0)
                repository.separateSources(linkedSetOf(1L to "/work-1/move", 1L to "/work-2/move"), now = 3_000)
                assertEquals(4, repository.getAllWorksAsFlow().first().size)
                progress.forEach {
                    val id = repository.getWorkIdBySourceUrl(it.source, it.url)!!
                    assertEquals(it.copy(workId = id), repository.getSourceProgress(id, it.source, it.url))
                    if (it.url.endsWith("/move")) {
                        assertFalse(id == it.workId)
                        assertNull(repository.getSourceProgress(it.workId, it.source, it.url))
                    } else {
                        assertEquals(it.workId, id)
                    }
                }
            } finally {
                driver.close()
            }
        }
    }

    @Test
    fun `deleting local work removes only its local links and lists`() = runTest {
        val repository = repository()
        repository.upsertWork(work("work-1"))
        repository.upsertWork(work("work-2"))
        repository.upsertSource(source("work-1"))
        repository.upsertSource(source("work-2", "/other"))
        repository.replaceLists("work-1", listOf("Reading"))

        repository.deleteWork("work-1")

        assertEquals(null, repository.getWork("work-1"))
        assertEquals(emptyList<LocalTrackedWorkSource>(), repository.getSources("work-1"))
        assertEquals(emptyList<String>(), repository.getLists("work-1"))
        assertEquals(listOf(source("work-2", "/other")), repository.getSources("work-2"))
    }

    @Test
    fun `progress resolves by source url and never regresses recognized chapter number`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())

        assertEquals("work-1", repository.getWorkIdBySourceUrl(1, "/example"))
        repository.recordProgress("work-1", 1, 10.0, "/chapter-10", "Chapter 10", 2_000)
        repository.recordProgress("work-1", 1, 9.0, "/chapter-9", "Chapter 9", 3_000)

        val retained = repository.getWork("work-1")!!
        assertEquals(10.0, retained.lastChapterNumber)
        assertEquals("/chapter-10", retained.lastChapterUrl)

        repository.recordProgress("work-1", 1, 11.0, "/chapter-11", "Chapter 11", 4_000)
        val advanced = repository.getWork("work-1")!!
        assertEquals(11.0, advanced.lastChapterNumber)
        assertEquals("/chapter-11", advanced.lastChapterUrl)
    }

    @Test
    fun `same chapter progress is timestamp monotonic at work level`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())

        repository.recordProgress("work-1", 1, 12.0, "/chapter-12-newer", "Chapter 12", 4_000)
        repository.recordProgress("work-1", 1, 12.0, "/chapter-12-older", "Chapter 12", 3_000)

        val retained = repository.getWork("work-1")!!
        assertEquals(12.0, retained.lastChapterNumber)
        assertEquals("/chapter-12-newer", retained.lastChapterUrl)
        assertEquals(4_000L, retained.lastProgressAt)
    }

    @Test
    fun `pending progress advances monotonically until a source chapter is resolved`() = runTest {
        val repository = repository()
        repository.upsertWork(work().copy(status = LocalTrackedWorkStatus.PLANNED))

        repository.recordPendingProgress("work-1", 1, 0.0, "Chapter 0", 2_000)
        val statusOnly = repository.getWork("work-1")!!
        assertEquals(0.0, statusOnly.lastChapterNumber)
        assertEquals(LocalTrackedWorkStatus.PLANNED, statusOnly.status)
        assertNull(statusOnly.startDate)

        repository.recordPendingProgress("work-1", 1, 5.0, "Chapter 5", 4_000)
        repository.recordPendingProgress("work-1", 1, 3.0, "Chapter 3", 5_000)
        repository.recordPendingProgress("work-1", 1, 5.0, "Older chapter 5", 3_000)

        val retained = repository.getWork("work-1")!!
        assertEquals(5.0, retained.lastChapterNumber)
        assertEquals("Chapter 5", retained.lastChapterLabel)
        assertEquals(4_000L, retained.lastProgressAt)
        assertEquals(LocalTrackedWorkStatus.READING, retained.status)
        assertEquals(4_000L, retained.startDate)
    }

    @Test
    fun `only a higher pending boundary can replace a resolved work chapter`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())
        repository.recordProgress("work-1", 1, 12.0, "/chapter-12", "Chapter 12", 4_000)

        repository.recordPendingProgress("work-1", 1, 12.0, "Chapter 12", 5_000)

        val retained = repository.getWork("work-1")!!
        assertEquals(12.0, retained.lastChapterNumber)
        assertEquals("/chapter-12", retained.lastChapterUrl)
        assertEquals("Chapter 12", retained.lastChapterLabel)
        assertEquals(4_000L, retained.lastProgressAt)

        val malformed = runCatching {
            repository.recordPendingProgress("work-1", 1, Double.POSITIVE_INFINITY, "Invalid chapter", 5_500)
        }
        assertTrue(malformed.exceptionOrNull() is IllegalArgumentException)
        assertEquals(retained, repository.getWork("work-1"))

        repository.recordPendingProgress("work-1", 1, 20.0, "Chapter 20", 6_000)
        repository.recordProgress("work-1", 1, 19.0, "/chapter-19", "Chapter 19", 7_000)

        val pending = repository.getWork("work-1")!!
        assertEquals(20.0, pending.lastChapterNumber)
        assertNull(pending.lastChapterUrl)
        assertEquals(6_000L, pending.lastProgressAt)
        assertEquals(4_000L, pending.startDate)
    }

    @Test
    fun `remote import retains 126 as shorter and confirmed sources catch up`() = runTest {
        val repository = repository()
        val workId = "work-1"
        val origin = Manga.create().copy(id = 1L, source = 1L, url = "/example", ogTitle = "Example")
        val sibling = Manga.create().copy(id = 2L, source = 2L, url = "/sibling", ogTitle = "Example")
        repository.upsertWork(work())
        repository.upsertSource(source())
        repository.upsertSource(source(url = sibling.url).copy(source = sibling.source))
        val preferenceStore = FakePreferenceStore()
        val preferences = TrackPreferences(preferenceStore).also {
            it.autoSyncLocalTrackingFromTrackers().set(true)
            it.autoInheritLocalProgress().set(true)
        }
        val mangaRepository = mockk<MangaRepository>()
        coEvery { mangaRepository.getMangaById(origin.id) } returns origin
        coEvery { mangaRepository.getMangaByUrlAndSourceId(origin.url, origin.source) } returns origin
        coEvery { mangaRepository.getMangaByUrlAndSourceId(sibling.url, sibling.source) } returns sibling
        val chapterRepository = mockk<ChapterRepository>()
        val getChapters = mockk<GetChaptersByMangaId>()
        val links = mockk<GetCrossSourceMangaLinks>()
        coEvery { links.awaitBySourceUrl(any(), any()) } returns null
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val replay = RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = links,
            identityAuthorizationResolver = mockk(relaxed = true),
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        )
        val importer = SyncLocalTrackingFromExternal(
            repository,
            mangaRepository,
            getChapters,
            preferences,
            SourcePreferences(preferenceStore),
            replay,
            links,
            identityAuthorizationResolver = mockk(relaxed = true),
        )
        fun chapter(manga: Manga, number: Long) = Chapter.create().copy(
            id = manga.id * 1_000 + number,
            mangaId = manga.id,
            chapterNumber = number.toDouble(),
            url = "${manga.url}/chapter-$number",
            name = "Chapter $number",
        )
        val origin110 = chapter(origin, 110)
        val origin111 = chapter(origin, 111)
        val origin126 = chapter(origin, 126)
        val sibling110 = chapter(sibling, 110)
        val sibling126 = chapter(sibling, 126)
        val sibling127 = chapter(sibling, 127)
        val bridge = AlternateSourceBridge(
            key = AlternateSourceBridgeKey(
                CrossSourceRecordKey(origin.source, origin.url),
                CrossSourceRecordKey(sibling.source, sibling.url),
            ),
            version = 2,
            createdAt = 1L,
            updatedAt = 1L,
        )
        fun confirmedMapping(from: Chapter, to: Chapter, id: String) = AlternateSourceBridgeMapping(
            key = AlternateSourceBridgeMappingKey(bridge.key, id),
            primaryChapterUrl = from.url,
            alternateChapterUrl = to.url,
            relation = if (from.chapterNumber == to.chapterNumber) {
                AlternateSourceBridgeMappingRelation.EXACT
            } else {
                AlternateSourceBridgeMappingRelation.OFFSET
            },
            state = AlternateSourceBridgeMappingState.CONFIRMED,
            offsetMilli = ((to.chapterNumber - from.chapterNumber) * 1_000).toLong().takeIf { it != 0L },
            version = 2,
            createdAt = 1L,
            updatedAt = 1L,
        )
        coEvery { bridgeRepository.getAllBridges() } returns listOf(bridge)
        coEvery { bridgeRepository.getAllMappings() } returns listOf(
            confirmedMapping(origin110, sibling110, "00000000-0000-4000-8000-000000000001"),
            confirmedMapping(origin126, sibling127, "00000000-0000-4000-8000-000000000002"),
        )
        val chapters = mutableListOf(origin110)
        coEvery { chapterRepository.getChapterByMangaId(any()) } answers {
            chapters.filter { it.mangaId == firstArg<Long>() }
        }
        coEvery { chapterRepository.getChapterByUrlAndMangaId(any(), any()) } answers {
            chapters.singleOrNull { it.url == firstArg<String>() && it.mangaId == secondArg<Long>() }
        }
        coEvery { chapterRepository.updateAll(any()) } answers {
            val updates = firstArg<List<ChapterUpdate>>()
            updates.forEach { change ->
                val index = chapters.indexOfFirst { it.id == change.id }
                chapters[index] = chapters[index].copy(read = change.read == true)
            }
        }
        coEvery { getChapters.await(origin.id) } answers { chapters.filter { it.mangaId == origin.id } }
        val remote = Track(
            id = 1L,
            mangaId = origin.id,
            trackerId = 10L,
            remoteId = 20L,
            libraryId = null,
            title = origin.title,
            lastChapterRead = 126.0,
            totalChapters = 0L,
            status = 1L,
            score = 0.0,
            remoteUrl = "https://tracker.example/manga",
            startDate = 0L,
            finishDate = 0L,
            private = false,
        )

        assertTrue(importer.syncForBatch(remote, workId) { true })
        importer.synchronizeFor(origin)
        val imported = repository.getWork(workId)!!
        assertEquals(126.0, imported.lastChapterNumber)
        assertNull(imported.lastChapterUrl)
        assertEquals(origin110.url, repository.getSourceProgress(workId, origin.source, origin.url)?.chapterUrl)
        assertTrue(chapters.single().read)

        chapters += listOf(sibling110, sibling126, sibling127)
        importer.synchronizeFor(origin)
        assertEquals(sibling126.url, repository.getSourceProgress(workId, sibling.source, sibling.url)?.chapterUrl)
        assertTrue(chapters.single { it.id == sibling126.id }.read)
        assertFalse(chapters.single { it.id == sibling127.id }.read)

        chapters += origin111
        importer.synchronizeFor(origin)
        assertEquals(
            setOf(origin110.id, origin111.id, sibling110.id, sibling126.id),
            chapters.filter { it.read }.map { it.id }.toSet(),
        )
        assertEquals(imported, repository.getWork(workId))
        val advanced = repository.getSourceProgress(workId, origin.source, origin.url)!!
        assertEquals(origin111.url, advanced.chapterUrl)
        assertEquals(imported.lastProgressAt, advanced.progressAt)

        chapters += origin126
        importer.synchronizeFor(origin)
        val resolved = repository.getWork(workId)!!
        assertEquals(origin126.url, resolved.lastChapterUrl)
        assertEquals(imported.lastProgressAt, resolved.lastProgressAt)
        assertEquals(imported.startDate, resolved.startDate)
        assertEquals(sibling127.url, repository.getSourceProgress(workId, sibling.source, sibling.url)?.chapterUrl)
        assertTrue(chapters.single { it.id == sibling127.id }.read)

        importer.sync(remote.copy(lastChapterRead = Double.POSITIVE_INFINITY))
        assertEquals(resolved, repository.getWork(workId))

        importer.sync(remote.copy(lastChapterRead = 128.0))
        val refreshed = repository.getWork(workId)!!
        assertEquals(128.0, refreshed.lastChapterNumber)
        assertNull(refreshed.lastChapterUrl)
        assertEquals(origin126.url, repository.getSourceProgress(workId, origin.source, origin.url)?.chapterUrl)
    }

    @Test
    fun `advancing chapter does not regress work update timestamp`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())

        repository.recordProgress("work-1", 1, 12.0, "/chapter-12", "Chapter 12", 4_000)
        repository.recordProgress("work-1", 1, 13.0, "/chapter-13", "Chapter 13", 3_000)

        val retained = repository.getWork("work-1")!!
        assertEquals(13.0, retained.lastChapterNumber)
        assertEquals(3_000L, retained.lastProgressAt)
        assertEquals(4_000L, retained.updatedAt)
    }

    @Test
    fun `first recorded progress derives the local start date`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())

        repository.recordProgress("work-1", 1, 1.0, "/chapter-1", "Chapter 1", 2_000)

        assertEquals(2_000L, repository.getWork("work-1")!!.startDate)
    }

    @Test
    fun `first recorded progress moves planned work into reading without overriding terminal status`() = runTest {
        val repository = repository()
        repository.upsertWork(work().copy(status = LocalTrackedWorkStatus.PLANNED))
        repository.upsertSource(source())

        repository.recordProgress("work-1", 1, 1.0, "/chapter-1", "Chapter 1", 2_000)

        assertEquals(LocalTrackedWorkStatus.READING, repository.getWork("work-1")!!.status)
        LocalTrackedWorkStatus.values()
            .filter { it != LocalTrackedWorkStatus.PLANNED && it != LocalTrackedWorkStatus.READING }
            .forEach { status ->
                repository.upsertWork(work().copy(status = status))
                repository.recordProgress("work-1", 1, 2.0, "/chapter-2-${status.name}", "Chapter 2", 3_000)
                assertEquals(status, repository.getWork("work-1")!!.status)
            }
    }

    @Test
    fun `unknown chapter labels do not replace recognized progress`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())
        repository.recordProgress("work-1", 1, 4.0, "/chapter-4", "Chapter 4", 2_000)

        repository.recordProgress("work-1", 1, null, "/special", "Special", 3_000)

        val retained = repository.getWork("work-1")!!
        assertEquals(4.0, retained.lastChapterNumber)
        assertEquals("/chapter-4", retained.lastChapterUrl)
    }

    @Test
    fun `source progress preserves target identity and inheritance provenance`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())
        val progress = LocalTrackedWorkSourceProgress(
            workId = "work-1",
            source = 1,
            url = "/example",
            chapterNumber = 12.0,
            chapterUrl = "/target-chapter-12",
            chapterLabel = "Chapter 12",
            progressAt = 2_000,
            inheritedFromSource = 2,
            inheritedFromUrl = "/origin",
            updatedAt = 2_000,
        )

        repository.upsertSourceProgress(progress)

        assertEquals(progress, repository.getSourceProgress("work-1", 1, "/example"))
        repository.setInheritanceOptedOut("work-1", 1, "/example", optedOut = true, updatedAt = 3_000)
        assertTrue(repository.getSources("work-1").single().inheritanceOptedOut)
    }

    @Test
    fun `source progress requires an existing source link`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        val progress = LocalTrackedWorkSourceProgress(
            workId = "work-1",
            source = 1,
            url = "/missing",
            chapterNumber = 12.0,
            chapterUrl = "/chapter-12",
            chapterLabel = "Chapter 12",
            progressAt = 2_000,
            updatedAt = 2_000,
        )

        var rejected = false
        try {
            repository.upsertSourceProgress(progress)
        } catch (_: IllegalStateException) {
            rejected = true
        }

        assertTrue(rejected)
        assertNull(repository.getSourceProgress("work-1", 1, "/missing"))
    }

    @Test
    fun `stale source metadata cannot overwrite newer confirmation or opt out`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(
            source().copy(
                confirmation = LocalTrackedWorkSourceConfirmation.SUGGESTED,
                inheritanceOptedOut = true,
                updatedAt = 3_000,
            ),
        )

        repository.upsertSource(
            source().copy(
                confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                inheritanceOptedOut = false,
                updatedAt = 2_000,
            ),
        )

        val retained = repository.getSources("work-1").single()
        assertEquals(LocalTrackedWorkSourceConfirmation.SUGGESTED, retained.confirmation)
        assertTrue(retained.inheritanceOptedOut)
        assertEquals(3_000, retained.updatedAt)
    }

    @Test
    fun `newer source metadata cannot erase an explicit progress sharing opt out`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())
        repository.setInheritanceOptedOut("work-1", 1, "/example", optedOut = true, updatedAt = 2_000)

        repository.upsertSource(source().copy(title = "Updated title", updatedAt = 3_000))

        val retained = repository.getSources("work-1").single()
        assertEquals("Updated title", retained.title)
        assertTrue(retained.inheritanceOptedOut)

        repository.setInheritanceOptedOut("work-1", 1, "/example", optedOut = false, updatedAt = 4_000)
        assertFalse(repository.getSources("work-1").single().inheritanceOptedOut)
    }

    @Test
    fun `stale source progress cannot overwrite newer child fields`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())
        val newer = LocalTrackedWorkSourceProgress(
            workId = "work-1",
            source = 1,
            url = "/example",
            chapterNumber = 12.0,
            chapterUrl = "/chapter-12",
            chapterLabel = "Chapter 12",
            progressAt = 4_000,
            updatedAt = 4_000,
        )
        repository.upsertSourceProgress(newer)

        repository.upsertSourceProgress(
            newer.copy(
                chapterNumber = 11.0,
                chapterUrl = "/chapter-11",
                chapterLabel = "Chapter 11",
                progressAt = 3_000,
                updatedAt = 3_000,
            ),
        )

        assertEquals(newer, repository.getSourceProgress("work-1", 1, "/example"))
    }

    @Test
    fun `recorded source progress never regresses or loses a recognized chapter`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())

        val chapter12 = LocalTrackedWorkSourceProgress(
            workId = "work-1",
            source = 1,
            url = "/example",
            chapterNumber = 12.0,
            chapterUrl = "/chapter-12",
            chapterLabel = "Chapter 12",
            progressAt = 2_000,
            updatedAt = 2_000,
        )
        repository.recordSourceProgress(chapter12)

        repository.recordSourceProgress(
            chapter12.copy(
                chapterNumber = 11.0,
                chapterUrl = "/chapter-11",
                chapterLabel = "Chapter 11",
                progressAt = 3_000,
                updatedAt = 3_000,
            ),
        )
        repository.recordSourceProgress(
            chapter12.copy(
                chapterNumber = null,
                chapterUrl = "/special",
                chapterLabel = "Special",
                progressAt = 4_000,
                updatedAt = 4_000,
            ),
        )

        assertEquals(chapter12, repository.getSourceProgress("work-1", 1, "/example"))

        val chapter13 = chapter12.copy(
            chapterNumber = 13.0,
            chapterUrl = "/chapter-13",
            chapterLabel = "Chapter 13",
            progressAt = 5_000,
            updatedAt = 5_000,
        )
        repository.recordSourceProgress(chapter13)

        assertEquals(chapter13, repository.getSourceProgress("work-1", 1, "/example"))
    }

    @Test
    fun `recorded source progress requires an existing source link`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        val progress = LocalTrackedWorkSourceProgress(
            workId = "work-1",
            source = 1,
            url = "/missing",
            chapterNumber = 12.0,
            chapterUrl = "/chapter-12",
            chapterLabel = "Chapter 12",
            progressAt = 2_000,
            updatedAt = 2_000,
        )

        var rejected = false
        try {
            repository.recordSourceProgress(progress)
        } catch (_: IllegalStateException) {
            rejected = true
        }

        assertTrue(rejected)
        assertNull(repository.getSourceProgress("work-1", 1, "/missing"))
    }

    @Test
    fun `recorded unknown source progress is timestamp monotonic`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())

        val unknown = LocalTrackedWorkSourceProgress(
            workId = "work-1",
            source = 1,
            url = "/example",
            chapterNumber = null,
            chapterUrl = "/special-1",
            chapterLabel = "Special 1",
            progressAt = 2_000,
            updatedAt = 2_000,
        )
        repository.recordSourceProgress(unknown)
        repository.recordSourceProgress(
            unknown.copy(
                chapterUrl = "/special-0",
                chapterLabel = "Special 0",
                progressAt = 1_000,
                updatedAt = 1_000,
            ),
        )

        assertEquals(unknown, repository.getSourceProgress("work-1", 1, "/example"))
    }

    @Test
    fun `recorded same chapter progress is timestamp monotonic`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())

        val newer = LocalTrackedWorkSourceProgress(
            workId = "work-1",
            source = 1,
            url = "/example",
            chapterNumber = 12.0,
            chapterUrl = "/chapter-12-newer",
            chapterLabel = "Chapter 12 (newer)",
            progressAt = 3_000,
            updatedAt = 3_000,
        )
        repository.recordSourceProgress(newer)
        repository.recordSourceProgress(
            newer.copy(
                chapterUrl = "/chapter-12-older",
                chapterLabel = "Chapter 12 (older)",
                progressAt = 2_000,
                updatedAt = 2_000,
            ),
        )

        assertEquals(newer, repository.getSourceProgress("work-1", 1, "/example"))
    }

    @Test
    fun `recorded higher chapter does not regress source update timestamp`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())

        val chapter12 = LocalTrackedWorkSourceProgress(
            workId = "work-1",
            source = 1,
            url = "/example",
            chapterNumber = 12.0,
            chapterUrl = "/chapter-12",
            chapterLabel = "Chapter 12",
            progressAt = 4_000,
            updatedAt = 4_000,
        )
        repository.recordSourceProgress(chapter12)
        repository.recordSourceProgress(
            chapter12.copy(
                chapterNumber = 13.0,
                chapterUrl = "/chapter-13",
                chapterLabel = "Chapter 13",
                progressAt = 3_000,
                updatedAt = 3_000,
            ),
        )

        val retained = repository.getSourceProgress("work-1", 1, "/example")!!
        assertEquals(13.0, retained.chapterNumber)
        assertEquals(3_000L, retained.progressAt)
        assertEquals(4_000L, retained.updatedAt)
    }

    @Test
    fun `deleting a source also deletes its source progress`() = runTest {
        val repository = repository()
        repository.upsertWork(work())
        repository.upsertSource(source())
        repository.upsertSourceProgress(
            LocalTrackedWorkSourceProgress(
                workId = "work-1",
                source = 1,
                url = "/example",
                chapterNumber = null,
                chapterUrl = "/special",
                chapterLabel = "Special",
                progressAt = 2_000,
                updatedAt = 2_000,
            ),
        )

        repository.deleteSource("work-1", 1, "/example")

        assertNull(repository.getSourceProgress("work-1", 1, "/example"))
    }
}

package eu.kanade.tachiyomi.data.sync.optional

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkList
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSource
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSourceProgress
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackingExclusion
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter

class TrackingGraphTest {

    @Test
    fun `applies source moves, lower progress, list changes and exclusions together`() = withDatabase { handler ->
        val first = work("first", "/first")
        val second = work("second", "/second")
        val oldExclusion = BackupLocalTrackingExclusion(1, "/old-exclusion")
        val expected = TrackingSnapshot(listOf(first, second), listOf(oldExclusion))
        TrackingGraph.apply(handler, TrackingSnapshot(), expected) {}

        val newExclusion = BackupLocalTrackingExclusion(1, "/first")
        val merged = first.copy(
            sources = second.sources + source("/third"),
            sourceProgress = second.sourceProgress.map { it.copy(chapterNumber = 2.5, progressAt = 2, updatedAt = 2) },
            lists = listOf(BackupLocalTrackedWorkList("reading list", 10)),
        )
        val desired = TrackingSnapshot(listOf(merged), listOf(newExclusion), removed = listOf(second.id))
        var finishes = 0
        TrackingGraph.apply(handler, expected, desired) {
            assertEquals(first.id, local_trackerQueries.getWorkIdBySourceUrl(1, "/second").executeAsOne())
            finishes++
        }

        assertEquals(1, finishes)
        assertEquals(desired.copy(removed = emptyList()), TrackingGraph.capture(handler))
    }

    @Test
    fun `writes a deliberate reset over newer row clocks for retained sources`() = withDatabase { handler ->
        val initial = work("first", "/first")
        val original = initial.copy(sources = initial.sources.map { it.copy(inheritanceOptedOut = true) })
        val expected = TrackingSnapshot(works = listOf(original))
        TrackingGraph.apply(handler, TrackingSnapshot(), expected) {}

        val reset = original.copy(
            sources = original.sources.map { it.copy(updatedAt = 2, inheritanceOptedOut = false) },
            sourceProgress = original.sourceProgress.map { it.copy(chapterNumber = 0.0, updatedAt = 2) },
        )
        val desired = TrackingSnapshot(works = listOf(reset))
        TrackingGraph.apply(handler, expected, desired) {}

        assertEquals(desired, TrackingGraph.capture(handler))
    }

    @Test
    fun `rejects stale preview and implicit untracking and rolls back when finish fails`() = withDatabase { handler ->
        val original = work("first", "/first")
        val expected = TrackingSnapshot(works = listOf(original))
        TrackingGraph.apply(handler, TrackingSnapshot(), expected) {}

        val stale = runCatching {
            TrackingGraph.apply(handler, TrackingSnapshot(), expected) { error("finish unexpectedly called") }
        }.exceptionOrNull()
        assertEquals("Local tracking changed after preview", stale?.message)
        assertInstanceOf(
            IllegalArgumentException::class.java,
            runCatching {
                TrackingGraph.apply(handler, expected, TrackingSnapshot()) { error("finish unexpectedly called") }
            }.exceptionOrNull(),
        )
        val desired = TrackingSnapshot(
            exclusions = listOf(BackupLocalTrackingExclusion(1, "/first")),
            removed = listOf(original.id),
        )
        val failure = runCatching {
            TrackingGraph.apply(handler, expected, desired) { error("baseline write failed") }
        }.exceptionOrNull()
        assertEquals("baseline write failed", failure?.message)
        assertEquals(expected, TrackingGraph.capture(handler))
    }

    @Test
    fun `retains a matched work's local creation time when applying an older wire record`() = withDatabase { handler ->
        val local = work("first", "/first").copy(createdAt = 12, updatedAt = 12)
        val expected = TrackingSnapshot(works = listOf(local))
        TrackingGraph.apply(handler, TrackingSnapshot(), expected) {}

        val wire = local.copy(status = "ON_HOLD", createdAt = 1, updatedAt = 10)
        TrackingGraph.apply(handler, expected, TrackingSnapshot(works = listOf(wire))) {}

        assertEquals(TrackingSnapshot(works = listOf(local.copy(status = wire.status))), TrackingGraph.capture(handler))
    }

    @Test
    fun `untracking commits local history archive only on successful apply`() = withDatabase { handler ->
        val original = work("first", "/first")
        val initial = TrackingSnapshot(works = listOf(original))
        TrackingGraph.apply(handler, TrackingSnapshot(), initial) {}
        val expected = TrackingSnapshot(works = listOf(original.copy(status = "ON_HOLD")))
        TrackingGraph.apply(handler, initial, expected) {}
        val earlier = history(handler, original.id).single()
        val exclusion = BackupLocalTrackingExclusion(1, "/first")
        val desired = TrackingSnapshot(exclusions = listOf(exclusion), removed = listOf(original.id))

        TrackingGraph.preflight(handler, expected, desired)
        assertEquals(expected, TrackingGraph.capture(handler))
        assertEquals(listOf(earlier), history(handler, original.id))
        assertTrue(archiveChunks(handler).isEmpty())

        val failure = runCatching {
            TrackingGraph.apply(handler, expected, desired) { error("baseline write failed") }
        }.exceptionOrNull()
        assertEquals("baseline write failed", failure?.message)
        assertEquals(expected, TrackingGraph.capture(handler))
        assertEquals(listOf(earlier), history(handler, original.id))
        assertTrue(archiveChunks(handler).isEmpty())

        TrackingGraph.apply(handler, expected, desired) {}
        assertEquals(desired.copy(removed = emptyList()), TrackingGraph.capture(handler))
        assertTrue(history(handler, original.id).isEmpty())
        val archive = Json.parseToJsonElement(archiveChunks(handler).joinToString("")).jsonObject
        assertEquals(original.id, archive.getValue("workId").jsonPrimitive.content)
        val archivedEdition = archive.getValue("editions").jsonArray.single().jsonObject
        assertEquals("/first", archivedEdition.getValue("url").jsonPrimitive.content)
        val archivedValue = archive.getValue("values").jsonArray.single().jsonObject
        assertEquals(earlier.field_, archivedValue.getValue("field").jsonPrimitive.content)
        assertEquals(earlier.value_, archivedValue.getValue("value").jsonPrimitive.content)
        assertEquals(earlier.changed_at.toString(), archivedValue.getValue("changedAt").jsonPrimitive.content)
        assertTrue(handler.await { app_state_valueQueries.getAll().executeAsList().isEmpty() })
    }

    @Test
    fun `rekeys a confirmed alias and keeps history through preflight and apply rollback`() = withDatabase { handler ->
        val original = work("local-id", "/edition")
        val initial = TrackingSnapshot(works = listOf(original))
        TrackingGraph.apply(handler, TrackingSnapshot(), initial) {}
        val local = original.copy(status = "ON_HOLD")
        val expected = TrackingSnapshot(works = listOf(local))
        TrackingGraph.apply(handler, initial, expected) {}
        val desired = TrackingSnapshot(works = listOf(local.copy(id = "wire-id")), removed = listOf(local.id))
        val originalHistory = history(handler, local.id)
        assertEquals(1, originalHistory.size)

        TrackingGraph.preflight(handler, expected, desired)
        assertEquals(expected, TrackingGraph.capture(handler))
        assertEquals(originalHistory, history(handler, local.id))
        assertTrue(history(handler, "wire-id").isEmpty())

        val failure = runCatching {
            TrackingGraph.apply(handler, expected, desired) { error("baseline write failed") }
        }.exceptionOrNull()
        assertEquals("baseline write failed", failure?.message)
        assertEquals(expected, TrackingGraph.capture(handler))
        assertEquals(originalHistory, history(handler, local.id))
        assertTrue(history(handler, "wire-id").isEmpty())

        TrackingGraph.apply(handler, expected, desired) {}
        assertEquals(desired.copy(removed = emptyList()), TrackingGraph.capture(handler))
        assertEquals(originalHistory, history(handler, "wire-id"))
        assertTrue(history(handler, local.id).isEmpty())
    }

    @Test
    fun `a merge into an existing group archives retired history without changing the destination history`() = withDatabase { handler ->
        val original = work("first", "/first")
        val destination = work("second", "/second")
        val initial = TrackingSnapshot(works = listOf(original, destination))
        TrackingGraph.apply(handler, TrackingSnapshot(), initial) {}
        val expected = TrackingSnapshot(works = listOf(original.copy(status = "ON_HOLD"), destination))
        TrackingGraph.apply(handler, initial, expected) {}
        val merged = destination.copy(
            sources = original.sources + destination.sources,
            sourceProgress = original.sourceProgress + destination.sourceProgress,
        )
        val desired = TrackingSnapshot(works = listOf(merged), removed = listOf(original.id))

        TrackingGraph.preflight(handler, expected, desired)
        assertEquals(expected, TrackingGraph.capture(handler))
        assertTrue(archiveChunks(handler).isEmpty())
        TrackingGraph.apply(handler, expected, desired) {}
        assertEquals(desired.copy(removed = emptyList()), TrackingGraph.capture(handler))
        assertTrue(history(handler, destination.id).isEmpty())
        assertTrue(history(handler, original.id).isEmpty())
        val archive = Json.parseToJsonElement(archiveChunks(handler).joinToString("")).jsonObject
        assertEquals(original.id, archive.getValue("workId").jsonPrimitive.content)
    }

    @Test
    fun `preflight rejects an ambiguous split of a work with history`() = withDatabase { handler ->
        val original = work("local-id", "/first")
        val initial = TrackingSnapshot(works = listOf(original.copy(sources = original.sources + source("/second"))))
        TrackingGraph.apply(handler, TrackingSnapshot(), initial) {}
        val expected = initial.copy(works = initial.works.map { it.copy(status = "ON_HOLD") })
        TrackingGraph.apply(handler, initial, expected) {}
        val desired = TrackingSnapshot(
            works = listOf(work("wire-first", "/first"), work("wire-second", "/second")),
            removed = listOf(original.id),
        )

        val failure = runCatching { TrackingGraph.preflight(handler, expected, desired) }.exceptionOrNull()
        assertEquals("Local tracking could not apply the preview", failure?.message)
        assertEquals(expected, TrackingGraph.capture(handler))
        assertEquals(1, history(handler, original.id).size)
        assertTrue(history(handler, "wire-first").isEmpty())
        assertTrue(history(handler, "wire-second").isEmpty())
        assertTrue(archiveChunks(handler).isEmpty())
    }

    @Test
    fun `rejects missing markers, ambiguous identities and orphaned progress`() {
        val row = work("one", "/one")
        val invalidRows = listOf(
            listOf(row.copy(hasSources = false)),
            listOf(row.copy(hasLists = false)),
            listOf(row.copy(hasSourceProgress = false)),
            listOf(row.copy(sources = row.sources.map { it.copy(hasSource = false) })),
            listOf(row.copy(sourceProgress = row.sourceProgress.map { it.copy(hasSource = false) })),
            listOf(row.copy(sourceProgress = row.sourceProgress.map { it.copy(url = "/other") })),
            listOf(row.copy(lists = row.lists + BackupLocalTrackedWorkList("reading list", 2))),
            listOf(row, row.copy(id = "two")),
        )
        invalidRows.forEach {
            assertThrows<IllegalArgumentException> { TrackingGraph.validate(TrackingSnapshot(works = it)) }
        }
        assertThrows<IllegalArgumentException> {
            TrackingGraph.validate(TrackingSnapshot(works = listOf(row), removed = listOf(row.id)))
        }
        assertThrows<IllegalArgumentException> {
            TrackingGraph.validate(TrackingSnapshot(works = List(10_001) { row }))
        }
    }

    @Test
    fun `rejects unsafe URL forms and accepts legacy local numeric values and folder names`() {
        listOf(
            "//example.com/title",
            "content://example/manga",
            "file:///storage/emulated/0/a",
            "https://user:pass@example.com/manga",
            "https://example.com/%252e%252e/manga",
            "/manga/%5c../file",
        ).forEach { url ->
            assertThrows<IllegalArgumentException> {
                TrackingGraph.validate(TrackingSnapshot(works = listOf(work("one", url))))
            }
        }
        val folder = "My Manga #1"
        val row = work("local", folder)
        TrackingGraph.validate(
            TrackingSnapshot(
                works = listOf(
                    row.copy(
                        lastChapterSource = 0,
                        hasLastChapterSource = true,
                        lastChapterNumber = -0.5,
                        hasLastChapterNumber = true,
                        lastChapterUrl = "$folder/Chapter 0.cbz",
                        hasScore = true,
                        sources = row.sources.map { it.copy(source = 0) },
                        sourceProgress = row.sourceProgress.map {
                            it.copy(source = 0, chapterUrl = "$folder/Chapter 0.cbz")
                        },
                    ),
                ),
            ),
        )
    }

    private fun work(id: String, url: String) = BackupLocalTrackedWork(
        id = id,
        title = id,
        normalizedTitle = id,
        status = "READING",
        createdAt = 1,
        updatedAt = 10,
        sources = listOf(source(url)),
        lists = listOf(BackupLocalTrackedWorkList("Reading List", 1)),
        scoreScaleVersion = 1,
        sourceProgress = listOf(
            BackupLocalTrackedWorkSourceProgress(
                source = 1,
                url = url,
                chapterNumber = 12.5,
                hasChapterNumber = true,
                chapterUrl = "/chapter/12.5",
                chapterLabel = "Chapter 12.5",
                progressAt = 10,
                updatedAt = 10,
                hasSource = true,
            ),
        ),
        hasSources = true,
        hasLists = true,
        hasSourceProgress = true,
    )

    private fun source(url: String) = BackupLocalTrackedWorkSource(
        source = 1,
        url = url,
        title = "Example",
        confidence = 100,
        confirmation = "USER_CONFIRMED",
        createdAt = 1,
        updatedAt = 10,
        hasSource = true,
    )

    private suspend fun archiveChunks(handler: AndroidDatabaseHandler) = handler.await {
        app_state_valueQueries.syncChunks("kmk-sync:local-tracking-history:*").executeAsList()
    }

    private suspend fun history(handler: AndroidDatabaseHandler, workId: String) = handler.await {
        earlier_tracking_valuesQueries.getForManga(0L, workId).executeAsList()
    }

    private fun withDatabase(block: suspend (AndroidDatabaseHandler) -> Unit) = runBlocking {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            driver.execute(null, "PRAGMA foreign_keys = ON", 0)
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
            block(AndroidDatabaseHandler(database, driver))
        }
    }
}

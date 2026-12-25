package exh.recs.links

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.source.Source
import exh.util.EvaluationModeFormatter
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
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
import tachiyomi.data.openInMemoryTestDriver
import tachiyomi.data.taste.TasteRepositoryImpl
import tachiyomi.domain.manga.interactor.GetCustomMangaInfo
import tachiyomi.domain.manga.model.CustomMangaInfo
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceRecordKey

internal fun catalogueTestDatabase(driver: JdbcSqliteDriver): Database {
    Database.Schema.create(driver)
    return Database(
        driver = driver,
        historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
        mangasAdapter = Mangas.Adapter(
            genreAdapter = StringListColumnAdapter,
            update_strategyAdapter = UpdateStrategyColumnAdapter,
            memoAdapter = MemoColumnAdapter,
        ),
        chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
    )
}

class ManageGroupCatalogueTest {
    @Test
    fun `cached extension names only fill missing IDs and omit placeholders`() {
        val lookedUp = mutableListOf<Long>()
        val names = mapOf(7L to "Persisted name", 8L to "Installed name")
        val resolved = names.withCachedSourceNames(listOf(7, 8, 9, 10, 11)) { id ->
            lookedUp += id
            when (id) {
                9L -> " Cached name "
                10L -> " 10 "
                else -> " "
            }
        }

        assertEquals(names + (9L to "Cached name"), resolved)
        assertEquals(listOf(9L, 10L, 11L), lookedUp)
    }

    @Test
    fun `catalogue captions use persisted names for absent sources and mask both source types`() = runTest {
        openInMemoryTestDriver().use { driver ->
            val db = catalogueTestDatabase(driver)
            val handler = AndroidDatabaseHandler(db, driver)
            val installed = mockk<Source> {
                every { id } returns 8L
                every { name } returns "Current name"
            }
            val unnamed = mockk<Source> {
                every { id } returns 10L
                every { name } returns "  "
            }
            val sources = mockk<SourceManager> {
                every { getAll() } returns listOf(installed, unnamed)
            }
            val custom = mockk<GetCustomMangaInfo> {
                every { titleOverrides() } returns emptyMap()
            }
            val catalogue = ManageGroupCatalogue(mockk(), sources, handler, custom, driver)
            db.sourcesQueries.upsert(7, "en", "Remembered name")
            db.sourcesQueries.upsert(8, "en", "Previous name")
            db.sourcesQueries.upsert(9, "", " 9 ")
            db.sourcesQueries.upsert(10, "en", "Saved valid name")
            db.sourcesQueries.upsert(11, "", "   ")
            db.manga_cross_source_linkQueries.upsert(7, "/stored", "left", "Twin", 1, 1)
            db.manga_cross_source_linkQueries.upsert(8, "/installed", "right", "Twin", 1, 1)
            db.manga_cross_source_linkQueries.upsert(9, "/unknown", "left", "Other edition", 1, 1)
            db.manga_cross_source_group_primaryQueries.upsert("left", 7, "/stored", 1)

            val directory = catalogue.directory()
            val left = directory.byId.getValue("left")
            val right = directory.byId.getValue("right")
            assertEquals("Remembered name", left.primary.sourceName)
            assertEquals("Remembered name", left.caption(masked = false).primarySource)
            assertEquals("Current name", right.caption(masked = false).primarySource)
            assertEquals(EvaluationModeFormatter.sourceLabel(7L), left.caption(masked = true).primarySource)
            assertEquals(EvaluationModeFormatter.sourceLabel(8L), right.caption(masked = true).primarySource)
            assertEquals(left, catalogue.window(directory.inputs, term = "Twin").byId.getValue("left"))
            verify(exactly = 1) { sources.getAll() }

            val repo = TasteRepositoryImpl(handler)
            val links = GetCrossSourceMangaLinks(repo)
            val detail = requireNotNull(catalogue.detail("left", links, GetCrossSourceGroupPrimary(repo)))
            assertEquals(listOf("Remembered name", null), detail.members.map { it.managedEdition().sourceName })
            assertEquals(
                mapOf(7L to "Remembered name", 8L to "Current name", 10L to "Saved valid name"),
                sources.managedSourceNames(handler),
            )
        }
    }

    @Test
    fun `artwork skips absent sources before applying limits and keeps Main and membership`() = runTest {
        openInMemoryTestDriver().use { driver ->
            val db = catalogueTestDatabase(driver)
            val handler = AndroidDatabaseHandler(db, driver)
            val sources = mockk<SourceManager>()
            fun installed(sourceId: Long) = mockk<Source> {
                every { id } returns sourceId
                every { name } returns "Source $sourceId"
            }
            val alternate = installed(9)
            var registered = listOf(alternate, installed(10), installed(11))
            every { sources.getAll() } answers { registered }
            val custom = mockk<GetCustomMangaInfo> {
                every { titleOverrides() } returns emptyMap()
            }
            var uploadedCover: String? = null
            val catalogue = ManageGroupCatalogue(mockk(), sources, handler, custom, driver, customCoverPath = { id ->
                uploadedCover.takeIf { id == 1L }
            })
            for (id in 1L..11L) {
                db.sourcesQueries.upsert(id, "en", "Saved source $id")
                db.manga_cross_source_linkQueries.upsert(id, "/$id", "group", "Edition $id", 1, 1)
                driver.execute(
                    null,
                    """
                    INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags,
                        cover_last_modified, date_added, thumbnail_url)
                    VALUES ($id, $id, '/$id', 'Edition $id', 0, 0, 1, 0, 0, 0, 0,
                        CASE WHEN $id < 11 THEN 'https://example.invalid/$id.jpg' END)
                    """.trimIndent(),
                    0,
                )
            }

            fun assertAlternate(group: CatalogueName) {
                assertEquals(CrossSourceRecordKey(1, "/1"), group.primary.key)
                assertEquals("Saved source 1", group.primary.sourceName)
                assertEquals(11, group.preview.count)
                assertEquals(9L, group.preview.cover?.sourceId)
                assertEquals(listOf(10L), group.preview.fallbackCovers.map { it.sourceId })
                assertEquals(listOf(9L, 10L, 11L), group.preview.coverSources.map { it.source })
            }

            // With no stored Main, the first linked edition still represents the group.
            assertAlternate(catalogue.directory().groups.single())
            db.manga_cross_source_group_primaryQueries.upsert("group", 1, "/1", 2)
            assertAlternate(catalogue.directory(focusedId = "group").groups.single())

            uploadedCover = "/local/main-cover.jpg"
            val uploaded = catalogue.directory().groups.single().preview
            assertEquals(uploadedCover, uploaded.cover?.url)
            assertEquals(listOf(9L, 10L), uploaded.fallbackCovers.map { it.sourceId })

            uploadedCover = null
            registered = registered + installed(1)
            val restored = catalogue.directory().groups.single().preview
            assertEquals(1L, restored.cover?.sourceId)
            assertEquals(listOf(1L, 9L, 10L, 11L), restored.coverSources.map { it.source })

            registered = emptyList()
            val unavailable = catalogue.directory().groups.single().preview
            assertNull(unavailable.cover)
            assertTrue(unavailable.fallbackCovers.isEmpty())
            assertTrue(unavailable.coverSources.isEmpty())
        }
    }

    @Test
    fun `destination review binds every focused Android query slot on the transaction connection`() = runTest {
        openInMemoryTestDriver().use { driver ->
            val db = catalogueTestDatabase(driver)
            val handler = AndroidDatabaseHandler(db, driver)
            val catalogue = ManageGroupCatalogue(mockk(), mockk(), handler, mockk(), StrictCatalogueQueryBindings(driver))
            val links = GetCrossSourceMangaLinks(TasteRepositoryImpl(handler))
            db.manga_cross_source_linkQueries.upsert(7L, "/78", "destination", "Fixture Manga 78", 1L, 1L)
            val inputs = CatalogueInputs("{}", "{}", emptyList())

            val reviewed = requireNotNull(catalogue.reviewDestination(inputs, "destination", links))
            assertEquals("Fixture Manga 78", reviewed.name.title)
            assertEquals(CrossSourceRecordKey(7L, "/78"), reviewed.name.primary.key)
            assertEquals(setOf(CrossSourceRecordKey(7L, "/78")), reviewed.members)
            assertNull(catalogue.reviewDestination(inputs, "removed", links))
        }
    }

    @Test
    fun `Unicode titles keep their cursor and masked cues and the bound search matches literal text`() = runTest {
        openInMemoryTestDriver().use { driver ->
            val db = catalogueTestDatabase(driver)
            val sources = mockk<SourceManager>()
            every { sources.getAll() } returns emptyList()
            val custom = mockk<GetCustomMangaInfo>()
            every { custom.titleOverrides() } returns emptyMap()
            val catalogue = ManageGroupCatalogue(mockk(), sources, AndroidDatabaseHandler(db, driver), custom, driver)

            fun link(id: String, suffix: String, title: String) {
                db.manga_cross_source_linkQueries.upsert(7, "/$id/$suffix", id, title, 1, 1)
            }

            repeat(GROUP_PAGE_SIZE - 1) { link("f$it", "a", "A $it") }
            link("a-lower", "a", "éclair")
            link("a-lower", "b", "ÉCLAIR")
            link("z-upper", "a", "Éclair")
            link("z-upper", "b", "éClAiR")
            val page = catalogue.directory()
            val first = page.groups.last()
            assertEquals("a-lower", first.groupId)
            val second = catalogue.window(page.inputs, after = first).groups.single()
            assertEquals("z-upper", second.groupId)
            assertEquals(first.sortKey, second.sortKey)
            assertEquals(1, first.caption(masked = true).number)
            assertEquals(GROUP_PAGE_SIZE + 1, second.caption(masked = true).number)
            assertEquals(1, second.preview.maskedOrdinal)
            assertEquals(second, catalogue.window(page.inputs, only = second.groupId).groups.single())
            assertEquals(second, catalogue.window(page.inputs, term = "ÉCLAIR", exclude = first.groupId).groups.single())

            listOf("manga", "MANGA", "MaNgA", "Σ", "σ", "ς", "[*?]", "[xx]", "𐐀").forEachIndexed { i, title ->
                link("search$i", "a", title)
            }
            val inputs = catalogue.directory().inputs
            suspend fun matches(term: String) = catalogue.window(inputs, term = term).groups.map { it.groupId }.toSet()
            assertEquals(setOf("search0", "search1", "search2"), matches("m"))
            assertEquals(matches("m"), matches("MaNgA"))
            assertEquals(setOf("search3", "search4", "search5"), matches("ς"))
            assertEquals(setOf("search6"), matches("[*?]"))
            assertEquals(setOf("search8"), matches("𐐨"))
        }
    }

    @Test
    fun `focused and reviewed twins lose the includes cue when a live edition title changes on an open page`() = runTest {
        openInMemoryTestDriver().use { driver ->
            val db = catalogueTestDatabase(driver)
            val handler = AndroidDatabaseHandler(db, driver)
            val sources = mockk<SourceManager>()
            every { sources.getAll() } returns emptyList()
            val custom = mockk<GetCustomMangaInfo>()
            every { custom.titleOverrides() } returns emptyMap()
            val catalogue = ManageGroupCatalogue(mockk(), sources, handler, custom, driver)
            val links = GetCrossSourceMangaLinks(TasteRepositoryImpl(handler))
            val editions = db.manga_cross_source_linkQueries
            editions.upsert(7, "/left/twin", "left", "Twin", 1, 1)
            editions.upsert(7, "/left/edition", "left", "édition", 1, 1)
            editions.upsert(7, "/right/twin", "right", "Twin", 1, 1)
            editions.upsert(7, "/right/edition", "right", "Other", 1, 1)
            driver.execute(
                null,
                """
                INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags, cover_last_modified, date_added)
                VALUES (1, 7, '/right/edition', 'Other', 0, 0, 1, 0, 0, 0, 0)
                """.trimIndent(),
                0,
            )

            val page = catalogue.directory()
            assertEquals("édition", page.byId.getValue("left").caption(masked = true).includes)
            assertEquals("Other", page.byId.getValue("right").caption(masked = true).includes)
            driver.execute(null, "UPDATE mangas SET title = 'Édition' WHERE _id = 1", 0)

            val selected = catalogue.window(page.inputs, only = "right").groups.single()
            assertEquals(ManagedGroupCaption("Twin", number = 2), selected.caption(masked = true))
            val reviewed = requireNotNull(catalogue.reviewDestination(page.inputs, "left", links))
            assertEquals(ManagedGroupCaption("Twin", number = 1), reviewed.name.caption(masked = true))
        }
    }

    @Test
    fun `catalogue pages keep identities across page boundaries without hydrating editions or favorites`() = runTest {
        exh.recs.TestInjektSupport.ensureCustomMangaInfoBound()
        openInMemoryTestDriver().use { driver ->
            val db = catalogueTestDatabase(driver)
            val handler = AndroidDatabaseHandler(db, driver)
            val repo = TasteRepositoryImpl(handler)
            val mangas = mockk<MangaRepository>()
            val sources = mockk<SourceManager>()
            every { sources.get(any()) } returns null
            every { sources.getAll() } returns emptyList()
            val custom = mockk<GetCustomMangaInfo>()
            every { custom.titleOverrides() } returns mapOf(101L to "Twin")
            every { custom.get(any()) } returns null
            every { custom.get(101) } returns CustomMangaInfo(101, "Twin")
            val catalogue = ManageGroupCatalogue(mangas, sources, handler, custom, driver)

            fun manga(id: Long, title: String) {
                driver.execute(
                    null,
                    """
                    INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags, cover_last_modified, date_added)
                    VALUES ($id, 7, '/$id', '$title', 0, 1, 1, 0, 0, 0, 0)
                    """.trimIndent(),
                    0,
                )
            }

            // The twins straddle the 32-row page boundary and share the same masked primary source.
            repeat(GROUP_PAGE_SIZE - 1) { i -> db.manga_cross_source_linkQueries.upsert(7, "/f$i", "a$i", "A $i", 1, 1) }
            manga(101, "Original")
            manga(102, "Twin")
            manga(103, "Twin")
            manga(201, "Candidate")
            db.sourcesQueries.upsert(7, "en", "Saved source name")
            db.manga_cross_source_linkQueries.upsert(7, "/102", "left", "Twin", 1, 1)
            db.manga_cross_source_linkQueries.upsert(7, "/101", "left", "Old title", 1, 1)
            db.manga_cross_source_linkQueries.upsert(7, "/103", "right", "Twin", 1, 1)
            db.manga_cross_source_group_primaryQueries.upsert("left", 7, "/101", 1)
            db.manga_cross_source_group_primaryQueries.upsert("right", 7, "/absent", 1)

            val index = catalogue.directory()
            val left = index.groups[GROUP_PAGE_SIZE - 1]
            assertEquals(GROUP_PAGE_SIZE, index.groups.size)
            assertTrue(index.hasMore)
            val next = catalogue.window(index.inputs, after = left)
            val right = next.groups.single()
            assertTrue(!next.hasMore)
            assertEquals(listOf("left", "right"), listOf(left.groupId, right.groupId))
            assertEquals("/101", left.primary.key.url)
            assertEquals("/103", right.primary.key.url)
            assertEquals(GROUP_PAGE_SIZE, left.caption(masked = true).number)
            assertEquals(GROUP_PAGE_SIZE + 1, right.caption(masked = true).number)
            // two entries of one source count as one source
            assertEquals(1, left.preview.count)
            assertEquals(1, left.preview.maskedOrdinal)
            assertEquals(101L, left.preview.cover?.mangaId)
            assertEquals(103L, right.preview.cover?.mangaId)
            assertNull(index.groups.first().preview.cover)
            val search = catalogue.window(index.inputs, term = "win")
            assertEquals(listOf("left", "right"), search.groups.map { it.groupId })
            val destination = catalogue.window(index.inputs, term = "Twin", exclude = "left").groups.single()
            assertEquals(right.caption(true), destination.caption(true))
            assertEquals(103L, destination.preview.cover?.mangaId)
            every { custom.titleOverrides() } returns mapOf(101L to "É[*? edition")
            val unicode = catalogue.directory().inputs
            val literal = catalogue.window(unicode, term = "é[*?")
            assertEquals(listOf("left"), literal.groups.map { it.groupId })
            assertTrue(catalogue.window(unicode, term = "é[xx").groups.isEmpty())
            coVerify(exactly = 0) { mangas.getMangaByIds(any()) }

            // Only the selected group's two local IDs pass through the manga repository.
            val batches = mutableListOf<Collection<Long>>()
            coEvery { mangas.getMangaByIds(capture(batches)) } answers {
                firstArg<Collection<Long>>().map { Manga.create().copy(id = it, source = 7, url = "/$it", ogTitle = "Twin") }
            }
            val selected = requireNotNull(catalogue.detail("left", GetCrossSourceMangaLinks(repo), GetCrossSourceGroupPrimary(repo)))
            assertEquals(listOf(101L, 102L), selected.members.map { it.manga?.id })
            assertEquals(listOf(setOf(101L, 102L)), batches.map { it.toSet() })
            val candidate = catalogue.candidates().single()
            assertEquals(201L, candidate.manga.id)
            assertEquals("Saved source name", candidate.managedEdition().sourceName)
            driver.execute(
                null,
                """
                INSERT INTO local_tracked_work(id, title, normalized_title, status, created_at, updated_at)
                VALUES ('tracked', 'Candidate', 'candidate', 'READING', 1, 1)
                """.trimIndent(),
                0,
            )
            driver.execute(
                null,
                """
                INSERT INTO local_tracked_work_source(work_id, source, url, title, confidence, confirmation, created_at, updated_at)
                VALUES ('tracked', 7, '/201', 'Candidate', 100, 'USER_CONFIRMED', 1, 1)
                """.trimIndent(),
                0,
            )
            val standalone = catalogue.standalone().single()
            assertEquals("Saved source name", standalone.edition.sourceName)
            assertNull(standalone.rating)
            db.manga_tasteQueries.upsert(201, 7, "/201", "Candidate", -2, 1, 1)
            assertEquals(-2, catalogue.standalone().single().rating)
            assertEquals(listOf(setOf(101L, 102L), setOf(201L)), batches.map { it.toSet() })
            coVerify(exactly = 0) { mangas.getFavorites() }
            coVerify(exactly = 0) { mangas.getMangaByUrlAndSourceId(any(), any()) }
        }
    }
}

/** JDBC executes the SQL. This wrapper enforces AndroidxQuery's every-slot binding rule. */
private class StrictCatalogueQueryBindings(private val delegate: SqlDriver) : SqlDriver by delegate {
    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> {
        checkNotNull(delegate.currentTransaction()) { "Focused catalogue query left its transaction thread" }
        return delegate.executeQuery(identifier, sql, mapper, parameters) {
            val statement = this
            val bound = mutableSetOf<Int>()
            val recording = object : SqlPreparedStatement by statement {
                override fun bindLong(index: Int, long: Long?) {
                    bound += index
                    statement.bindLong(index, long)
                }

                override fun bindString(index: Int, string: String?) {
                    bound += index
                    statement.bindString(index, string)
                }
            }
            binders?.invoke(recording)
            assertEquals((0 until parameters).toSet(), bound, "Every Android query slot must receive a binding")
        }
    }
}

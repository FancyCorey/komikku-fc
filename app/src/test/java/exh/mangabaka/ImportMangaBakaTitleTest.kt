package exh.mangabaka

import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.interactor.GetEnabledSources
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import exh.recs.TestInjektSupport
import exh.recs.links.catalogueTestDatabase
import exh.recs.share.RecommendationBundleLibraryAdder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import mihon.domain.source.interactor.UpdateMangaFromRemote
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.data.openInMemoryTestDriver
import tachiyomi.data.track.TrackRepositoryImpl
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.model.Track
import java.io.IOException

class ImportMangaBakaTitleTest {
    private val getEnabledSources = mockk<GetEnabledSources>()
    private val sourceManager = mockk<SourceManager>()
    private val networkToLocalManga = mockk<NetworkToLocalManga>()
    private val getFavorites = mockk<GetFavorites>()
    private val getTracks = mockk<GetTracks>()
    private val adder = mockk<RecommendationBundleLibraryAdder>()
    private val updateFromRemote = mockk<UpdateMangaFromRemote>()
    private val getChapters = mockk<GetChaptersByMangaId>()
    private val updateChapter = mockk<UpdateChapter>()
    private val insertTrack = mockk<InsertTrack>()
    private val results = mutableMapOf<Pair<Long, String>, List<String>>()
    private val broken = mutableSetOf<Long>()
    private val asked = mutableListOf<Pair<Long, String>>()
    private val first = source(1)
    private val second = source(2)

    private val handler = mockk<DatabaseHandler>()
    private val importer = importer()

    private fun importer(
        libraryAdder: RecommendationBundleLibraryAdder = adder,
        tracks: GetTracks = getTracks,
        insert: InsertTrack = insertTrack,
        database: DatabaseHandler = handler,
    ) = ImportMangaBakaTitle(
        getEnabledSources, sourceManager, networkToLocalManga, getFavorites, tracks, libraryAdder, updateFromRemote,
        getChapters, updateChapter, insert, databaseHandler = { database },
    ) { source, query ->
        asked += source.id to query
        if (source.id in broken) throw IOException("fixture")
        results[source.id to query].orEmpty().map { name -> SManga(url = "/$name", title = name) }
    }

    @BeforeEach
    fun setUp() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        coEvery { networkToLocalManga(any<Manga>(), any()) } answers { firstArg<Manga>().copy(id = 50) }
        coEvery { getTracks.awaitOrNull(any()) } returns emptyMap()
        coEvery { getTracks.getByMangaId(any()) } returns emptyList()
        every { sourceManager.getOrStub(any()) } returns first
        coEvery { handler.await<Boolean>(inTransaction = true, block = any()) } coAnswers {
            secondArg<suspend Database.() -> Boolean>()(mockk())
        }
    }

    private fun source(sourceId: Long) = mockk<Source> {
        every { id } returns sourceId
        every { name } returns "Source $sourceId"
    }

    private fun title(vararg names: String, chapter: Double = 0.0) = MangaBakaTitle(
        id = 101,
        names = names.toList(),
        coverUrl = null,
        status = MangaBaka.READING,
        chapter = chapter,
        totalChapters = 72,
        score = 85.0,
        private = true,
        startDate = 3,
        finishDate = 0,
    )

    private fun sources() = ImportMangaBakaTitle.Sources(true, listOf(first, second))

    @Test
    fun `only the same name counts, under any name and in any source`(): Unit = runBlocking {
        results[1L to "The Title"] = listOf("The Title 2", "A Title")
        results[2L to "Romaji"] = listOf("ROMAJI [Official]")
        val found = importer.find(title("The Title", "Romaji", "Native"), sources())
        found.shouldBeInstanceOf<ImportMangaBakaTitle.Found.In>()
        found.source shouldBe second
        found.manga.ogTitle shouldBe "ROMAJI [Official]"
        // The third name is only compared, not searched for
        asked.map { it.second }.toSet() shouldBe setOf("The Title", "Romaji")
    }

    @Test
    fun `no answer isn't the same as not found, and a source that keeps failing is left alone`(): Unit = runBlocking {
        val sources = sources()
        broken += 1L
        importer.find(title("A"), sources) shouldBe ImportMangaBakaTitle.Found.Nowhere
        broken += 2L
        repeat(5) { importer.find(title("A"), sources) shouldBe ImportMangaBakaTitle.Found.NoAnswer }
        asked.count { it.first == 1L } shouldBe 3
    }

    @Test
    fun `library matching prefers the explicit MangaBaka ID over a homonym`(): Unit = runBlocking {
        val byName = Manga.create().copy(id = 7, ogTitle = "Romaji")
        val byId = byName.copy(id = 8, ogTitle = "Different")
        coEvery { getFavorites.await() } returns listOf(byName, byId)
        coEvery { getTracks.awaitOrNull(listOf(7L, 8L)) } returns mapOf(
            7L to listOf(link(7, remote = 102)),
            8L to listOf(link(8, remote = 101)),
        )

        importer.inLibrary(listOf(title("Romaji"))) shouldBe mapOf(0 to 8L)
        importer.inLibrary(listOf(title("Romaji").copy(id = 103))) shouldBe emptyMap()
    }

    @Test
    fun `library name fallback requires one title and preserves edition qualifiers`(): Unit = runBlocking {
        val firstEdition = Manga.create().copy(id = 7, ogTitle = "Title (2016)")
        val secondEdition = firstEdition.copy(id = 8, ogTitle = "Title (2024) [Official]")
        coEvery { getFavorites.await() } returns listOf(firstEdition, secondEdition)
        importer.inLibrary(listOf(title("Title (2024)"), title("Title (2019)"))) shouldBe mapOf(0 to 8L)

        coEvery { getFavorites.await() } returns listOf(firstEdition, firstEdition.copy(id = 9))
        importer.inLibrary(listOf(title("Title (2016)"))) shouldBe emptyMap()
    }

    @Test
    fun `source match keeps edition qualifiers and selects the correct result in reverse edition order`(): Unit = runBlocking {
        results[1L to "Title (2024)"] = listOf("Title (2016)", "Title (2024) [Official]")
        val found = importer.find(title("Title (2024)"), sources())
        found.shouldBeInstanceOf<ImportMangaBakaTitle.Found.In>()
        found.manga.ogTitle shouldBe "Title (2024) [Official]"

        results[1L to "Title (2024)"] = listOf("Title (2016)", "Title [2023 Edition]")
        importer.find(title("Title (2024)"), sources()) shouldBe ImportMangaBakaTitle.Found.Nowhere
        coVerify(exactly = 1) { networkToLocalManga(any<Manga>(), updateInfo = false) }
        coVerify(exactly = 0) { insertTrack.insertIfAbsent(any()) }
        coVerify(exactly = 0) { updateChapter.awaitAll(any()) }
    }

    @Test
    fun `different URLs across aliases are ambiguous but the same URL counts once`(): Unit = runBlocking {
        results[1L to "Title"] = listOf("Title")
        results[1L to "Alternate"] = listOf("Alternate")
        importer.find(title("Title", "Alternate"), sources()) shouldBe ImportMangaBakaTitle.Found.Nowhere
        coVerify(exactly = 0) { networkToLocalManga(any<Manga>(), any()) }

        results[1L to "Alternate"] = listOf("Title")
        importer.find(title("Title", "Alternate"), sources()).shouldBeInstanceOf<ImportMangaBakaTitle.Found.In>()
    }

    @Test
    fun `a conflicting MangaBaka ID blocks a source match and any later add`(): Unit = runBlocking {
        results[1L to "Title"] = listOf("Title")
        coEvery { getTracks.getByMangaId(50L) } returns listOf(link(50, remote = 102))

        importer.find(title("Title"), sources()) shouldBe ImportMangaBakaTitle.Found.Nowhere
        importer.add(title("Title"), Manga.create().copy(id = 50)) shouldBe ImportMangaBakaTitle.Added.FAILED
        coVerify(exactly = 0) { adder.addToLibraryWithFavoriteCommit(any(), any()) }
        coVerify(exactly = 0) { adder.addToLibrary(any(), any(), any()) }
        coVerify(exactly = 0) { insertTrack.insertIfAbsent(any()) }
        coVerify(exactly = 0) { updateChapter.awaitAll(any()) }
    }

    @Test
    fun `a competing link during add prevents favoriting and importing progress`(): Unit = runBlocking {
        val manga = Manga.create().copy(id = 50)
        stubFavoriteCommit(manga)
        coEvery { getTracks.getByMangaId(50L) } returnsMany listOf(emptyList(), listOf(link(50, remote = 102)))
        coEvery { insertTrack.insertIfAbsent(any()) } returns false

        importer.add(title("Title", chapter = 3.0), manga) shouldBe ImportMangaBakaTitle.Added.FAILED
        coVerify(exactly = 1) { insertTrack.insertIfAbsent(any()) }
        coVerify(exactly = 0) { updateFromRemote(any(), any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { updateChapter.awaitAll(any()) }
    }

    @Test
    fun `a failed favorite write rolls back the new MangaBaka binding`(): Unit = runBlocking {
        openInMemoryTestDriver().use { driver ->
            val database = AndroidDatabaseHandler(catalogueTestDatabase(driver), driver)
            val trackRepository = TrackRepositoryImpl(database)
            val mangaRepository = MangaRepositoryImpl(database)
            driver.execute(
                null,
                """
                INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags,
                    cover_last_modified, date_added)
                VALUES (50, 1, '/title', 'Title', 0, 0, 1, 0, 0, 0, 0)
                """.trimIndent(),
                0,
            )
            // The write fails only after the binding exists inside the same transaction.
            driver.execute(
                null,
                """
                CREATE TRIGGER reject_import_favorite BEFORE UPDATE OF favorite ON mangas
                WHEN NEW.favorite = 1 AND EXISTS (SELECT 1 FROM manga_sync WHERE manga_id = NEW._id)
                BEGIN
                    SELECT RAISE(ABORT, 'forced favorite failure');
                END
                """.trimIndent(),
                0,
            )
            val libraryAdder = RecommendationBundleLibraryAdder(
                sourceManager = sourceManager,
                libraryPreferences = mockk(),
                getDuplicateLibraryManga = mockk(),
                getCategories = mockk(),
                setMangaCategories = mockk(),
                updateManga = UpdateManga(mangaRepository, mockk()),
                updateMangaFromRemote = updateFromRemote,
                setMangaDefaultChapterFlags = mockk(relaxUnitFun = true),
                sourcePreferences = mockk(),
            )
            val importer = importer(libraryAdder, GetTracks(trackRepository), InsertTrack(trackRepository), database)

            importer.add(title("Title", chapter = 3.0), mangaRepository.getMangaById(50)) shouldBe
                ImportMangaBakaTitle.Added.FAILED

            mangaRepository.getMangaById(50).favorite shouldBe false
            trackRepository.getTracksByMangaId(50) shouldBe emptyList()
            coVerify(exactly = 0) { updateFromRemote(any(), any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { updateChapter.awaitAll(any()) }
        }
    }

    private fun stubFavoriteCommit(manga: Manga) {
        coEvery { adder.addToLibraryWithFavoriteCommit(manga, any()) } coAnswers {
            val commit = secondArg<suspend (suspend () -> Boolean) -> Boolean>()
            val saved = commit { true }
            RecommendationBundleLibraryAdder.AddResult(
                manga,
                if (saved) RecommendationBundleLibraryAdder.Outcome.Added else RecommendationBundleLibraryAdder.Outcome.Error("fixture"),
            )
        }
    }

    private fun link(manga: Long, remote: Long) = mockk<Track> {
        every { mangaId } returns manga
        every { trackerId } returns TrackerManager.MANGABAKA
        every { remoteId } returns remote
    }

    @Test
    fun `an added title keeps its link, and the chapters read so far are marked`(): Unit = runBlocking {
        val manga = Manga.create().copy(id = 50)
        val saved = slot<Track>()
        val marked = slot<List<ChapterUpdate>>()
        stubFavoriteCommit(manga)
        coEvery { insertTrack.insertIfAbsent(capture(saved)) } returns true
        coEvery { updateFromRemote(any(), manga, true, true, any(), any(), any()) } returns Result.success(mockk())
        val chapters = (1..5).map {
            Chapter.create().copy(id = it.toLong(), mangaId = 50, chapterNumber = it.toDouble(), sourceOrder = 10L - it, read = it == 1)
        }
        coEvery { getChapters.await(50) } returns chapters
        coEvery { updateChapter.awaitAll(capture(marked)) } returns true

        importer.add(title("The Title", chapter = 3.0), manga) shouldBe ImportMangaBakaTitle.Added.WITH_CHAPTERS
        saved.captured.let { Triple(it.remoteId, it.lastChapterRead, it.score) } shouldBe Triple(101L, 3.0, 85.0)
        saved.captured.private shouldBe true
        marked.captured.map { it.id to it.read } shouldBe listOf(2L to true, 3L to true)

        coEvery { getChapters.await(50) } returns chapters.map { it.copy(sourceOrder = it.id) }
        importer.add(title("The Title", chapter = 3.0), manga) shouldBe ImportMangaBakaTitle.Added.WITH_CHAPTERS
        marked.captured.map { it.id to it.read } shouldBe listOf(2L to true, 3L to true)

        coEvery { updateFromRemote(any(), manga, true, true, any(), any(), any()) } returns Result.failure(IOException("fixture"))
        importer.add(title("The Title", chapter = 3.0), manga) shouldBe ImportMangaBakaTitle.Added.WITHOUT_CHAPTERS
        coVerify(exactly = 2) { updateChapter.awaitAll(any()) }
    }
}

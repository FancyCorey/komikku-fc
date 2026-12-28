package exh.mangabaka

import eu.kanade.domain.source.interactor.GetEnabledSources
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import exh.recs.TestInjektSupport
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

    private val importer = ImportMangaBakaTitle(
        getEnabledSources, sourceManager, networkToLocalManga, getFavorites, getTracks, adder, updateFromRemote,
        getChapters, updateChapter, insertTrack,
    ) { source, query ->
        asked += source.id to query
        if (source.id in broken) throw IOException("fixture")
        results[source.id to query].orEmpty().map { name -> SManga(url = "/$name", title = name) }
    }

    @BeforeEach
    fun setUp() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        coEvery { networkToLocalManga(any<Manga>(), any()) } answers { firstArg<Manga>().copy(id = 50) }
        coEvery { getTracks.awaitByRemoteId(any(), any()) } returns emptyList()
        every { sourceManager.getOrStub(any()) } returns first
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
        results[2L to "Romaji"] = listOf("ROMAJI! [Official]")
        val found = importer.find(title("The Title", "Romaji", "Native"), sources())
        found.shouldBeInstanceOf<ImportMangaBakaTitle.Found.In>()
        found.source shouldBe second
        found.manga.ogTitle shouldBe "ROMAJI! [Official]"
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
    fun `titles already in the library are found by name or by their link`(): Unit = runBlocking {
        val inLibrary = Manga.create().copy(id = 7, ogTitle = "Romaji")
        coEvery { getFavorites.await() } returns listOf(inLibrary, inLibrary.copy(id = 8, ogTitle = "Different"))
        val linked = mockk<Track> { every { mangaId } returns 8 }
        val names = listOf(title("The Title", "Romaji"), title("Unknown"))
        importer.inLibrary(names) shouldBe mapOf(0 to 7L)
        coEvery { getTracks.awaitByRemoteId(TrackerManager.MANGABAKA, 101) } returns listOf(linked)
        importer.inLibrary(names) shouldBe mapOf(0 to 7L, 1 to 8L)
    }

    @Test
    fun `an added title keeps its link, and the chapters read so far are marked`(): Unit = runBlocking {
        val manga = Manga.create().copy(id = 50)
        val saved = slot<Track>()
        val marked = slot<List<ChapterUpdate>>()
        coEvery { adder.addToLibrary(manga, true, any()) } returns
            RecommendationBundleLibraryAdder.AddResult(manga, RecommendationBundleLibraryAdder.Outcome.Added)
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

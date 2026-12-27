package exh.recs.anilist

import eu.kanade.tachiyomi.data.track.anilist.dto.ALChart
import eu.kanade.tachiyomi.data.track.anilist.dto.AniListTitle
import eu.kanade.tachiyomi.data.track.anilist.dto.toTitles
import exh.recs.TestInjektSupport
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetTagAliases
import tachiyomi.domain.taste.interactor.GetTasteProfile
import java.io.IOException
import kotlin.time.Duration.Companion.hours
import kotlin.time.TestTimeSource

class GetAniListChartTest {
    private val getFavorites = mockk<GetFavorites>()
    private val getTasteProfile = mockk<GetTasteProfile>()
    private val getTagAliases = mockk<GetTagAliases>()
    private val time = TestTimeSource()
    private val asked = mutableListOf<String>()
    private var failing = false
    private var blocked = emptySet<String>()
    private val charts = GetAniListChart(getFavorites, getTasteProfile, getTagAliases, time) { sort ->
        asked += sort
        if (failing) throw IOException("fixture")
        listOf(
            AniListTitle(1, listOf("New One"), null, listOf("Action")),
            AniListTitle(2, listOf("English Name", "Romaji: Name!"), null, listOf("Comedy")),
            AniListTitle(3, listOf("Third"), null, listOf("Drama", "Horror")),
        )
    }

    @BeforeEach
    fun setUp() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        coEvery { getFavorites.await() } returns listOf(Manga.create().copy(id = 7, ogTitle = "Romaji name"))
        coEvery { getTagAliases.awaitAll() } returns emptyList()
        coEvery { getTasteProfile.await() } answers { mockk { every { blockedGroups } returns blocked } }
    }

    @Test
    fun `a title in the library is found under any of its names`(): Unit = runBlocking {
        charts.await(AniListChart.TRENDING).map { it.title to it.mangaId } shouldBe
            listOf("New One" to null, "English Name" to 7L, "Third" to null)
    }

    @Test
    fun `titles with a blocked tag stay out`(): Unit = runBlocking {
        blocked = setOf("horror")
        charts.await(AniListChart.TRENDING).map { it.id } shouldBe listOf(1L, 2L)
    }

    @Test
    fun `each list is asked for again after six hours, or when it failed`(): Unit = runBlocking {
        charts.await(AniListChart.TRENDING)
        charts.await(AniListChart.TRENDING)
        charts.await(AniListChart.TOP_RATED)
        asked shouldBe listOf("TRENDING_DESC", "SCORE_DESC")
        time += 7.hours
        failing = true
        shouldThrow<IOException> { charts.await(AniListChart.TRENDING) }
        failing = false
        charts.await(AniListChart.TRENDING).size shouldBe 3
        asked.size shouldBe 4
    }

    @Test
    fun `AniList's answer is read with the English name first`() {
        val answer = """{"data":{"Page":{"media":[
            {"id":1,"title":{"romaji":"R","english":"E","native":"N"},"synonyms":["S","E"],
             "coverImage":{"large":"https://example.invalid/1.jpg"},"genres":["Action"],"tags":[{"name":"Magic"}]},
            null,
            {"id":2,"title":{"romaji":"Only","english":null,"native":null},"synonyms":[],"coverImage":null,"genres":null,"tags":null},
            {"id":3,"title":null}
        ]}}}"""
        Json.decodeFromString<ALChart>(answer).toTitles() shouldBe listOf(
            AniListTitle(1, listOf("E", "R", "N", "S"), "https://example.invalid/1.jpg", listOf("Action", "Magic")),
            AniListTitle(2, listOf("Only"), null, emptyList()),
        )
    }
}

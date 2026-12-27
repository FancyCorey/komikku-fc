package eu.kanade.domain.track.interactor

import eu.kanade.tachiyomi.data.track.StoryRelation
import eu.kanade.tachiyomi.data.track.StoryRelationType
import eu.kanade.tachiyomi.data.track.anilist.dto.ALRelations
import eu.kanade.tachiyomi.data.track.anilist.dto.toStoryRelations
import exh.recs.TestInjektSupport
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import java.io.IOException
import kotlin.time.Duration.Companion.hours
import kotlin.time.TestTimeSource

class GetSequelsAndPrequelsTest {
    private val getTracks = mockk<GetTracks>()
    private val getFavorites = mockk<GetFavorites>()
    private val time = TestTimeSource()
    private var loads = 0
    private var loggedIn = true
    private var answer: () -> List<StoryRelation> = {
        listOf(
            StoryRelation(20, "Linked", StoryRelationType.PREQUEL),
            StoryRelation(30, "same title", StoryRelationType.SEQUEL),
            StoryRelation(40, "Unknown", StoryRelationType.SIDE_STORY),
        )
    }
    private val stories = GetSequelsAndPrequels(getTracks, getFavorites, ANILIST, { loggedIn }, time) {
        loads++
        answer()
    }

    @BeforeEach
    fun setUp() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        coEvery { getTracks.await(1L) } returns listOf(track(1, 10))
        coEvery { getTracks.await(9L) } returns emptyList()
        coEvery { getTracks.awaitByRemoteId(ANILIST, any()) } returns emptyList()
        // 7 is linked too, but no longer in the library
        coEvery { getTracks.awaitByRemoteId(ANILIST, 20) } returns listOf(track(7, 20), track(2, 20))
        coEvery { getFavorites.await() } returns listOf(manga(1, "This"), manga(2, "Other name"), manga(3, "Same Title"))
    }

    @Test
    fun `copies in the library are found by link, then by title`(): Unit = runBlocking {
        stories.await(1).map { it.title to it.mangaId } shouldBe
            listOf("Linked" to 2L, "same title" to 3L, "Unknown" to null)
    }

    @Test
    fun `AniList is asked once a day, and never for a manga that isn't linked or without an account`(): Unit = runBlocking {
        stories.await(1)
        stories.await(1)
        loads shouldBe 1
        time += 25.hours
        stories.await(1)
        loads shouldBe 2

        stories.await(9) shouldBe emptyList()
        loggedIn = false
        stories.await(1) shouldBe emptyList()
        loads shouldBe 2
    }

    @Test
    fun `an error shows nothing and is tried again next time`(): Unit = runBlocking {
        val works = answer
        answer = { throw IOException("offline") }
        stories.await(1) shouldBe emptyList()
        answer = works
        stories.await(1).size shouldBe 3
    }

    @Test
    fun `anime, novels and loose relations are left out of AniList's answer`() {
        fun edge(id: Int, relation: String, type: String = "MANGA", format: String = "MANGA") =
            """{"relationType":"$relation","node":{"id":$id,"type":"$type","format":"$format","title":{"userPreferred":"T$id"}}}"""
        val edges = listOf(
            edge(1, "SEQUEL"),
            edge(2, "PREQUEL"),
            edge(3, "ADAPTATION", type = "ANIME"),
            edge(4, "SEQUEL", format = "NOVEL"),
            edge(5, "CHARACTER"),
            edge(1, "SEQUEL"),
        ).joinToString()
        val json = """{"data":{"Media":{"relations":{"edges":[$edges]}}}}"""

        Json.decodeFromString<ALRelations>(json).toStoryRelations().map { it.remoteId to it.type } shouldBe
            listOf(2L to StoryRelationType.PREQUEL, 1L to StoryRelationType.SEQUEL)
        Json.decodeFromString<ALRelations>("""{"data":{"Media":null}}""").toStoryRelations() shouldBe emptyList()
    }

    private fun manga(id: Long, title: String) = Manga.create().copy(id = id, ogTitle = title, favorite = true)

    private fun track(mangaId: Long, remoteId: Long) = Track(
        id = mangaId, mangaId = mangaId, trackerId = ANILIST, remoteId = remoteId, libraryId = null, title = "",
        lastChapterRead = 0.0, totalChapters = 0, status = 0, score = 0.0, remoteUrl = "", startDate = 0,
        finishDate = 0, private = false,
    )

    private companion object {
        const val ANILIST = 2L
    }
}

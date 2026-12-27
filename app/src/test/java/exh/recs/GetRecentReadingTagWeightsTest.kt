package exh.recs

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.history.model.RecentReadingActivity
import tachiyomi.domain.history.repository.RecentReadingRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.TagPreference
import tachiyomi.domain.taste.model.TasteProfile
import tachiyomi.domain.taste.model.normalizeTag
import tachiyomi.domain.taste.repository.TasteRepository

// KMK --> v0.8.24 recent-reading profile
class GetRecentReadingTagWeightsTest {

    private val now = 1_800_000_000_000L
    private val day = 24L * 60L * 60L * 1000L

    private fun manga(id: Long, source: Long = 1L, genres: List<String> = emptyList()) =
        Manga.create().copy(id = id, source = source, url = "/m$id", ogGenre = genres)

    private fun activity(id: Long, read: Long = 20, total: Long = 20, days: Long = 3, ageDays: Long = 0) =
        RecentReadingActivity(id, read, days, now - ageDays * day, total)

    private fun taste(mangaId: Long, rating: MangaRating) =
        MangaTaste(mangaId, 1L, "/m$mangaId", "t$mangaId", rating.value, 0L, 0L)

    private fun key(genre: String) = genre.normalizeTag()

    private class Fixture(
        val repository: RecentReadingRepository,
        val interactor: GetRecentReadingTagWeights,
        val preferences: SourcePreferences,
    )

    private fun fixture(
        activities: List<RecentReadingActivity>,
        mangas: List<Manga>,
        tastes: List<MangaTaste> = emptyList(),
        links: Map<Manga, CrossSourceMangaLink> = emptyMap(),
        groupMembers: Map<String, List<CrossSourceMangaLink>> = emptyMap(),
        repositoryFailure: Throwable? = null,
        confirmedByOrigin: Map<Pair<Long, String>, List<CrossSourceMangaLink>> = emptyMap(),
        identityRepository: TasteRepository? = null,
    ): Fixture {
        val repository = mockk<RecentReadingRepository>()
        if (repositoryFailure != null) {
            coEvery { repository.getRecentReadingActivity(any()) } throws repositoryFailure
        } else {
            coEvery { repository.getRecentReadingActivity(any()) } returns activities
        }
        val mangaRepository = mockk<MangaRepository>()
        coEvery { mangaRepository.getMangaByIds(any()) } answers {
            val ids = firstArg<Collection<Long>>()
            mangas.filter { it.id in ids }
        }
        val getMangaTaste = mockk<GetMangaTaste>()
        coEvery { getMangaTaste.awaitAll() } returns tastes
        val getLinks = identityRepository?.let(::GetCrossSourceMangaLinks) ?: mockk<GetCrossSourceMangaLinks>().also {
            coEvery { it.awaitBySourceUrl(any(), any()) } returns null
            links.forEach { (m, link) -> coEvery { it.awaitBySourceUrl(m.source, m.url) } returns link }
            groupMembers.forEach { (groupId, members) -> coEvery { it.awaitByGroupId(groupId) } returns members }
        }
        val resolver = identityRepository?.let {
            CrossSourceIdentityAuthorizationResolver(GetCrossSourceIdentityDecisions(it))
        } ?: mockk<CrossSourceIdentityAuthorizationResolver>().also {
            coEvery { it.confirmedGroupMembers(any(), any(), any(), any()) } answers {
                confirmedByOrigin[firstArg<Long>() to secondArg<String>()] ?: thirdArg()
            }
        }
        val preferences = SourcePreferences(FakePreferenceStore())
        val interactor = GetRecentReadingTagWeights(
            recentReadingRepository = repository,
            mangaRepository = mangaRepository,
            getMangaTaste = getMangaTaste,
            getCrossSourceMangaLinks = getLinks,
            sourcePreferences = preferences,
            identityAuthorizationResolver = resolver,
            clock = { now },
        )
        return Fixture(repository, interactor, preferences)
    }

    @Test
    fun `turned off it does nothing and does not read history`() = runTest {
        val f = fixture(listOf(activity(1)), listOf(manga(1, genres = listOf("Action"))))
        f.preferences.recommendationRecentReadingEnabled().set(false)

        assertEquals(emptyMap<String, Double>(), f.interactor.await(TasteProfile.EMPTY, emptyMap()))
        coVerify(exactly = 0) { f.repository.getRecentReadingActivity(any()) }
    }

    @Test
    fun `influence scales capped fingerprint weights and toggling restores the selected strength`() = runTest {
        val f = fixture(
            (1L..5L).map { activity(it) },
            (1L..5L).map { manga(it, genres = listOf("Action")) },
        )
        suspend fun weights() = f.interactor.await(TasteProfile.EMPTY, emptyMap())
        val influence = f.preferences.recommendationRecentReadingInfluence()
        val original = weights()
        assertEquals(mapOf(key("Action") to RecentReadingPolicy.GROUP_CAP), original)
        for (invalid in listOf(-1, 0, 5)) {
            influence.set(invalid)
            assertEquals(original, weights())
        }
        for ((level, scale) in listOf(1 to 0.5, 2 to 1.0, 3 to 1.5, 4 to 2.0)) {
            influence.set(level)
            assertEquals(original.mapValues { it.value * scale }, weights())
        }
        f.preferences.recommendationRecentReadingEnabled().set(false)
        assertTrue(weights().isEmpty())
        f.preferences.recommendationRecentReadingEnabled().set(true)
        assertEquals(original.mapValues { it.value * 2 }, weights())
    }

    @Test
    fun `recent reading adds positive weights to each tag and honours the configured window`() = runTest {
        val f = fixture(listOf(activity(1)), listOf(manga(1, genres = listOf("Action", "Romance"))))
        f.preferences.recommendationRecentReadingWindowDays().set(3)

        val weights = f.interactor.await(TasteProfile.EMPTY, emptyMap())

        coVerify(exactly = 1) { f.repository.getRecentReadingActivity(now - 3 * day) }
        assertEquals(setOf(key("Action"), key("Romance")), weights.keys)
        assertTrue(weights.getValue(key("Action")) > 2.0, "a read-through recent manga outweighs a Love rating")
    }

    @Test
    fun `tag aliases are applied so aliased tags share one group`() = runTest {
        val f = fixture(
            listOf(activity(1)),
            listOf(manga(1, genres = listOf("Martial Arts", "Wuxia"))),
        )
        val aliasMap = mapOf(key("Wuxia") to key("Martial Arts"))

        val weights = f.interactor.await(TasteProfile.EMPTY, aliasMap)

        assertEquals(setOf(key("Martial Arts")), weights.keys)
        // One manga contributes once per distinct group, not once per alias.
        assertEquals(
            RecentReadingPolicy.finalGroupWeight(
                RecentReadingPolicy.perGenreWeight(RecentReadingPolicy.strength(activity(1), 7, 3, now)),
            ),
            weights.getValue(key("Martial Arts")),
            0.0,
        )
    }

    @Test
    fun `explicit block and explicit dislike tags never receive a recent weight`() = runTest {
        val f = fixture(
            listOf(activity(1)),
            listOf(manga(1, genres = listOf("Action", "Romance", "Horror"))),
        )
        val profile = TasteProfile(
            learnedTagWeights = emptyMap(),
            explicitTagPreferences = mapOf(
                key("Romance") to TagPreference.DISLIKE.value,
                key("Horror") to TagPreference.BLOCK.value,
            ),
            sourceAffinity = emptyMap(),
            blockedGroups = setOf(key("Horror")),
        )

        for (level in RecentReadingPolicy.LOW..RecentReadingPolicy.VERY_HIGH) {
            f.preferences.recommendationRecentReadingInfluence().set(level)
            val weights = f.interactor.await(profile, emptyMap())
            assertEquals(setOf(key("Action")), weights.keys)
        }
    }

    @Test
    fun `titles rated Dislike or Not interested are not counted as recent interest`() = runTest {
        val f = fixture(
            activities = listOf(activity(1), activity(2), activity(3)),
            mangas = listOf(
                manga(1, genres = listOf("Horror")),
                manga(2, genres = listOf("Drama")),
                manga(3, genres = listOf("Action")),
            ),
            tastes = listOf(taste(1, MangaRating.DISLIKE), taste(2, MangaRating.NOT_INTERESTED), taste(3, MangaRating.LIKE)),
        )

        val weights = f.interactor.await(TasteProfile.EMPTY, emptyMap())

        assertEquals(setOf(key("Action")), weights.keys, "only the Liked manga counts")
    }

    @Test
    fun `equally recent readings rank suggestions from Love above Like above unrated`() = runTest {
        val seeds = listOf(manga(1, genres = listOf("Drama")), manga(2, genres = listOf("Action")), manga(3, genres = listOf("Fantasy")))
        val fixture = fixture(
            activities = seeds.map { activity(it.id, read = 4, total = 20, days = 1) },
            mangas = seeds,
            tastes = listOf(taste(1, MangaRating.LOVE), taste(2, MangaRating.LIKE)),
        )
        val weights = fixture.interactor.await(TasteProfile.EMPTY, emptyMap())
        assertEquals(2.0 * weights.getValue(key("Action")), weights.getValue(key("Drama")), 0.0001)
        assertTrue(weights.getValue(key("Action")) > weights.getValue(key("Fantasy")))
        val candidates = seeds.reversed().map { manga(it.id + 10, genres = it.genre.orEmpty()) }
        val ranked = PersonalRecommendationScorer.rankCandidates(
            candidates,
            TasteProfile.EMPTY.copy(recentTagWeights = weights),
            emptyMap(),
            limit = 3,
        )
        assertEquals(listOf(11L, 12L, 13L), ranked.map { it.manga.id })
    }

    @Test
    fun `a negative confirmed sibling vetoes recent interest even when that sibling was not read`() = runTest {
        val read = manga(1, genres = listOf("Drama"))
        val independent = manga(3, genres = listOf("Drama", "Action"))
        val source = CrossSourceMangaLink(1L, "/m1", "group", "sample", 0L, 0L)
        val sibling = source.copy(source = 2L, url = "/m2")
        for (negative in listOf(MangaRating.DISLIKE, MangaRating.NOT_INTERESTED)) {
            val f = fixture(
                activities = listOf(activity(1), activity(3)),
                mangas = listOf(read, independent),
                tastes = listOf(taste(1, MangaRating.LOVE), taste(2, negative).copy(source = 2L)),
                links = mapOf(read to source),
                groupMembers = mapOf("group" to listOf(source, sibling)),
            )
            val weights = f.interactor.await(TasteProfile.EMPTY, emptyMap())
            assertTrue(weights.getValue(key("Action")) > 0)
            assertEquals(weights.getValue(key("Action")), weights.getValue(key("Drama")), 0.0)
        }
    }

    @Test
    fun `only a confirmed version supplies a missing rating and a legacy sibling cannot veto it`() = runTest {
        val read = manga(1, genres = listOf("Action"))
        val origin = CrossSourceMangaLink(1L, "/m1", "G", "Shared title", 0L, 0L)
        val loved = origin.copy(source = 2L, url = "/m2")
        val legacy = origin.copy(source = 3L, url = "/m3")
        val activity = activity(1, read = 4, days = 1)
        val f = fixture(
            activities = listOf(activity),
            mangas = listOf(read),
            tastes = listOf(taste(2, MangaRating.LOVE).copy(source = 2L), taste(3, MangaRating.DISLIKE).copy(source = 3L)),
            links = mapOf(read to origin),
            groupMembers = mapOf("G" to listOf(origin, loved, legacy)),
            confirmedByOrigin = mapOf((origin.source to origin.url) to listOf(origin, loved)),
        )
        val directLove = fixture(listOf(activity), listOf(read), tastes = listOf(taste(1, MangaRating.LOVE)))
        val weights = f.interactor.await(TasteProfile.EMPTY, emptyMap())
        assertTrue(weights.getValue(key("Action")) > 0)
        assertEquals(directLove.interactor.await(TasteProfile.EMPTY, emptyMap()), weights)
    }

    @Test
    fun `a confirmed group counts once using its strongest member and unlinked titles add up`() = runTest {
        val strong = manga(1, source = 1L, genres = listOf("Action"))
        val weak = manga(2, source = 2L, genres = listOf("Action"))
        val strongRow = activity(1, read = 20, total = 20, days = 3)
        val weakRow = activity(2, read = 5, total = 20, days = 1)
        val linkStrong = CrossSourceMangaLink(1L, "/m1", "G", "t", 0L, 0L)
        val linkWeak = CrossSourceMangaLink(2L, "/m2", "G", "t", 0L, 0L)

        val grouped = fixture(
            listOf(strongRow, weakRow),
            listOf(strong, weak),
            links = mapOf(strong to linkStrong, weak to linkWeak),
            groupMembers = mapOf("G" to listOf(linkStrong, linkWeak)),
        ).interactor.await(TasteProfile.EMPTY, emptyMap())
        val unlinked = fixture(listOf(strongRow, weakRow), listOf(strong, weak))
            .interactor.await(TasteProfile.EMPTY, emptyMap())

        val strongWeight = RecentReadingPolicy.perGenreWeight(RecentReadingPolicy.strength(strongRow, 7, 3, now))
        val weakWeight = RecentReadingPolicy.perGenreWeight(RecentReadingPolicy.strength(weakRow, 7, 3, now))
        assertEquals(RecentReadingPolicy.finalGroupWeight(strongWeight), grouped.getValue(key("Action")), 0.0)
        assertEquals(RecentReadingPolicy.finalGroupWeight(strongWeight + weakWeight), unlinked.getValue(key("Action")), 0.0)
    }

    @Test
    fun `four read editions share member and pair reads while each origin keeps its own rejection`() = runTest {
        val countedDao = CountingTasteRepository()
        val mangas = (1L..4L).map { manga(it, source = it, genres = listOf(if (it == 1L) "Action" else "Drama")) }
        countedDao.upsertCrossSourceMangaLinks(mangas.map { CrossSourceMangaLink(it.source, it.url, "G", "Title", 0L, 0L) })
        fun pair(first: Long, second: Long) = CrossSourceIdentityDecisionPolicy.canonicalPair(
            CrossSourceRecordKey(first, "/m$first"),
            CrossSourceRecordKey(second, "/m$second"),
        )
        fun decision(first: Long, second: Long, value: CrossSourceIdentityDecisionValue) =
            CrossSourceIdentityDecisionPolicy.userDecision(pair(first, second), value, previous = null, timestamp = now)

        countedDao.upsertCrossSourceIdentityDecisions(
            listOf(1L, 3L, 4L).map { decision(2L, it, CrossSourceIdentityDecisionValue.USER_CONFIRMED) },
        )
        val interactor = fixture(
            activities = mangas.map { activity(it.id, read = if (it.id == 1L) 10 else 2, days = 1) },
            mangas = mangas,
            tastes = listOf(taste(4L, MangaRating.LOVE).copy(source = 4L)),
            identityRepository = countedDao,
        ).interactor

        val expectedPairs = (1L..4L).flatMap { first -> ((first + 1)..4L).map { pair(first, it) } }
        suspend fun assertEvaluation(expectedWeights: Map<String, Double>) {
            countedDao.groupReads.clear()
            countedDao.pairReads.clear()
            assertEquals(expectedWeights, interactor.await(TasteProfile.EMPTY, emptyMap()))
            assertEquals(1 to 6, countedDao.groupReads.size to countedDao.pairReads.size)
            assertEquals(listOf("G"), countedDao.groupReads)
            assertEquals(expectedPairs.associateWith { 1 }, countedDao.pairReads.groupingBy { it }.eachCount())
        }

        // The strongest read borrows Love through the hub and represents the whole group.
        assertEvaluation(mapOf(key("Action") to 3.75))
        countedDao.upsertCrossSourceIdentityDecisions(listOf(decision(1L, 4L, CrossSourceIdentityDecisionValue.USER_REJECTED)))

        // The direct rejection wins over the hub for these two origins. The hub still reaches both.
        assertEvaluation(mapOf(key("Action") to 1.5, key("Drama") to 0.75))
    }

    @Test
    fun `large legacy groups reuse members and fall back to uncached pair lookups`() = runTest {
        val countedDao = CountingTasteRepository()
        val members = (1L..64L).map { CrossSourceMangaLink(it, "/m$it", "G", "Title", 0L, 0L) }
        countedDao.upsertCrossSourceMangaLinks(members)
        val f = fixture(
            activities = listOf(activity(1L, read = 10, days = 1), activity(2L, read = 2, days = 1)),
            mangas = listOf(manga(1L, 1L, listOf("Action")), manga(2L, 2L, listOf("Drama"))),
            identityRepository = countedDao,
        )

        assertEquals(mapOf(key("Action") to 1.5, key("Drama") to 0.3), f.interactor.await(TasteProfile.EMPTY, emptyMap()))
        assertEquals(listOf("G"), countedDao.groupReads)
        assertEquals(126, countedDao.pairReads.size)
        assertEquals(125, countedDao.pairReads.toSet().size)
    }

    private class CountingTasteRepository(
        private val dao: FakeTasteRepository = FakeTasteRepository(),
    ) : TasteRepository by dao {
        val groupReads = mutableListOf<String>()
        val pairReads = mutableListOf<CrossSourceIdentityPair>()

        override suspend fun getCrossSourceMangaLinksByGroupId(groupId: String): List<CrossSourceMangaLink> {
            groupReads += groupId
            return dao.getCrossSourceMangaLinksByGroupId(groupId)
        }

        override suspend fun getCrossSourceIdentityDecision(pair: CrossSourceIdentityPair): CrossSourceIdentityDecision? {
            pairReads += pair
            return dao.getCrossSourceIdentityDecision(pair)
        }

        override suspend fun getAllCrossSourceMangaLinks(): List<CrossSourceMangaLink> = error("Unexpected full link read")
        override suspend fun getAllCrossSourceIdentityDecisions(): List<CrossSourceIdentityDecision> = error("Unexpected full decision read")
    }

    @Test
    fun `a manga whose row is missing or has no tags is skipped without failing the others`() = runTest {
        val f = fixture(
            listOf(activity(1), activity(2), activity(3)),
            listOf(manga(1, genres = listOf("Action")), manga(3)),
        )
        // manga 2 has no row, so it isn't among the results.
        val repoField = f.interactor

        val weights = repoField.await(TasteProfile.EMPTY, emptyMap())

        assertEquals(setOf(key("Action")), weights.keys)
    }

    @Test
    fun `a failure fails open to no recent weights but cancellation propagates`() = runTest {
        val failing = fixture(emptyList(), emptyList(), repositoryFailure = IllegalStateException("db"))
        assertEquals(emptyMap<String, Double>(), failing.interactor.await(TasteProfile.EMPTY, emptyMap()))

        val cancelling = fixture(emptyList(), emptyList(), repositoryFailure = CancellationException("cancelled"))
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking { cancelling.interactor.await(TasteProfile.EMPTY, emptyMap()) }
        }
    }

    @Test
    fun `no recent reading gives an empty result`() = runTest {
        val f = fixture(emptyList(), emptyList())
        assertFalse(f.interactor.await(TasteProfile.EMPTY, emptyMap()).isNotEmpty())
    }
}
// KMK <--

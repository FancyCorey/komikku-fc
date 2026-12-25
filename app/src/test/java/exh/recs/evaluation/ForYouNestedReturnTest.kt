package exh.recs.evaluation

import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModelStore
import cafe.adriel.voyager.core.model.StateScreenModel
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import exh.recs.BrowsePersonalRecommendationsScreenModel
import exh.recs.BrowsePersonalRecommendationsScreenModel.State
import exh.recs.ForYouDerived
import exh.recs.PersonalRecommendation
import exh.recs.PersonalRecommendationResult.Success
import exh.recs.RecommendationFocusPolicy
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetKnownRecommendationMangaIds
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.GetRecommendationCache
import tachiyomi.domain.taste.interactor.GetRecommendationCandidateMemory
import tachiyomi.domain.taste.interactor.GetTagAliases
import tachiyomi.domain.taste.interactor.GetTasteProfile
import tachiyomi.domain.taste.interactor.UpsertRecommendationCache
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.RatedMangaVisibility
import tachiyomi.domain.taste.model.RecommendationCacheEntry
import tachiyomi.domain.taste.model.RecommendationCandidateMemory
import tachiyomi.domain.taste.model.TasteProfile
import java.util.UUID

@OptIn(InternalVoyagerApi::class, ExperimentalCoroutinesApi::class)
class ForYouNestedReturnTest {
    private val holder = "nested-return-${UUID.randomUUID()}"
    private val preferences = SourcePreferences(FakePreferenceStore())
    private val source = mockk<Source>(relaxed = true)
    private val lookup = mockk<GetManga>()
    private val tastes = mockk<GetMangaTaste>()
    private val known = mockk<GetKnownRecommendationMangaIds>()
    private val memory = mockk<GetRecommendationCandidateMemory>(relaxed = true)
    private val cache = mutableMapOf<String, RecommendationCacheEntry>()
    private var profile = TasteProfile.EMPTY.copy(learnedTagWeights = mapOf("action" to 1.0))
    private var now = 1000L
    private var online = false
    private var constrained = false
    private var searches = 0
    private var offerSecondPage = false
    private var extraPages = 0
    private var onCacheRead: () -> Unit = {}
    private lateinit var model: BrowsePersonalRecommendationsScreenModel

    @Test
    fun mangaVisitsKeepRowsWithHistoryAndChapterFiltersUntilManualRefreshOrExpiry() = runTest {
        online = true
        constrained = true
        preferences.recommendationHideKnownManga().set(true)
        preferences.recommendationMinChapterCount().set(5)
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val initial = searches
        val before = model.state.value
        assertTrue(initial > 0)
        assertEquals(setOf(1L, 2L), (before.items[source] as Success).result.map { it.manga.id }.toSet())
        cache.clear()
        now += 60_000
        model.openingManga()
        assertTrue(model.resumeMangaVisit())
        assertFalse(model.resumeMangaVisit())
        advanceUntilIdle()
        assertTrue(before === model.state.value)
        coEvery { known.await(any()) } returns setOf(1L)
        model.openingManga()
        assertTrue(model.resumeMangaVisit())
        advanceUntilIdle()
        val after = model.state.value
        assertEquals(before.resultGeneration, after.resultGeneration)
        assertEquals(setOf(2L), (after.items[source] as Success).result.map { it.manga.id }.toSet())
        assertFalse(after.isLoading || after.checkingEligibility)
        assertEquals(initial, searches)
        now += 24 * 60 * 60 * 1000L
        model.openingManga()
        assertFalse(model.resumeMangaVisit())
        model.userRefresh()
        advanceUntilIdle()
        assertTrue(searches > initial)
    }

    @Test
    fun mangaReturnRechecksVisibilityWithoutRestoringFilteredRows() = runTest {
        val flow = seed()
        flow.value = flow.value.copy(isOffline = true)
        coEvery { known.await(any()) } returns setOf(1L)
        preferences.recommendationHideKnownManga().set(true)
        profile = profile.copy(blockedGroups = setOf("horror"))
        model.openingManga()
        assertTrue(model.resumeMangaVisit())
        advanceUntilIdle()
        assertDisplayed(setOf(2L))
        assertEquals(0, searches)
    }

    @Test
    fun backingOutWhileRowsLoadDoesNotStartANewSearchOrCancelTheCurrentOne() = runTest {
        val flow = seed()
        online = true
        flow.value = flow.value.copy(resultGeneration = 4, isLoading = true)
        model.openingManga()
        assertTrue(model.resumeMangaVisit())
        advanceUntilIdle()
        assertTrue(flow.value.isLoading)
        assertEquals(4L, flow.value.resultGeneration)
        flow.value = flow.value.copy(isLoading = false)
        advanceUntilIdle()
        assertFalse(flow.value.isLoading)
        assertEquals(4L, flow.value.resultGeneration)
        assertEquals(0, searches)
        assertTrue(flow.value.items.isNotEmpty())
    }

    private fun title(id: Long, genre: String = "Action") = Manga.create().copy(
        id = id,
        source = 71L,
        url = "/title/$id",
        ogTitle = "Title $id",
        ogGenre = listOf(genre),
    )

    private val titles = listOf(title(1), title(2), title(3, "Horror"), title(4))

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        preferences.recommendationHideKnownManga().set(false)
        preferences.recommendationMinChapterCount().set(0)
        preferences.recommendationExplorationEnabled().set(false)
        preferences.recommendationLooserMatches().set(false)
        preferences.recommendationLatestExplorationEnabled().set(false)
        preferences.recommendationDataSaving().set("auto")
        every { source.id } returns 71L
        every { source.name } returns "Nested return"
        every { source.lang } returns "en"
        every { source.supportsLatest } returns false
        every { source.getFilterList() } returns FilterList()
        coEvery { source.getSearchManga(any(), any(), any()) } coAnswers {
            searches++
            if (firstArg<Int>() > 1) {
                extraPages++
                return@coAnswers MangasPage(emptyList(), false)
            }
            MangasPage(
                titles.take(2).map { manga ->
                    SManga.create().apply {
                        url = manga.url
                        title = manga.title
                        genre = "Action"
                        status = SManga.ONGOING
                        initialized = true
                    }
                },
                offerSecondPage,
            )
        }
        coEvery { source.getMangaUpdate(any(), any(), true, false) } answers {
            eu.kanade.tachiyomi.source.model.SMangaUpdate(firstArg(), emptyList())
        }
        val manager = mockk<SourceManager>(relaxed = true)
        every { manager.getVisibleSources() } returns listOf(source)
        every { manager.get(71L) } returns source
        val localize = mockk<NetworkToLocalManga>()
        coEvery { localize.invoke(any<List<Manga>>(), any()) } answers {
            firstArg<List<Manga>>().map { item -> titles.single { it.url == item.url } }
        }
        coEvery { lookup.await(any<Collection<Long>>()) } answers {
            val ids = firstArg<Collection<Long>>()
            titles.filter { it.id in ids }
        }
        coEvery { tastes.awaitAll() } returns emptyList()
        coEvery { known.await(any()) } returns emptySet()
        val getProfile = mockk<GetTasteProfile>()
        coEvery { getProfile.await() } answers { profile }
        val aliases = mockk<GetTagAliases>()
        coEvery { aliases.awaitAll() } returns emptyList()
        val read = mockk<GetRecommendationCache>()
        coEvery { read.await(any()) } answers {
            onCacheRead()
            cache[firstArg<String>()]
        }
        val write = mockk<UpsertRecommendationCache>()
        coEvery { write.await(any()) } answers {
            val entry = firstArg<RecommendationCacheEntry>()
            cache[entry.cacheKey] = entry
        }
        model = ScreenModelStore.getOrPut(holder, null) {
            BrowsePersonalRecommendationsScreenModel(
                context = mockk(relaxed = true),
                isOnline = { online },
                isNetworkConstrained = { constrained },
                clock = { now },
                searchDispatcher = Dispatchers.Main,
                isLowRamDevice = false,
                autoLoad = false,
                readInstalledSourceIdentities = { emptyMap() },
                getTasteProfile = getProfile,
                getTagAliases = aliases,
                getDisabledSources = mockk(relaxed = true),
                sourceManager = manager,
                networkToLocalManga = localize,
                getMangaInteractor = lookup,
                getMangaTaste = tastes,
                sourcePreferences = preferences,
                getRecommendationCache = read,
                upsertRecommendationCache = write,
                clearRecommendationCache = mockk(relaxed = true),
                getKnownMangaIds = known,
                getChapterCounts = mockk(relaxed = true),
                getMemory = memory,
                upsertMemory = mockk(relaxed = true),
                pruneMemory = mockk(relaxed = true),
                getDiscoveryProgress = mockk(relaxed = true),
                upsertDiscoveryProgress = mockk(relaxed = true),
                setMangaTasteBatch = mockk(relaxed = true),
                clearMangaTaste = mockk(relaxed = true),
                localTrackerRepository = mockk(relaxed = true),
                confirmedMangaGroupTargets = mockk(relaxed = true),
                getTracks = mockk(relaxed = true),
                getRecommendationExposure = mockk(relaxed = true),
                recordRecommendationExposure = mockk(relaxed = true),
                pruneRecommendationExposure = mockk(relaxed = true),
            )
        }
    }

    @AfterEach
    fun tearDown() {
        try {
            ScreenModelStore.onDisposeNavigator(holder)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // As in the direct model validation suite, seed Voyager state without adding a production setter.
    @Suppress("UNCHECKED_CAST")
    private fun seed(): MutableStateFlow<State> {
        val field = StateScreenModel::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
        val flow = field.get(model) as MutableStateFlow<State>
        val cards = titles.map { manga ->
            PersonalRecommendation(manga, 1.0, manga.genre.orEmpty(), looser = manga.id == 4L)
        }
        val row = Success(cards)
        flow.value = State(
            items = persistentMapOf(source to row),
            sourceOrder = persistentListOf(source),
            combinedResult = row,
            combinedDetailResult = row,
            isLoading = false,
        )
        return flow
    }

    @Test
    fun offlineRestartReusesEquivalentSavingModesOnly() = runTest {
        online = true
        preferences.recommendationDataSaving().set("off")
        model.refresh()
        advanceUntilIdle()
        val before = searches
        assertTrue(before > 0 && cache.isNotEmpty())

        online = false
        val flow = seed()
        flow.value = State()
        preferences.recommendationDataSaving().set("auto")
        model.refresh()
        advanceUntilIdle()
        assertTrue(flow.value.isOffline)
        assertTrue((flow.value.items[source] as Success).result.isNotEmpty())

        flow.value = State()
        preferences.recommendationDataSaving().set("on")
        model.refresh()
        advanceUntilIdle()
        assertTrue(flow.value.isOffline && flow.value.items.isEmpty())
        assertEquals(before, searches)
    }

    @Test
    fun `empty offline feed restores eligible disk rows without searching and rejects expired entries`() = runTest {
        online = true
        constrained = true
        model.refresh()
        advanceUntilIdle()
        val before = searches
        assertTrue(cache.isNotEmpty() && before > 0)
        online = false
        constrained = false
        val flow = seed()
        flow.value = State()
        model.refresh()
        advanceUntilIdle()
        assertTrue(flow.value.isOffline)
        assertTrue((flow.value.items[source] as Success).result.isNotEmpty())
        assertEquals(before, searches)

        now += 25L * 60 * 60 * 1000
        flow.value = State()
        model.refresh()
        advanceUntilIdle()
        assertTrue(flow.value.isOffline && flow.value.items.isEmpty())
        assertEquals(before, searches)
    }

    @Test
    fun offlineInfluenceChangesUpdateRetainedScoresAndReasonsWithoutSearching() = runTest {
        seed()
        profile = profile.copy(recentTagWeights = mapOf("horror" to 12.0))
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val boosted = model.state.value
        assertEquals(profile.recentTagWeights, boosted.recentWeights)
        for (row in listOf(boosted.items[source], boosted.combinedResult, boosted.combinedDetailResult)) {
            val first = (row as Success).result.first()
            assertEquals(3L, first.manga.id)
            assertEquals(listOf("horror"), first.scoreSnapshot?.matchedGroups)
        }

        profile = profile.copy(recentTagWeights = emptyMap())
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val off = model.state.value
        val cards = (off.items[source] as Success).result
        assertEquals(listOf(1L, 2L, 3L), cards.map { it.manga.id })
        assertEquals(0.0, cards.last().score)
        assertTrue(cards.last().matchedGroups.isEmpty())
        assertTrue(cards.last().scoreSnapshot?.matchedGroups?.isEmpty() == true)
        for (row in listOf(off.combinedResult, off.combinedDetailResult)) {
            assertEquals(listOf(1L, 2L), (row as Success).result.map { it.manga.id })
        }
        profile = profile.copy(recentTagWeights = boosted.recentWeights)
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val undone = model.state.value
        for (row in listOf(undone.combinedResult, undone.combinedDetailResult)) {
            assertEquals(listOf(3L, 1L, 2L), (row as Success).result.map { it.manga.id })
        }
        assertEquals(0, searches)
    }

    @Test
    fun offlineUndoRecreatesEmptyPicksWithoutReadmittingNewlyHiddenCards() = runTest {
        seed()
        profile = TasteProfile.EMPTY.copy(
            learnedTagWeights = mapOf("sports" to 1.0),
            recentTagWeights = mapOf("action" to 6.0),
        )
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val active = profile
        profile = profile.copy(recentTagWeights = emptyMap())
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertNull(model.state.value.combinedResult)
        assertNull(model.state.value.combinedDetailResult)
        assertEquals(3, (model.state.value.items[source] as Success).result.size)

        coEvery { tastes.awaitAll() } returns listOf(
            MangaTaste(1L, 71L, "/title/1", "A", MangaRating.NOT_INTERESTED.value, 0L, 0L),
        )
        profile = active
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val undone = model.state.value
        for (row in listOf(undone.combinedResult, undone.combinedDetailResult)) {
            assertEquals(listOf(2L), (row as Success).result.map { it.manga.id })
        }
        assertEquals(0, searches)
    }

    @Test
    fun offlineRestartUsesOnlyCandidateIdsWhenRecentWeightsAndSearchTagsChange() = runTest {
        online = true
        constrained = true
        profile = profile.copy(recentTagWeights = mapOf("action" to 6.0, "horror" to 2.0))
        model.refresh()
        advanceUntilIdle()
        val saved = cache.values.single()
        assertTrue("horror" in saved.queryKey)
        val before = searches
        online = false
        constrained = false
        val flow = seed()
        val original = profile.copy(recentTagWeights = emptyMap())
        fun restart() {
            flow.value = State()
            model.refresh()
            advanceUntilIdle()
            assertTrue(flow.value.isOffline)
            assertFalse(flow.value.loadFailed)
            assertEquals(before, searches)
        }

        cache[saved.cacheKey] = saved.copy(resultScores = "999,998", resultReasons = "stale")
        profile = original
        restart()
        for (row in listOf(flow.value.items[source], flow.value.combinedResult, flow.value.combinedDetailResult)) {
            val cards = (row as Success).result
            assertTrue(cards.isNotEmpty())
            for (card in cards) {
                assertEquals(1.0, card.score)
                assertEquals(listOf("action"), card.matchedGroups)
                assertEquals(card.score, requireNotNull(card.scoreSnapshot).score)
            }
        }

        profile = original.copy(learnedTagWeights = mapOf("action" to 2.0))
        restart()
        assertTrue(flow.value.items.isEmpty())
        profile = original
        preferences.recommendationHideKnownManga().set(true)
        restart()
        assertTrue(flow.value.items.isEmpty())
        preferences.recommendationHideKnownManga().set(false)
        coEvery { tastes.awaitAll() } returns listOf(
            MangaTaste(99L, 71L, "/other", "Other", MangaRating.DISLIKE.value, 0L, 0L),
        )
        restart()
        assertTrue(flow.value.items.isEmpty())
        coEvery { tastes.awaitAll() } returns emptyList()
        cache[saved.cacheKey] = saved.copy(sourceId = 99L)
        restart()
        assertTrue(flow.value.items.isEmpty())
        cache[saved.cacheKey] = saved.copy(expiresAt = now - 1)
        restart()
        assertTrue(flow.value.items.isEmpty())
    }

    @Test
    fun offlineRestartRechecksKnownIdsAndOnlineStillRequiresTheExactWeights() = runTest {
        preferences.recommendationHideKnownManga().set(true)
        online = true
        model.refresh()
        advanceUntilIdle()
        val before = searches
        assertTrue(before > 0 && cache.isNotEmpty())
        val flow = seed()
        flow.value = State()
        coEvery { known.await(any()) } returns setOf(1L)
        online = false
        profile = profile.copy(recentTagWeights = mapOf("action" to 6.0))
        model.refresh()
        advanceUntilIdle()
        val restored = (flow.value.items[source] as Success).result
        assertEquals(listOf(2L), restored.map { it.manga.id })
        assertTrue(restored.single().score > 1.0)
        assertEquals(before, searches)

        online = true
        flow.value = State()
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertTrue(searches > before)
    }

    @Test
    fun offlineFocusDoesNotBorrowPersonalResultsAfterAnInfluenceChange() = runTest {
        online = true
        model.refresh()
        advanceUntilIdle()
        val before = searches
        assertTrue(before > 0 && cache.isNotEmpty())
        val flow = seed()
        flow.value = State()
        online = false
        profile = profile.copy(recentTagWeights = mapOf("action" to 6.0))
        model.setActiveFocus(RecommendationFocusPolicy.FocusCriteria(include = setOf("action")))
        advanceUntilIdle()
        assertTrue(flow.value.isOffline && flow.value.items.isEmpty())
        assertEquals(before, searches)
    }

    @Test
    fun `offline return filters every surface and clearing the final preference drops all cards`() = runTest {
        seed()
        profile = profile.copy(blockedGroups = setOf("horror"))
        coEvery { tastes.awaitAll() } returns listOf(MangaTaste(1L, 71L, "/title/1", "A", MangaRating.DISLIKE.value, 0L, 0L))
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val filtered = model.state.value
        assertTrue(filtered.isOffline)
        assertFalse(filtered.loadFailed)
        for (row in listOf(filtered.items[source], filtered.combinedResult, filtered.combinedDetailResult)) {
            assertEquals(listOf(2L), (row as Success).result.map { it.manga.id })
        }
        profile = TasteProfile.EMPTY
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val empty = model.state.value
        assertTrue(empty.profileIsEmpty)
        assertTrue(empty.items.isEmpty())
        assertNull(empty.combinedResult)
        assertNull(empty.combinedDetailResult)
        assertEquals(0, searches)
    }

    @Test
    fun `offline Focus keeps matching cards without a positive taste profile`() = runTest {
        seed()
        profile = TasteProfile.EMPTY
        model.setActiveFocus(RecommendationFocusPolicy.FocusCriteria(include = setOf("action")))
        advanceUntilIdle()
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val result = model.state.value
        assertTrue(result.isOffline)
        assertFalse(result.profileIsEmpty || result.loadFailed)
        assertEquals(listOf(source), result.sourceOrder)
        assertDisplayed(setOf(1L, 2L))
        model.setShowBroaderResults(true)
        advanceUntilIdle()
        assertDisplayed(setOf(1L, 2L, 3L))
        assertEquals(0, searches)
    }

    private fun assertDisplayed(expected: Set<Long>) {
        val state = model.state.value
        assertTrue(state.isOffline)
        assertFalse(state.loadFailed || state.isLoading || state.profileIsEmpty)
        val display = ForYouDerived.build(state, model.activeFocusCriteria.value)
        val focused = display.focus.isActive && !model.showBroaderResults.value
        val rows = if (focused) display.focusedDeduped else display.originalDeduped
        val picks = if (focused) display.focusedTopPicks else state.combinedResult
        val detail = if (focused) state.focusedTopPicks(display.focus, detail = true) else state.combinedDetailResult
        for (row in listOf(rows[source], picks, detail)) {
            assertEquals(expected, (row as Success).result.map { it.manga.id }.toSet())
        }
    }

    @Test
    fun `offline broader results and clearing Focus restore only eligible retained titles`() = runTest {
        seed()
        coEvery { tastes.awaitAll() } returns listOf(MangaTaste(1L, 71L, "/title/1", "A", MangaRating.DISLIKE.value, 0L, 0L))
        model.setActiveFocus(RecommendationFocusPolicy.FocusCriteria(include = setOf("action")))
        advanceUntilIdle()
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertDisplayed(setOf(2L))

        model.setShowBroaderResults(true)
        advanceUntilIdle()
        assertDisplayed(setOf(2L, 3L))
        model.setShowBroaderResults(false)
        advanceUntilIdle()
        assertDisplayed(setOf(2L))

        model.setActiveFocus(RecommendationFocusPolicy.FocusCriteria.EMPTY)
        advanceUntilIdle()
        assertDisplayed(setOf(2L, 3L))
        assertEquals(0, searches)
    }

    @Test
    fun `same generation source removal during offline lookup stays removed including Top Picks`() = runTest {
        val flow = seed()
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        coEvery { lookup.await(any<Collection<Long>>()) } coAnswers {
            entered.complete(Unit)
            resume.await()
            titles
        }
        model.reloadAfterNestedVisit()
        entered.await()
        val generation = flow.value.resultGeneration
        flow.update { it.copy(items = persistentMapOf()) }
        resume.complete(Unit)
        advanceUntilIdle()
        val result = flow.value
        assertEquals(generation, result.resultGeneration)
        assertTrue(result.isOffline)
        assertFalse(result.isLoading || result.loadFailed)
        assertTrue(result.items.isEmpty())
        assertTrue(result.sourceOrder.isEmpty())
        assertNull(result.combinedResult)
        assertNull(result.combinedDetailResult)
        assertEquals(0, searches)
    }

    @Test
    fun `local read failure clears unverified cards without attempting discovery`() = runTest {
        seed()
        coEvery { lookup.await(any<Collection<Long>>()) } throws IllegalStateException("local read unavailable")
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val result = model.state.value
        assertTrue(result.isOffline && result.loadFailed)
        assertTrue(result.items.isEmpty())
        assertNull(result.combinedResult)
        assertNull(result.combinedDetailResult)
        assertEquals(0, searches)
    }

    @Test
    fun `known lookup failure withholds cached cards and recovery reuses the cache`() = runTest {
        online = true
        constrained = true
        preferences.recommendationHideKnownManga().set(true)
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val initial = searches
        assertTrue(initial > 0 && cache.isNotEmpty())
        assertEquals(setOf(1L, 2L), (model.state.value.items[source] as Success).result.map { it.manga.id }.toSet())

        coEvery { known.await(any()) } throws IllegalStateException("History unavailable")
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val failed = model.state.value
        assertTrue(failed.loadFailed)
        assertTrue(failed.items.isEmpty())
        assertNull(failed.combinedResult)
        assertNull(failed.combinedDetailResult)
        assertEquals(initial, searches)

        coEvery { known.await(any()) } returns setOf(1L)
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val recovered = model.state.value
        assertFalse(recovered.loadFailed || recovered.checkingEligibility)
        for (row in listOf(recovered.items[source], recovered.combinedResult, recovered.combinedDetailResult)) {
            assertEquals(listOf(2L), (row as Success).result.map { it.manga.id })
        }
        assertEquals(initial, searches)
    }

    @Test
    fun `failed memory lookup keeps verified cache hits without searching again`() = runTest {
        online = true
        constrained = true
        preferences.recommendationHideKnownManga().set(true)
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val initial = searches
        assertTrue(initial > 0 && cache.isNotEmpty())

        val extra = titles.last()
        val remembered = mockk<RecommendationCandidateMemory>(relaxed = true)
        every { remembered.sourceId } returns extra.source
        every { remembered.url } returns extra.url
        every { remembered.mangaId } returns extra.id
        coEvery { memory.awaitBySourceQuery(71L, any()) } returns listOf(remembered)
        coEvery { lookup.await(extra.id) } returns extra
        var checkedMemory = false
        coEvery { known.await(any()) } answers {
            if (extra.id in firstArg<Collection<Long>>()) {
                checkedMemory = true
                error("History unavailable")
            }
            emptySet()
        }
        // A repeat setting changes the page but not the saved results.
        preferences.recommendationExposureWindowDays().set(9)
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertTrue(checkedMemory)
        val state = model.state.value
        assertFalse(state.loadFailed)
        assertEquals(setOf(1L, 2L), (state.items[source] as Success).result.map { it.manga.id }.toSet())
        assertEquals(initial, searches)
    }

    @Test
    fun `forced refresh inherits pending eligibility and drops retained cards on setup failure`() = runTest {
        val flow = seed()
        online = true
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        coEvery { tastes.awaitAll() } coAnswers {
            entered.complete(Unit)
            resume.await()
            throw IllegalStateException("Ratings unavailable")
        }
        model.reloadAfterNestedVisit()
        entered.await()
        val generation = flow.value.resultGeneration
        assertTrue(flow.value.checkingEligibility)
        model.refresh()
        advanceUntilIdle()
        assertTrue(flow.value.resultGeneration > generation)
        assertTrue(flow.value.checkingEligibility)
        resume.complete(Unit)
        advanceUntilIdle()

        val failed = flow.value
        assertTrue(failed.loadFailed)
        assertFalse(failed.isLoading || failed.checkingEligibility)
        assertTrue(failed.items.isEmpty())
        assertNull(failed.combinedResult)
        assertNull(failed.combinedDetailResult)
        assertEquals(0, searches)
    }

    @Test
    fun `preference change during cache read affects only the next search generation`() = runTest {
        online = true
        offerSecondPage = true
        val effort = preferences.recommendationDiscoveryEffortLevel()
        effort.set("off")
        onCacheRead = { effort.set("standard") }
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        (model.state.value.items[source] as? exh.recs.PersonalRecommendationResult.Error)?.let { throw it.throwable }
        assertEquals("standard", effort.get())
        assertTrue(cache.isNotEmpty() && searches > 0)
        assertEquals(0, extraPages)
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertTrue(extraPages > 0)
    }

    @Test
    fun `recent returns keep the feed without a cache or new search but manual refresh still searches`() = runTest {
        online = true
        constrained = true
        preferences.recommendationHideKnownManga().set(false)
        preferences.recommendationMinChapterCount().set(0)
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val first = searches
        assertTrue(first > 0)
        cache.clear()
        now += 60_000
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertEquals(first, searches)
        assertFalse(model.state.value.isLoading)
        now += 24 * 60 * 60 * 1000L
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertTrue(searches > first)
        val afterExpiry = searches
        model.userRefresh()
        advanceUntilIdle()
        assertTrue(searches > afterExpiry)
    }

    @Test
    fun `disconnect during refresh restores eligible rows while a source is still loading`() = runTest {
        seed()
        online = true
        val started = CompletableDeferred<Unit>()
        coEvery { source.getSearchManga(any(), any(), any()) } coAnswers {
            started.complete(Unit)
            kotlinx.coroutines.awaitCancellation()
        }
        model.refresh()
        started.await()
        online = false
        model.onConnectionLost()
        advanceUntilIdle()
        val state = model.state.value
        assertTrue(state.isOffline)
        assertTrue((state.items[source] as Success).result.isNotEmpty())
        assertTrue(state.refreshRows.isEmpty())
    }

    @Test
    fun `disconnect drops source failures and cancels retries without another network search`() = runTest {
        val flow = seed()
        val error = exh.recs.PersonalRecommendationResult.Error(java.io.IOException("offline"))
        flow.value = flow.value.copy(
            items = persistentMapOf(source to error),
            isLoading = true,
            queuedRetrySourceIds = setOf(source.id),
        )
        model.onConnectionLost()
        advanceUntilIdle()
        val state = flow.value
        assertTrue(state.isOffline)
        assertFalse(state.isLoading)
        assertTrue(state.queuedRetrySourceIds.isEmpty())
        assertTrue(state.items.isEmpty())
        assertTrue(state.sourceOrder.isEmpty())
        assertEquals(0, searches)
    }

    @Test
    fun `unchanged returns and a new connection keep the page while expanded visibility searches again`() = runTest {
        online = true
        constrained = true
        coEvery { tastes.awaitAll() } returns listOf(MangaTaste(1L, 71L, "/title/1", "A", MangaRating.LIKE.value, 0L, 0L))
        preferences.recommendationRatedMangaVisibility().set(RatedMangaVisibility.HIDE_ALL_RATED)
        fun shown(): Set<Long> {
            val row = model.state.value.items[source]
            if (row is exh.recs.PersonalRecommendationResult.Error) throw row.throwable
            return (row as Success).result.map { it.manga.id }.toSet()
        }
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertEquals(setOf(2L), shown())
        assertTrue(cache.isNotEmpty() && searches > 0)
        val initial = searches
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertEquals(setOf(2L), shown())
        assertEquals(initial, searches)

        preferences.recommendationRatedMangaVisibility().set(RatedMangaVisibility.HIDE_DISLIKED_ONLY)
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertTrue(searches > initial)
        assertEquals(setOf(1L, 2L), shown())
        val restricted = searches
        val page = model.state.value
        constrained = false
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        assertEquals(restricted, searches)
        assertTrue(page === model.state.value)
        assertEquals(setOf(1L, 2L), shown())
    }

    // KMK: "why refresh the For You page if nothing changes?"
    @Test
    fun `coming back from settings without a change keeps the page with every filter on`() = runTest {
        online = true
        preferences.recommendationHideKnownManga().set(true)
        preferences.recommendationMinChapterCount().set(5)
        preferences.recommendationSourceAutoArrange().set(true)
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        val page = model.state.value
        val initial = searches
        assertTrue(initial > 0)
        cache.clear()

        now += 6 * 60 * 60 * 1000L
        // Auto-arrange saves a new order after loads, and reading moves the learned recent tags. Neither is a choice.
        preferences.recommendationSourceOrder().set("71,72")
        model.reloadAfterNestedVisit()
        advanceUntilIdle()

        assertEquals(initial, searches)
        assertEquals(page.resultGeneration, model.state.value.resultGeneration)
        assertEquals(page, model.state.value.copy(configuredSourceOrder = page.configuredSourceOrder))
    }

    @Test
    fun `a changed rating tag or setting builds the page again`() = runTest {
        online = true
        model.reloadAfterNestedVisit()
        advanceUntilIdle()
        suspend fun rebuilds(change: () -> Unit) {
            val before = model.state.value.resultGeneration
            change()
            model.reloadAfterNestedVisit()
            advanceUntilIdle()
            assertTrue(model.state.value.resultGeneration > before)
            val settled = model.state.value
            model.reloadAfterNestedVisit()
            advanceUntilIdle()
            assertTrue(settled === model.state.value, "the same choices again change nothing")
        }
        rebuilds {
            coEvery { tastes.awaitAll() } returns listOf(MangaTaste(2L, 71L, "/title/2", "B", MangaRating.LOVE.value, 0L, 0L))
        }
        rebuilds { profile = profile.copy(blockedGroups = setOf("horror")) }
        rebuilds { preferences.recommendationMinChapterCount().set(7) }
        rebuilds { preferences.recommendationExposureWindowEnabled().set(false) }
    }

    @Test
    fun `coming back while the page still loads does not start it over`() = runTest {
        online = true
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        coEvery { source.getSearchManga(any(), any(), any()) } coAnswers {
            searches++
            started.complete(Unit)
            release.await()
            MangasPage(emptyList(), false)
        }
        model.refresh()
        started.await()
        val generation = model.state.value.resultGeneration
        assertTrue(model.state.value.isLoading)
        val running = searches
        model.reloadAfterNestedVisit()
        testScheduler.runCurrent()
        assertEquals(generation, model.state.value.resultGeneration)
        assertEquals(running, searches)
        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(generation, model.state.value.resultGeneration)
    }
}

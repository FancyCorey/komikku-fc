package exh.recs

import eu.kanade.tachiyomi.source.Source
import exh.recs.settings.RecommendationForYouPreviewManga
import exh.recs.settings.RecommendationForYouPreviewRow
import exh.recs.settings.RecommendationForYouPreviewRowType
import exh.recs.settings.RecommendationForYouPreviewSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.RatedMangaVisibility
import tachiyomi.domain.taste.repository.TasteRepository

class ForYouCandidateExclusionsTest {
    private val original = MangaTasteKey(1, "/original")
    private val alternate = MangaTasteKey(2, "/alternate")
    private val legacyOnly = MangaTasteKey(3, "/legacy")
    private val secondTitle = MangaTasteKey(4, "/unrelated")

    @Test
    fun `taste visibility and confirmed link edits invalidate existing candidates without a refresh`() = runBlocking {
        val tastes = MutableStateFlow<List<MangaTaste>>(emptyList())
        val links = MutableStateFlow(listOf(link(original), link(alternate), link(legacyOnly)))
        val decisions = MutableStateFlow<List<CrossSourceIdentityDecision>>(emptyList())
        val visibility = MutableStateFlow(RatedMangaVisibility.SHOW_ALL_RATED)
        val repository = mockk<TasteRepository> {
            every { getAllMangaTastesAsFlow() } returns tastes
            every { getAllCrossSourceMangaLinksAsFlow() } returns links
            every { getAllCrossSourceIdentityDecisionsAsFlow() } returns decisions
        }
        val results = Channel<Set<MangaTasteKey>>(Channel.UNLIMITED)
        val collection = launch {
            observeForYouCandidateExclusions(repository, visibility).collect { results.send(it) }
        }
        suspend fun next() = withTimeout(5_000) { results.receive() }

        try {
            assertEquals(emptySet<MangaTasteKey>(), next())
            tastes.value = listOf(taste(original, MangaRating.DISLIKE), taste(secondTitle, MangaRating.LOVE))
            assertEquals(setOf(original), next())

            decisions.value = listOf(decision(CrossSourceIdentityDecisionValue.USER_CONFIRMED))
            assertEquals(setOf(original, alternate), next())

            visibility.value = RatedMangaVisibility.HIDE_ALL_RATED
            assertEquals(setOf(original, alternate, secondTitle), next())
            visibility.value = RatedMangaVisibility.SHOW_ALL_RATED
            assertEquals(setOf(original, alternate), next())

            tastes.value = emptyList()
            assertEquals(emptySet<MangaTasteKey>(), next())
            tastes.value = listOf(taste(original, MangaRating.NOT_INTERESTED))
            assertEquals(setOf(original, alternate), next())

            links.value = links.value.filterNot { it.source == alternate.source }
            assertEquals(setOf(original), next())
            links.value = listOf(link(original), link(alternate), link(legacyOnly))
            assertEquals(setOf(original, alternate), next())

            decisions.value = listOf(decision(CrossSourceIdentityDecisionValue.USER_REJECTED))
            assertEquals(setOf(original), next())
            tastes.value = emptyList()
            assertEquals(emptySet<MangaTasteKey>(), next())
        } finally {
            collection.cancel()
            results.close()
        }
    }

    @Test
    fun `a legacy group with disconnected confirmed components only excludes the rated component`() = runBlocking {
        val repository = mockk<TasteRepository> {
            every { getAllMangaTastesAsFlow() } returns flowOf(listOf(taste(original, MangaRating.NOT_INTERESTED)))
            every { getAllCrossSourceMangaLinksAsFlow() } returns flowOf(
                listOf(link(original), link(alternate), link(legacyOnly), link(secondTitle)),
            )
            every { getAllCrossSourceIdentityDecisionsAsFlow() } returns flowOf(
                listOf(
                    decision(CrossSourceIdentityDecisionValue.USER_CONFIRMED),
                    decision(CrossSourceIdentityDecisionValue.USER_CONFIRMED, legacyOnly, secondTitle),
                ),
            )
        }

        val excluded = withTimeout(5_000) {
            observeForYouCandidateExclusions(repository, flowOf(RatedMangaVisibility.SHOW_ALL_RATED)).first()
        }
        assertEquals(setOf(original, alternate), excluded)
    }

    @Test
    fun `a hidden manga and its confirmed copies leave For You without a rating and come back`() = runBlocking {
        val repository = mockk<TasteRepository> {
            every { getAllMangaTastesAsFlow() } returns flowOf(emptyList())
            every { getAllCrossSourceMangaLinksAsFlow() } returns flowOf(listOf(link(original), link(alternate), link(legacyOnly)))
            every { getAllCrossSourceIdentityDecisionsAsFlow() } returns flowOf(
                listOf(decision(CrossSourceIdentityDecisionValue.USER_CONFIRMED)),
            )
        }
        val preference = exh.util.FakePreferenceStore().getStringSet("hidden", emptySet())
        val hidden = ForYouHiddenManga(preference)
        suspend fun excluded() = withTimeout(5_000) {
            observeForYouCandidateExclusions(repository, flowOf(RatedMangaVisibility.SHOW_ALL_RATED), hidden.changes()).first()
        }

        assertEquals(setOf(original), hidden.hide(listOf(original), 5L))
        assertEquals(setOf(original, alternate), excluded())
        assertEquals(emptySet<MangaTasteKey>(), hidden.hide(listOf(original), 9L), "Undo never shows one hidden earlier")
        assertEquals(5L, hidden.entries().single().hiddenAt)

        val entries = hidden.entries()
        hidden.show(setOf(original))
        assertEquals(emptySet<MangaTasteKey>(), excluded())
        hidden.restore(entries)
        assertEquals(entries, hidden.entries())
    }

    @Test
    fun `an address with a separator survives and a damaged row is ignored`() {
        val preference = exh.util.FakePreferenceStore().getStringSet("hidden", setOf("broken", "x|1|/a", "1|1|"))
        val hidden = ForYouHiddenManga(preference)
        val key = MangaTasteKey(7L, "/manga|1?x=a|b")
        hidden.hide(listOf(key), 3L)
        assertEquals(listOf(key), hidden.entries().map { it.key })
    }

    @Test
    fun `exclusion reads retry twice stay hidden and recover from an explicit retry`() = runTest {
        var calls = 0
        var canRead = false
        val reader = ForYouExclusionReader {
            flow {
                calls++
                if (!canRead) throw IllegalStateException("temporary read failure")
                emit(setOf(original))
            }
        }
        val states = mutableListOf<ForYouExclusionRead>()
        val collecting = launch { reader.updates.collect { states += it } }
        try {
            advanceUntilIdle()
            assertEquals(3, calls)
            assertEquals(ForYouExclusionRead.Failed, states.last())
            assertTrue(states.all { it.keys == null })

            canRead = true
            reader.retry()
            advanceUntilIdle()
            assertEquals(4, calls)
            assertEquals(ForYouExclusionRead.Loading, states[states.lastIndex - 1])
            assertEquals(setOf(original), states.last().keys)
        } finally {
            collecting.cancel()
        }
    }

    @Test
    fun `a transient failure after a successful read hides cached candidates until automatic recovery`() = runTest {
        var calls = 0
        val reader = ForYouExclusionReader {
            flow {
                calls++
                emit(setOf(original))
                if (calls == 1) throw IllegalStateException("observer lost")
            }
        }
        val states = mutableListOf<ForYouExclusionRead>()
        val collecting = launch { reader.updates.collect { states += it } }
        try {
            advanceUntilIdle()
            val ready = ForYouExclusionRead.Ready(setOf(original))
            assertEquals(2, calls)
            assertEquals(listOf(ForYouExclusionRead.Loading, ready, ForYouExclusionRead.Loading, ready), states)
        } finally {
            collecting.cancel()
        }
    }

    @Test
    fun `cancelling collection during backoff prevents a retry or a failure state`() = runTest {
        var calls = 0
        val reader = ForYouExclusionReader {
            flow {
                calls++
                throw IllegalStateException("observer lost")
            }
        }
        val states = mutableListOf<ForYouExclusionRead>()
        val collecting = launch { reader.updates.collect { states += it } }
        runCurrent()
        collecting.cancel()
        advanceUntilIdle()
        assertEquals(1, calls)
        assertTrue(states.isNotEmpty())
        assertTrue(states.all { it == ForYouExclusionRead.Loading })
    }

    @Test
    fun `retained feed Top Picks and preview filter exact identities and keep unrelated matching titles`() {
        val likedTitle = manga(secondTitle, id = 2L)
        val dismissedTitle = manga(alternate, id = 1L)
        val hiddenRow = mockk<Source>()
        val nearbyRow = mockk<Source>()
        val hidden = PersonalRecommendationResult.Success(listOf(PersonalRecommendation(dismissedTitle, 2.0, emptyList())))
        val nearby = PersonalRecommendationResult.Success(listOf(PersonalRecommendation(likedTitle, 1.0, emptyList())))
        val state = BrowsePersonalRecommendationsScreenModel.State(
            items = persistentMapOf(hiddenRow to hidden, nearbyRow to nearby),
            combinedResult = hidden,
            combinedDetailResult = PersonalRecommendationResult.Success(hidden.result + nearby.result),
            isLoading = false,
            isOffline = true,
        )
        val saved = RecommendationForYouPreviewSnapshot(
            capturedAt = 100,
            rows = listOf(
                RecommendationForYouPreviewRow(
                    rowKey = "top_picks",
                    rowType = RecommendationForYouPreviewRowType.TOP_PICKS,
                    title = "Top Picks",
                    subtitle = "",
                    mangas = listOf(dismissedTitle, likedTitle).map {
                        RecommendationForYouPreviewManga(it.id, it.source, it.url, it.title, null)
                    },
                ),
            ),
        )

        assertTrue(state.forYouDisplayState(null).items.isEmpty())
        assertNull(saved.forYouDisplaySnapshot(null))
        val exclusions = setOf(original, alternate)
        val visible = state.forYouDisplayState(exclusions)
        assertTrue(visible.items[nearbyRow] === nearby)
        assertTrue(visible.items.withoutExcluded(exclusions) === visible.items)
        assertEquals(state.items.keys.toList(), visible.items.keys.toList())
        val mixed = PersonalRecommendationResult.Success(nearby.result + hidden.result + nearby.result + hidden.result)
        val remaining = mixed.withoutExcluded(exclusions) as PersonalRecommendationResult.Success
        assertEquals(nearby.result + nearby.result, remaining.result)
        assertTrue(visible.isOffline)
        assertNull(visible.combinedResult)
        assertEquals(nearby, visible.combinedDetailResult)
        assertEquals(emptyList<PersonalRecommendation>(), (visible.dedupedItems()[hiddenRow] as PersonalRecommendationResult.Success).result)
        assertEquals(nearby, visible.dedupedItems()[nearbyRow])
        assertEquals(listOf(likedTitle.id), saved.forYouDisplaySnapshot(exclusions)?.rows?.single()?.mangas?.map { it.mangaId })
        assertEquals(state, state.forYouDisplayState(emptySet()))
        assertEquals(saved, saved.forYouDisplaySnapshot(emptySet()))
    }

    @Test
    fun `rapid exclusion changes filter the same completed snapshot until new rows arrive`() {
        val source = mockk<Source> { every { id } returns 1L }
        val cards = listOf(original, alternate, secondTitle).mapIndexed { index, key ->
            PersonalRecommendation(manga(key, id = index + 1L), 1.0, emptyList())
        }
        val results = PersonalRecommendationResult.Success(cards)
        val rows = persistentMapOf<Source, PersonalRecommendationResult>(source to results)
        val snapshot = ForYouDerived(
            state = BrowsePersonalRecommendationsScreenModel.State(
                items = rows,
                combinedResult = results,
                combinedDetailResult = results,
            ),
            focus = RecommendationFocusPolicy.FocusCriteria.EMPTY,
            focusOptions = emptyList(),
            focusShownNow = emptySet(),
            originalDeduped = rows,
            orderedSources = listOf(source),
            focusedDeduped = rows,
            focusedOrder = listOf(source),
            focusedTopPicks = results,
            originalMatchScores = emptyMap(),
            focusedMatchScores = emptyMap(),
        )

        for ((excluded, expected) in listOf(
            setOf(original) to cards.drop(1),
            setOf(original, alternate) to cards.takeLast(1),
            setOf(alternate) to listOf(cards.first(), cards.last()),
            emptySet<MangaTasteKey>() to cards,
        )) {
            val retained = snapshot.retainEligibleCards(emptySet(), excluded)
            val expectedResult = PersonalRecommendationResult.Success(expected)
            assertEquals(expectedResult, retained.originalDeduped[source])
            assertEquals(expectedResult, retained.focusedDeduped[source])
            assertEquals(expectedResult, retained.focusedTopPicks)
            assertEquals(expectedResult, retained.state.combinedResult)
            assertEquals(expectedResult, retained.state.combinedDetailResult)
            assertEquals(listOf(source), retained.visibleSourceOrder(false))
        }
    }

    private fun link(key: MangaTasteKey) =
        CrossSourceMangaLink(key.source, key.url, "legacy-group", "Same title", 1, 1)

    private fun taste(key: MangaTasteKey, rating: MangaRating) =
        MangaTaste(key.source, key.source, key.url, "Same title", rating.value, 1, 1)

    private fun manga(key: MangaTasteKey, id: Long) = Manga.create().copy(
        id = id,
        source = key.source,
        url = key.url,
        ogTitle = "Same title",
        ogGenre = listOf("Action"),
    )

    private fun decision(
        value: CrossSourceIdentityDecisionValue,
        first: MangaTasteKey = original,
        second: MangaTasteKey = alternate,
    ) = CrossSourceIdentityDecisionPolicy.userDecision(
        pair = CrossSourceIdentityDecisionPolicy.canonicalPair(
            CrossSourceRecordKey(first.source, first.url),
            CrossSourceRecordKey(second.source, second.url),
        ),
        value = value,
        previous = null,
        timestamp = 2,
    )
}

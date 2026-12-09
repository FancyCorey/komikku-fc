package exh.recs

import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.StubSource

class SourceAutoArrangeTest {

    @Test
    fun `finished refresh ranks useful visible matches while keeping pins and manual order`() {
        val weak = StubSource(1, "en", "Weak")
        val pinned = StubSource(2, "en", "Pinned")
        val useful = StubSource(3, "en", "Useful")
        val order = persistentListOf(weak, pinned, useful)
        fun matches(source: StubSource, scores: List<Double>, looser: Boolean = false) =
            PersonalRecommendationResult.Success(
                scores.mapIndexed { index, score ->
                    val title = "Work with identity ${source.id}-$index"
                    PersonalRecommendation(Manga.create().copy(source = source.id, url = "/$index", ogTitle = title), score, emptyList(), looser = looser)
                },
            )
        val state = BrowsePersonalRecommendationsScreenModel.State(
            items = persistentMapOf(
                weak to matches(weak, listOf(0.2)),
                pinned to matches(pinned, List(12) { 100.0 }),
                useful to matches(useful, List(12) { 1.0 }),
            ),
            sourceOrder = order,
            automaticSourceOrder = true,
            pinnedSourceIds = setOf(pinned.id),
            isLoading = false,
        )
        fun ordered(state: BrowsePersonalRecommendationsScreenModel.State) =
            ForYouDerived.build(state, RecommendationFocusPolicy.FocusCriteria.EMPTY).orderedSources

        assertEquals(listOf(useful, pinned, weak), ordered(state))
        assertEquals(order, ordered(state.copy(automaticSourceOrder = false)))
        assertEquals(order, ordered(state.copy(isLoading = true)))
        val weakOnlyRefresh = state.copy(items = state.items.put(useful, matches(useful, List(12) { 100.0 }, looser = true)))
        assertEquals(order, ordered(weakOnlyRefresh))

        val highQualityRefresh = state.copy(
            items = state.items
                .put(weak, matches(weak, listOf(2.0)))
                .put(useful, matches(useful, List(40) { 0.3 })),
        )
        assertEquals(order, ordered(highQualityRefresh))
    }

    @Test
    fun `settled rows use source preference quality and fresh taste and keep the in flight order`() {
        val neutral = StubSource(1, "en", "Neutral")
        val liked = StubSource(2, "en", "Liked")
        val loved = StubSource(3, "en", "Loved")
        val order = persistentListOf(neutral, liked, loved)
        fun row(source: StubSource, score: Double) = PersonalRecommendationResult.Success(
            listOf(
                PersonalRecommendation(
                    Manga.create().copy(source = source.id, url = "/work", ogTitle = "Distinct work ${source.id}"),
                    score,
                    emptyList(),
                ),
            ),
        )
        val sourcePreference = exh.recs.sourceprefs.RecommendationSourcePreferenceStore
        val reaction = SourceAutoArrange.preferenceBonuses(
            loved = sourcePreference.serialize(setOf(sourcePreference.installedKey(loved.id))),
            liked = sourcePreference.serialize(setOf(sourcePreference.installedKey(liked.id))),
        )
        val rows = persistentMapOf<eu.kanade.tachiyomi.source.Source, PersonalRecommendationResult>(
            neutral to row(neutral, 1.0),
            liked to row(liked, 1.0),
            loved to row(loved, 1.0),
        )
        val state = BrowsePersonalRecommendationsScreenModel.State(
            items = rows,
            sourceOrder = order,
            automaticSourceOrder = true,
            isLoading = false,
            sourceOrderPreferenceBonuses = reaction,
        )
        assertEquals(listOf(loved, liked, neutral), state.forYouSourceDisplayOrder(rows))

        val dependable = state.copy(sourceOrderQuality = mapOf(neutral.id to 0.8, loved.id to 0.1))
        assertEquals(listOf(neutral, loved, liked), dependable.forYouSourceDisplayOrder(rows))

        val fresh = rows.put(liked, row(liked, 4.0))
        assertEquals(listOf(liked, neutral, loved), dependable.forYouSourceDisplayOrder(fresh))

        val loading = dependable.copy(
            isLoading = true,
            configuredSourceOrder = persistentListOf(loved.id, liked.id, neutral.id),
            inFlightSourceOrder = order.map { it.id },
        )
        assertEquals(order, loading.forYouSourceDisplayOrder(fresh))
    }

    @Test
    fun `filtering by Focus uses its own matches and retry keeps healthy rows in order`() {
        val broad = StubSource(1, "en", "Broad")
        val focused = StubSource(2, "en", "Focused")
        val retried = StubSource(3, "en", "Retried")
        fun result(source: StubSource, vararg candidates: Pair<String, Double>) =
            PersonalRecommendationResult.Success(
                candidates.map { (genre, score) ->
                    val manga = Manga.create().copy(
                        source = source.id,
                        url = "/$genre",
                        ogTitle = "Work ${source.id} $genre",
                        ogAuthor = "Sample author",
                        ogGenre = listOf(genre),
                    )
                    PersonalRecommendation(manga, score, listOf(genre))
                },
            )

        val broadResults = result(broad, "Action" to 9.0, "Romance" to 1.0)
        val focusResults = result(focused, "Romance" to 3.0)
        val rows = persistentMapOf<eu.kanade.tachiyomi.source.Source, PersonalRecommendationResult>(
            broad to broadResults,
            focused to focusResults,
            retried to PersonalRecommendationResult.Error(java.io.IOException("Source unavailable")),
        )
        val state = BrowsePersonalRecommendationsScreenModel.State(
            items = rows,
            sourceOrder = persistentListOf(broad, focused, retried),
            inFlightSourceOrder = listOf(broad.id, focused.id, retried.id),
            automaticSourceOrder = true,
            isLoading = false,
        )
        val focus = RecommendationFocusPolicy.FocusCriteria(include = setOf("romance"))
        val before = ForYouDerived.build(state, focus)
        assertEquals(listOf(broad, focused, retried), before.orderedSources)
        assertEquals(listOf(focused, broad, retried), before.focusedOrder)

        val previousMatch = focusResults.result.single()
        val retryMatch = previousMatch.copy(
            manga = previousMatch.manga.copy(source = retried.id, url = "/same-work"),
            score = 50.0,
        )
        val retrying = state.copy(
            items = rows.put(retried, PersonalRecommendationResult.Success(listOf(retryMatch))),
            isLoading = true,
            activeRetrySourceIds = setOf(retried.id),
        )
        val during = ForYouDerived.build(retrying, focus)
        assertEquals(before.orderedSources, during.orderedSources)
        assertEquals(before.focusedOrder, during.focusedOrder)
        assertEquals(focusResults, during.focusedDeduped[focused])

        val after = ForYouDerived.build(retrying.settled(), focus)
        assertEquals(retried, after.orderedSources.first())
        assertEquals(retried, after.focusedOrder.first())
        assertEquals(PersonalRecommendationResult.Success(listOf(retryMatch)), after.focusedDeduped[retried])
    }

    @Test
    fun `pinned sources keep their positions and the rest sort by score`() {
        val order = listOf(1L, 2L, 3L, 4L)

        val arranged = SourceAutoArrange.arrange(
            order = order,
            movable = setOf(1L, 3L, 4L),
            quality = mapOf(1L to 0.1, 3L to 0.5, 4L to 1.0),
            reading = emptyMap(),
            preferenceBonuses = emptyMap(),
        )

        assertEquals(listOf(4L, 2L, 3L, 1L), arranged)
    }

    @Test
    fun `quality and reading weigh the same`() {
        val arranged = SourceAutoArrange.arrange(
            order = listOf(1L, 2L, 3L),
            movable = setOf(1L, 2L, 3L),
            quality = mapOf(1L to 1.0, 2L to 0.0, 3L to 0.6),
            reading = mapOf(1L to 0, 2L to 10, 3L to 6),
            preferenceBonuses = emptyMap(),
        )

        // 3 scores 0.6, 1 and 2 score 0.5 each and keep their order.
        assertEquals(listOf(3L, 1L, 2L), arranged)
    }

    @Test
    fun `a fit label counts half when nothing was measured`() {
        val quality = SourceAutoArrange.qualityScores(
            sources = setOf(1L, 2L, 3L),
            measuredQuality = mapOf(2L to 0.6, 3L to 0.6),
            fitScores = mapOf(1L to 6, 2L to 6, 3L to 0),
        )

        assertEquals(0.5, quality.getValue(1L), 0.001)
        assertEquals(0.7, quality.getValue(2L), 0.001)
        assertEquals(0.45, quality.getValue(3L), 0.001)
    }

    @Test
    fun `fewer than two movable sources change nothing`() {
        val order = listOf(5L, 6L)

        assertEquals(order, SourceAutoArrange.arrange(order, setOf(6L), mapOf(6L to 1.0), emptyMap(), emptyMap()))
    }
}

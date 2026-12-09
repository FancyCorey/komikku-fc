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
    fun `pinned sources keep their positions and the rest sort by score`() {
        val order = listOf(1L, 2L, 3L, 4L)

        val arranged = SourceAutoArrange.arrange(
            order = order,
            movable = setOf(1L, 3L, 4L),
            measuredQuality = mapOf(1L to 0.1, 3L to 0.5, 4L to 1.0),
            fitScores = emptyMap(),
            reading = emptyMap(),
        )

        assertEquals(listOf(4L, 2L, 3L, 1L), arranged)
    }

    @Test
    fun `quality and reading weigh the same`() {
        val arranged = SourceAutoArrange.arrange(
            order = listOf(1L, 2L, 3L),
            movable = setOf(1L, 2L, 3L),
            measuredQuality = mapOf(1L to 1.0, 2L to 0.0, 3L to 0.6),
            fitScores = emptyMap(),
            reading = mapOf(1L to 0, 2L to 10, 3L to 6),
        )

        // 3 scores 0.6, 1 and 2 score 0.5 each and keep their order.
        assertEquals(listOf(3L, 1L, 2L), arranged)
    }

    @Test
    fun `a fit label counts half when nothing was measured`() {
        val arranged = SourceAutoArrange.arrange(
            order = listOf(1L, 2L),
            movable = setOf(1L, 2L),
            measuredQuality = mapOf(2L to 0.3),
            fitScores = mapOf(1L to 6),
            reading = emptyMap(),
        )

        // 1: fit 6/6 at half weight = 0.5 quality; 2: measured 0.3/0.3 = 1.0 quality.
        assertEquals(listOf(2L, 1L), arranged)
    }

    @Test
    fun `fewer than two movable sources change nothing`() {
        val order = listOf(5L, 6L)

        assertEquals(order, SourceAutoArrange.arrange(order, setOf(6L), mapOf(6L to 1.0), emptyMap(), emptyMap()))
    }
}

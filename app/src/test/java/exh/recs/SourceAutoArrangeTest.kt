package exh.recs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SourceAutoArrangeTest {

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

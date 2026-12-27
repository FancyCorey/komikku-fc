package exh.recs

import eu.kanade.tachiyomi.source.Source
import io.mockk.mockk
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ForYouDrawnTogetherTest {
    private val sources = List(20) { mockk<Source>() }

    /** The feed after [answered] of the sources answered. */
    private fun feed(answered: Int) = BrowsePersonalRecommendationsScreenModel.State(
        items = sources.mapIndexed { i, source ->
            source to if (i < answered) {
                PersonalRecommendationResult.Success(listOf(mockk<PersonalRecommendation>()))
            } else {
                PersonalRecommendationResult.Loading
            }
        }.toMap().toPersistentMap(),
    )

    @Test
    fun `answers that come close together are drawn together, and the last one right away`() = runTest {
        val drawn = mutableListOf<Pair<Long, Int>>()
        flow {
            repeat(21) {
                emit(feed(it))
                delay(100)
            }
        }.drawnTogetherWhileLoading(now = { currentTime }).collect { drawn += currentTime to it.progress }

        assertEquals(listOf(0L to 0, 100L to 1), drawn.take(2), "Nothing waits until there is a row to look at")
        assertEquals(2_000L to 20, drawn.last(), "The finished feed is drawn when it arrives")
        assertTrue(drawn.size <= 7, "$drawn")
        assertTrue(drawn.drop(1).dropLast(1).zipWithNext().all { (a, b) -> b.first - a.first >= 500 }, "$drawn")
    }
}

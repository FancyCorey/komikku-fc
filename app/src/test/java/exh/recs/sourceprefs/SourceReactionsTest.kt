package exh.recs.sourceprefs

import exh.util.RecommendationSourcePreferenceUndoState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// KMK -->
class SourceReactionsTest {

    private val empty = RecommendationSourcePreferenceUndoState(emptySet(), emptySet())

    @Test
    fun `a source holds one reaction, and a new one replaces the old`() {
        val keys = listOf("a|sig|pkg|7", "i|7")
        val loved = SourceReactions.applied(empty, keys, RecommendationSourcePreference.LOVE)
        assertEquals(keys.toSet(), loved.loved)

        val disliked = SourceReactions.applied(loved, keys, RecommendationSourcePreference.DISLIKE)
        assertEquals(emptySet<String>(), disliked.loved)
        assertEquals(emptySet<String>(), disliked.liked)
        assertEquals(keys.toSet(), disliked.disliked)

        assertEquals(empty, SourceReactions.applied(disliked, keys, RecommendationSourcePreference.NEUTRAL))
    }

    @Test
    fun `other sources keep their reactions`() {
        val state = RecommendationSourcePreferenceUndoState(liked = setOf("i|1"), disliked = setOf("i|2"), loved = setOf("i|3"))
        val next = SourceReactions.applied(state, listOf("i|4"), RecommendationSourcePreference.LIKE)
        assertEquals(setOf("i|1", "i|4"), next.liked)
        assertEquals(setOf("i|2"), next.disliked)
        assertEquals(setOf("i|3"), next.loved)
    }

    @Test
    fun `the current reaction is read from whichever set holds the key`() {
        val state = RecommendationSourcePreferenceUndoState(liked = setOf("i|1"), disliked = setOf("i|2"), loved = setOf("i|3"))
        assertEquals(RecommendationSourcePreference.LIKE, SourceReactions.reactionOf(state, "i|1"))
        assertEquals(RecommendationSourcePreference.DISLIKE, SourceReactions.reactionOf(state, "i|2"))
        assertEquals(RecommendationSourcePreference.LOVE, SourceReactions.reactionOf(state, "i|3"))
        assertEquals(RecommendationSourcePreference.NEUTRAL, SourceReactions.reactionOf(state, "i|9"))
    }

    @Test
    fun `a reaction to a suggestion also covers the source once installed`() {
        assertEquals(listOf("a|sig|pkg|7", "i|7"), SourceReactions.availableKeys("sig", "pkg", 7L))
        assertEquals(listOf("a|sig|pkg"), SourceReactions.availableKeys("sig", "pkg", null))
    }
}
// KMK <--

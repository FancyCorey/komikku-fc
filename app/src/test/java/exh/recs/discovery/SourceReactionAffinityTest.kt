package exh.recs.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// KMK -->
class SourceReactionAffinityTest {

    @Test
    fun `sampled tags are read from either stored form`() {
        assertEquals(setOf("romance", "action"), SourceReactionAffinity.tags("Romance| Action |"))
        assertEquals(setOf("romance", "action"), SourceReactionAffinity.tags("[\"Romance\",\"Action\"]"))
        assertEquals(emptySet<String>(), SourceReactionAffinity.tags(null))
    }

    @Test
    fun `a catalogue like a disliked one ranks lower and one like a loved one ranks higher`() {
        val romance = setOf("romance", "drama", "school life")
        val action = setOf("action", "fantasy", "martial arts")
        assertTrue(SourceReactionAffinity.affinity(romance, loved = emptyList(), liked = emptyList(), disliked = listOf(romance)) < 0)
        assertTrue(SourceReactionAffinity.affinity(romance, loved = listOf(romance), liked = emptyList(), disliked = emptyList()) > 0)
        assertEquals(0.0, SourceReactionAffinity.affinity(romance, loved = emptyList(), liked = emptyList(), disliked = listOf(action)))
    }

    @Test
    fun `a like counts for less than a love, and unknown catalogues are left alone`() {
        val tags = setOf("romance", "drama")
        val love = SourceReactionAffinity.affinity(tags, loved = listOf(tags), liked = emptyList(), disliked = emptyList())
        val like = SourceReactionAffinity.affinity(tags, loved = emptyList(), liked = listOf(tags), disliked = emptyList())
        assertTrue(like in 0.0..love && like < love)
        assertEquals(0.0, SourceReactionAffinity.affinity(emptySet(), loved = listOf(tags), liked = emptyList(), disliked = emptyList()))
    }
}
// KMK <--

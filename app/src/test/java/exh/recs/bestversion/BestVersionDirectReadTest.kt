package exh.recs.bestversion

import eu.kanade.tachiyomi.source.model.SChapter
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BestVersionDirectReadTest {
    @Test
    fun `requires a choice for a nearest match or two editions of one chapter`() {
        val one = chapter("/24", 24f)
        val duplicate = chapter("/24-alt", 24f)
        val nearest = CandidateChapterState.Available(
            chapter("/23", 23f),
            1,
            ChapterMatchDisclosure.Nearest(originChapterNumber = 24.0, candidateChapterNumber = 23.0),
        )
        val exact = CandidateChapterState.Available(one, 2)
        assertFalse(canReadComparedChapter(nearest, listOf(nearest.chapter), "Title"))
        assertFalse(canReadComparedChapter(exact, listOf(one, duplicate), "Title"))
        assertTrue(canReadComparedChapter(exact.copy(matchDisclosure = ChapterMatchDisclosure.Manual), listOf(one, duplicate), "Title"))
        assertTrue(canReadComparedChapter(exact, listOf(one), "Title"))
    }

    @Test
    fun `one episode opens directly while two labels resolving to the same episode require a choice`() {
        val episode = chapter("/29", -1f).apply { name = "Episode 29" }
        val alternate = chapter("/29-alt", -1f).apply { name = "Episode 29" }
        val exact = CandidateChapterState.Available(episode, 2)
        assertTrue(canReadComparedChapter(exact, listOf(episode), "Title"))
        assertFalse(canReadComparedChapter(exact, listOf(episode, alternate), "Title"))
    }

    private fun chapter(address: String, number: Float) = SChapter.create().apply {
        url = address
        name = "Chapter $number"
        chapter_number = number
    }
}

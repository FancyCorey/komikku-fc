package exh.recs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.TasteWeighting
import tachiyomi.domain.taste.model.LovedTitle
import tachiyomi.domain.taste.model.TagPreference
import tachiyomi.domain.taste.model.TasteProfile

/** KMK v0.9.0: Dislikes stop punishing the tags liked titles share, a near-twin of a loved title is not ranked low, and Why this? says what lowered it. */
class PersonalRecommendationScorerLovedAndContrastTest {

    private fun rated(weight: Double, vararg tags: String) = TasteWeighting.RatedTitle(weight, 0L, tags.toSet())

    @Test
    fun `a dislike barely counts against a tag liked titles share`() {
        val titles = listOf(
            rated(2.0, "action", "fantasy", "system"),
            rated(2.0, "action", "fantasy", "regression"),
            rated(1.0, "action", "fantasy", "murim"),
            rated(-2.0, "action", "fantasy", "harem"),
            rated(-2.0, "action", "harem", "ecchi"),
        )
        val withContrast = TasteWeighting.learnedWeights(titles, 0L)
        val without = TasteWeighting.learnedWeights(titles, 0L, TasteWeighting.Options(contrast = false))
        // action is on every liked and every disliked title: its Dislike part keeps only the floor
        assertTrue(withContrast.getValue("action") > without.getValue("action"))
        // harem is only on disliked titles: it stays fully negative
        assertEquals(without.getValue("harem"), withContrast.getValue("harem"), 1e-9)
        assertTrue(withContrast.getValue("harem") < 0.0)
    }

    @Test
    fun `contrast factor keeps the part that sets disliked titles apart`() {
        assertEquals(TasteWeighting.CONTRAST_FLOOR, TasteWeighting.contrastFactor(6, 10, 8, 10), 1e-9)
        assertEquals((0.7 - 0.05) / 0.7, TasteWeighting.contrastFactor(7, 10, 1, 20), 1e-9)
        assertEquals(1.0, TasteWeighting.contrastFactor(3, 5, 0, 0), 1e-9)
    }

    private val lovedProfile = TasteProfile(
        learnedTagWeights = mapOf("action" to 2.0, "martial arts" to -6.0, "murim" to 1.0),
        explicitTagPreferences = emptyMap(),
        sourceAffinity = emptyMap(),
        blockedGroups = emptySet(),
        lovedTitles = listOf(LovedTitle("Nano Machine", setOf("action", "martial arts", "murim", "school", "revenge"))),
    )

    private fun manga(title: String, vararg tags: String) = Manga.create().copy(ogTitle = title, ogGenre = tags.toList())

    @Test
    fun `a near twin of a loved title is never ranked below neutral and says why`() {
        val twin = PersonalRecommendationScorer.score(
            manga("Murim Academy", "action", "martial arts", "murim", "school", "revenge"),
            lovedProfile,
            emptyMap(),
        )
        assertEquals("Nano Machine", twin.closeToLoved)
        assertTrue(twin.score > 0.0, "score=${twin.score}")
        assertEquals(listOf("martial arts"), twin.loweredBy)
        assertTrue("murim" in twin.matchedGroups)
    }

    @Test
    fun `a loosely related manga or the loved title itself gets no boost`() {
        val loose = PersonalRecommendationScorer.score(manga("Other", "action", "murim", "romance", "comedy"), lovedProfile, emptyMap())
        assertNull(loose.closeToLoved)
        val itself = PersonalRecommendationScorer.score(
            manga(" nano machine ", "action", "martial arts", "murim", "school", "revenge"),
            lovedProfile,
            emptyMap(),
        )
        assertNull(itself.closeToLoved)
    }

    @Test
    fun `an avoided tag turns the boost off`() {
        val profile = lovedProfile.copy(explicitTagPreferences = mapOf("school" to TagPreference.DISLIKE.value))
        val twin = PersonalRecommendationScorer.score(
            manga("Murim Academy", "action", "martial arts", "murim", "school", "revenge"),
            profile,
            emptyMap(),
        )
        assertNull(twin.closeToLoved)
        assertTrue("school" in twin.loweredBy)
    }
}

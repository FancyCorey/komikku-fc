package exh.recs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.TasteWeighting
import tachiyomi.domain.taste.model.CrossSourceRecordKey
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
    fun `matched groups come from the closest Loved entry when titles collide`() {
        val closest = LovedTitle("Shared name", setOf("action", "school", "revenge", "murim"))
        val other = LovedTitle("Shared name", setOf("action", "school", "revenge", "romance"))
        val candidate = manga("Different name", "action", "school", "revenge", "murim")
        for (entries in listOf(listOf(other, closest), listOf(closest, other))) {
            val profile = TasteProfile.EMPTY.copy(lovedTitles = entries)
            val result = PersonalRecommendationScorer.score(candidate, profile, emptyMap())

            assertEquals("Shared name", result.closeToLoved)
            assertEquals(closest.groups, result.matchedGroups.toSet())
            assertEquals(PersonalRecommendationScorer.CLOSE_TO_LOVED_BOOST, result.score, 1e-9)
        }
    }

    @Test
    fun `exact record identity excludes self after renaming and admits a different same-name record`() {
        val entry = LovedTitle("Loved title", setOf("action", "school", "revenge"), CrossSourceRecordKey(1L, "/shared"))
        val profile = TasteProfile.EMPTY.copy(lovedTitles = listOf(entry))
        val sameRecord = manga("Renamed title", "action", "school", "revenge").copy(source = 1L, url = "/shared")
        val otherSource = sameRecord.copy(ogTitle = entry.title, source = 2L)
        val otherUrl = sameRecord.copy(ogTitle = entry.title, url = "/other")

        assertNull(PersonalRecommendationScorer.score(sameRecord, profile, emptyMap()).closeToLoved)
        assertEquals(entry.title, PersonalRecommendationScorer.score(otherSource, profile, emptyMap()).closeToLoved)
        assertEquals(entry.title, PersonalRecommendationScorer.score(otherUrl, profile, emptyMap()).closeToLoved)
        assertNull(PersonalRecommendationScorer.score(sameRecord.copy(ogTitle = entry.title, url = ""), profile, emptyMap()).closeToLoved)
    }

    @Test
    fun `manga ID excludes self when a source URL is unavailable`() {
        val entry = LovedTitle("Loved title", setOf("action", "school", "revenge"), mangaId = 12L)
        val profile = TasteProfile.EMPTY.copy(lovedTitles = listOf(entry))
        val sameManga = manga("Renamed title", "action", "school", "revenge").copy(id = 12L)
        val differentManga = sameManga.copy(ogTitle = entry.title, id = 13L)

        assertNull(PersonalRecommendationScorer.score(sameManga, profile, emptyMap()).closeToLoved)
        assertEquals(entry.title, PersonalRecommendationScorer.score(differentManga, profile, emptyMap()).closeToLoved)
    }

    @Test
    fun `blank tags cannot supply the third tag needed for a Loved match`() {
        val profile = TasteProfile.EMPTY.copy(
            learnedTagWeights = mapOf("" to 9.0),
            lovedTitles = listOf(LovedTitle("Loved title", setOf("action", "school", "revenge"))),
        )
        val result = PersonalRecommendationScorer.score(manga("Candidate", "action", "school", "!!!"), profile, emptyMap())

        assertNull(result.closeToLoved)
        assertTrue(result.matchedGroups.isEmpty())
        assertEquals(0.0, result.score, 1e-9)
    }

    @Test
    fun `only conservative aliases extend hard blocks and saved aliases win`() {
        val profile = TasteProfile.EMPTY.copy(blockedGroups = setOf("sci fi", "martial arts", "boys love", "regression"))
        val scienceFiction = manga("Candidate", "Science Fiction")

        assertTrue(PersonalRecommendationScorer.score(scienceFiction, profile, emptyMap()).blocked)
        val savedAlias = PersonalRecommendationScorer.score(
            scienceFiction,
            profile,
            mapOf("science fiction" to "space fiction"),
        )
        val relatedTags = PersonalRecommendationScorer.score(
            manga("Candidate", "Wuxia", "Shounen Ai", "Returner"),
            profile,
            emptyMap(),
        )
        assertFalse(savedAlias.blocked)
        assertFalse(relatedTags.blocked)
    }

    @Test
    fun `an avoided alias vetoes recent reading and the Loved boost`() {
        val profile = TasteProfile.EMPTY.copy(
            explicitTagPreferences = mapOf("sci fi" to TagPreference.DISLIKE.value),
            recentTagWeights = mapOf("sci fi" to 5.0),
            lovedTitles = listOf(LovedTitle("Loved title", setOf("action", "school", "sci fi"))),
        )
        val result = PersonalRecommendationScorer.score(
            manga("Candidate", "action", "school", "Sci-Fi", "Science Fiction"),
            profile,
            emptyMap(),
        )

        assertNull(result.closeToLoved)
        assertTrue(result.matchedGroups.isEmpty())
        assertEquals(listOf("sci fi"), result.loweredBy)
        assertEquals(-2.0, result.score, 1e-9)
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

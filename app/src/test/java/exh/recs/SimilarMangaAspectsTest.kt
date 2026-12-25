package exh.recs

import exh.recs.group.GroupRecommendationSeed
import exh.recs.group.GroupRecommendationSeedBuilder
import exh.recs.sources.RecommendationPagingSource
import io.mockk.mockk
import kotlinx.collections.immutable.persistentMapOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class SimilarMangaAspectsTest {

    private fun manga(title: String, vararg genres: String) =
        Manga.create().copy(ogTitle = title, ogGenre = genres.toList())

    @Test
    fun targetedResultsDoNotMakeMartialArtsLessRelevantThanAction() {
        val seed = manga("Red", "Action", "Martial Arts")
        val related = List(8) { manga("Sky $it", "Martial Arts") }
        val generic = List(2) { manga("Red", "Action") }
        val ranked = RecommendationScorer.Profile(seed, null, emptyMap()).rank(generic + related)
        assertEquals(related.toSet(), ranked.take(8).toSet())
    }

    @Test
    fun presentationAndFormatNeverOutrankTheStory() {
        val metadata = arrayOf(
            "Web Comic", "Adaptation", "Long Strip", "Full Color", "Award Winning",
            "Official Colored", "Fan Colored", "4-koma", "Oneshot", "Anthology", "Doujinshi", "User Created",
        )
        val seed = manga("Red", "Action", "Martial Arts", *metadata)
        val profile = RecommendationScorer.Profile(seed, null, emptyMap())
        val format = manga("Red", "Romance", "Web Comic", "Adaptation")
        val related = manga("Sky", "Martial Arts", "Action")
        assertEquals(related, profile.rank(listOf(format, related)).first())
        assertEquals(listOf("Martial Arts", "Action"), RecommendationScorer.searchOrder(seed.genre.orEmpty()))
        assertEquals(setOf("Action", "Martial Arts"), profile.labels.values.toSet())
    }

    @Test
    fun compoundThemeBeatsSimilarTitleAndBroadGenre() {
        val seed = manga("Red", "Action", "Martial Arts")
        val broad = manga("Red", "Action")
        val theme = manga("Sky", "Martial-Arts")
        assertTrue(RecommendationScorer.score(seed, seed) > RecommendationScorer.score(seed, broad))
        assertTrue(RecommendationScorer.score(seed, theme) > RecommendationScorer.score(seed, broad))
        assertEquals(listOf("Martial Arts", "Action"), RecommendationScorer.searchOrder(seed.genre.orEmpty()))
    }

    @Test
    fun rarityWorksForSingleWordsAndTiesKeepProviderOrder() {
        val seed = manga("Red", "Action", "Archery")
        val profile = RecommendationScorer.Profile(seed, null, emptyMap())
        val broad = manga("Red", "Action")
        val rare = manga("Sky", "Archery")
        val other = manga("Sky", "Action")
        assertEquals(listOf(rare, broad, other), profile.rank(listOf(broad, other, rare)))
        assertTrue(profile.rank(emptyList()).isEmpty())
        val tied = other.copy(url = "/other")
        assertEquals(listOf(other, tied), profile.rank(listOf(other, tied)))
        assertEquals(listOf(tied, other), profile.rank(listOf(tied, other)))
    }

    @Test
    fun mixedRowPrefersSharedEvidenceButUntaggedRowsUseTitles() {
        val seed = manga("Red", "Action")
        val profile = RecommendationScorer.Profile(seed, null, emptyMap())
        val exact = manga("Red")
        val unrelated = manga("Sky")
        val match = manga("Sky", "Action")
        assertEquals(listOf(exact, unrelated), profile.rank(listOf(unrelated, exact)))
        assertEquals(listOf(match, exact, unrelated), profile.rank(listOf(exact, unrelated, match)))
        assertEquals(0.05, profile.scores(listOf(exact, match)).first().second, 0.0001)
    }

    @Test
    fun linkedEditionAddsDistinctiveAspectWithoutDoubleCountingSpellings() {
        val primary = manga("Red", "Action")
        val linked = manga("Rouge", "Action", "Martial-Arts", "martial arts")
        val (tags, count) = GroupRecommendationSeedBuilder.rankedGroupTags(listOf(primary, linked))
        assertEquals(1, tags.single { it.name == "martial arts" }.memberCount)
        val seed = GroupRecommendationSeed(
            primaryTitle = primary.title,
            titles = listOf(primary.title, linked.title),
            tags = tags.map { it.name },
            seedTags = tags,
            sourceIds = emptySet(),
            memberKeys = emptySet(),
            groupId = null,
            metadataMemberCount = count,
        )
        val profile = RecommendationScorer.Profile(primary, seed, mapOf("kung fu" to "martial arts"))
        val theme = manga("Sky", "Kung Fu")
        val broad = manga("Red", "Action")
        val noise = manga("XYZ", "Comedy")
        val untagged = manga("Red")
        assertEquals(listOf(theme, broad, untagged), profile.rank(listOf(untagged, broad, noise, theme)))
    }

    @Test
    fun filterUsesEligibleRowsAndClearCannotRestoreRemovedTitles() {
        val source = mockk<RecommendationPagingSource>()
        val theme = manga("Sky", "Kung Fu")
        val broad = manga("Red", "Action")
        fun rows(vararg titles: Manga) = persistentMapOf<RecommendationPagingSource, RecommendationItemResult>(
            source to RecommendationItemResult.Success(titles.toList()),
        )
        val profile = RecommendationScorer.Profile(
            manga("Seed", "Martial Arts", "School"),
            null,
            mapOf("kung fu" to "martial arts"),
        )
        val state = RecommendsScreenModel.State(
            items = rows(theme, broad),
            loadFinished = true,
            aspectLabels = profile.labels,
            aspectIndex = profile.aspectIndex(sequenceOf(theme, broad)),
        )
        assertEquals(setOf("martial arts"), state.availableAspects.keys)
        val filtered = state.copy(selectedAspect = "martial arts")
        assertEquals(rows(theme), filtered.filteredItems)
        assertEquals(rows(theme, broad), filtered.items)
        val removed = filtered.copy(items = rows(broad))
        assertTrue(removed.hasNoResults)
        assertTrue("martial arts" in removed.availableAspects)
        assertEquals(rows(broad), removed.copy(selectedAspect = null).filteredItems)
        val failedSource = mockk<RecommendationPagingSource>()
        val failure = RecommendationItemResult.Error(IllegalStateException())
        val partial = filtered.copy(items = filtered.items.put(failedSource, failure))
        assertEquals(rows(theme).put(failedSource, failure), partial.filteredItems)
        val onlyError = partial.copy(items = rows(broad).put(failedSource, failure))
        assertFalse(onlyError.hasNoResults)
        assertEquals(listOf(failure), onlyError.filteredItems.values.toList())
        assertEquals(onlyError.items, onlyError.copy(selectedAspect = null).filteredItems)
        assertFalse(RecommendsScreenModel.State().hasNoResults)
        assertTrue(RecommendsScreenModel.State(loadFinished = true).hasNoResults)
    }
}

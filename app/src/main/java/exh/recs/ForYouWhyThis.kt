package exh.recs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetTagAliases
import tachiyomi.domain.taste.interactor.GetTasteProfile
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK v0.9.0 -->
/** "Why this?": scores one For You manga against the current taste so the dialog can say what raised and lowered it. */
internal class ForYouWhyThis(
    private val getTasteProfile: GetTasteProfile = Injekt.get(),
    private val getTagAliases: GetTagAliases = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getRecentReadingTagWeights: GetRecentReadingTagWeights? = runCatching { Injekt.get<GetRecentReadingTagWeights>() }.getOrNull(),
) {
    suspend fun explain(manga: Manga): PersonalRecommendationScorer.ScoredCandidate = withContext(Dispatchers.IO) {
        val withTags = if (manga.genre.isNullOrEmpty() && manga.id > 0) getManga.await(manga.id) ?: manga else manga
        val baseProfile = getTasteProfile.await()
        val aliasMap = getTagAliases.awaitAll().associate { it.normalizedAlias to it.groupKey }
        val profile = getRecentReadingTagWeights?.let { baseProfile.copy(recentTagWeights = it.await(baseProfile, aliasMap)) }
            ?: baseProfile
        PersonalRecommendationScorer.score(withTags, profile, aliasMap)
    }
}
// KMK <--

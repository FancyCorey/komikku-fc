package tachiyomi.domain.taste.interactor

import tachiyomi.domain.taste.repository.RecommendationExposureRepository

/** User-facing "clear exposure history" action -- clears ordering history only, never ratings/library/taste. */
class ClearRecommendationExposure(
    private val repository: RecommendationExposureRepository,
) {
    suspend fun await() {
        repository.deleteAll()
    }

    // KMK v0.9.0: Repeat history clears one manga, and Undo puts cleared rows back
    suspend fun awaitOne(sourceId: Long, url: String) {
        repository.deleteBySourceUrl(sourceId, url)
    }

    suspend fun restore(rows: List<tachiyomi.domain.taste.model.RecommendationExposure>) {
        repository.restore(rows)
    }
}
// KMK <--

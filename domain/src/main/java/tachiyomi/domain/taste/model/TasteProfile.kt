package tachiyomi.domain.taste.model

// KMK -->
/**
 * Computed profile representing a user's content preferences.
 *
 * [learnedTagWeights] — per-group-key weight derived from manga ratings and their genres.
 *   Positive values indicate liked content, negative disliked.
 * [explicitTagPreferences] — per-group-key preference from direct tag taste rows (-1 dislike, +1 prefer).
 * [sourceAffinity] — weak per-source signal derived from rating distribution.
 * [blockedGroups] — group keys that must cause hard rejection before scoring.
 * [recentTagWeights] — v0.8.24: per-group-key positive weight derived from what the person actually read in the recent
 *   window (chapters read, share of the manga read, recency). Never negative; it is empty when the feature is off,
 *   and it never contains a group with an explicit Dislike or Block.
 */
data class TasteProfile(
    val learnedTagWeights: Map<String, Double>,
    val explicitTagPreferences: Map<String, Int>,
    val sourceAffinity: Map<Long, Double>,
    val blockedGroups: Set<String>,
    val recentTagWeights: Map<String, Double> = emptyMap(),
    // KMK v0.8.25: what the user did with each source's titles (Love/Like/Dislike/Not interested)
    val sourceReactions: Map<Long, SourceReactions> = emptyMap(),
    // KMK v0.9.0: the titles rated Love with their tag groups, so a manga very close to one of them is not ranked down
    val lovedTitles: List<LovedTitle> = emptyList(),
) {
    fun isEmpty(): Boolean =
        learnedTagWeights.isEmpty() && explicitTagPreferences.isEmpty() && blockedGroups.isEmpty() &&
            recentTagWeights.isEmpty()

    companion object {
        val EMPTY = TasteProfile(
            learnedTagWeights = emptyMap(),
            explicitTagPreferences = emptyMap(),
            sourceAffinity = emptyMap(),
            blockedGroups = emptySet(),
        )
    }
}
/** KMK v0.9.0: a title rated Love, its tag groups, and any exact record identity. */
data class LovedTitle(
    val title: String,
    val groups: Set<String>,
    val recordKey: CrossSourceRecordKey? = null,
    val mangaId: Long? = null,
)
// KMK <--

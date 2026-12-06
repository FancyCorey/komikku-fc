package exh.recs

// KMK -->
import tachiyomi.domain.manga.model.Manga
import java.text.Normalizer
import java.util.Locale

/**
 * Accumulates [PersonalRecommendation] results from multiple sources and ranks them for
 * the synthetic "Top Picks" For You row.
 *
 * Primary key: (manga.source, manga.url) — same stable identity used by the taste system.
 *
 * Conservative work-key merging: two candidates from different sources may be treated as the
 * same work if and only if their normalized title matches exactly AND at least one of normalized
 * author or normalized artist also matches exactly and is non-blank. Title-only matches are never
 * merged. When metadata is incomplete or ambiguous, entries stay separate.
 *
 * Ranking signal:
 *   combinedScore = bestScore
 *       + (occurrenceCount - 1) * OCCURRENCE_BONUS
 *       + boostedBonus
 * where bestScore comes from [PersonalRecommendationScorer] and is the primary driver.
 * OCCURRENCE_BONUS and boostedBonus are secondary signals that should not overpower a much
 * stronger personal preference score.
 *
 * This class is not thread-safe; callers must synchronize externally.
 */
internal class CombinedPicksAccumulator(
    private val canMergeWorks: (Manga, Manga) -> Boolean = { _, _ -> true },
) {

    private data class Bucket(
        var representative: PersonalRecommendation,
        var occurrenceCount: Int,
        val sourceIds: MutableSet<Long>,
        val members: MutableSet<Manga>,
    )

    data class Placement(
        val recommendation: PersonalRecommendation,
        val occurrenceBonus: Double,
        val boostedSourceBonus: Double,
    ) {
        val rankingScore: Double get() = recommendation.score + occurrenceBonus + boostedSourceBonus
    }

    private val buckets = LinkedHashMap<Pair<Long, String>, Bucket>()
    private val identityToPrimaryKey = HashMap<Pair<Long, String>, Pair<Long, String>>()

    /**
     * Maps a conservative work-key (exact title + exact author or exact title + exact artist)
     * to the primary bucket key first associated with it. Enables cross-source dedup of
     * confirmed duplicates with shared author OR shared artist.
     */
    private val workKeyToPrimaryKey = HashMap<String, Pair<Long, String>>()

    fun add(
        recommendations: List<PersonalRecommendation>,
        sourceId: Long,
    ) {
        for (rec in recommendations) {
            if (!isEligible(rec)) continue
            val rawKey = rec.manga.source to rec.manga.url
            val workKeys = conservativeWorkKeys(rec.manga)
            val matchingKey = workKeys.mapNotNull(workKeyToPrimaryKey::get).distinct().singleOrNull()
            val effectiveKey = identityToPrimaryKey[rawKey]
                ?: matchingKey?.takeIf { key -> buckets.getValue(key).members.all { canMergeWorks(it, rec.manga) } }
                ?: rawKey

            identityToPrimaryKey[rawKey] = effectiveKey
            val existing = buckets[effectiveKey]
            if (existing == null) {
                buckets[effectiveKey] = Bucket(
                    representative = rec,
                    occurrenceCount = 1,
                    sourceIds = mutableSetOf(sourceId),
                    members = mutableSetOf(rec.manga),
                )
                // Only the initial edition contributes work keys. A merged edition cannot bridge
                // to another work through an unrelated contributor.
                workKeys.forEach { workKeyToPrimaryKey.putIfAbsent(it, effectiveKey) }
            } else {
                val current = existing.representative
                if (rec.score > current.score ||
                    (rec.score == current.score && isBetterRepresentative(rec.manga, current.manga))
                ) {
                    existing.representative = rec
                }
                existing.occurrenceCount++
                existing.sourceIds.add(sourceId)
                existing.members.add(rec.manga)
            }
        }
    }

    /**
     * Returns up to [cap] recommendations ranked by combined score.
     * [boostedSourceIds] provides a bonus to candidates that appeared in boosted sources.
     */
    fun rank(boostedSourceIds: Set<Long>, cap: Int): List<PersonalRecommendation> =
        rankWithPlacement(boostedSourceIds, cap).map { it.recommendation }

    fun rankWithPlacement(
        boostedSourceIds: Set<Long>,
        cap: Int,
        // KMK: sources the reader liked earn half the boosted bonus
        likedSourceIds: Set<Long> = emptySet(),
    ): List<Placement> {
        return buckets.values
            .map { bucket ->
                Placement(
                    recommendation = bucket.representative,
                    occurrenceBonus = (bucket.occurrenceCount - 1) * OCCURRENCE_BONUS,
                    boostedSourceBonus = when {
                        bucket.sourceIds.any { it in boostedSourceIds } -> BOOSTED_BONUS
                        bucket.sourceIds.any { it in likedSourceIds } -> BOOSTED_BONUS / 2 // KMK
                        else -> 0.0
                    },
                )
            }
            .sortedWith(
                compareByDescending<Placement> { it.rankingScore }
                    .thenByDescending { it.occurrenceBonus }
                    .thenByDescending { it.recommendation.matchedGroups.size }
                    .thenByDescending { it.recommendation.score }
                    .thenBy { it.recommendation.manga.id },
            )
            .take(cap.coerceAtLeast(0))
    }

    fun clear() {
        buckets.clear()
        identityToPrimaryKey.clear()
        workKeyToPrimaryKey.clear()
    }

    fun isEmpty(): Boolean = buckets.isEmpty()

    companion object {
        /** Top Picks requires positive net taste fit even when a source row can show exploration. */
        fun isEligible(rec: PersonalRecommendation): Boolean =
            !rec.looser && rec.score > 0.0 && rec.score.isFinite() && rec.matchedGroups.isNotEmpty()

        /** Score bonus added per additional source occurrence beyond the first. */
        const val OCCURRENCE_BONUS = 0.3

        /** Score bonus added when at least one contributing source is in the boosted set. */
        const val BOOSTED_BONUS = 0.2

        /**
         * Returns a set of conservative work-keys for [manga] for cross-source duplicate
         * detection. Each key represents an exact (title, contributor) pair. Returns an empty
         * set when metadata is too weak to safely identify duplicates.
         *
         * Two candidates merge if they share at least one key:
         * - exact normalized title + exact normalized author (when author is non-blank), OR
         * - exact normalized title + exact normalized artist (when artist is non-blank).
         *
         * Title-only matches never produce a key.
         */
        internal fun conservativeWorkKeys(manga: Manga): Set<String> {
            val title = normalizeForDedup(manga.title) ?: return emptySet()
            val author = manga.author?.let(::normalizeForDedup)
            val artist = manga.artist?.let(::normalizeForDedup)
            return buildSet {
                // Length-prefix the title so punctuation within metadata cannot collide with a delimiter.
                if (author != null) add("title:${title.length}:$title|author:$author")
                if (artist != null) add("title:${title.length}:$title|artist:$artist")
            }
        }

        /**
         * Returns true if [candidate] is a better display representative than [current]
         * when scores are equal. Prefers richer metadata.
         */
        private fun isBetterRepresentative(candidate: Manga, current: Manga): Boolean {
            val candGenres = candidate.genre?.size ?: 0
            val currGenres = current.genre?.size ?: 0
            if (candGenres != currGenres) return candGenres > currGenres
            val candHasAuthor = !candidate.author.isNullOrBlank()
            val currHasAuthor = !current.author.isNullOrBlank()
            if (candHasAuthor != currHasAuthor) return candHasAuthor
            return candidate.id < current.id
        }

        // Android's ICU regex rejects the inline Unicode-classes flag. \p{Z} adds the Unicode spaces that \s misses on the JVM.
        private val whitespace = Regex("[\\s\\p{Z}]+")

        private fun normalizeForDedup(value: String): String? =
            Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFC)
                .replace(whitespace, " ")
                .trim()
                .takeIf { normalized -> normalized.codePoints().anyMatch { Character.isLetterOrDigit(it) } }
    }
}
// KMK <--

package exh.recs

import com.aallam.similarity.NormalizedLevenshtein
import exh.recs.group.GroupRecommendationSeed
import exh.recs.group.GroupSeedRecommendationScorer
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.resolveRecommendationTagGroup
import tachiyomi.domain.taste.model.normalizeTag
import java.util.Locale
import kotlin.math.ln

/** Similarity is local to one seed and its eligible results. No personal taste weights. */
internal object RecommendationScorer {

    private val levenshtein = NormalizedLevenshtein()

    // A provider searched for a theme will return many matches for it. Rarity within that
    // response is only a tie-breaker, never evidence that the theme has stopped mattering.
    private val broadGenres = setOf("action", "adventure", "fantasy", "romance", "comedy", "drama")

    // Keep publication metadata available to explicit Focus filters, but out of similarity.
    private val publicationTags = setOf(
        "Web Comic", "Adaptation", "Award Winning", "Official Colored", "Fan Colored",
        "Official Coloured", "Fan Coloured", "4-koma", "4koma", "Oneshot", "One Shot", "Anthology", "Doujinshi", "User Created",
    ).map { it.normalizeTag() }.toSet()

    private fun isStoryTag(tag: String) = when (classifyFocusDimension(tag)) {
        FocusDimension.FORMAT, FocusDimension.PRESENTATION_ACCESS -> false
        else -> tag.normalizeTag() !in publicationTags
    }

    private fun specificity(tag: String): Double = when (classifyFocusDimension(tag)) {
        FocusDimension.DEMOGRAPHIC -> 0.25
        FocusDimension.GENRE -> if (tag.normalizeTag() in broadGenres) 0.5 else 1.5
        else -> 0.0
    }

    fun searchOrder(tags: List<String>) = tags.filter(::isStoryTag).sortedByDescending(::specificity)

    fun score(source: Manga, candidate: Manga): Double =
        Profile(source, null, emptyMap()).scores(listOf(candidate)).single().second

    class Profile(
        source: Manga,
        group: GroupRecommendationSeed?,
        private val aliases: Map<String, String>,
    ) {
        private fun key(tag: String) = resolveRecommendationTagGroup(tag, aliases)?.takeIf(::isStoryTag)

        private val seedTitle = source.title.normalizedTitle()
        private val agreement = group?.let { GroupSeedRecommendationScorer.weights(it, aliases) }.orEmpty()

        val labels = buildMap<String, String> {
            for (tag in source.genre.orEmpty() + group?.tags.orEmpty()) {
                val aspect = key(tag) ?: continue
                if (aspect !in this) put(aspect, tag.trim())
            }
        }

        private fun aspects(manga: Manga) = manga.genre.orEmpty().mapNotNullTo(mutableSetOf(), ::key)

        // Build once after every provider has settled, including rows restored from the preview cache.
        fun aspectIndex(mangas: Sequence<Manga>): Map<String, String> = buildMap {
            if (labels.isEmpty()) return@buildMap
            for (manga in mangas) {
                for (genre in manga.genre.orEmpty()) {
                    if (genre in this) continue
                    val aspect = key(genre) ?: continue
                    if (aspect in labels) put(genre, aspect)
                }
            }
        }

        fun rank(candidates: List<Manga>): List<Manga> = scores(candidates)
            .sortedByDescending { it.second }
            .map { it.first }

        internal fun scores(candidates: List<Manga>): List<Pair<Manga, Double>> {
            val rows = candidates.map { it to aspects(it) }
            val tagged = rows.count { it.second.isNotEmpty() }
            val counts = rows.asSequence().flatMap { it.second.asSequence() }.groupingBy { it }.eachCount()
            val weights = labels.mapValues { (aspect, _) ->
                val rarity = counts[aspect]?.let { ln((tagged + 1.0) / (it + 1.0)) } ?: 0.0
                specificity(aspect) * (1.0 + 0.25 * rarity.coerceAtMost(1.0))
            }
            val total = weights.values.sum()
            val peak = weights.values.maxOrNull() ?: 0.0
            val seeded = agreement.isNotEmpty()
            return rows.mapNotNull { (candidate, tags) ->
                val title = titleSimilarity(seedTitle, candidate.title.normalizedTitle())
                val shared = tags.intersect(labels.keys)
                // Preserve the former group noise floor without penalizing a real theme match.
                // The legacy 60% title factor applies only to the group admission check.
                val titleOnly = labels.isEmpty() || tags.isEmpty()
                val evidence = if (titleOnly) title else 0.6 * title
                if (seeded && shared.isEmpty() && evidence <= 0.1) return@mapNotNull null

                // Title-only fallback applies to the whole row. In mixed rows even an exact
                // untagged title gets only the title component, behind a shared aspect.
                val score = when {
                    labels.isEmpty() || tagged == 0 -> title
                    shared.isEmpty() -> 0.05 * title
                    else -> {
                        val coverage = shared.sumOf { weights.getValue(it) } / total
                        val strongest = shared.maxOf { weights.getValue(it) } / peak
                        val similarity = 0.6 * strongest + 0.4 * coverage
                        val support = if (seeded) {
                            shared.sumOf { agreement[it] ?: 0.0 }.coerceAtMost(1.0)
                        } else {
                            similarity
                        }
                        // Reserve the bottom 5% for candidates without any shared evidence.
                        0.05 + 0.95 * (0.9 * similarity + 0.05 * title + 0.05 * support)
                    }
                }
                candidate to score
            }
        }
    }

    private fun titleSimilarity(a: String, b: String): Double = when {
        a.isBlank() && b.isBlank() -> 1.0
        a.isBlank() || b.isBlank() -> 0.0
        else -> levenshtein.similarity(a, b)
    }

    private fun String.normalizedTitle(): String {
        return lowercase(Locale.ROOT)
            .replace(bracketsRegex, " ")
            .replace(nonWordRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    private val bracketsRegex = Regex("""[\[(<{].*?[]\)>}]""")
    private val nonWordRegex = Regex("[^\\p{L}\\p{N}]+")
    private val multiSpaceRegex = Regex(" +")
}

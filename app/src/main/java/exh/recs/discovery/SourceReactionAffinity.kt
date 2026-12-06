package exh.recs.discovery

import java.util.Locale

// KMK -->

/**
 * How much a suggested source's catalogue resembles the sources the reader loved, liked, or disliked, from the tags
 * Find new sources sampled. Loved and liked look-alikes rank higher and disliked look-alikes lower; the reader's genre
 * and tag taste is never changed by a source reaction.
 */
internal object SourceReactionAffinity {
    private const val LOVED_WEIGHT = 1.0
    private const val LIKED_WEIGHT = 0.5
    private const val DISLIKED_WEIGHT = 1.0

    /** Sampled tags are stored either as a JSON array or as one `|`-separated line. */
    fun tags(raw: String?): Set<String> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return emptySet()
        val parts = if (text.startsWith("[")) {
            Regex("\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(text).map { it.groupValues[1] }.toList()
        } else {
            text.split('|')
        }
        return parts.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()
    }

    /** Share of the two tag sets they have in common (0 to 1); 0 when either is unknown. */
    fun similarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val union = (a union b).size
        return (a intersect b).size.toDouble() / union
    }

    /** From -1 (looks like a disliked source) to 1 (looks like a loved source). */
    fun affinity(
        candidate: Set<String>,
        loved: List<Set<String>>,
        liked: List<Set<String>>,
        disliked: List<Set<String>>,
    ): Double {
        if (candidate.isEmpty()) return 0.0
        fun closest(group: List<Set<String>>) = group.maxOfOrNull { similarity(candidate, it) } ?: 0.0
        val value = LOVED_WEIGHT * closest(loved) + LIKED_WEIGHT * closest(liked) - DISLIKED_WEIGHT * closest(disliked)
        return value.coerceIn(-1.0, 1.0)
    }
}

// KMK <--

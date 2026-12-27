package exh.recs.matching

import tachiyomi.domain.manga.model.Manga

/** The different names a grouped manga goes by. Sources often list the same manga under another title. */
object SameMangaNames {
    /** Members of [group] with a name that differs from [origin]'s and from each other's, at most [MAX_OTHER_NAMES]. */
    fun otherNames(origin: Manga, group: List<Manga>): List<Manga> {
        val named = mutableListOf(origin)
        for (manga in group) {
            if (named.size > MAX_OTHER_NAMES) break
            if (manga.title.isBlank() || named.any { SameMangaCandidateEvidenceAttacher.hasExactTitle(it, listOf(manga)) }) continue
            named += manga
        }
        return named.drop(1)
    }

    private const val MAX_OTHER_NAMES = 2
}

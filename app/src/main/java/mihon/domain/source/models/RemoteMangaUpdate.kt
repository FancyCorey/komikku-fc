package mihon.domain.source.models

import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga

data class RemoteMangaUpdate(
    val manga: Manga,
    val newChapters: List<Chapter>,
    private val repeatCopies: Set<Long> = emptySet(),
) {
    // KMK: changing the visible translation should not send another alert or affect auto-download.
    val chaptersToNotify: List<Chapter>
        get() = if (repeatCopies.isEmpty()) newChapters else newChapters.filterNot { it.id in repeatCopies }
}

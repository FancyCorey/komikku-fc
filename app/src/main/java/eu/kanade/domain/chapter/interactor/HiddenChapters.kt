package eu.kanade.domain.chapter.interactor

import kotlinx.coroutines.flow.Flow
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.chapter.ChapterMapper
import tachiyomi.data.manga.MangaMapper
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.service.copiesFromOtherGroups
import tachiyomi.domain.manga.model.Manga

/**
 * KMK: chapters left out of the chapter list, the unread number, reading on and downloads. Either the user hid them,
 * or the manga shows each chapter once and they are another group's copy. Nothing is deleted.
 */
class HiddenChapters(
    private val handler: DatabaseHandler,
) {
    /** What the user hid in this manga, or in the manga merged into it. */
    fun subscribe(mangaId: Long): Flow<List<Chapter>> = handler.subscribeToList {
        hidden_chaptersQueries.getHiddenByUser(mangaId, ChapterMapper::mapChapter)
    }

    suspend fun hide(chapters: List<Chapter>) {
        handler.await(inTransaction = true) {
            chapters.forEach { hidden_chaptersQueries.hide(it.id, byUser = true) }
        }
        // Another group's copy can take the place of a hidden one
        chapters.map { it.mangaId }.distinct().forEach { refreshCopies(it) }
    }

    suspend fun show(chapters: List<Chapter>) {
        remove(chapters.map { it.id })
        chapters.map { it.mangaId }.distinct().forEach { refreshCopies(it) }
    }

    suspend fun getUrls(mangaId: Long): List<String> = handler.awaitList {
        hidden_chaptersQueries.getUrlsHiddenByUser(mangaId)
    }

    /** Keep manual hides for one-to-one replacements with no retained same-group parts. */
    suspend fun carryOver(
        hiddenUrls: Set<String>,
        removed: List<Chapter>,
        replacements: List<Chapter>,
        retained: List<Chapter>,
    ) {
        if (hiddenUrls.isEmpty() || replacements.isEmpty()) return

        val retainedKeys = retained.filter { it.isRecognizedNumber }.mapTo(hashSetOf()) { it.replacementKey }
        val removedByIdentity = removed.filter { it.isRecognizedNumber }.groupBy { it.replacementKey }
        val toHide = replacements.filter { it.isRecognizedNumber }.groupBy { it.replacementKey }
            .mapNotNull { (key, added) ->
                if (key in retainedKeys) return@mapNotNull null
                val old = removedByIdentity[key]?.singleOrNull()
                if (old != null && old.url in hiddenUrls) added.singleOrNull() else null
            }
        if (toHide.isEmpty()) return

        handler.await(inTransaction = true) {
            toHide.forEach { hidden_chaptersQueries.hide(it.id, byUser = true) }
        }
    }

    private val Chapter.replacementKey
        get() = chapterNumber to scanlator.orEmpty().trim()

    /** @param exact also show what is hidden here but isn't in [urls]. */
    suspend fun restore(mangaId: Long, urls: Collection<String>, exact: Boolean) {
        if (urls.isNotEmpty() || exact) {
            handler.await(inTransaction = true) {
                val wanted = urls.toSet()
                val hidden = handler.awaitList {
                    hidden_chaptersQueries.getHiddenByUser(mangaId, ChapterMapper::mapChapter)
                }.filter { it.mangaId == mangaId }
                if (exact) remove(hidden.filterNot { it.url in wanted }.map { it.id })
                val missing = wanted - hidden.map { it.url }.toSet()
                if (missing.isNotEmpty()) {
                    chaptersOf(mangaId).filter { it.url in missing }
                        .forEach { hidden_chaptersQueries.hide(it.id, byUser = true) }
                }
            }
        }
        refreshCopies(mangaId)
    }

    /** Works out the copies again, after the chapters or groups of a manga changed. Returns all that is hidden. */
    suspend fun refreshCopies(mangaId: Long): Set<Long> = handler.await(inTransaction = true) {
        val rows = handler.awaitList { hidden_chaptersQueries.getByMangaId(mangaId) }
        val (hiddenByUser, copies) = rows.partition { it.by_user }.let { (user, copies) ->
            user.map { it.chapter_id }.toSet() to copies.map { it.chapter_id }.toSet()
        }
        val manga = handler.awaitOneOrNull { mangasQueries.getMangaById(mangaId, MangaMapper::mapManga) }
        val wanted = if (manga?.showsEachChapterOnce == true) {
            val excludedGroups = handler.awaitList {
                excluded_scanlatorsQueries.getExcludedScanlatorsByMangaId(mangaId)
            }.toSet()
            val preferredGroup = handler.awaitOneOrNull {
                chapter_line_preferencesQueries.get(mangaId, manga.source)
            }?.preferred_scanlator
            chaptersOf(mangaId)
                .filterNot { it.id in hiddenByUser || it.scanlator.orEmpty() in excludedGroups }
                .copiesFromOtherGroups(preferredGroup)
        } else {
            emptySet()
        }
        remove(copies - wanted)
        (wanted - copies).forEach { hidden_chaptersQueries.hide(it, byUser = false) }
        hiddenByUser + wanted
    }

    private suspend fun chaptersOf(mangaId: Long): List<Chapter> = handler.awaitList {
        chaptersQueries.getChaptersByMangaId(
            mangaId,
            0,
            Manga.CHAPTER_SHOW_NOT_BOOKMARKED,
            Manga.CHAPTER_SHOW_BOOKMARKED,
            ChapterMapper::mapChapter,
        )
    }

    private suspend fun remove(chapterIds: Collection<Long>) {
        if (chapterIds.isEmpty()) return
        handler.await(inTransaction = true) {
            // SQLite on older Android takes at most 999 values at once
            chapterIds.chunked(500).forEach { hidden_chaptersQueries.show(it) }
        }
    }
}

package eu.kanade.domain.chapter.interactor

import eu.kanade.tachiyomi.data.backup.models.BackupPageBookmark
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.GetByMangaId
import tachiyomi.domain.chapter.model.Chapter

/** KMK: [page] counts from 0, like in the reader. */
data class PageBookmark(val chapterId: Long, val chapterName: String, val page: Int)

/** KMK: single pages the user bookmarked, next to the bookmark a whole chapter can have. */
class PageBookmarks(
    private val handler: DatabaseHandler,
) {
    /** The pages in this manga, or in the manga merged into it, in reading order. */
    fun subscribe(mangaId: Long): Flow<List<PageBookmark>> = handler
        .subscribeToList { page_bookmarksQueries.getByMangaId(mangaId) }
        .map { rows -> rows.map { PageBookmark(it.chapter_id, it.name, it.page.toInt()) } }

    fun subscribeToChapter(chapterId: Long): Flow<Set<Int>> = handler
        .subscribeToList { page_bookmarksQueries.getByChapterId(chapterId) }
        .map { pages -> pages.mapTo(hashSetOf()) { it.toInt() } }

    suspend fun set(chapterId: Long, page: Int, bookmarked: Boolean) = handler.await(inTransaction = true) {
        if (!bookmarked) {
            page_bookmarksQueries.remove(chapterId, page.toLong())
        } else if (chaptersQueries.getChapterById(chapterId).executeAsOneOrNull() != null) {
            page_bookmarksQueries.add(chapterId, page.toLong())
        }
    }

    suspend fun getForBackup(mangaId: Long): List<BackupPageBookmark> =
        rowsOf(mangaId).map { BackupPageBookmark(it.url, it.page.toInt()) }

    /** @param exact also remove what is bookmarked here but isn't in [pages]. */
    suspend fun restore(mangaId: Long, pages: Collection<BackupPageBookmark>, exact: Boolean) {
        if (pages.isEmpty() && !exact) return
        handler.await(inTransaction = true) {
            val wanted = pages.toSet()
            val present = rowsOf(mangaId).associateBy { BackupPageBookmark(it.url, it.page.toInt()) }
            if (exact) {
                (present - wanted).values.forEach { page_bookmarksQueries.remove(it.chapter_id, it.page) }
            }
            (wanted - present.keys).groupBy { it.url }.forEach { (url, missing) ->
                val chapter = chaptersQueries.getChapterByUrlAndMangaId(url, mangaId).executeAsList().firstOrNull()
                    ?: return@forEach
                missing.forEach { page_bookmarksQueries.add(chapter._id, it.page.toLong()) }
            }
        }
    }

    suspend fun of(chapters: List<Chapter>): Map<Chapter, List<Long>> = chapters
        .associateWith { handler.awaitList { page_bookmarksQueries.getByChapterId(it.id) } }
        .filterValues { it.isNotEmpty() }

    /** Gives [pages] to the same chapters in [replacements], such as after a new upload or a move to another source. */
    suspend fun carryOver(pages: Map<Chapter, List<Long>>, replacements: List<Chapter>) {
        if (pages.isEmpty()) return
        handler.await(inTransaction = true) {
            pages.filterKeys { it.isRecognizedNumber }.forEach { (old, marked) ->
                val same = replacements.filter { it.chapterNumber == old.chapterNumber }
                val new = same.find { it.scanlator == old.scanlator } ?: same.firstOrNull() ?: return@forEach
                marked.forEach { page_bookmarksQueries.add(new.id, it) }
            }
        }
    }

    // Without the manga merged into it, which are backed up on their own
    private suspend fun rowsOf(mangaId: Long): List<GetByMangaId> = handler
        .awaitList { page_bookmarksQueries.getByMangaId(mangaId) }
        .filter { it.manga_id == mangaId }
}

package tachiyomi.data.history

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import logcat.LogPriority
import tachiyomi.core.common.util.lang.toLong
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.history.model.History
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.model.Manga

class HistoryRepositoryImpl(
    private val handler: DatabaseHandler,
) : HistoryRepository {

    override fun getHistory(
        query: String,
        // KMK -->
        unfinishedManga: Boolean?,
        unfinishedChapter: Boolean?,
        nonLibraryEntries: Boolean?,
        includedCategories: Set<Long>,
        excludedCategories: Set<Long>,
        // KMK <--
    ): Flow<List<HistoryWithRelations>> {
        return handler.subscribeToList {
            historyViewQueries.history(
                // KMK -->
                Manga.CHAPTER_SHOW_NOT_BOOKMARKED,
                Manga.CHAPTER_SHOW_BOOKMARKED,
                unfinishedManga?.toLong(),
                unfinishedChapter,
                nonLibraryEntries,
                includedCategories.isEmpty().toLong(),
                includedCategories,
                excludedCategories,
                // KMK <--
                query,
                HistoryMapper::mapHistoryWithRelations,
            )
        }
    }

    // KMK -->
    override suspend fun getRecentHistory(reads: Long): List<HistoryWithRelations> = handler.awaitList {
        historyViewQueries.recentHistory(reads) {
                id,
                mangaId,
                chapterId,
                title,
                thumbnailUrl,
                source,
                favorite,
                coverLastModified,
                chapterNumber,
                chapterFlags,
                read,
                lastPageRead,
                total,
                readCount,
                bookmarks,
                bookmarksRead,
                readAt,
                readDuration,
            ->
            val onlyBookmarked = chapterFlags and Manga.CHAPTER_SHOW_BOOKMARKED != 0L
            val notBookmarked = chapterFlags and Manga.CHAPTER_SHOW_NOT_BOOKMARKED != 0L
            HistoryMapper.mapHistoryWithRelations(
                id, mangaId, chapterId, title, thumbnailUrl, source, favorite, coverLastModified, chapterNumber,
                read,
                lastPageRead,
                when {
                    notBookmarked -> total - bookmarks
                    onlyBookmarked -> bookmarks
                    else -> total
                }.toDouble(),
                when {
                    notBookmarked -> readCount - bookmarksRead
                    onlyBookmarked -> bookmarksRead
                    else -> readCount
                }.toDouble(),
                readAt,
                readDuration,
            )
        }
    }.distinctBy { it.mangaId }
    // KMK <--

    override suspend fun getLastHistory(): HistoryWithRelations? {
        return handler.awaitOneOrNull {
            historyViewQueries.getLatestHistory(
                Manga.CHAPTER_SHOW_NOT_BOOKMARKED,
                Manga.CHAPTER_SHOW_BOOKMARKED,
                HistoryMapper::mapHistoryWithRelations,
            )
        }
    }

    override suspend fun getTotalReadDuration(): Long {
        return handler.awaitOne { historyQueries.getReadDuration() }
    }

    override suspend fun getHistoryByMangaId(mangaId: Long): List<History> {
        return handler.awaitList { historyQueries.getHistoryByMangaId(mangaId, HistoryMapper::mapHistory) }
    }

    // KMK -->
    override suspend fun resetHistory(historyIds: List<Long>): Boolean =
        historyIds.isNotEmpty() && clearHistory { historyQueries.resetHistoryByIds(historyIds) }

    override suspend fun resetHistoryByMangaIds(mangaIds: List<Long>): Boolean =
        mangaIds.isNotEmpty() && clearHistory { historyQueries.resetHistoryByMangaIds(mangaIds) }

    override suspend fun deleteAllHistory(): Boolean = clearHistory { historyQueries.removeAllHistory() }

    private suspend fun clearHistory(block: suspend Database.() -> Unit): Boolean = try {
        handler.await(block = block)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logcat(LogPriority.ERROR, throwable = e)
        false
    }
    // KMK <--

    override suspend fun upsertHistory(historyUpdate: HistoryUpdate) {
        try {
            handler.await {
                historyQueries.upsert(
                    historyUpdate.chapterId,
                    historyUpdate.readAt,
                    historyUpdate.sessionReadDuration,
                )
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, throwable = e)
        }
    }

    // SY -->
    override suspend fun upsertHistory(historyUpdates: List<HistoryUpdate>) {
        try {
            handler.await(true) {
                historyUpdates.forEach { historyUpdate ->
                    historyQueries.upsert(
                        historyUpdate.chapterId,
                        historyUpdate.readAt,
                        historyUpdate.sessionReadDuration,
                    )
                }
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, throwable = e)
        }
    }
    // SY <--
}

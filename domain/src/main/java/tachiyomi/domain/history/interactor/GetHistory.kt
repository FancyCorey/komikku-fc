package tachiyomi.domain.history.interactor

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.history.model.History
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.history.repository.HistoryRepository

class GetHistory(
    private val repository: HistoryRepository,
) {

    suspend fun await(mangaId: Long): List<History> {
        return repository.getHistoryByMangaId(mangaId)
    }

    // KMK -->
    /** What an unfiltered [subscribe] starts with, without reading the whole history. */
    suspend fun awaitRecent(): List<HistoryWithRelations> = repository.getRecentHistory(RECENT_READS)

    private companion object {
        const val RECENT_READS = 50L
    }
    // KMK <--

    fun subscribe(
        query: String,
        // KMK -->
        unfinishedManga: Boolean?,
        unfinishedChapter: Boolean?,
        nonLibraryEntries: Boolean?,
        /** Only library manga in one of these categories, or everything when empty. */
        includedCategories: Set<Long> = emptySet(),
        /** Never library manga in one of these categories. */
        excludedCategories: Set<Long> = emptySet(),
        // KMK <--
    ): Flow<List<HistoryWithRelations>> {
        return repository.getHistory(
            query,
            // KMK -->
            unfinishedManga,
            unfinishedChapter,
            nonLibraryEntries,
            includedCategories,
            excludedCategories,
            // KMK <--
        )
    }
}

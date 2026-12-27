package tachiyomi.domain.history.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.history.model.History
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.history.model.HistoryWithRelations

interface HistoryRepository {

    fun getHistory(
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
    ): Flow<List<HistoryWithRelations>>

    // KMK -->
    /** The start of [getHistory] without a search or filters: the manga of the last [reads] chapters read. */
    suspend fun getRecentHistory(reads: Long): List<HistoryWithRelations> = emptyList()
    // KMK <--

    suspend fun getLastHistory(): HistoryWithRelations?

    suspend fun getTotalReadDuration(): Long

    suspend fun getHistoryByMangaId(mangaId: Long): List<History>

    // KMK -->
    suspend fun resetHistory(historyIds: List<Long>): Boolean

    suspend fun resetHistoryByMangaIds(mangaIds: List<Long>): Boolean
    // KMK <--

    suspend fun deleteAllHistory(): Boolean

    suspend fun upsertHistory(historyUpdate: HistoryUpdate)

    // SY -->
    suspend fun upsertHistory(historyUpdates: List<HistoryUpdate>)
    // SY <--
}

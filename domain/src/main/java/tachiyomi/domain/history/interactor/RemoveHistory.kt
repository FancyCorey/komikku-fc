package tachiyomi.domain.history.interactor

import tachiyomi.domain.history.repository.HistoryRepository

class RemoveHistory(
    private val repository: HistoryRepository,
) {

    suspend fun awaitAll(): Boolean {
        return repository.deleteAllHistory()
    }

    // KMK -->
    suspend fun await(historyIds: List<Long>): Boolean {
        return repository.resetHistory(historyIds)
    }

    suspend fun awaitManga(mangaIds: List<Long>): Boolean {
        return repository.resetHistoryByMangaIds(mangaIds)
    }
    // KMK <--
}

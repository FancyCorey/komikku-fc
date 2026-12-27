package tachiyomi.domain.source.interactor

import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import logcat.asLog
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.model.SavedSearch
import tachiyomi.domain.source.repository.SavedSearchRepository

class InsertSavedSearch(
    private val savedSearchRepository: SavedSearchRepository,
) {

    suspend fun await(savedSearch: SavedSearch): Long? {
        return try {
            savedSearchRepository.insert(savedSearch)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) { e.asLog() }
            null
        }
    }

    // KMK -->
    /** Saves the search under a name that this source already uses, in place of the old one. */
    suspend fun replace(savedSearchId: Long, savedSearch: SavedSearch) {
        savedSearchRepository.replace(savedSearchId, savedSearch.query, savedSearch.filtersJson)
    }

    suspend fun rename(savedSearchId: Long, name: String) = savedSearchRepository.rename(savedSearchId, name)
    // KMK <--

    suspend fun awaitAll(savedSearch: List<SavedSearch>) {
        try {
            savedSearchRepository.insertAll(savedSearch)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) { e.asLog() }
        }
    }
}

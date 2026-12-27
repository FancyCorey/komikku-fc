package tachiyomi.domain.source.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.source.model.SavedSearch

interface SavedSearchRepository {

    suspend fun getById(savedSearchId: Long): SavedSearch?

    suspend fun getBySourceId(sourceId: Long): List<SavedSearch>

    fun getBySourceIdAsFlow(sourceId: Long): Flow<List<SavedSearch>>

    suspend fun delete(savedSearchId: Long)

    suspend fun insert(savedSearch: SavedSearch): Long?

    // KMK -->
    suspend fun rename(savedSearchId: Long, name: String)

    /** Keeps the ID, so a feed that shows this search shows the new one. */
    suspend fun replace(savedSearchId: Long, query: String?, filtersJson: String?)
    // KMK <--

    suspend fun insertAll(savedSearch: List<SavedSearch>)
}

package eu.kanade.tachiyomi.ui.library

import kotlinx.coroutines.flow.first
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

/** Resolves local tracking once per library search without changing manga identity. */
internal class LibraryLocalTrackingSearch(
    private val repository: LocalTrackerRepository,
) {
    suspend fun findByManga(
        mangaKeys: Set<Pair<Long, String>>,
    ): Map<Pair<Long, String>, LocalTrackedWork> {
        if (mangaKeys.isEmpty()) return emptyMap()
        val result = mutableMapOf<Pair<Long, String>, LocalTrackedWork>()
        val works = repository.getAllWorksAsFlow().first().associateBy { it.id }
        repository.getAllSources().forEach { source ->
            val key = source.source to source.url
            if (key in mangaKeys) works[source.workId]?.let { result[key] = it }
        }
        return result
    }
}

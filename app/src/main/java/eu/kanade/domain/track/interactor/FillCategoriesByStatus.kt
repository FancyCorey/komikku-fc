package eu.kanade.domain.track.interactor

import eu.kanade.tachiyomi.data.track.TrackStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.model.CategoryReadingStatus
import tachiyomi.domain.category.model.categoriesForStatus
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository
import kotlin.time.Duration.Companion.seconds

/**
 * KMK: puts manga into the categories that chose their reading status. After that a manga only moves when its status
 * changes, so one that was moved by hand stays where it is.
 */
class FillCategoriesByStatus(
    private val trackRepository: TrackRepository,
    private val getFavorites: GetFavorites,
    private val getCategories: GetCategories,
    private val setMangaCategories: SetMangaCategories,
    private val libraryPreferences: LibraryPreferences,
    private val parseStatus: (trackerId: Long, status: Long) -> TrackStatus?,
) {
    /** Runs as long as the app does. Reads no tracks while no category uses this. */
    @OptIn(FlowPreview::class)
    suspend fun follow() {
        val used = combine(libraryPreferences.categoriesByReadingStatus.values.map { it.changes() }) { sets ->
            sets.any { it.isNotEmpty() }
        }
        used.distinctUntilChanged().collectLatest { isUsed ->
            if (!isUsed) return@collectLatest
            var known: Map<Long, CategoryReadingStatus>? = null
            // Several trackers of one manga are saved one after the other
            trackRepository.getTracksAsFlow().debounce(1.seconds).map(::statuses).distinctUntilChanged()
                .collect { statuses ->
                    val before = known
                    known = statuses
                    if (before != null) moveChanged(statuses.filter { (id, status) -> before[id] != status })
                }
        }
    }

    private suspend fun moveChanged(changed: Map<Long, CategoryReadingStatus>) {
        if (changed.isEmpty()) return
        try {
            val filledBy = filledBy()
            val library = getFavorites.await().mapTo(hashSetOf()) { it.id }
            changed.filterKeys { it in library }.forEach { (mangaId, status) ->
                val current = categoriesOf(mangaId)
                val updated = categoriesForStatus(current, filledBy, status)
                if (updated != current) setMangaCategories.await(mangaId, updated.toList())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) { "Couldn't move manga by reading status: ${e::class.simpleName}" }
        }
    }

    /** The manga in the library with this status that aren't in the category yet. */
    suspend fun missingFrom(categoryId: Long, status: CategoryReadingStatus): List<Long> {
        val statuses = statuses(trackRepository.getTracks())
        return getFavorites.await().map { it.id }
            .filter { statuses[it] == status && categoryId !in categoriesOf(it) }
    }

    /** Adds them and leaves their other categories alone. Returns the ones that were added. */
    suspend fun add(categoryId: Long, mangaIds: List<Long>): List<Long> =
        mangaIds.filter { setMangaCategories.await(it, (categoriesOf(it) + categoryId).toList()) }

    suspend fun remove(categoryId: Long, mangaIds: List<Long>) {
        mangaIds.forEach { setMangaCategories.await(it, (categoriesOf(it) - categoryId).toList()) }
    }

    private suspend fun categoriesOf(mangaId: Long): Set<Long> =
        getCategories.await(mangaId).filterNot { it.isSystemCategory }.mapTo(linkedSetOf()) { it.id }

    private fun filledBy(): Map<Long, CategoryReadingStatus> =
        libraryPreferences.categoriesByReadingStatus.flatMap { (status, preference) ->
            preference.get().mapNotNull { id -> id.toLongOrNull()?.let { it to status } }
        }.toMap()

    /** With several trackers, the one listed first in the app decides. */
    private fun statuses(tracks: List<Track>): Map<Long, CategoryReadingStatus> =
        tracks.sortedBy { it.trackerId }.groupBy { it.mangaId }.mapNotNull { (mangaId, own) ->
            own.firstNotNullOfOrNull { parseStatus(it.trackerId, it.status)?.forCategory() }?.let { mangaId to it }
        }.toMap()

    private fun TrackStatus.forCategory(): CategoryReadingStatus? = when (this) {
        TrackStatus.READING, TrackStatus.REPEATING -> CategoryReadingStatus.READING
        TrackStatus.PLAN_TO_READ -> CategoryReadingStatus.PLAN_TO_READ
        TrackStatus.PAUSED -> CategoryReadingStatus.ON_HOLD
        TrackStatus.COMPLETED -> CategoryReadingStatus.COMPLETED
        TrackStatus.DROPPED -> CategoryReadingStatus.DROPPED
        TrackStatus.OTHER -> null
    }
}

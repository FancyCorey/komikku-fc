package exh.recs.trackerlists

import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR

enum class TrackerListSort(val label: StringResource) {
    TRENDING(KMR.strings.for_you_tracker_lists_trending),
    POPULAR(MR.strings.popular),
    TOP_RATED(KMR.strings.for_you_tracker_lists_top_rated),
}

/**
 * Trackers with public lists that need no account and can be checked against the tags blocked in For You.
 * MyAnimeList needs a sign-in. Bangumi's names and tags are Chinese and Japanese, so blocked tags wouldn't match.
 */
enum class TrackerListService(val title: String, val sorts: List<TrackerListSort>) {
    ANILIST("AniList", TrackerListSort.entries),
    KITSU("Kitsu", TrackerListSort.entries),
    MANGAUPDATES("MangaUpdates", listOf(TrackerListSort.TRENDING, TrackerListSort.TOP_RATED)),
    MANGABAKA("MangaBaka", TrackerListSort.entries),
    SHIKIMORI("Shikimori", listOf(TrackerListSort.POPULAR, TrackerListSort.TOP_RATED)),
    ;

    fun tracker(manager: TrackerManager): Tracker = when (this) {
        ANILIST -> manager.aniList
        KITSU -> manager.kitsu
        MANGAUPDATES -> manager.mangaUpdates
        MANGABAKA -> manager.mangaBaka
        SHIKIMORI -> manager.shikimori
    }
}

/** [BETWEEN] puts the lists under a number of sources, see [TrackerListsSpot]. */
enum class TrackerListsPlace { TOP, BETWEEN, BOTTOM, HIDDEN }

/**
 * Where the lists are in For You. Counting the sources above them keeps them in the middle when sources are arranged
 * automatically.
 *
 * @param slot how many sources of the page are above them. Only used for [TrackerListsPlace.BETWEEN].
 */
data class TrackerListsSpot(val place: TrackerListsPlace, val slot: Int = 0) {

    /** The position among [sources]. The page shows only [displayed]; before it has loaded, every source counts. */
    fun indexAmong(sources: List<Long>, displayed: Set<Long>): Int = when (place) {
        TrackerListsPlace.TOP -> 0
        TrackerListsPlace.BETWEEN -> {
            val counted = sources.indices.filter { displayed.isEmpty() || sources[it] in displayed }
            counted.getOrNull(slot) ?: sources.size
        }
        TrackerListsPlace.BOTTOM, TrackerListsPlace.HIDDEN -> sources.size
    }

    companion object {
        fun at(index: Int, sources: List<Long>, displayed: Set<Long>): TrackerListsSpot {
            fun count(ids: List<Long>) = ids.count { displayed.isEmpty() || it in displayed }
            val above = count(sources.take(index))
            return when {
                index <= 0 -> TrackerListsSpot(TrackerListsPlace.TOP)
                above == count(sources) -> TrackerListsSpot(TrackerListsPlace.BOTTOM)
                else -> TrackerListsSpot(TrackerListsPlace.BETWEEN, above)
            }
        }
    }
}

/** One title of a tracker's list. [titles] starts with the one to show. */
data class TrackerListTitle(val id: Long, val titles: List<String>, val coverUrl: String?, val tags: List<String>)

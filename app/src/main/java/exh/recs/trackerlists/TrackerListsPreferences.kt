package exh.recs.trackerlists

import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum

class TrackerListsPreferences(preferenceStore: PreferenceStore) {
    /** At the end with only AniList, as before the other trackers were added. */
    val place = preferenceStore.getEnum("for_you_tracker_lists_place", TrackerListsPlace.BOTTOM)
    val slot = preferenceStore.getInt("for_you_tracker_lists_slot", 0)
    val enabled = preferenceStore.getStringSet("for_you_tracker_lists_enabled", setOf(TrackerListService.ANILIST.name))
    val order = preferenceStore.getString("for_you_tracker_lists_order", "")

    companion object {
        /** Every tracker once. One missing from the saved order goes last; an unknown name is ignored. */
        fun ordered(order: String): List<TrackerListService> {
            val saved = order.split(',').mapNotNull { name -> TrackerListService.entries.find { it.name == name } }
            return (saved + TrackerListService.entries).distinct()
        }
    }
}

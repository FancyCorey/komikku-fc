package eu.kanade.tachiyomi.data.track

/** KMK: another manga that belongs to the same story, as a tracker lists it. */
data class StoryRelation(val remoteId: Long, val title: String, val type: StoryRelationType)

/** In the order they are shown. */
enum class StoryRelationType { PREQUEL, MAIN_STORY, SEQUEL, SIDE_STORY, SPIN_OFF }

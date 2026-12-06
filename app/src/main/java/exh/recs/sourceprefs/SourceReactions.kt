package exh.recs.sourceprefs

import eu.kanade.domain.source.service.SourcePreferences
import exh.util.PreferenceJournalActionType
import exh.util.PreferenceUndoEntry
import exh.util.PreferenceUndoJournal
import exh.util.RecommendationSourcePreferenceUndoState

// KMK -->

/**
 * The reader's source reactions (Love, Like, Dislike), read and written as one state so every screen records them the
 * same way and Undo restores the three sets together. A key is in at most one set.
 */
class SourceReactions(private val preferences: SourcePreferences) {

    fun current(): RecommendationSourcePreferenceUndoState = RecommendationSourcePreferenceUndoState(
        liked = RecommendationSourcePreferenceStore.parse(preferences.likedRecommendationSourceKeys().get()),
        disliked = RecommendationSourcePreferenceStore.parse(preferences.dislikedRecommendationSourceKeys().get()),
        loved = RecommendationSourcePreferenceStore.parse(preferences.lovedRecommendationSourceKeys().get()),
    )

    fun write(state: RecommendationSourcePreferenceUndoState) {
        val liked = preferences.likedRecommendationSourceKeys()
        val disliked = preferences.dislikedRecommendationSourceKeys()
        val loved = preferences.lovedRecommendationSourceKeys()
        val previous = Triple(liked.get(), disliked.get(), loved.get())
        try {
            liked.set(RecommendationSourcePreferenceStore.serialize(state.liked))
            disliked.set(RecommendationSourcePreferenceStore.serialize(state.disliked))
            loved.set(RecommendationSourcePreferenceStore.serialize(state.loved))
        } catch (e: Throwable) {
            runCatching {
                liked.set(previous.first)
                disliked.set(previous.second)
                loved.set(previous.third)
            }
            throw e
        }
    }

    /** Sets [preference] on every key in [keys] as one Undo step. Returns false when nothing changed. */
    fun set(keys: List<String>, preference: RecommendationSourcePreference): Boolean {
        if (keys.isEmpty()) return false
        val previous = current()
        val next = applied(previous, keys, preference)
        if (previous == next) return false
        write(next)
        PreferenceUndoJournal.record(
            PreferenceUndoEntry(
                id = PreferenceUndoEntry.newId(),
                timestamp = System.currentTimeMillis(),
                actionType = PreferenceJournalActionType.SOURCE_PREFERENCE,
                identityKey = keys.first(),
                previousValue = previous,
                expectedPostValue = next,
                readCurrent = ::current,
                restore = ::write,
            ),
        )
        return true
    }

    companion object {
        fun applied(
            state: RecommendationSourcePreferenceUndoState,
            keys: List<String>,
            preference: RecommendationSourcePreference,
        ): RecommendationSourcePreferenceUndoState {
            val cleared = RecommendationSourcePreferenceUndoState(
                liked = state.liked - keys.toSet(),
                disliked = state.disliked - keys.toSet(),
                loved = state.loved - keys.toSet(),
            )
            return when (preference) {
                RecommendationSourcePreference.LOVE -> cleared.copy(loved = cleared.loved + keys)
                RecommendationSourcePreference.LIKE -> cleared.copy(liked = cleared.liked + keys)
                RecommendationSourcePreference.DISLIKE -> cleared.copy(disliked = cleared.disliked + keys)
                RecommendationSourcePreference.NEUTRAL -> cleared
            }
        }

        fun reactionOf(state: RecommendationSourcePreferenceUndoState, key: String): RecommendationSourcePreference =
            reactionOf(key, loved = state.loved, liked = state.liked, disliked = state.disliked)

        fun reactionOf(key: String, loved: Set<String>, liked: Set<String>, disliked: Set<String>): RecommendationSourcePreference =
            when (key) {
                in loved -> RecommendationSourcePreference.LOVE
                in liked -> RecommendationSourcePreference.LIKE
                in disliked -> RecommendationSourcePreference.DISLIKE
                else -> RecommendationSourcePreference.NEUTRAL
            }

        /**
         * The keys a reaction to a not-installed source is stored under: its own key, plus its installed form when the
         * source ID is known, so the reaction still applies once the extension is installed.
         */
        fun availableKeys(signatureHash: String, pkgName: String, sourceId: Long?): List<String> = listOfNotNull(
            RecommendationSourcePreferenceStore.availableKey(signatureHash, pkgName, sourceId),
            sourceId?.let(RecommendationSourcePreferenceStore::installedKey),
        )
    }
}

// KMK <--

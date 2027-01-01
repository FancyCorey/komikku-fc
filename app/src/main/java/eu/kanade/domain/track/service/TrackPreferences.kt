package eu.kanade.domain.track.service

import eu.kanade.domain.track.model.AutoTrackState
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum

class TrackPreferences(
    private val preferenceStore: PreferenceStore,
) {

    fun trackUsername(tracker: Tracker) = usernameForId(tracker.id)

    private fun usernameForId(id: Long) = preferenceStore.getString(
        Preference.privateKey("pref_mangasync_username_$id"),
        "",
    )

    fun trackPassword(tracker: Tracker) = preferenceStore.getString(
        Preference.privateKey("pref_mangasync_password_${tracker.id}"),
        "",
    )

    fun trackAuthExpired(tracker: Tracker) = preferenceStore.getBoolean(
        Preference.privateKey("pref_tracker_auth_expired_${tracker.id}"),
        false,
    )

    // KMK: device-only session identity survives process death but never travels in a backup.
    private fun queueSession(id: Long) = preferenceStore.getString(Preference.appStateKey("tracking_queue_session_$id"), "")

    internal fun queueOwner(id: Long): String {
        val account = usernameForId(id).get()
        return queueSession(id).get() + ":" + account
    }

    fun setCredentials(tracker: Tracker, username: String, password: String) {
        queueSession(tracker.id).set(java.util.UUID.randomUUID().toString())
        trackUsername(tracker).set(username)
        trackPassword(tracker).set(password)
        trackAuthExpired(tracker).set(false)
    }

    fun trackToken(tracker: Tracker) = preferenceStore.getString(Preference.privateKey("track_token_${tracker.id}"), "")

    // KMK -->
    /**
     * PKCE code verifier of the login in progress in the browser, until its code exchange. Stored rather than
     * kept in memory, so the login still completes when the app process is killed while the browser is open.
     *
     * App state rather than private: private preferences go into backups and sync when the user includes
     * private settings, and a sync restoring another device's verifier during a login would fail it.
     */
    fun trackPkceCodeVerifier(tracker: Tracker) = preferenceStore.getString(
        Preference.appStateKey("track_pkce_code_verifier_${tracker.id}"),
        "",
    )
    // KMK <--

    val anilistScoreType: Preference<String> = preferenceStore.getString("anilist_score_type", Anilist.POINT_10)

    // KMK v0.8.24: step size of the MangaBaka account's ratings; scores are always stored 0-100
    fun mangabakaScoreType() = preferenceStore.getString("mangabaka_score_type", MangaBaka.STEP_1)

    /** Sends reading progress to external tracker accounts. This remains an explicit opt-in. */
    val autoUpdateTrack: Preference<Boolean> = preferenceStore.getBoolean("pref_auto_update_manga_sync_key", false)

    val trackOnAddingToLibrary: Preference<Boolean> = preferenceStore.getBoolean("track_on_adding_to_library", true)

    val autoUpdateTrackOnMarkRead: Preference<AutoTrackState> = preferenceStore.getEnum(
        "pref_auto_update_manga_on_mark_read",
        AutoTrackState.ALWAYS,
    )

    // SY -->
    val resolveUsingSourceMetadata: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_resolve_using_source_metadata_key",
        true,
    )
    // SY <--

    // KMK -->
    val autoSyncProgressFromTrackers: Preference<Boolean> = preferenceStore.getBoolean("pref_auto_sync_progress_from_trackers_key", true)

    // KMK: Allow readers to turn off sending local edits.
    fun sendLocalEditsToTrackers() = preferenceStore.getBoolean("send_local_edits_to_trackers", true)

    /** The tracker shown first in the tracking sheet, or 0. Kept while it's signed out. */
    fun firstShownTracker() = preferenceStore.getLong("tracking_sheet_first_tracker", 0L)

    fun autoSyncLocalTrackingFromTrackers() = preferenceStore.getBoolean(
        "pref_auto_sync_local_tracking_from_trackers_key",
        true,
    )

    fun autoLinkExternalTrackersFromLocalTracking() = preferenceStore.getBoolean(
        "auto_link_external_trackers_from_local_tracking",
        true,
    )

    fun autoCreateLocalTrackingFromRating() = preferenceStore.getBoolean(
        "pref_auto_create_local_tracking_from_rating_key",
        true,
    )

    /**
     * Controls whether read progress may be inherited by other user-confirmed local versions.
     * Enabled by default so confirmed versions follow the same automatic progress behavior as
     * external trackers; users can still disable propagation from Tracking settings.
     */
    fun autoInheritLocalProgress() = preferenceStore.getBoolean("pref_auto_inherit_local_progress_key", true)

    /** Allows tracker progress to follow reading order when a source uses offset chapter numbers. */
    fun matchTrackerProgressByReadingOrder() = preferenceStore.getBoolean(
        "pref_match_tracker_progress_by_reading_order_key",
        true,
    )
    // KMK <--
    // KMK: these sessions use Android Keystore. A restored session cannot be opened on another device.
    companion object {
        private val deviceSessionKeys = setOf(TrackerManager.MANGABAKA, TrackerManager.COMICK).flatMap { id ->
            listOf("pref_mangasync_username_", "pref_mangasync_password_", "pref_tracker_auth_expired_", "track_token_")
                .map { Preference.privateKey("$it$id") }
        }.toSet()

        fun isDeviceSession(key: String): Boolean = key in deviceSessionKeys
    }
}

package eu.kanade.domain.sync

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.sync.SyncManager
import eu.kanade.tachiyomi.data.sync.models.SyncTriggerOptions
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import java.util.UUID

class SyncPreferences(
    private val preferenceStore: PreferenceStore,
) {
    val clientHost: Preference<String> = preferenceStore.getString("connection_sync_client_host", "https://sync.tachiyomi.org")
    val clientAPIKey: Preference<String> = preferenceStore.getString("connection_sync_client_api_key", "")
    val lastSyncTimestamp: Preference<Long> = preferenceStore.getLong(Preference.appStateKey("last_sync_timestamp"), 0L)

    val lastSyncEtag: Preference<String> = preferenceStore.getString("sync_etag", "")

    val syncInterval: Preference<Int> = preferenceStore.getInt("sync_interval", 0)
    val syncService: Preference<Int> = preferenceStore.getInt("sync_service", 0)

    // KMK -->
    val webDavUrl: Preference<String> = preferenceStore.getString("connection_webdav_url", "")
    val webDavUsername: Preference<String> = preferenceStore.getString("connection_webdav_username", "")
    val webDavPassword: Preference<String> = preferenceStore.getString("connection_webdav_password", "")
    val webDavFolder: Preference<String> = preferenceStore.getString("connection_webdav_folder", "komikku")
    // KMK <--

    val googleDriveAccount: Preference<String> = preferenceStore.getString(
        DRIVE_ACCOUNT_KEY,
        "",
    )

    val googleDriveAccessToken: Preference<String> = preferenceStore.getString(
        DRIVE_ACCESS_TOKEN_KEY,
        "",
    )

    val googleDriveRefreshToken: Preference<String> = preferenceStore.getString(
        DRIVE_REFRESH_TOKEN_KEY,
        "",
    )

    fun uniqueDeviceID(): String {
        val uniqueIDPreference = preferenceStore.getString(Preference.appStateKey("unique_device_id"), "")

        // Retrieve the current value of the preference
        var uniqueID = uniqueIDPreference.get()
        if (uniqueID.isBlank()) {
            uniqueID = UUID.randomUUID().toString()
            uniqueIDPreference.set(uniqueID)
        }

        return uniqueID
    }

    fun isSyncEnabled(): Boolean {
        return syncService.get() != SyncManager.SyncService.NONE.value
    }

    fun tasteProfileSyncEnabled() = preferenceStore.getBoolean(TASTE_PROFILE_SYNC_KEY, false)

    fun trackedMangaSyncEnabled(): Preference<Boolean> = preferenceStore.getBoolean(TRACKED_MANGA_SYNC_KEY, false)

    fun savedPagesSyncEnabled(): Preference<Boolean> = preferenceStore.getBoolean(SAVED_PAGES_SYNC_KEY, false)

    fun getSyncSettings(): SyncSettings {
        return SyncSettings(
            libraryEntries = preferenceStore.getBoolean("sync_library_entries", true).get(),
            categories = preferenceStore.getBoolean("sync_categories", true).get(),
            chapters = preferenceStore.getBoolean("sync_chapters", true).get(),
            tracking = preferenceStore.getBoolean("sync_tracking", true).get(),
            history = preferenceStore.getBoolean("sync_history", true).get(),
            appSettings = preferenceStore.getBoolean("sync_appSettings", true).get(),
            extensionStores = preferenceStore.getBoolean("sync_extensionStores", true).get(),
            sourceSettings = preferenceStore.getBoolean("sync_sourceSettings", true).get(),
            privateSettings = preferenceStore.getBoolean("sync_privateSettings", true).get(),

            // SY -->
            customInfo = preferenceStore.getBoolean("sync_customInfo", true).get(),
            readEntries = preferenceStore.getBoolean("sync_readEntries", true).get(),
            savedSearchesFeeds = preferenceStore.getBoolean("sync_savedSearchesFeeds", true).get(),
            // SY <--
            tasteProfile = tasteProfileSyncEnabled().get(),
            trackedManga = trackedMangaSyncEnabled().get(),
            savedPages = savedPagesSyncEnabled().get(),
        )
    }

    fun setSyncSettings(syncSettings: SyncSettings) {
        tasteProfileSyncEnabled().set(syncSettings.tasteProfile)
        trackedMangaSyncEnabled().set(syncSettings.trackedManga)
        savedPagesSyncEnabled().set(syncSettings.savedPages)
        preferenceStore.getBoolean("sync_library_entries", true).set(syncSettings.libraryEntries)
        preferenceStore.getBoolean("sync_categories", true).set(syncSettings.categories)
        preferenceStore.getBoolean("sync_chapters", true).set(syncSettings.chapters)
        preferenceStore.getBoolean("sync_tracking", true).set(syncSettings.tracking)
        preferenceStore.getBoolean("sync_history", true).set(syncSettings.history)
        preferenceStore.getBoolean("sync_appSettings", true).set(syncSettings.appSettings)
        preferenceStore.getBoolean("sync_extensionStores", true).set(syncSettings.extensionStores)
        preferenceStore.getBoolean("sync_sourceSettings", true).set(syncSettings.sourceSettings)
        preferenceStore.getBoolean("sync_privateSettings", true).set(syncSettings.privateSettings)

        // SY -->
        preferenceStore.getBoolean("sync_customInfo", true).set(syncSettings.customInfo)
        preferenceStore.getBoolean("sync_readEntries", true).set(syncSettings.readEntries)
        preferenceStore.getBoolean("sync_savedSearchesFeeds", true).set(syncSettings.savedSearchesFeeds)
        // SY <--
    }

    fun getSyncTriggerOptions(): SyncTriggerOptions {
        return SyncTriggerOptions(
            syncOnChapterRead = preferenceStore.getBoolean("sync_on_chapter_read", false).get(),
            syncOnChapterOpen = preferenceStore.getBoolean("sync_on_chapter_open", false).get(),
            syncOnAppStart = preferenceStore.getBoolean("sync_on_app_start", false).get(),
            syncOnAppResume = preferenceStore.getBoolean("sync_on_app_resume", false).get(),
        )
    }

    fun setSyncTriggerOptions(syncTriggerOptions: SyncTriggerOptions) {
        preferenceStore.getBoolean("sync_on_chapter_read", false)
            .set(syncTriggerOptions.syncOnChapterRead)
        preferenceStore.getBoolean("sync_on_chapter_open", false)
            .set(syncTriggerOptions.syncOnChapterOpen)
        preferenceStore.getBoolean("sync_on_app_start", false)
            .set(syncTriggerOptions.syncOnAppStart)
        preferenceStore.getBoolean("sync_on_app_resume", false)
            .set(syncTriggerOptions.syncOnAppResume)
    }

    // KMK -->
    companion object {
        private val DRIVE_ACCOUNT_KEY = Preference.appStateKey("connection_google_drive_account")
        private val DRIVE_ACCESS_TOKEN_KEY = Preference.appStateKey("connection_google_drive_access_token")
        private val DRIVE_REFRESH_TOKEN_KEY = Preference.appStateKey("connection_google_drive_refresh_token")

        internal fun isDriveAuthorizationPreference(key: String): Boolean =
            key == DRIVE_ACCOUNT_KEY || key == DRIVE_ACCESS_TOKEN_KEY || key == DRIVE_REFRESH_TOKEN_KEY

        internal val TASTE_PROFILE_SYNC_KEY = Preference.appStateKey("sync_taste_profile")
        internal val TRACKED_MANGA_SYNC_KEY = Preference.appStateKey("sync_tracked_manga")
        internal val SAVED_PAGES_SYNC_KEY = Preference.appStateKey("sync_saved_pages")
    }

    val showSyncingProgressBanner: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("pref_show_syncing_progress_banner_key"),
        true,
    )
    // KMK <--
}

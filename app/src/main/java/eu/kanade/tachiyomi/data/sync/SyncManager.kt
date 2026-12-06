package eu.kanade.tachiyomi.data.sync

import android.content.Context
import android.net.Uri
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.create.BackupCreator
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreJob
import eu.kanade.tachiyomi.data.backup.restore.RestoreOptions
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveService
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveSyncService
import eu.kanade.tachiyomi.data.sync.service.SyncData
import eu.kanade.tachiyomi.data.sync.service.SyncYomiSyncService
import eu.kanade.tachiyomi.data.sync.service.WebDavSyncService
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import logcat.logcat
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.Chapters
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.manga.MangaMapper.mapManga
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.IOException
import java.util.Date
import kotlin.system.measureTimeMillis

/**
 * A manager to handle synchronization tasks in the app, such as updating
 * sync preferences and performing synchronization with a remote server.
 *
 * @property context The application context.
 */
class SyncManager(
    private val context: Context,
    private val handler: DatabaseHandler = Injekt.get(),
    private val syncPreferences: SyncPreferences = Injekt.get(),
    private var json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    },
    private val getCategories: GetCategories = Injekt.get(),
) {
    private val backupCreator: BackupCreator = BackupCreator(context, false)
    private val notifier: SyncNotifier = SyncNotifier(context)
    private val mangaRestorer: MangaRestorer = MangaRestorer()

    enum class SyncService(val value: Int) {
        NONE(0),
        SYNCYOMI(1),
        GOOGLE_DRIVE(2),
        // KMK -->
        WEB_DAV(3),
        // KMK <--
        ;

        companion object {
            fun fromInt(value: Int) = entries.firstOrNull { it.value == value } ?: NONE
        }
    }

    /**
     * Syncs data with a sync service.
     *
     * This function retrieves local data (favorites, manga, extensions, and categories)
     * from the database using the BackupManager, then synchronizes the data with a sync service.
     */
    suspend fun syncData() {
        val service = SyncService.fromInt(syncPreferences.syncService.get())
        if (service == SyncService.GOOGLE_DRIVE) {
            Injekt.get<GoogleDriveService>().withConnection {
                check(!BackupRestoreJob.hasPendingRestore(context)) { "A backup restore is still pending" }
                syncData(service)
            }
        } else {
            syncData(service)
        }
    }

    private suspend fun syncData(service: SyncService) {
        // Reset isSyncing in case it was left over or failed syncing during restore.
        handler.await(inTransaction = true) {
            mangasQueries.resetIsSyncing()
            chaptersQueries.resetIsSyncing()
        }

        val syncOptions = syncPreferences.getSyncSettings()
        val databaseManga = getAllMangaThatNeedsSync()

        val backupOptions = BackupOptions(
            libraryEntries = syncOptions.libraryEntries,
            categories = syncOptions.categories,
            chapters = syncOptions.chapters,
            tracking = syncOptions.tracking,
            history = syncOptions.history,
            extensionStores = syncOptions.extensionStores,
            appSettings = syncOptions.appSettings,
            sourceSettings = syncOptions.sourceSettings,
            privateSettings = syncOptions.privateSettings,

            // SY -->
            customInfo = syncOptions.customInfo,
            readEntries = syncOptions.readEntries,
            savedSearchesFeeds = syncOptions.savedSearchesFeeds,
            // SY <--
            tasteProfile = syncOptions.tasteProfile,
            localTracker = false,
        )

        logcat(LogPriority.DEBUG) { "Begin create backup" }
        val backupManga = backupCreator.backupMangas(databaseManga, backupOptions)
        val backup = Backup(
            backupManga = backupManga,
            backupCategories = backupCreator.backupCategories(backupOptions),
            backupSources = backupCreator.backupSources(backupManga),
            backupPreferences = backupCreator.backupAppPreferences(backupOptions),
            backupExtensionStores = backupCreator.backupExtensionStores(backupOptions),
            backupSourcePreferences = backupCreator.backupSourcePreferences(backupOptions),

            // SY -->
            backupSavedSearches = backupCreator.backupSavedSearches(backupOptions),
            // SY <--

            // KMK -->
            backupFeeds = backupCreator.backupFeeds(backupOptions),
            backupMangaTastes = backupCreator.backupMangaTastes(backupOptions),
            backupTagTastes = backupCreator.backupTagTastes(backupOptions),
            backupTagAliases = backupCreator.backupTagAliases(backupOptions),
            backupDisabledRecommendationSources = backupCreator.backupDisabledRecommendationSources(backupOptions),
            // KMK --> v0.7.0: Phase 4 – was missing from sync payload (DB-02)
            backupCrossSourceMangaLinks = backupCreator.backupCrossSourceMangaLinks(backupOptions),
            // KMK <--
            // KMK --> v0.7.16: Best Version quality signals
            backupMangaSourceQualitySignals = backupCreator.backupMangaSourceQualitySignals(backupOptions),
            // KMK <--
            // KMK --> v0.8.1-fix1: user-selected primary version per confirmed link group
            backupCrossSourceGroupPrimaries = backupCreator.backupCrossSourceGroupPrimaries(backupOptions),
            // KMK <--
            backupCrossSourceIdentityDecisions = backupCreator.backupCrossSourceIdentityDecisions(backupOptions),
            backupAlternateSourceBridges = backupCreator.backupAlternateSourceBridges(backupOptions),
            backupAlternateSourceBridgeMappings = backupCreator.backupAlternateSourceBridgeMappings(backupOptions),
            // KMK <--
        )
        logcat(LogPriority.DEBUG) { "End create backup" }

        // Create the SyncData object
        val syncData = SyncData(
            deviceId = syncPreferences.uniqueDeviceID(),
            backup = backup,
        )

        // Handle sync based on the selected service
        val syncService = when (service) {
            SyncService.SYNCYOMI -> {
                SyncYomiSyncService(
                    context,
                    json,
                    syncPreferences,
                    notifier,
                )
            }

            SyncService.GOOGLE_DRIVE -> {
                GoogleDriveSyncService(context, json, syncPreferences)
            }

            // KMK -->
            SyncService.WEB_DAV -> {
                WebDavSyncService(context, json, syncPreferences, notifier)
            }
            // KMK <--

            else -> {
                logcat(LogPriority.ERROR) { "Invalid sync service type: $service" }
                null
            }
        }

        val result = syncService?.doSync(syncData, syncOptions.tasteProfile) ?: return
        val restoreOrdinary = result.restoreOrdinary &&
            (syncPreferences.lastSyncTimestamp.get() != 0L || databaseManga.isEmpty())
        val tasteProfile = syncOptions.tasteProfile && syncPreferences.tasteProfileSyncEnabled().get()
        val (filteredFavorites, nonFavorites) = if (restoreOrdinary) {
            filterFavoritesAndNonFavorites(result.backup)
        } else {
            emptyList<BackupManga>() to emptyList()
        }
        currentCoroutineContext().ensureActive()
        if (syncOptions.libraryEntries && nonFavorites.isNotEmpty()) updateNonFavorites(nonFavorites)

        val restoreOrdinarySections = filteredFavorites.isNotEmpty()
        val remote = SyncBackupPolicy.forRestore(result.backup, tasteProfile, restoreOrdinarySections)
        val tasteChanged = tasteProfile && SyncBackupPolicy.tasteChanged(backup, remote)
        val options = RestoreOptions(
            appSettings = syncOptions.appSettings && (restoreOrdinarySections || tasteChanged),
            sourceSettings = restoreOrdinarySections && syncOptions.sourceSettings,
            libraryEntries = restoreOrdinarySections && syncOptions.libraryEntries,
            categories = restoreOrdinarySections && syncOptions.categories,
            extensionStores = restoreOrdinarySections && syncOptions.extensionStores,
            savedSearchesFeeds = restoreOrdinarySections && syncOptions.savedSearchesFeeds,
            tasteProfile = tasteProfile && (restoreOrdinarySections || tasteChanged),
            localTracker = false,
        )

        if (!options.canRestore()) {
            syncPreferences.lastSyncTimestamp.set(Date().time)
            notifier.showSyncSuccess("Sync completed successfully")
            return
        }

        val newSyncData = remote.copy(
            backupManga = if (options.libraryEntries) {
                filteredFavorites.onEach { it.dropPartsNotSynced(syncOptions) }
            } else {
                emptyList()
            },
            backupPreferences = remote.backupPreferences.withoutPrivate(syncOptions),
            backupSourcePreferences = remote.backupSourcePreferences.map {
                it.copy(prefs = it.prefs.withoutPrivate(syncOptions))
            },
        )
        val backupUri = writeSyncDataToCache(context, newSyncData)
            ?: throw IOException("Failed to prepare sync data for restore")
        logcat(LogPriority.DEBUG) { "Sync backup cache prepared" }
        currentCoroutineContext().ensureActive()
        if (service == SyncService.GOOGLE_DRIVE) {
            // Commit the queued restore to WorkManager before releasing the Drive connection lock.
            withContext(NonCancellable) {
                BackupRestoreJob.start(context, backupUri, sync = true, options = options).result.await()
            }
        } else {
            BackupRestoreJob.start(context, backupUri, sync = true, options = options)
        }
        syncPreferences.lastSyncTimestamp.set(Date().time)
    }

    // KMK -->
    private fun List<BackupPreference>.withoutPrivate(syncOptions: SyncSettings): List<BackupPreference> {
        return if (syncOptions.privateSettings) this else filterNot { Preference.isPrivate(it.key) }
    }

    /**
     * Drops the parts of a remote entry that this device doesn't sync, so restoring it
     * doesn't overwrite them with the remote device's copy.
     */
    private fun BackupManga.dropPartsNotSynced(syncOptions: SyncSettings) {
        if (!syncOptions.chapters) chapters = emptyList()
        if (!syncOptions.tracking) tracking = emptyList()
        if (!syncOptions.history) history = emptyList()
        if (!syncOptions.customInfo) {
            customTitle = null
            customArtist = null
            customAuthor = null
            customDescription = null
            customGenre = null
            customStatus = 0
            customThumbnailUrl = null
        }
    }
    // KMK <--

    private fun writeSyncDataToCache(context: Context, backup: Backup): Uri? {
        val cacheFile = File(context.cacheDir, "tachiyomi_sync_data.proto.gz")
        return try {
            cacheFile.outputStream().use { output ->
                output.write(ProtoBuf.encodeToByteArray(Backup.serializer(), backup))
                Uri.fromFile(cacheFile)
            }
        } catch (e: IOException) {
            logcat(LogPriority.ERROR) { "Failed to write sync data to cache" }
            null
        }
    }

    /**
     * Retrieves all manga from the local database.
     *
     * @return a list of all manga stored in the database
     */
    private suspend fun getAllMangaFromDB(): List<Manga> {
        return handler.awaitList { mangasQueries.getAllManga(::mapManga) }
    }

    private suspend fun getAllMangaThatNeedsSync(): List<Manga> {
        return handler.awaitList { mangasQueries.getMangasWithFavoriteTimestamp(::mapManga) }
    }

    private suspend fun isMangaDifferent(localManga: Manga, remoteManga: BackupManga): Boolean {
        val localChapters = handler.await {
            chaptersQueries.getChaptersByMangaId(
                localManga.id,
                0,
                // KMK -->
                Manga.CHAPTER_SHOW_NOT_BOOKMARKED,
                Manga.CHAPTER_SHOW_BOOKMARKED,
                // KMK <--
            ).executeAsList()
        }
        val localCategories = getCategories.await(localManga.id).map { it.order }

        if (areChaptersDifferent(localChapters, remoteManga.chapters)) {
            return true
        }

        if (localManga.version != remoteManga.version) {
            return true
        }

        // KMK -->
        // The merge can take the library state from the other side without changing the version
        if (localManga.favorite != remoteManga.favorite) {
            return true
        }
        // KMK <--

        if (localCategories.toSet() != remoteManga.categories.toSet()) {
            return true
        }

        return false
    }

    private fun areChaptersDifferent(localChapters: List<Chapters>, remoteChapters: List<BackupChapter>): Boolean {
        val localChapterMap = localChapters.associateBy { it.url }
        val remoteChapterMap = remoteChapters.associateBy { it.url }

        if (localChapterMap.size != remoteChapterMap.size) {
            return true
        }

        for ((url, localChapter) in localChapterMap) {
            val remoteChapter = remoteChapterMap[url]

            // If a matching remote chapter doesn't exist, or the version numbers are different, consider them different
            if (remoteChapter == null || localChapter.version != remoteChapter.version) {
                return true
            }
        }

        return false
    }

    /**
     * Filters the favorite and non-favorite manga from the backup and checks
     * if the favorite manga is different from the local database.
     * @param backup the Backup object containing the backup data.
     * @return a Pair of lists, where the first list contains different favorite manga
     * and the second list contains non-favorite manga.
     */
    private suspend fun filterFavoritesAndNonFavorites(backup: Backup): Pair<List<BackupManga>, List<BackupManga>> {
        val favorites = mutableListOf<BackupManga>()
        val nonFavorites = mutableListOf<BackupManga>()
        val logTag = "filterFavoritesAndNonFavorites"

        val elapsedTimeMillis = measureTimeMillis {
            val databaseManga = getAllMangaFromDB()
            val localMangaMap = databaseManga.associateBy {
                Pair(it.source, it.url)
            }

            logcat(LogPriority.DEBUG, logTag) { "Starting to filter favorites and non-favorites from backup data." }

            backup.backupManga.forEach { remoteManga ->
                val compositeKey = Pair(remoteManga.source, remoteManga.url)
                val localManga = localMangaMap[compositeKey]
                when {
                    // Checks if the manga is in favorites and needs updating or adding
                    remoteManga.favorite -> {
                        if (localManga == null || isMangaDifferent(localManga, remoteManga)) {
                            favorites.add(remoteManga)
                        }
                    }
                    // Handle non-favorites
                    !remoteManga.favorite -> {
                        nonFavorites.add(remoteManga)
                    }
                }
            }
        }

        val minutes = elapsedTimeMillis / 60000
        val seconds = (elapsedTimeMillis % 60000) / 1000
        logcat(LogPriority.DEBUG, logTag) {
            "Filtering completed in ${minutes}m ${seconds}s. Favorites found: ${favorites.size}, " +
                "Non-favorites found: ${nonFavorites.size}"
        }

        return Pair(favorites, nonFavorites)
    }

    /**
     * Updates the non-favorite manga in the local database with their favorite status from the backup.
     * @param nonFavorites the list of non-favorite BackupManga objects from the backup.
     */
    private suspend fun updateNonFavorites(nonFavorites: List<BackupManga>) {
        val localMangaList = getAllMangaFromDB()

        val localMangaMap = localMangaList.associateBy { Pair(it.source, it.url) }

        nonFavorites.forEach { nonFavorite ->
            val key = Pair(nonFavorite.source, nonFavorite.url)
            localMangaMap[key]?.let { localManga ->
                if (localManga.favorite != nonFavorite.favorite) {
                    val updatedManga = localManga.copy(favorite = nonFavorite.favorite)
                    mangaRestorer.updateManga(updatedManga)
                    // KMK -->
                    // Keep the synced time of the library change rather than the one the trigger stamps
                    nonFavorite.favoriteModifiedAt?.let {
                        handler.await { mangasQueries.setFavoriteModifiedAt(it, localManga.id) }
                    }
                    // KMK <--
                }
            }
        }
    }
}

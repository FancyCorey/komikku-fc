package eu.kanade.tachiyomi.data.sync

import android.content.Context
import android.net.Uri
import eu.kanade.domain.chapter.interactor.HiddenChapters
import eu.kanade.domain.chapter.interactor.PageBookmarks
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.backup.BackupNotifier
import eu.kanade.tachiyomi.data.backup.create.BackupCreator
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.create.creators.withPrivatePreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPageBookmark
import eu.kanade.tachiyomi.data.backup.models.key
import eu.kanade.tachiyomi.data.backup.models.matchBackupCategories
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreJob
import eu.kanade.tachiyomi.data.backup.restore.BackupRestorer
import eu.kanade.tachiyomi.data.backup.restore.RestoreOptions
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import eu.kanade.tachiyomi.data.sync.optional.OptionalSync
import eu.kanade.tachiyomi.data.sync.service.DriveFailure
import eu.kanade.tachiyomi.data.sync.service.DriveIssue
import eu.kanade.tachiyomi.data.sync.service.DriveJournal
import eu.kanade.tachiyomi.data.sync.service.DriveMerge
import eu.kanade.tachiyomi.data.sync.service.DrivePreferences
import eu.kanade.tachiyomi.data.sync.service.DriveTasteMerge
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveService
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveSyncService
import eu.kanade.tachiyomi.data.sync.service.SyncData
import eu.kanade.tachiyomi.data.sync.service.SyncYomiSyncService
import eu.kanade.tachiyomi.data.sync.service.WebDavSyncService
import eu.kanade.tachiyomi.data.sync.service.sameDisplayFlags
import eu.kanade.tachiyomi.data.sync.service.snapshotRow
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.preferenceKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import logcat.logcat
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.Chapters
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.manga.MangaMapper.mapManga
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.model.hasSameRemoteEntry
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
                if (eu.kanade.tachiyomi.BuildConfig.KMK_DRIVE_READ_ONLY) {
                    GoogleDriveSyncService(context, json, syncPreferences).doSync(SyncData(), false)
                } else {
                    syncData(service)
                }
            }
        } else {
            syncData(service)
        }
    }

    private suspend fun syncData(service: SyncService) {
        check(!BackupRestoreJob.hasPendingRestore(context)) { "A backup restore is still pending" }
        // Reset isSyncing in case it was left over or failed syncing during restore.
        handler.await(inTransaction = true) {
            mangasQueries.resetIsSyncing()
            chaptersQueries.resetIsSyncing()
        }

        val syncOptions = syncPreferences.getSyncSettings()
        check(service == SyncService.fromInt(syncPreferences.syncService.get()))
        val extras = if (syncOptions.trackedManga || syncOptions.savedPages) {
            OptionalSync(handler, syncPreferences, syncOptions)
        } else {
            null
        }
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

        syncService?.optional = extras
        val result = if (syncService is GoogleDriveSyncService) {
            syncService.syncCaptured(syncData, syncOptions)
        } else {
            syncService?.doSync(syncData, syncOptions.tasteProfile)
        } ?: return
        check(!BackupRestoreJob.hasPendingRestore(context))
        extras?.finish()
        val review = when {
            extras?.reviewRequired == true -> context.getString(R.string.kmk_tracking_review)
            extras?.trackingDeferred == true -> context.getString(R.string.kmk_tracking_deferred)
            extras?.savedFull == true -> context.getString(R.string.kmk_saved_full)
            else -> null
        }
        if (syncService is GoogleDriveSyncService) {
            val token = checkNotNull(syncService.pendingToken)
            try {
                check(syncPreferences.getSyncSettings() == syncOptions && !BackupRestoreJob.hasPendingRestore(context))
                if (result.restoreOrdinary) {
                    val now = getAllMangaThatNeedsSync().associateBy { it.id }
                    if (now.size != databaseManga.size || databaseManga.any {
                            val current = now[it.id]
                            current == null || current.version != it.version || current.favoriteModifiedAt != it.favoriteModifiedAt
                        }
                    ) {
                        throw DriveFailure(DriveIssue.CONFLICT)
                    }
                    val incoming = if (syncOptions.categories) {
                        DriveMerge.forDevice(result.backup, syncService.previousCategoryNames, backup)
                    } else {
                        result.backup
                    }
                    applyDrive(backup, incoming, syncOptions, backupOptions)
                }
                currentCoroutineContext().ensureActive()
                check(syncPreferences.getSyncSettings() == syncOptions)
                check(DriveJournal(context.noBackupFilesDir).complete(token))
                syncPreferences.lastSyncTimestamp.set(Date().time)
                notifier.showSyncSuccess(review ?: context.getString(R.string.kmk_drive_complete))
            } catch (e: CancellationException) {
                throw e
            } catch (e: DriveFailure) {
                throw e
            } catch (e: Exception) {
                throw notApplied("stopped by ${e::class.simpleName}")
            }
            return
        }
        val restoreOrdinary = result.restoreOrdinary &&
            (syncPreferences.lastSyncTimestamp.get() != 0L || databaseManga.isEmpty())
        val tasteProfile = syncOptions.tasteProfile && syncPreferences.tasteProfileSyncEnabled().get()
        val (filteredFavorites, nonFavorites) = if (restoreOrdinary) {
            filterFavoritesAndNonFavorites(result.backup, syncOptions.chapters)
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
            notifier.showSyncSuccess(review ?: "Sync completed successfully")
            return
        }

        val newSyncData = remote.copy(
            backupManga = if (options.libraryEntries) {
                filteredFavorites.onEach { it.dropPartsNotSynced(syncOptions) }
            } else {
                emptyList()
            },
            backupPreferences = remote.backupPreferences.withPrivatePreferences(syncOptions.privateSettings, appPreferences = true),
            backupSourcePreferences = remote.backupSourcePreferences.map {
                it.copy(prefs = it.prefs.withPrivatePreferences(syncOptions.privateSettings))
            },
        )
        currentCoroutineContext().ensureActive()
        // KMK: each accepted restore owns its input. Wait for enqueue before releasing the Drive lock.
        withContext(NonCancellable) {
            val backupUri = writeSyncDataToCache(context, newSyncData)
                ?: throw IOException("Failed to prepare sync data for restore")
            BackupRestoreJob.enqueueSync(context, backupUri, options)
        }
    }

    // KMK -->
    // KMK: compare the captured rows once. Do not query chapters and categories again for every title.
    private suspend fun applyDrive(local: Backup, accepted: Backup, settings: SyncSettings, capture: BackupOptions) {
        val incoming = SyncBackupPolicy.forRestore(accepted, settings.tasteProfile)
        val changes = driveChanges(local, incoming, settings)
        val remote = incoming.copy(
            backupManga = changes.first.map { it.snapshotRow().apply { dropPartsNotSynced(settings) } },
            backupPreferences = incoming.backupPreferences.withPrivatePreferences(settings.privateSettings, appPreferences = true)
                .filterNot { it.key.startsWith("sync_") || it.key.startsWith("connection_") },
            backupSourcePreferences = incoming.backupSourcePreferences.map {
                it.copy(prefs = it.prefs.withPrivatePreferences(settings.privateSettings))
            },
        )
        val targets = remote.backupCategories.takeIf { settings.categories }.orEmpty()
        val preferences = DrivePreferences.translate(local.backupPreferences, local.backupCategories, targets)
            .associateBy { it.key }
        val changedSettings = DrivePreferences.translate(remote.backupPreferences, targets, targets)
            .filter { DrivePreferences.restorable(preferences[it.key], it) && !DrivePreferences.applied(preferences[it.key], it) }
        val installed = if (settings.sourceSettings && remote.backupSourcePreferences.isNotEmpty()) {
            Injekt.get<SourceManager>().getAll().filterIsInstance<ConfigurableSource>().mapTo(hashSetOf()) { it.preferenceKey() }
        } else {
            emptySet()
        }
        val sources = local.backupSourcePreferences.associateBy { it.sourceKey }
        val changedSources = remote.backupSourcePreferences.mapNotNull { source ->
            if (source.sourceKey !in installed) return@mapNotNull null
            val saved = sources[source.sourceKey]?.prefs.orEmpty().associateBy { it.key }
            source.copy(prefs = source.prefs.filter { it != saved[it.key] }).takeIf { it.prefs.isNotEmpty() }
        }
        val categoryNames = local.backupCategories.mapTo(hashSetOf()) { it.key }
        val options = RestoreOptions(
            libraryEntries = remote.backupManga.isNotEmpty(),
            categories = settings.categories && (
                changedSettings.isNotEmpty() || remote.backupManga.isNotEmpty() || remote.backupCategories.any { it.key !in categoryNames }
                ),
            appSettings = settings.appSettings && changedSettings.isNotEmpty(),
            sourceSettings = settings.sourceSettings && changedSources.isNotEmpty(),
            extensionStores = settings.extensionStores && remote.backupExtensionStores != local.backupExtensionStores,
            savedSearchesFeeds = settings.savedSearchesFeeds && (
                remote.backupSavedSearches != local.backupSavedSearches || remote.backupFeeds != local.backupFeeds
                ),
            tasteProfile = settings.tasteProfile && SyncBackupPolicy.tasteChanged(local, remote),
            localTracker = false,
        )
        val affected = (changes.first + changes.second).mapTo(hashSetOf()) { it.source to it.url }
        suspend fun captureAffected(): Backup {
            val rows = getAllMangaThatNeedsSync().filter { (it.source to it.url) in affected }
            return Backup(
                backupManga = backupCreator.backupMangas(rows, capture.copy(chapters = capture.chapters || capture.history)),
                backupCategories = backupCreator.backupCategories(capture),
            )
        }
        if (affected.isNotEmpty()) {
            val before = captureAffected()
            val captured = local.copy(backupManga = local.backupManga.filter { (it.source to it.url) in affected })
            if (!sameDriveState(before, captured, settings)) throw DriveFailure(DriveIssue.CONFLICT)
        }
        if (options.appSettings && backupCreator.backupAppPreferences(capture).toSet() != local.backupPreferences.toSet()) {
            throw DriveFailure(DriveIssue.CONFLICT)
        }
        if (options.sourceSettings && backupCreator.backupSourcePreferences(capture).associate { it.sourceKey to it.prefs.toSet() } !=
            local.backupSourcePreferences.associate { it.sourceKey to it.prefs.toSet() }
        ) {
            throw DriveFailure(DriveIssue.CONFLICT)
        }
        suspend fun tasteRows() = Backup(
            backupManga = emptyList(),
            backupMangaTastes = backupCreator.backupMangaTastes(capture),
            backupCrossSourceMangaLinks = backupCreator.backupCrossSourceMangaLinks(capture),
        )
        if (options.tasteProfile && DriveTasteMerge.liveRowsDiffer(local, tasteRows())) throw DriveFailure(DriveIssue.CONFLICT)
        if (options.canRestore()) {
            BackupRestorer(
                context,
                BackupNotifier(context),
                isSync = true,
                mangaRestorer = MangaRestorer(isSync = true, resolvedDriveState = true),
            ).applyDrive(
                remote.copy(backupPreferences = changedSettings, backupSourcePreferences = changedSources),
                options,
                onProgress = Injekt.get<eu.kanade.tachiyomi.data.SyncStatus>()::updateProgress,
            )
        }
        if (options.tasteProfile && DriveTasteMerge.liveRowsDiffer(remote, tasteRows())) throw notApplied("ratings or groups")
        if (options.appSettings) {
            val applied = DrivePreferences.translate(
                backupCreator.backupAppPreferences(capture),
                backupCreator.backupCategories(capture),
                targets,
            ).associateBy { it.key }
            val missing = changedSettings.filterNot { DrivePreferences.applied(applied[it.key], it) }
            if (missing.isNotEmpty()) throw notApplied("app settings ${missing.map { it.key }}")
        }
        if (options.sourceSettings) {
            val applied = backupCreator.backupSourcePreferences(capture).associateBy { it.sourceKey }
            for (source in changedSources) {
                val saved = applied[source.sourceKey]?.prefs.orEmpty().associateBy { it.key }
                if (source.prefs.any { saved[it.key] != it }) throw notApplied("source settings")
            }
        }
        if (options.categories) {
            val names = backupCreator.backupCategories(capture).mapTo(hashSetOf()) { it.key }
            if (remote.backupCategories.any { it.key !in names }) throw notApplied("categories")
        }
        if (changes.second.isNotEmpty()) updateNonFavorites(changes.second, local.backupManga.associateBy { it.source to it.url })
        if (affected.isNotEmpty()) {
            val expected = remote.copy(backupManga = changes.first + changes.second)
            driveStateDifference(captureAffected(), expected, settings)?.let { throw notApplied("library: $it") }
        }
    }

    // Says which part didn't match. Never log titles, addresses or values.
    private fun notApplied(part: String): DriveFailure {
        logcat(LogPriority.ERROR) { "Drive changes not applied: $part" }
        return DriveFailure(DriveIssue.APPLY)
    }

    // KMK <--

    private fun writeSyncDataToCache(context: Context, backup: Backup): Uri? {
        val cacheFile = File.createTempFile("kmk_sync_", ".proto.gz", context.cacheDir)
        return try {
            cacheFile.outputStream().use { output ->
                output.write(ProtoBuf.encodeToByteArray(Backup.serializer(), backup))
                Uri.fromFile(cacheFile)
            }
        } catch (e: IOException) {
            cacheFile.delete()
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

    private suspend fun isMangaDifferent(localManga: Manga, remoteManga: BackupManga, syncChapters: Boolean): Boolean {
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

        return syncChapters && remoteManga.hasChapterMarks() && remoteManga.hasNewChapterMarks(
            hidden = HiddenChapters(handler).getUrls(localManga.id),
            pages = PageBookmarks(handler).getForBackup(localManga.id),
        )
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
    private suspend fun filterFavoritesAndNonFavorites(
        backup: Backup,
        syncChapters: Boolean,
    ): Pair<List<BackupManga>, List<BackupManga>> {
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
                        if (localManga == null || isMangaDifferent(localManga, remoteManga, syncChapters)) {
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
    private suspend fun updateNonFavorites(
        nonFavorites: List<BackupManga>,
        captured: Map<Pair<Long, String>, BackupManga>? = null,
    ) {
        val localMangaList = getAllMangaFromDB()

        val localMangaMap = localMangaList.associateBy { Pair(it.source, it.url) }

        nonFavorites.forEach { nonFavorite ->
            val key = Pair(nonFavorite.source, nonFavorite.url)
            localMangaMap[key]?.let { localManga ->
                if (localManga.favorite != nonFavorite.favorite) {
                    // KMK: change only membership. The trigger timestamps first, then preserve the event clock.
                    handler.await(inTransaction = true) {
                        val current = mangasQueries.getMangaById(localManga.id).executeAsOne()
                        val original = captured?.get(key)
                        if (current.version != (original?.version ?: localManga.version) || !current.favorite ||
                            (captured != null && (original?.favorite != true || current.favorite_modified_at != original.favoriteModifiedAt))
                        ) {
                            throw DriveFailure(DriveIssue.CONFLICT)
                        }
                        mangasQueries.applySyncedRemoval(localManga.id)
                        nonFavorite.favoriteModifiedAt?.let { mangasQueries.setFavoriteModifiedAt(it, localManga.id) }
                        mangasQueries.resetIsSyncingForManga(localManga.id)
                    }
                }
            }
        }
    }
}

/** Drops fields this device did not agree to restore. */
internal fun BackupManga.dropPartsNotSynced(syncOptions: SyncSettings) {
    if (!syncOptions.chapters) {
        chapters = emptyList()
        hiddenChapters = emptyList()
        bookmarkedPages = emptyList()
        savesChapterMarks = false
    }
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

internal fun BackupManga.hasChapterMarks(): Boolean = hiddenChapters.isNotEmpty() || bookmarkedPages.isNotEmpty()

internal fun BackupManga.hasNewChapterMarks(
    hidden: Collection<String>,
    pages: Collection<BackupPageBookmark>,
): Boolean = !hidden.containsAll(hiddenChapters) || !pages.containsAll(bookmarkedPages)

// KMK: category order is device-specific. Compare membership by name, not by numeric position.
internal fun driveChanges(local: Backup, remote: Backup, settings: SyncSettings): Pair<List<BackupManga>, List<BackupManga>> {
    if (!settings.libraryEntries) return emptyList<BackupManga>() to emptyList()
    val previous = local.backupManga.associateBy { it.source to it.url }
    // Moving a category into a main category doesn't change which manga are in it.
    val matches = matchBackupCategories(local.backupCategories, remote.backupCategories)
    val here = local.backupCategories.associate { it.order to (matches[it] ?: it).key }
    val there = remote.backupCategories.associate { it.order to it.key }
    val updates = mutableListOf<BackupManga>()
    val removals = mutableListOf<BackupManga>()
    for (row in remote.backupManga) {
        val saved = previous[row.source to row.url]
        if (!row.favorite) {
            if (saved?.favorite == true && row.favoriteModifiedAt != null) removals.add(row)
            continue
        }
        if (saved == null || !saved.favorite || saved.version != row.version ||
            saved.notes != row.notes || !saved.memo.contentEquals(row.memo) ||
            !saved.sameDisplayFlags(row) ||
            saved.favoriteModifiedAt != row.favoriteModifiedAt ||
            (settings.categories && saved.categories.mapNotNull { here[it] }.toSet() != row.categories.mapNotNull { there[it] }.toSet()) ||
            (settings.tracking && !tracksApplied(saved, row)) ||
            (settings.history && saved.history != row.history) ||
            (settings.chapters && driveChaptersChanged(saved.chapters, row.chapters)) ||
            (settings.chapters && row.savesChapterMarks && saved.hiddenChapters.toSet() != row.hiddenChapters.toSet()) ||
            (settings.chapters && row.savesChapterMarks && saved.bookmarkedPages.toSet() != row.bookmarkedPages.toSet())
        ) {
            updates.add(row)
        }
    }
    return updates to removals
}

private fun driveChaptersChanged(saved: List<BackupChapter>, incoming: List<BackupChapter>): Boolean {
    if (saved.size != incoming.size) return true
    val byUrl = saved.associateBy { it.url }
    return incoming.any { row ->
        val prior = byUrl[row.url]
        prior == null || prior.version != row.version || prior.read != row.read || prior.bookmark != row.bookmark ||
            prior.lastPageRead != row.lastPageRead || !prior.memo.contentEquals(row.memo)
    }
}

internal fun sameDriveState(actual: Backup, expected: Backup, settings: SyncSettings): Boolean =
    driveStateDifference(actual, expected, settings) == null

/** The first part of the library that differs, or null when everything matches. */
internal fun driveStateDifference(actual: Backup, expected: Backup, settings: SyncSettings): String? {
    val rows = actual.backupManga.associateBy { it.source to it.url }
    if (rows.size != expected.backupManga.size) return "number of manga"
    val here = actual.backupCategories.associate { it.order to it.key }
    val there = expected.backupCategories.associate { it.order to it.key }
    for (row in expected.backupManga) {
        val saved = rows[row.source to row.url] ?: return "missing manga"
        if (saved.favorite != row.favorite) return "in library"
        if (!row.favorite) continue
        if (!saved.sameDisplayFlags(row)) return "display options"
        if (saved.notes != row.notes || !saved.memo.contentEquals(row.memo)) return "notes"
        if (settings.categories &&
            saved.categories.mapNotNull { here[it] }.toSet() != row.categories.mapNotNull { there[it] }.toSet()
        ) {
            return "categories"
        }
        if (settings.chapters) {
            if (row.savesChapterMarks &&
                (
                    !saved.savesChapterMarks || saved.hiddenChapters.toSet() != row.hiddenChapters.toSet() ||
                        saved.bookmarkedPages.toSet() != row.bookmarkedPages.toSet()
                    )
            ) {
                return "hidden chapters or bookmarked pages"
            }
            val chapters = saved.chapters.associateBy { it.url }
            for (item in row.chapters) {
                val chapter = chapters[item.url] ?: return "missing chapter"
                if (chapter.bookmark != item.bookmark || chapter.read != item.read ||
                    chapter.lastPageRead != item.lastPageRead || !chapter.memo.contentEquals(item.memo)
                ) {
                    return "chapter progress"
                }
            }
        }
        if (settings.tracking && !tracksApplied(saved, row)) return "tracking"
        if (settings.history) {
            val history = saved.history.associateBy { it.url }
            val available = if (row.history.isEmpty()) emptySet() else saved.chapters.mapTo(hashSetOf()) { it.url }
            for (entry in row.history) {
                // History can sync independently. A missing chapter has no local foreign key yet.
                if (entry.url !in available && entry.url !in history) continue
                val record = history[entry.url] ?: return "missing history"
                if (record.lastRead < entry.lastRead || record.readDuration < entry.readDuration) return "history"
            }
        }
    }
    return null
}

private fun tracksApplied(saved: BackupManga, incoming: BackupManga): Boolean {
    if (incoming.tracking.isEmpty()) return true
    val tracks = saved.tracking.associateBy { it.syncId }
    return incoming.tracking.all { item ->
        val track = tracks[item.syncId]
        track != null && track.getTrackImpl().hasSameRemoteEntry(item.getTrackImpl()) &&
            track.lastChapterRead >= item.lastChapterRead
    }
}

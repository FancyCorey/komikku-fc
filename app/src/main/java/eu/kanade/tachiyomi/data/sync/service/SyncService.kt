package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupAlternateSourceBridge
import eu.kanade.tachiyomi.data.backup.models.BackupAlternateSourceBridgeMapping
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceGroupPrimary
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceIdentityDecision
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceMangaLink
import eu.kanade.tachiyomi.data.backup.models.BackupDisabledRecommendationSource
import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupMangaTaste
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSavedSearch
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BackupTagAlias
import eu.kanade.tachiyomi.data.backup.models.BackupTagTaste
import eu.kanade.tachiyomi.data.backup.models.alignCategories
import eu.kanade.tachiyomi.data.backup.models.key
import eu.kanade.tachiyomi.data.backup.restore.restorers.AlternateSourceBridgeBackupPolicy
import eu.kanade.tachiyomi.data.backup.restore.restorers.CrossSourceGroupPrimaryRestorePolicy
import eu.kanade.tachiyomi.data.backup.restore.restorers.CrossSourceIdentityBackupPolicy
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import eu.kanade.tachiyomi.data.sync.hasChapterMarks
import eu.kanade.tachiyomi.data.sync.hasNewChapterMarks
import eu.kanade.tachiyomi.data.sync.optional.OptionalSync
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import logcat.logcat
import tachiyomi.domain.taste.model.CrossSourceRecordKey

@Serializable
data class SyncData(
    val deviceId: String = "",
    val backup: Backup? = null,
)

data class SyncResult(val backup: Backup, val restoreOrdinary: Boolean)

internal data class SyncRemoteSnapshot(
    val backup: Backup,
    val mergeOrdinary: Boolean,
    val revision: String?,
)

abstract class SyncService(
    val context: Context,
    val json: Json,
    val syncPreferences: SyncPreferences,
) {
    internal var optional: OptionalSync? = null

    abstract suspend fun doSync(syncData: SyncData, tasteProfile: Boolean): SyncResult?

    internal suspend fun transfer(
        syncData: SyncData,
        tasteProfile: Boolean,
        remote: SyncRemoteSnapshot?,
        push: suspend (SyncData, String?) -> Unit,
    ): SyncResult {
        val local = SyncBackupPolicy.outgoing(checkNotNull(syncData.backup), tasteProfile)
        val previous = remote?.backup
        val mergeOrdinary = remote?.mergeOrdinary == true
        val merged = if (mergeOrdinary) mergeOrdinaryData(local, checkNotNull(previous)) else local
        // Marks follow the library rows chosen by ordinary sync. A remote-only mark never
        // brings back a title excluded by the normal same-device path.
        val hasMarkData = local.backupManga.any { it.savesChapterMarks || it.hasChapterMarks() } ||
            previous?.backupManga.orEmpty().any { it.savesChapterMarks || it.hasChapterMarks() }
        val syncChapters = hasMarkData && syncPreferences.getSyncSettings().chapters
        val localRows = if (hasMarkData) local.backupManga.associateBy { it.source to it.url } else emptyMap()
        val remoteRows = if (hasMarkData) previous?.backupManga.orEmpty().associateBy { it.source to it.url } else emptyMap()
        // An unchanged ETag can be our own upload from before a local restore finished.
        val restoreMarks = !mergeOrdinary && syncChapters && localRows.any { (key, row) ->
            row.favorite && remoteRows[key]?.hasNewChapterMarks(row.hiddenChapters, row.bookmarkedPages) == true
        }
        val ordinary = if (hasMarkData) {
            merged.copy(
                backupManga = merged.backupManga.map { row ->
                    val key = row.source to row.url
                    row.withMergedChapterMarks(localRows[key].takeIf { syncChapters }, remoteRows[key])
                },
            )
        } else {
            merged
        }
        val taste = if (tasteProfile && previous != null) mergeTasteData(local, previous) else local
        val upload = SyncBackupPolicy.withRemoteSections(ordinary, previous, taste, tasteProfile)
        // A run started with consent may have spent time waiting for the remote read.
        check(!tasteProfile || syncPreferences.tasteProfileSyncEnabled().get()) { "Taste profile sync was turned off" }
        currentCoroutineContext().ensureActive()
        // KMK: Drive prepares at its conditional write, after journal reconciliation.
        val wire = if (this is GoogleDriveSyncService) upload else optional?.prepare(upload, previous) ?: upload
        check(!hasMarkData || syncChapters == syncPreferences.getSyncSettings().chapters)
        push(syncData.copy(backup = wire), remote?.revision)
        return SyncResult(upload, mergeOrdinary || restoreMarks)
    }

    // HTTP sync has no common base for marks. An absent mark can be an older or incomplete capture.
    private fun BackupManga.withMergedChapterMarks(local: BackupManga?, remote: BackupManga?): BackupManga {
        val hidden = (local?.hiddenChapters.orEmpty() + remote?.hiddenChapters.orEmpty()).distinct()
        val pages = (local?.bookmarkedPages.orEmpty() + remote?.bookmarkedPages.orEmpty()).distinct()
        val saves = local?.savesChapterMarks == true || remote?.savesChapterMarks == true
        val missingParents = if ((hidden.isNotEmpty() || pages.isNotEmpty()) && remote != null) {
            val markedUrls = hidden.toHashSet()
            pages.mapTo(markedUrls) { it.url }
            val existingUrls = chapters.mapTo(hashSetOf()) { it.url }
            remote.chapters.filter { it.url in markedUrls && it.url !in existingUrls }
        } else {
            emptyList()
        }
        if (missingParents.isEmpty() && hidden == hiddenChapters && pages == bookmarkedPages && saves == savesChapterMarks) return this
        return snapshotRow().apply {
            chapters = chapters + missingParents
            hiddenChapters = hidden
            bookmarkedPages = pages
            savesChapterMarks = saves
        }
    }

    // KMK: preserve the existing section owners without exposing retry inputs to the mutable legacy merge.
    internal fun driveSections(local: Backup, remote: Backup, tasteProfile: Boolean): Backup {
        fun Backup.sections() = copy(
            backupManga = emptyList(),
            backupPreferences = emptyList(),
            backupSourcePreferences = emptyList(),
        )
        val ordinary = mergeOrdinaryData(local.sections(), remote.sections())
        val taste = if (tasteProfile) mergeTasteData(local, remote) else null
        return SyncBackupPolicy.withRemoteSections(ordinary, remote, taste, tasteProfile)
    }

    private fun mergeOrdinaryData(localBackup: Backup, remoteBackup: Backup): Backup {
        // KMK: agree on where each category belongs, then match them by main category and name
        val aligned = alignCategories(null, localBackup, remoteBackup)
        val local = aligned.local
        val remote = aligned.remote
        val mergedCategoriesList =
            mergeCategoriesLists(local.backupCategories, remote.backupCategories)

        val mergedMangaList = mergeMangaLists(
            local.backupManga,
            remote.backupManga,
            local.backupCategories,
            remote.backupCategories,
            mergedCategoriesList,
        )

        val mergedSourcesList =
            mergeSourcesLists(local.backupSources, remote.backupSources)
        val mergedPreferencesList =
            mergePreferencesLists(local.backupPreferences, remote.backupPreferences)
        val mergedSourcePreferencesList = mergeSourcePreferencesLists(
            local.backupSourcePreferences,
            remote.backupSourcePreferences,
        )

        // SY -->
        val mergedSavedSearchesList = mergeSavedSearchesLists(
            local.backupSavedSearches,
            remote.backupSavedSearches,
        )
        // SY <--

        // KMK -->
        val mergedFeedsList = mergeFeedsLists(
            local.backupFeeds,
            remote.backupFeeds,
        )
        return Backup(
            backupManga = mergedMangaList,
            backupCategories = mergedCategoriesList,
            backupSources = mergedSourcesList,
            backupPreferences = mergedPreferencesList,
            backupSourcePreferences = mergedSourcePreferencesList,
            backupExtensionStores = (remote.backupExtensionStores + local.backupExtensionStores).distinctBy { it.indexUrl },
            backupSavedSearches = mergedSavedSearchesList,
            backupFeeds = mergedFeedsList,
        )
    }

    private fun mergeTasteData(local: Backup, remote: Backup): Backup {
        val mergedMangaTastes = mergeMangaTasteLists(
            local.backupMangaTastes,
            remote.backupMangaTastes,
        )
        val mergedTagTastes = mergeTagTasteLists(
            local.backupTagTastes,
            remote.backupTagTastes,
        )
        val mergedTagAliases = (
            local.backupTagAliases +
                remote.backupTagAliases
            ).distinctBy { it.alias.lowercase().trim() }
        val mergedDisabledRecSources = (
            local.backupDisabledRecommendationSources +
                remote.backupDisabledRecommendationSources
            ).distinctBy { it.sourceId }
        // KMK --> v0.7.0: Phase 4 – merge cross-source link groups; prefer newer updatedAt per (source, url)
        val mergedCrossSourceLinks = mergeCrossSourceMangaLinks(
            local.backupCrossSourceMangaLinks,
            remote.backupCrossSourceMangaLinks,
        )
        // KMK <--
        // KMK --> v0.8.1-fix1: merge user-selected primary versions; prefer newer updatedAt per groupId
        val mergedCrossSourceGroupPrimaries = mergeCrossSourceGroupPrimaries(
            local.backupCrossSourceGroupPrimaries,
            remote.backupCrossSourceGroupPrimaries,
        )
        // KMK <--
        val mergedCrossSourceIdentityDecisions = mergeCrossSourceIdentityDecisionsPure(
            local.backupCrossSourceIdentityDecisions,
            remote.backupCrossSourceIdentityDecisions,
            System.currentTimeMillis(),
        )
        val mergedAlternateSourceBridges = mergeAlternateSourceBridgesPure(
            local.backupAlternateSourceBridges,
            remote.backupAlternateSourceBridges,
            local.backupAlternateSourceBridgeMappings,
            remote.backupAlternateSourceBridgeMappings,
            System.currentTimeMillis(),
        )
        // KMK <--

        val quality = (local.backupMangaSourceQualitySignals + remote.backupMangaSourceQualitySignals)
            .groupBy { Triple(it.originSourceId, it.originUrl, it.selectedSourceId) }
            .values.map { rows -> rows.maxBy { it.selectedAt } }
        return Backup(
            backupManga = emptyList(),
            backupMangaTastes = mergedMangaTastes,
            backupTagTastes = mergedTagTastes,
            backupTagAliases = mergedTagAliases,
            backupDisabledRecommendationSources = mergedDisabledRecSources,
            backupCrossSourceMangaLinks = mergedCrossSourceLinks,
            backupMangaSourceQualitySignals = quality,
            backupCrossSourceGroupPrimaries = mergedCrossSourceGroupPrimaries,
            backupCrossSourceIdentityDecisions = mergedCrossSourceIdentityDecisions,
            backupAlternateSourceBridges = mergedAlternateSourceBridges.bridges,
            backupAlternateSourceBridgeMappings = mergedAlternateSourceBridges.mappings,
        )
    }

    /**
     * Merges two lists of BackupManga objects, selecting the most recent manga based on the lastModifiedAt value.
     * If lastModifiedAt is null for a manga, it treats that manga as the oldest possible for comparison purposes.
     * This function is designed to reconcile local and remote manga lists, ensuring the most up-to-date manga is retained.
     *
     * @param localMangaList The list of local BackupManga objects or null.
     * @param remoteMangaList The list of remote BackupManga objects or null.
     * @return A list of BackupManga objects, each representing the most recent version of the manga from either local or remote sources.
     */
    private fun mergeMangaLists(
        localMangaList: List<BackupManga>?,
        remoteMangaList: List<BackupManga>?,
        localCategories: List<BackupCategory>,
        remoteCategories: List<BackupCategory>,
        mergedCategories: List<BackupCategory>,
    ): List<BackupManga> {
        val logTag = "MergeMangaLists"

        val localMangaListSafe = localMangaList.orEmpty()
        val remoteMangaListSafe = remoteMangaList.orEmpty()

        logcat(LogPriority.DEBUG, logTag) {
            "Starting merge. Local list size: ${localMangaListSafe.size}, Remote list size: ${remoteMangaListSafe.size}"
        }

        fun mangaCompositeKey(manga: BackupManga): String {
            return "${manga.source}|${manga.url}"
        }

        // Create maps using composite keys
        val localMangaMap = localMangaListSafe.associateBy { mangaCompositeKey(it) }
        val remoteMangaMap = remoteMangaListSafe.associateBy { mangaCompositeKey(it) }

        val localCategoriesMapByOrder = localCategories.associateBy { it.order }
        val remoteCategoriesMapByOrder = remoteCategories.associateBy { it.order }
        val mergedCategoriesMapByName = mergedCategories.associateBy { it.key }

        fun updateCategories(theManga: BackupManga, theMap: Map<Long, BackupCategory>) {
            theManga.categories = theManga.categories.mapNotNull {
                theMap[it]?.let { category ->
                    mergedCategoriesMapByName[category.key]?.order
                }
            }
        }

        logcat(LogPriority.DEBUG, logTag) {
            "Starting merge. Local list size: ${localMangaListSafe.size}, Remote list size: ${remoteMangaListSafe.size}"
        }

        val mergedList = (localMangaMap.keys + remoteMangaMap.keys).distinct().mapNotNull { compositeKey ->
            val local = localMangaMap[compositeKey]
            val remote = remoteMangaMap[compositeKey]

            // New version comparison logic
            when {
                local != null && remote == null -> {
                    updateCategories(local, localCategoriesMapByOrder)
                    local
                }
                local == null && remote != null -> {
                    updateCategories(remote, remoteCategoriesMapByOrder)
                    remote
                }
                local != null && remote != null -> {
                    // Compare versions to decide which manga to keep
                    val merged = if (local.version >= remote.version) {
                        logcat(LogPriority.DEBUG, logTag) { "Keeping local manga version with merged chapters" }
                        local.chapters = mergeChapters(local.chapters, remote.chapters)
                        updateCategories(local, localCategoriesMapByOrder)
                        local
                    } else {
                        logcat(LogPriority.DEBUG, logTag) { "Keeping remote manga version with merged chapters" }
                        remote.chapters = mergeChapters(local.chapters, remote.chapters)
                        updateCategories(remote, remoteCategoriesMapByOrder)
                        remote
                    }
                    // KMK -->
                    // A library update bumps the version of an entry without touching its library state, so the
                    // version alone can undo an add or a removal made later on the other device. Take the
                    // library state from the side that changed it last.
                    val (other, otherCategoriesMap) = if (merged === local) {
                        remote to remoteCategoriesMapByOrder
                    } else {
                        local to localCategoriesMapByOrder
                    }
                    if ((other.favoriteModifiedAt ?: 0L) > (merged.favoriteModifiedAt ?: 0L)) {
                        logcat(LogPriority.DEBUG, logTag) {
                            "Taking the library state from the side that changed it last"
                        }
                        merged.favorite = other.favorite
                        merged.favoriteModifiedAt = other.favoriteModifiedAt
                        merged.dateAdded = other.dateAdded
                        updateCategories(other, otherCategoriesMap)
                        merged.categories = other.categories
                    }
                    merged
                    // KMK <--
                }
                else -> null // No manga found for key
            }
        }

        // Counting favorites and non-favorites
        val (favorites, nonFavorites) = mergedList.partition { it.favorite }

        logcat(LogPriority.DEBUG, logTag) {
            "Merge completed. Total merged manga: ${mergedList.size}, Favorites: ${favorites.size}, " +
                "Non-Favorites: ${nonFavorites.size}"
        }

        return mergedList
    }

/**
     * Merges two lists of BackupChapter objects, selecting the most recent chapter based on the lastModifiedAt value.
     * If lastModifiedAt is null for a chapter, it treats that chapter as the oldest possible for comparison purposes.
     * This function is designed to reconcile local and remote chapter lists, ensuring the most up-to-date chapter is retained.
     *
     * @param localChapters The list of local BackupChapter objects.
     * @param remoteChapters The list of remote BackupChapter objects.
     * @return A list of BackupChapter objects, each representing the most recent version of the chapter from either local or remote sources.
     *
     * - This function is used in scenarios where local and remote chapter lists need to be synchronized.
     * - It iterates over the union of the URLs from both local and remote chapters.
     * - For each URL, it compares the corresponding local and remote chapters based on the lastModifiedAt value.
     * - If only one source (local or remote) has the chapter for a URL, that chapter is used.
     * - If both sources have the chapter, the one with the more recent lastModifiedAt value is chosen.
     * - If lastModifiedAt is null or missing, the chapter is considered the oldest for safety, ensuring that any chapter with a valid timestamp is preferred.
     * - The resulting list contains the most recent chapters from the combined set of local and remote chapters.
     */
    private fun mergeChapters(
        localChapters: List<BackupChapter>,
        remoteChapters: List<BackupChapter>,
    ): List<BackupChapter> {
        val logTag = "MergeChapters"

        fun chapterCompositeKey(chapter: BackupChapter): String {
            return chapter.url
        }

        val localChapterMap = localChapters.associateBy { chapterCompositeKey(it) }
        val remoteChapterMap = remoteChapters.associateBy { chapterCompositeKey(it) }

        logcat(LogPriority.DEBUG, logTag) {
            "Starting chapter merge. Local chapters: ${localChapters.size}, Remote chapters: ${remoteChapters.size}"
        }

        // Merge both chapter maps based on version numbers
        val mergedChapters = (localChapterMap.keys + remoteChapterMap.keys).distinct().mapNotNull { compositeKey ->
            val localChapter = localChapterMap[compositeKey]
            val remoteChapter = remoteChapterMap[compositeKey]

            logcat(LogPriority.DEBUG, logTag) {
                "Processing chapter merge candidate. Local chapter: ${localChapter != null}, " +
                    "Remote chapter: ${remoteChapter != null}"
            }

            when {
                localChapter != null && remoteChapter == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Keeping local chapter" }
                    localChapter
                }
                localChapter == null && remoteChapter != null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Taking remote chapter" }
                    remoteChapter
                }
                localChapter != null && remoteChapter != null -> {
                    // Use version number to decide which chapter to keep
                    val chosenChapter = if (localChapter.version >= remoteChapter.version) {
                        // If there mare more chapter on remote, local sourceOrder will need to be updated to maintain correct source order.
                        if (localChapters.size < remoteChapters.size) {
                            localChapter.sourceOrder = remoteChapter.sourceOrder
                        }
                        localChapter
                    } else {
                        remoteChapter
                    }
                    logcat(LogPriority.DEBUG, logTag) {
                        "Merging chapter; selected=${if (localChapter.version >= remoteChapter.version) "Local" else "Remote"}"
                    }
                    chosenChapter
                }
                else -> {
                    logcat(LogPriority.DEBUG, logTag) { "No chapter merge candidate available; skipping" }
                    null
                }
            }
        }

        logcat(LogPriority.DEBUG, logTag) { "Chapter merge completed. Total merged chapters: ${mergedChapters.size}" }

        return mergedChapters
    }

    /**
     * Merges two lists of SyncCategory objects, prioritizing the category with the most recent order value.
     *
     * @param localCategoriesList The list of local SyncCategory objects.
     * @param remoteCategoriesList The list of remote SyncCategory objects.
     * @return The merged list of SyncCategory objects.
     */
    private fun mergeCategoriesLists(
        localCategoriesList: List<BackupCategory>?,
        remoteCategoriesList: List<BackupCategory>?,
    ): List<BackupCategory> {
        if (localCategoriesList == null) return remoteCategoriesList ?: emptyList()
        if (remoteCategoriesList == null) return localCategoriesList
        val localCategoriesMap = localCategoriesList.associateBy { it.key }
        val remoteCategoriesMap = remoteCategoriesList.associateBy { it.key }

        val mergedCategoriesMap = mutableMapOf<String, BackupCategory>()

        localCategoriesMap.forEach { (name, localCategory) ->
            val remoteCategory = remoteCategoriesMap[name]
            if (remoteCategory != null) {
                // Compare and merge local and remote categories
                val mergedCategory = if (localCategory.order > remoteCategory.order) {
                    localCategory
                } else {
                    remoteCategory
                }
                mergedCategoriesMap[name] = mergedCategory
            } else {
                // If the category is only in the local list, add it to the merged list
                mergedCategoriesMap[name] = localCategory
            }
        }

        // Add any categories from the remote list that are not in the local list
        remoteCategoriesMap.forEach { (name, remoteCategory) ->
            if (!mergedCategoriesMap.containsKey(name)) {
                mergedCategoriesMap[name] = remoteCategory
            }
        }

        return mergedCategoriesMap.values.toList()
    }

    private fun mergeSourcesLists(
        localSources: List<BackupSource>?,
        remoteSources: List<BackupSource>?,
    ): List<BackupSource> {
        val logTag = "MergeSources"

        // Create maps using sourceId as key
        val localSourceMap = localSources?.associateBy { it.sourceId } ?: emptyMap()
        val remoteSourceMap = remoteSources?.associateBy { it.sourceId } ?: emptyMap()

        logcat(LogPriority.DEBUG, logTag) {
            "Starting source merge. Local sources: ${localSources?.size}, Remote sources: ${remoteSources?.size}"
        }

        // Merge both source maps
        val mergedSources = (localSourceMap.keys + remoteSourceMap.keys).distinct().mapNotNull { sourceId ->
            val localSource = localSourceMap[sourceId]
            val remoteSource = remoteSourceMap[sourceId]

            logcat(LogPriority.DEBUG, logTag) {
                "Processing source merge candidate. Local source: ${localSource != null}, " +
                    "Remote source: ${remoteSource != null}"
            }

            when {
                localSource != null && remoteSource == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using local source" }
                    localSource
                }
                remoteSource != null && localSource == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using remote source" }
                    remoteSource
                }
                else -> {
                    logcat(LogPriority.DEBUG, logTag) { "Remote and local source entries conflict; skipping" }
                    null
                }
            }
        }

        logcat(LogPriority.DEBUG, logTag) { "Source merge completed. Total merged sources: ${mergedSources.size}" }

        return mergedSources
    }

    private fun mergePreferencesLists(
        localPreferences: List<BackupPreference>?,
        remotePreferences: List<BackupPreference>?,
    ): List<BackupPreference> {
        val logTag = "MergePreferences"

        // Create maps using key as the unique identifier
        val localPreferencesMap = localPreferences?.associateBy { it.key } ?: emptyMap()
        val remotePreferencesMap = remotePreferences?.associateBy { it.key } ?: emptyMap()

        logcat(LogPriority.DEBUG, logTag) {
            "Starting preferences merge. Local preferences: ${localPreferences?.size}, " +
                "Remote preferences: ${remotePreferences?.size}"
        }

        // Merge both preferences maps
        val mergedPreferences = (localPreferencesMap.keys + remotePreferencesMap.keys).distinct().mapNotNull { key ->
            val localPreference = localPreferencesMap[key]
            val remotePreference = remotePreferencesMap[key]

            logcat(LogPriority.DEBUG, logTag) {
                "Processing preference merge candidate. Local preference: ${localPreference != null}, " +
                    "Remote preference: ${remotePreference != null}"
            }

            when {
                localPreference != null && remotePreference == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using local preference" }
                    localPreference
                }
                remotePreference != null && localPreference == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using remote preference" }
                    remotePreference
                }
                else -> {
                    logcat(LogPriority.DEBUG, logTag) { "Both remote and local preferences exist; skipping" }
                    null
                }
            }
        }

        logcat(LogPriority.DEBUG, logTag) {
            "Preferences merge completed. Total merged preferences: ${mergedPreferences.size}"
        }

        return mergedPreferences
    }

    private fun mergeSourcePreferencesLists(
        localPreferences: List<BackupSourcePreferences>?,
        remotePreferences: List<BackupSourcePreferences>?,
    ): List<BackupSourcePreferences> {
        val logTag = "MergeSourcePreferences"

        // Create maps using sourceKey as the unique identifier
        val localPreferencesMap = localPreferences?.associateBy { it.sourceKey } ?: emptyMap()
        val remotePreferencesMap = remotePreferences?.associateBy { it.sourceKey } ?: emptyMap()

        logcat(LogPriority.DEBUG, logTag) {
            "Starting source preferences merge. Local source preferences: ${localPreferences?.size}, " +
                "Remote source preferences: ${remotePreferences?.size}"
        }

        // Merge both source preferences maps
        val mergedSourcePreferences = (localPreferencesMap.keys + remotePreferencesMap.keys).distinct()
            .mapNotNull { sourceKey ->
                val localSourcePreference = localPreferencesMap[sourceKey]
                val remoteSourcePreference = remotePreferencesMap[sourceKey]

                logcat(LogPriority.DEBUG, logTag) {
                    "Processing source preference merge candidate. " +
                        "Local source preference: ${localSourcePreference != null}, " +
                        "Remote source preference: ${remoteSourcePreference != null}"
                }

                when {
                    localSourcePreference != null && remoteSourcePreference == null -> {
                        logcat(LogPriority.DEBUG, logTag) { "Using local source preference" }
                        localSourcePreference
                    }
                    remoteSourcePreference != null && localSourcePreference == null -> {
                        logcat(LogPriority.DEBUG, logTag) { "Using remote source preference" }
                        remoteSourcePreference
                    }
                    localSourcePreference != null && remoteSourcePreference != null -> {
                        // Merge the individual preferences within the source preferences
                        val mergedPrefs =
                            mergeIndividualPreferences(localSourcePreference.prefs, remoteSourcePreference.prefs)
                        BackupSourcePreferences(sourceKey, mergedPrefs)
                    }
                    else -> null
                }
            }

        logcat(LogPriority.DEBUG, logTag) {
            "Source preferences merge completed. Total merged source preferences: ${mergedSourcePreferences.size}"
        }

        return mergedSourcePreferences
    }

    private fun mergeIndividualPreferences(
        localPrefs: List<BackupPreference>,
        remotePrefs: List<BackupPreference>,
    ): List<BackupPreference> {
        val mergedPrefsMap = (localPrefs + remotePrefs).associateBy { it.key }
        return mergedPrefsMap.values.toList()
    }

    // SY -->
    private fun mergeSavedSearchesLists(
        localSearches: List<BackupSavedSearch>?,
        remoteSearches: List<BackupSavedSearch>?,
    ): List<BackupSavedSearch> {
        val logTag = "MergeSavedSearches"

        // Define a function to create a composite key from a BackupSavedSearch
        fun searchCompositeKey(search: BackupSavedSearch): String {
            return "${search.name}|${search.source}"
        }

        // Create maps using the composite key
        val localSearchMap = localSearches?.associateBy { searchCompositeKey(it) } ?: emptyMap()
        val remoteSearchMap = remoteSearches?.associateBy { searchCompositeKey(it) } ?: emptyMap()

        logcat(LogPriority.DEBUG, logTag) {
            "Starting saved searches merge. Local saved searches: ${localSearches?.size}, " +
                "Remote saved searches: ${remoteSearches?.size}"
        }

        // Merge both saved searches maps
        val mergedSearches = (localSearchMap.keys + remoteSearchMap.keys).distinct().mapNotNull { compositeKey ->
            val localSearch = localSearchMap[compositeKey]
            val remoteSearch = remoteSearchMap[compositeKey]

            logcat(LogPriority.DEBUG, logTag) {
                "Processing saved-search merge candidate. Local search: ${localSearch != null}, " +
                    "Remote search: ${remoteSearch != null}"
            }

            when {
                localSearch != null && remoteSearch == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using local saved search" }
                    localSearch
                }
                remoteSearch != null && localSearch == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using remote saved search" }
                    remoteSearch
                }

                else -> {
                    logcat(LogPriority.DEBUG, logTag) { "No saved-search merge candidate available; skipping" }
                    null
                }
            }
        }

        logcat(LogPriority.DEBUG, logTag) {
            "Saved searches merge completed. Total merged saved searches: ${mergedSearches.size}"
        }

        return mergedSearches
    }
    // SY <--

    // KMK -->
    /**
     * Merges feed lists using a composite key; local entries take precedence on collision.
     * BackupFeed has no timestamp so we prefer local over remote for identical keys.
     */
    private fun mergeFeedsLists(
        localFeeds: List<BackupFeed>?,
        remoteFeeds: List<BackupFeed>?,
    ): List<BackupFeed> {
        fun feedKey(feed: BackupFeed): String =
            "${feed.source}|${feed.global}|${feed.savedSearch?.name ?: ""}|" +
                "${feed.savedSearch?.query ?: ""}|${feed.savedSearch?.filterList ?: "[]"}"

        val localMap = localFeeds.orEmpty().associateBy { feedKey(it) }
        val remoteMap = remoteFeeds.orEmpty().associateBy { feedKey(it) }
        return (localMap.keys + remoteMap.keys).distinct().map { key ->
            // Prefer local entry; fall back to remote if local is absent
            localMap[key] ?: remoteMap[key]!!
        }
    }

    /**
     * Merges manga taste ratings, keeping the most recently updated entry per (source, url).
     * Keyed on source|url because manga row IDs are device-local.
     */
    private fun mergeMangaTasteLists(
        localTastes: List<BackupMangaTaste>?,
        remoteTastes: List<BackupMangaTaste>?,
    ): List<BackupMangaTaste> {
        fun tasteCompositeKey(taste: BackupMangaTaste): String = "${taste.source}|${taste.url}"

        val localMap = localTastes.orEmpty().associateBy { tasteCompositeKey(it) }
        val remoteMap = remoteTastes.orEmpty().associateBy { tasteCompositeKey(it) }

        return (localMap.keys + remoteMap.keys).map { key ->
            val local = localMap[key]
            val remote = remoteMap[key]
            when {
                local == null -> remote!!
                remote == null -> local
                else -> if (local.updatedAt >= remote.updatedAt) local else remote
            }
        }
    }

    /**
     * Merges tag preferences, keeping the most recently updated entry per tag name.
     */
    private fun mergeTagTasteLists(
        localTags: List<BackupTagTaste>?,
        remoteTags: List<BackupTagTaste>?,
    ): List<BackupTagTaste> {
        fun tagKey(tag: BackupTagTaste): String = tag.displayName.lowercase().trim()

        val localMap = localTags.orEmpty().associateBy { tagKey(it) }
        val remoteMap = remoteTags.orEmpty().associateBy { tagKey(it) }

        return (localMap.keys + remoteMap.keys).map { key ->
            val local = localMap[key]
            val remote = remoteMap[key]
            when {
                local == null -> remote!!
                remote == null -> local
                else -> if (local.updatedAt >= remote.updatedAt) local else remote
            }
        }
    }

    // KMK --> v0.7.0: Phase 4 – merge cross-source link groups; prefer newer updatedAt per (source, url)
    private fun mergeCrossSourceMangaLinks(
        localLinks: List<BackupCrossSourceMangaLink>?,
        remoteLinks: List<BackupCrossSourceMangaLink>?,
    ): List<BackupCrossSourceMangaLink> {
        fun linkKey(link: BackupCrossSourceMangaLink) = CrossSourceRecordKey(link.source, link.url)

        val localMap = localLinks.orEmpty().groupBy(::linkKey)
        val remoteMap = remoteLinks.orEmpty().groupBy(::linkKey)
        return (localMap.keys + remoteMap.keys).flatMap { key ->
            val local = localMap[key]
            val remote = remoteMap[key]
            // Keep one snapshot's evidence as a unit. Combining the two lists here would turn a
            // routine move between devices into a same-snapshot overlap on the restore side.
            when {
                local == null -> requireNotNull(remote)
                remote == null -> local
                local.maxOf { it.updatedAt } >= remote.maxOf { it.updatedAt } -> local
                else -> remote
            }
        }
    }
    // KMK <--

    // KMK --> v0.8.1-fix1: merge user-selected primary versions; prefer newer updatedAt per groupId.
    // Mirrors mergeCrossSourceMangaLinks' key-by-and-prefer-newer shape above. Delegates to the
    // companion object's pure implementation so it's directly unit-testable without instantiating
    // this abstract class (see SyncServiceCrossSourceGroupPrimaryMergeTest).
    private fun mergeCrossSourceGroupPrimaries(
        localPrimaries: List<BackupCrossSourceGroupPrimary>?,
        remotePrimaries: List<BackupCrossSourceGroupPrimary>?,
    ): List<BackupCrossSourceGroupPrimary> = mergeCrossSourceGroupPrimariesPure(localPrimaries, remotePrimaries)
    // KMK <--
    // KMK <--

    // KMK --> v0.8.1-fix2
    companion object {
        internal fun mergeCrossSourceIdentityDecisionsPure(
            local: List<BackupCrossSourceIdentityDecision>?,
            remote: List<BackupCrossSourceIdentityDecision>?,
            now: Long,
        ): List<BackupCrossSourceIdentityDecision> = CrossSourceIdentityBackupPolicy.merge(local, remote, now)

        internal fun mergeAlternateSourceBridgesPure(
            localBridges: List<BackupAlternateSourceBridge>?,
            remoteBridges: List<BackupAlternateSourceBridge>?,
            localMappings: List<BackupAlternateSourceBridgeMapping>?,
            remoteMappings: List<BackupAlternateSourceBridgeMapping>?,
            now: Long,
        ) = AlternateSourceBridgeBackupPolicy.merge(
            localBridges,
            remoteBridges,
            localMappings,
            remoteMappings,
            now,
        )

        /**
         * Invalid rows are filtered here using the same [CrossSourceGroupPrimaryRestorePolicy.isValid]
         * rule restore uses (blank groupId, source == 0L, or blank url) — previously this only
         * filtered blank groupId, which was looser than restore validation and let malformed rows
         * (e.g. source == 0L) through to the merged sync payload.
         */
        internal fun mergeCrossSourceGroupPrimariesPure(
            localPrimaries: List<BackupCrossSourceGroupPrimary>?,
            remotePrimaries: List<BackupCrossSourceGroupPrimary>?,
        ): List<BackupCrossSourceGroupPrimary> {
            val localMap = localPrimaries.orEmpty()
                .filter { CrossSourceGroupPrimaryRestorePolicy.isValid(it) }
                .associateBy { it.groupId }
            val remoteMap = remotePrimaries.orEmpty()
                .filter { CrossSourceGroupPrimaryRestorePolicy.isValid(it) }
                .associateBy { it.groupId }

            return (localMap.keys + remoteMap.keys).distinct().map { key ->
                val local = localMap[key]
                val remote = remoteMap[key]
                when {
                    local == null -> remote!!
                    remote == null -> local
                    else -> if (local.updatedAt >= remote.updatedAt) local else remote
                }
            }
        }
    }
    // KMK <--
}

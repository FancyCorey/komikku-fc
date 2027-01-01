package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.domain.chapter.interactor.HiddenChapters
import eu.kanade.domain.chapter.interactor.PageBookmarks
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupFlatMetadata
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupMergedMangaReference
import eu.kanade.tachiyomi.data.backup.models.BackupPageBookmark
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.backup.models.matchCategories
import eu.kanade.tachiyomi.data.sync.service.isDriveRestartOf
import exh.EXHMigrations
import exh.source.MERGED_SOURCE_ID
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import tachiyomi.data.manga.MangaMapper
import tachiyomi.data.manga.MergedMangaMapper
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.interactor.FetchInterval
import tachiyomi.domain.manga.interactor.GetFlatMetadataById
import tachiyomi.domain.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.manga.interactor.InsertFlatMetadata
import tachiyomi.domain.manga.interactor.SetCustomMangaInfo
import tachiyomi.domain.manga.model.CustomMangaInfo
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.model.hasSameRemoteEntry
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.ZonedDateTime
import java.util.Date
import kotlin.math.max
import kotlin.math.min

/** Restore may advance a known entry but never replaces the user's binding. */
internal fun mergeRestoredTrack(
    saved: Track,
    incoming: Track,
    protectDriveRestart: Boolean = false,
    isRestart: (Track, Track) -> Boolean = { current, completed -> current.isDriveRestartOf(completed) },
): Track =
    if (saved.hasSameRemoteEntry(incoming) && incoming.lastChapterRead.isFinite() &&
        incoming.lastChapterRead > saved.lastChapterRead &&
        (!protectDriveRestart || !isRestart(saved, incoming))
    ) {
        saved.copy(lastChapterRead = incoming.lastChapterRead)
    } else {
        saved
    }

class MangaRestorer(
    private var isSync: Boolean = false,

    private val handler: DatabaseHandler = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val getMangaByUrlAndSourceId: GetMangaByUrlAndSourceId = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    private val getTracks: GetTracks = Injekt.get(),
    private val insertTrack: InsertTrack = Injekt.get(),
    fetchInterval: FetchInterval = Injekt.get(),
    // SY -->
    private val setCustomMangaInfo: SetCustomMangaInfo = Injekt.get(),
    private val insertFlatMetadata: InsertFlatMetadata = Injekt.get(),
    private val getFlatMetadataById: GetFlatMetadataById = Injekt.get(),
    private val resolvedDriveState: Boolean = false,
    // SY <--
) {
    private var now = ZonedDateTime.now()
    private var currentFetchWindow = fetchInterval.getWindow(now)

    init {
        now = ZonedDateTime.now()
        currentFetchWindow = fetchInterval.getWindow(now)
    }

    suspend fun sortByNew(backupMangas: List<BackupManga>): List<BackupManga> {
        val urlsBySource = handler.awaitList { mangasQueries.getAllMangaSourceAndUrl() }
            .groupBy({ it.source }, { it.url })

        return backupMangas
            .sortedWith(
                // KMK -->
                compareBy<BackupManga> { it.source == MERGED_SOURCE_ID }
                    // KMK <--
                    .then(compareBy { it.url in urlsBySource[it.source].orEmpty() })
                    .then(compareByDescending { it.lastModifiedAt }),
            )
    }

    /**
     * Restore a single manga
     */
    suspend fun restore(
        backupManga: BackupManga,
        backupCategories: List<BackupCategory>,
    ) {
        handler.await(inTransaction = true) {
            val dbManga = findExistingManga(backupManga)
            var manga = backupManga.getMangaImpl()
            // SY -->
            manga = EXHMigrations.migrateBackupEntry(manga)
            // SY <--
            val restoredManga = if (dbManga == null) {
                restoreNewManga(manga)
            } else {
                restoreExistingManga(manga, dbManga)
            }

            // KMK -->
            // Sync keeps the remote event. File restore keeps the clock stamped by the update
            // trigger when re-adding an existing manga. New favorites need an explicit clock.
            val favoriteModifiedAt = when {
                isSync -> manga.favoriteModifiedAt
                !restoredManga.favorite -> null
                dbManga?.favorite == false -> null
                dbManga?.favorite == true && (dbManga.favoriteModifiedAt ?: 0L) > 0L -> null
                else -> {
                    // The sync clock is in seconds; dateAdded in older archives is in milliseconds.
                    // Zero makes an undated favorite eligible without beating any dated remote event.
                    val archivedTime = if (manga.favorite) {
                        manga.favoriteModifiedAt?.takeIf { it > 0L }
                            ?: (manga.dateAdded / 1_000L).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    archivedTime.takeUnless { dbManga?.favorite == true && dbManga.favoriteModifiedAt == it }
                }
            }
            favoriteModifiedAt?.let { mangasQueries.setFavoriteModifiedAt(it, restoredManga.id) }
            // KMK <--

            restoreMangaDetails(
                manga = restoredManga,
                chapters = backupManga.chapters,
                categories = backupManga.categories,
                backupCategories = backupCategories,
                history = backupManga.history,
                tracks = backupManga.tracking,
                excludedScanlators = backupManga.excludedScanlators,
                // KMK -->
                hiddenChapters = backupManga.hiddenChapters,
                bookmarkedPages = backupManga.bookmarkedPages,
                savesChapterMarks = backupManga.savesChapterMarks,
                // KMK <--
                // SY -->
                mergedMangaReferences = backupManga.mergedMangaReferences,
                flatMetadata = backupManga.flatMetadata,
                customManga = backupManga.getCustomMangaInfo(),
                // SY <--
            )

            if (isSync) {
                mangasQueries.resetIsSyncingForManga(restoredManga.id)
                chaptersQueries.resetIsSyncingForManga(restoredManga.id)
            }
        }
    }

    private suspend fun findExistingManga(backupManga: BackupManga): Manga? {
        return getMangaByUrlAndSourceId.await(backupManga.url, backupManga.source)
    }

    private suspend fun restoreExistingManga(manga: Manga, dbManga: Manga): Manga {
        // KMK: sync already chose the library event independently of the metadata version.
        val newer = if (manga.version > dbManga.version) dbManga.copyFrom(manga) else manga.copyFrom(dbManga)
        // The Drive merge already decided these, and can do so without raising the version.
        val merged = if (resolvedDriveState) {
            newer.copy(
                notes = manga.notes,
                memo = manga.memo,
            )
        } else {
            newer
        }
        val date = if (isSync && manga.favorite && manga.dateAdded > 0) manga.dateAdded else merged.dateAdded
        // The resolved Drive snapshot owns display choices, even for a legacy version-zero replay.
        val useDriveFlags = isSync && resolvedDriveState
        return updateManga(
            merged.copy(
                id = dbManga.id,
                dateAdded = date,
                chapterFlags = if (useDriveFlags) manga.chapterFlags else merged.chapterFlags,
                viewerFlags = if (useDriveFlags) manga.viewerFlags else merged.viewerFlags,
            ),
        )
    }

    private fun Manga.copyFrom(newer: Manga): Manga {
        return this.copy(
            favorite = this.favorite || newer.favorite,
            // KMK --> upstream 5322fabde
            dateAdded = restoredDateAdded(this, newer),
            // KMK <--
            // SY -->
            ogTitle = newer.ogTitle,
            ogAuthor = newer.ogAuthor,
            ogArtist = newer.ogArtist,
            ogDescription = newer.ogDescription,
            ogGenre = newer.ogGenre,
            ogThumbnailUrl = newer.ogThumbnailUrl,
            ogStatus = newer.ogStatus,
            // SY <--
            chapterFlags = newer.chapterFlags,
            viewerFlags = newer.viewerFlags,
            updateStrategy = newer.updateStrategy,
            // KMK -->
            notes = newer.notes,
            memo = newer.memo,
            // KMK <--
            initialized = this.initialized || newer.initialized,
            version = newer.version,
        )
    }

    suspend fun updateManga(manga: Manga): Manga {
        handler.await(true) {
            mangasQueries.update(
                source = manga.source,
                url = manga.url,
                // SY -->
                artist = manga.ogArtist,
                author = manga.ogAuthor,
                description = manga.ogDescription,
                genre = manga.ogGenre?.joinToString(separator = ", "),
                title = manga.ogTitle,
                status = manga.ogStatus,
                thumbnailUrl = manga.ogThumbnailUrl,
                // SY <--
                favorite = manga.favorite,
                lastUpdate = manga.lastUpdate,
                nextUpdate = null,
                calculateInterval = null,
                initialized = manga.initialized,
                viewer = manga.viewerFlags,
                chapterFlags = manga.chapterFlags,
                coverLastModified = manga.coverLastModified,
                dateAdded = manga.dateAdded,
                mangaId = manga.id,
                updateStrategy = manga.updateStrategy.let(UpdateStrategyColumnAdapter::encode),
                version = manga.version,
                isSyncing = 1,
                notes = manga.notes,
                memo = manga.memo.let(MemoColumnAdapter::encode),
            )
        }
        return manga
    }

    private suspend fun restoreNewManga(
        manga: Manga,
    ): Manga {
        return manga.copy(
            id = insertManga(manga),
        )
    }

    private suspend fun restoreChapters(manga: Manga, backupChapters: List<BackupChapter>) {
        val dbChaptersByUrl = getChaptersByMangaId.await(manga.id)
            .associateBy { it.url }

        val (existingChapters, newChapters) = backupChapters
            .mapNotNull { backupChapter ->
                val chapter = backupChapter.toChapterImpl().copy(mangaId = manga.id)
                val dbChapter = dbChaptersByUrl[chapter.url]

                when {
                    dbChapter == null -> chapter // New chapter
                    chapter.forComparison() == dbChapter.forComparison() -> {
                        if (isSync && chapter.version != dbChapter.version) {
                            chapter.copy(id = dbChapter.id)
                        } else {
                            null // Same state; skip
                        }
                    }
                    else -> updateChapterBasedOnSyncState(chapter, dbChapter) // Update existed chapter
                }
            }
            .partition { it.id > 0 }

        insertNewChapters(newChapters)
        updateExistingChapters(existingChapters)
    }

    private fun updateChapterBasedOnSyncState(chapter: Chapter, dbChapter: Chapter): Chapter {
        return if (isSync) {
            chapter.copy(
                id = dbChapter.id,
                bookmark = if (resolvedDriveState) chapter.bookmark else chapter.bookmark || dbChapter.bookmark,
                read = chapter.read,
                lastPageRead = chapter.lastPageRead,
                // KMK -->
                sourceOrder = max(chapter.sourceOrder, dbChapter.sourceOrder),
                dateUpload = min(chapter.dateUpload, dbChapter.dateUpload),
                // KMK <--
            )
        } else {
            chapter.copyFrom(dbChapter)
                // KMK -->
                .copy(
                    id = dbChapter.id,
                    bookmark = chapter.bookmark || dbChapter.bookmark,
                    sourceOrder = max(chapter.sourceOrder, dbChapter.sourceOrder),
                    dateUpload = min(chapter.dateUpload, dbChapter.dateUpload),
                )
                // KMK <--
                .let {
                    when {
                        dbChapter.read && !it.read -> it.copy(read = true, lastPageRead = dbChapter.lastPageRead)
                        it.lastPageRead == 0L && dbChapter.lastPageRead != 0L -> it.copy(
                            lastPageRead = dbChapter.lastPageRead,
                        )
                        else -> it
                    }
                }
        }
    }

    private fun Chapter.forComparison() =
        this.copy(
            id = 0L,
            mangaId = 0L,
            dateFetch = 0L,
            // KMK -->
            // dateUpload = 0L, some time source loses dateUpload so we overwrite with backup
            // sourceOrder = 0L, although sourceOrder will be updated on refresh, we want to avoid order mixed up anyway
            // KMK <--
            lastModifiedAt = 0L,
            version = 0L,
        )

    private suspend fun insertNewChapters(chapters: List<Chapter>) {
        handler.await(true) {
            chapters.forEach { chapter ->
                chaptersQueries.insert(
                    chapter.mangaId,
                    chapter.url,
                    chapter.name,
                    chapter.scanlator,
                    chapter.read,
                    chapter.bookmark,
                    chapter.lastPageRead,
                    chapter.chapterNumber,
                    chapter.sourceOrder,
                    chapter.dateFetch,
                    chapter.dateUpload,
                    chapter.version,
                    chapter.memo,
                )
            }
        }
    }

    private suspend fun updateExistingChapters(chapters: List<Chapter>) {
        handler.await(true) {
            chapters.forEach { chapter ->
                chaptersQueries.update(
                    mangaId = null,
                    url = null,
                    name = null,
                    scanlator = null,
                    read = chapter.read,
                    bookmark = chapter.bookmark,
                    lastPageRead = chapter.lastPageRead,
                    chapterNumber = null,
                    dateFetch = null,
                    // KMK -->
                    sourceOrder = chapter.sourceOrder,
                    dateUpload = chapter.dateUpload,
                    // KMK <--
                    chapterId = chapter.id,
                    version = chapter.version,
                    isSyncing = 1,
                    memo = chapter.memo.let(MemoColumnAdapter::encode),
                )
            }
        }
    }

    /**
     * Inserts manga and returns id
     *
     * @return id of [Manga], null if not found
     */
    private suspend fun insertManga(manga: Manga): Long {
        return handler.awaitOneExecutable(true) {
            mangasQueries.insert(
                source = manga.source,
                url = manga.url,
                // SY -->
                artist = manga.ogArtist,
                author = manga.ogAuthor,
                description = manga.ogDescription,
                genre = manga.ogGenre,
                title = manga.ogTitle,
                status = manga.ogStatus,
                thumbnailUrl = manga.ogThumbnailUrl,
                // SY <--
                favorite = manga.favorite,
                lastUpdate = manga.lastUpdate,
                nextUpdate = 0L,
                calculateInterval = 0L,
                initialized = manga.initialized,
                viewerFlags = manga.viewerFlags,
                chapterFlags = manga.chapterFlags,
                coverLastModified = manga.coverLastModified,
                dateAdded = manga.dateAdded,
                updateStrategy = manga.updateStrategy,
                version = manga.version,
                notes = manga.notes,
                memo = manga.memo,
            )
            mangasQueries.selectLastInsertedRowId()
        }
    }

    private suspend fun restoreMangaDetails(
        manga: Manga,
        chapters: List<BackupChapter>,
        categories: List<Long>,
        backupCategories: List<BackupCategory>,
        history: List<BackupHistory>,
        tracks: List<BackupTracking>,
        excludedScanlators: List<String>,
        // KMK -->
        hiddenChapters: List<String>,
        bookmarkedPages: List<BackupPageBookmark>,
        savesChapterMarks: Boolean,
        // KMK <--
        // SY -->
        mergedMangaReferences: List<BackupMergedMangaReference>,
        flatMetadata: BackupFlatMetadata?,
        customManga: CustomMangaInfo?,
        // SY <--
    ): Manga {
        restoreCategories(manga, categories, backupCategories)
        restoreChapters(manga, chapters)
        restoreTracking(manga, tracks)
        restoreHistory(manga, history)
        restoreExcludedScanlators(manga, excludedScanlators)
        // KMK -->
        HiddenChapters(handler).restore(manga.id, hiddenChapters, exact = resolvedDriveState && savesChapterMarks)
        PageBookmarks(handler).restore(manga.id, bookmarkedPages, exact = resolvedDriveState && savesChapterMarks)
        // KMK <--
        updateManga.awaitUpdateFetchInterval(manga, now, currentFetchWindow)
        // SY -->
        restoreMergedMangaReferencesForManga(manga.id, mergedMangaReferences)
        flatMetadata?.let { restoreFlatMetadata(manga.id, it) }
        restoreEditedInfo(customManga?.copy(id = manga.id))
        // SY <--

        return manga
    }

    /**
     * Restores the categories a manga is in.
     * Only if [backupCategories] is provided and user chooses to restore it.
     *
     * @param manga the manga whose categories have to be restored.
     * @param categories the categories to restore.
     */
    internal suspend fun restoreCategories(
        manga: Manga,
        categories: List<Long>,
        backupCategories: List<BackupCategory>,
    ) {
        val dbCategories = getCategories.await()
        // KMK -->
        val matches = matchCategories(backupCategories, dbCategories)
        // KMK <--

        val backupCategoriesByOrder = backupCategories.associateBy { it.order }

        val membershipsByOrder = categories.mapNotNull { backupCategoryOrder ->
            val backupCategory = backupCategoriesByOrder[backupCategoryOrder] ?: return@mapNotNull null
            // KMK: a legacy flat category cannot identify which same-name memberships to keep.
            if (backupCategory.parent == null && dbCategories.count { it.name == backupCategory.name } > 1) {
                val existing = getCategories.await(manga.id).filter { it.name == backupCategory.name }.map { it.id }
                if (existing.isNotEmpty()) return@mapNotNull existing
            }
            matches[backupCategory]?.let { listOf(it.id) }
        }

        if (resolvedDriveState && backupCategories.isNotEmpty()) {
            check(membershipsByOrder.size == categories.size)
        }
        if (membershipsByOrder.isNotEmpty() || (resolvedDriveState && backupCategories.isNotEmpty())) {
            handler.await(true) {
                mangas_categoriesQueries.deleteMangaCategoryByMangaId(manga.id)
                membershipsByOrder.flatten().distinct().forEach { categoryId ->
                    mangas_categoriesQueries.insert(manga.id, categoryId)
                }
            }
        }
    }

    private suspend fun restoreHistory(manga: Manga, backupHistory: List<BackupHistory>) {
        val toUpdate = backupHistory
            .groupBy { it.url }
            .mapNotNull { (chapterUrl, copies) ->
                val readAt = copies.maxOf { it.lastRead }
                val readDuration = copies.sumOf { it.readDuration }
                // KMK -->
                val dbHistory = handler.awaitList { historyQueries.getHistoryByChapterUrl(manga.id, chapterUrl) }
                    .firstOrNull()
                // KMK <--
                val item = copies.first().getHistoryImpl()

                if (dbHistory == null) {
                    // KMK -->
                    val chapter = handler.awaitList { chaptersQueries.getChapterByUrlAndMangaId(chapterUrl, manga.id) }
                        .firstOrNull()
                        // KMK <--
                        // Chapter doesn't exist; skip
                        ?: return@mapNotNull null
                    // New history entry
                    return@mapNotNull item.copy(
                        chapterId = chapter._id,
                        readAt = Date(readAt),
                        readDuration = readDuration,
                    )
                }

                // Update history entry
                item.copy(
                    id = dbHistory._id,
                    chapterId = dbHistory.chapter_id,
                    readAt = Date(max(readAt, dbHistory.last_read?.time ?: 0L)),
                    readDuration = max(readDuration, dbHistory.time_read) - dbHistory.time_read,
                )
            }

        if (toUpdate.isNotEmpty()) {
            handler.await(true) {
                toUpdate.forEach {
                    historyQueries.upsert(
                        it.chapterId,
                        it.readAt,
                        it.readDuration,
                    )
                }
            }
        }
    }

    private suspend fun restoreTracking(manga: Manga, backupTracks: List<BackupTracking>) {
        if (backupTracks.isEmpty()) return
        val existing = getTracks.getByMangaId(manga.id).associateBy { it.trackerId }
        for (backup in backupTracks) {
            val incoming = backup.getTrackImpl().copy(id = 0, mangaId = manga.id)
            val saved = existing[incoming.trackerId]
            if (saved == null) {
                insertTrack.insertIfAbsent(incoming)
            } else {
                val merged = mergeRestoredTrack(saved, incoming, protectDriveRestart = resolvedDriveState)
                if (merged != saved) insertTrack.updateIfUnchanged(saved, merged)
            }
        }
    }

    // SY -->
    /**
     * Restore the categories from Json
     *
     * @param mergeMangaId the merge manga for the references
     * @param backupMergedMangaReferences the list of backup manga references for the merged manga
     */
    private suspend fun restoreMergedMangaReferencesForManga(
        mergeMangaId: Long,
        backupMergedMangaReferences: List<BackupMergedMangaReference>,
    ) {
        // Get merged manga references from file and from db
        val dbMergedMangaReferences = handler.awaitList {
            mergedQueries.selectAll(MergedMangaMapper::map)
        }

        // Iterate over them
        backupMergedMangaReferences
            // KMK -->
            .map { EXHMigrations.migrateBackupMergedMangaReference(it) }
            // KMK <--
            .forEach { backupMergedMangaReference ->
                // If the backupMergedMangaReference isn't in the db,
                // remove the id and insert a new backupMergedMangaReference
                // Store the inserted id in the backupMergedMangaReference
                if (dbMergedMangaReferences.none {
                        backupMergedMangaReference.mergeUrl == it.mergeUrl &&
                            backupMergedMangaReference.mangaUrl == it.mangaUrl
                    }
                ) {
                    // Let the db assign the id
                    // KMK -->
                    val mergedManga = handler.awaitList {
                        // KMK <--
                        mangasQueries.getMangaByUrlAndSource(
                            backupMergedMangaReference.mangaUrl,
                            backupMergedMangaReference.mangaSourceId,
                            MangaMapper::mapManga,
                        )
                        // KMK -->
                    }.firstOrNull()
                        // KMK <--
                        ?: return@forEach
                    backupMergedMangaReference.getMergedMangaReference().run {
                        handler.await {
                            mergedQueries.insert(
                                infoManga = isInfoManga,
                                getChapterUpdates = getChapterUpdates,
                                chapterSortMode = chapterSortMode.toLong(),
                                chapterPriority = chapterPriority.toLong(),
                                downloadChapters = downloadChapters,
                                mergeId = mergeMangaId,
                                mergeUrl = mergeUrl,
                                mangaId = mergedManga.id,
                                mangaUrl = mangaUrl,
                                mangaSource = mangaSourceId,
                            )
                        }
                    }
                }
            }
    }

    private suspend fun restoreFlatMetadata(mangaId: Long, backupFlatMetadata: BackupFlatMetadata) {
        if (getFlatMetadataById.await(mangaId) == null) {
            insertFlatMetadata.await(backupFlatMetadata.getFlatMetadata(mangaId))
        }
    }

    private fun restoreEditedInfo(mangaJson: CustomMangaInfo?) {
        mangaJson ?: return
        setCustomMangaInfo.set(mangaJson)
    }

    private fun BackupManga.getCustomMangaInfo(): CustomMangaInfo? {
        if (customTitle != null ||
            customArtist != null ||
            customAuthor != null ||
            customThumbnailUrl != null ||
            customDescription != null ||
            customGenre != null ||
            customStatus != 0
        ) {
            return CustomMangaInfo(
                id = 0L,
                title = customTitle,
                author = customAuthor,
                artist = customArtist,
                thumbnailUrl = customThumbnailUrl,
                description = customDescription,
                genre = customGenre,
                status = customStatus.takeUnless { it == 0 }?.toLong(),
            )
        }
        return null
    }
    // SY <--

    /**
     * Restores the excluded scanlators for the manga.
     *
     * @param manga the manga whose excluded scanlators have to be restored.
     * @param excludedScanlators the excluded scanlators to restore.
     */
    private suspend fun restoreExcludedScanlators(manga: Manga, excludedScanlators: List<String>) {
        if (excludedScanlators.isEmpty()) return
        val existingExcludedScanlators = handler.awaitList {
            excluded_scanlatorsQueries.getExcludedScanlatorsByMangaId(manga.id)
            // KMK -->
        }.toSet()
        val toInsert = excludedScanlators.toSet().subtract(existingExcludedScanlators)
        if (toInsert.isNotEmpty()) {
            handler.await(inTransaction = true) {
                // KMK <--
                toInsert.forEach {
                    excluded_scanlatorsQueries.insert(manga.id, it)
                }
            }
        }
    }
}

// KMK -->
/**
 * The date added of an entry that a restore merges from [base] and [newer]. It stays in the library when either
 * side has it there, and only a side that has it there has a date added (0 otherwise), so take it from that side:
 * the base when it's in the library there, else the other side.
 */
internal fun restoredDateAdded(base: Manga, newer: Manga): Long {
    return if (!base.favorite && newer.favorite) newer.dateAdded else base.dateAdded
}
// KMK <--

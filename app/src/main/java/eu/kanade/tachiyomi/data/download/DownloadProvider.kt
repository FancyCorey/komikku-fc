package eu.kanade.tachiyomi.data.download

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import com.hippo.unifile.UniFile
import eu.kanade.domain.manga.model.downloadedFilter
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.lang.Hash.md5
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import logcat.LogPriority
import nl.adaptivity.xmlutil.serialization.XML
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.storage.displayablePath
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.Database
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.i18n.MR
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.io.IOException

/**
 * This class is used to provide the directories where the downloads should be saved.
 * It uses the following path scheme: /<root downloads dir>/<source name>/<manga>/<chapter>
 *
 * @param context the application context.
 */
class DownloadProvider(
    private val context: Context,
    private val storageManager: StorageManager = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    // SY -->
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
    // SY <--
    private val mangaRepository: MangaRepository = Injekt.get(),
    ownershipPreferences: PreferenceStore = Injekt.get(),
    mangaDatabase: () -> Database = { Injekt.get() },
    mangaSqlDriver: () -> SqlDriver = { Injekt.get() },
) {

    private val ownership = DownloadFolderOwnership(ownershipPreferences)
    private val verifiedLegacy = VerifiedLegacyDownloads(ownershipPreferences)
    internal val verifiedLegacyChanges = verifiedLegacy.changes
    private val sharedTitleClaims by lazy {
        SharedDownloadTitleClaims(mangaDatabase(), mangaSqlDriver(), verifiedLegacy::notifyChange)
    }
    private val xml: XML by injectLazy()

    internal class SourceFolderRegistration

    private val mutableSourceFolderRegistration = MutableStateFlow<SourceFolderRegistration?>(null)
    internal val sourceFolderRegistration = mutableSourceFolderRegistration.asStateFlow()
    private val sourcesRecorded get() = sourceFolderRegistration.value != null

    private val downloadsDir: UniFile?
        get() = storageManager.getDownloadsDirectory()

    // KMK v0.9.0: false when the chosen storage location cannot be opened, for example after restoring data into another app
    // or reinstalling, when Android no longer lets this app use the folder
    fun isDownloadsDirAccessible(): Boolean = downloadsDir != null

    /**
     * Returns the download directory for a manga. For internal use only.
     *
     * @param manga the manga to query.
     * @param source the source of the manga.
     */
    internal suspend fun getMangaDir(manga: Manga, source: Source): Result<UniFile> {
        val downloadsDir = downloadsDir
        if (downloadsDir == null) {
            logcat(LogPriority.ERROR) { "Failed to create download directory" }
            return Result.failure(
                IOException(context.stringResource(MR.strings.storage_failed_to_create_download_directory)),
            )
        }

        if (source.isLocal()) {
            return runCatching {
                requireNotNull(storageManager.getLocalSourceDirectory()?.createDirectory(getMangaDirName(manga.ogTitle)))
            }
        }
        if (!sourcesRecorded || source.id != manga.source) return unavailableFolder()
        val remembered = ownership.snapshot() ?: return unavailableFolder()
        val queuedName = getMangaDirName(manga.ogTitle)
        val queuedOwners = remembered.titleOwners(manga.source, queuedName)
        val addressed = if (queuedOwners.isNotEmpty() && queuedOwners.all { it.url == manga.url }) {
            manga
        } else {
            // A queued snapshot with no owned folder follows the current row, never somebody else's old path.
            try {
                mangaRepository.getMangaById(manga.id).takeIf { it.source == manga.source && it.url == manga.url }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return unavailableFolder()
        }
        val currentName = getMangaDirName(addressed.ogTitle)
        val claims = claimTitle(addressed, currentName) ?: return unavailableFolder()
        val sourceNames = if (claims.sharedSourceNames(source.id).isNotEmpty()) {
            listOf(ownerSourceFolder(source.id))
        } else {
            claims.sourceNames(source.id, getSourceDirName(source))
        }
        val titleNames = claims.titleNames(addressed.source, addressed.id, currentName, addressed.url)
        val sourceDirName = sourceNames.firstOrNull() ?: return unavailableFolder()
        val mangaDirName = titleNames.firstOrNull() ?: return unavailableFolder()
        for (sourceKey in sourceNames) {
            val parent = downloadsDir.findFile(sourceKey) ?: continue
            for (titleKey in titleNames) {
                val existing = parent.findFile(titleKey)
                if (existing?.isDirectory == true) return Result.success(existing)
            }
        }
        val sourceDir = downloadsDir.createDirectory(sourceDirName)
        if (sourceDir == null || !sourceDir.isDirectory || sourceDir.name != sourceDirName) {
            logcat(LogPriority.ERROR) { "Source download directory creation failed" }
            return Result.failure(
                IOException(context.stringResource(MR.strings.storage_failed_to_create_directory, downloadsDir.displayablePath + "/$sourceDirName")),
            )
        }

        val mangaDir = sourceDir.createDirectory(mangaDirName)
        if (mangaDir == null || !mangaDir.isDirectory || mangaDir.name != mangaDirName) {
            logcat(LogPriority.ERROR) { "Manga download directory creation failed" }
            return Result.failure(
                IOException(context.stringResource(MR.strings.storage_failed_to_create_directory, sourceDir.displayablePath + "/$mangaDirName")),
            )
        }

        return Result.success(mangaDir)
    }

    @Synchronized
    internal fun beginSourceRegistration() {
        mutableSourceFolderRegistration.value = null
        verifiedLegacy.cancelProbes()
    }

    @Synchronized
    internal fun <T> withCurrentSourceFolders(registration: SourceFolderRegistration, publish: () -> T): T? {
        return if (sourceFolderRegistration.value === registration) publish() else null
    }

    internal suspend fun recordSourceFolders(live: Collection<Source>, stored: List<StubSource>?): Boolean {
        val byId = live.associateBy { it.id }
        val observed = live.filterNot { it.isLocal() }.map { DownloadFolderOwnership.SourceFolder(it.id, getSourceDirName(it)) }
        val inferred = stored.orEmpty().filter { stub ->
            !stub.isLocal() && byId[stub.id]?.let { it.name != stub.name || it.lang != stub.lang } != false
        }.map { DownloadFolderOwnership.SourceFolder(it.id, getSourceDirName(it)) }
        if (stored == null || !ownership.recordSources(observed, inferred)) return false
        // Discover only on-disk, previously unassigned folders. Shared folders need chapter metadata instead.
        val claims = ownership.snapshot() ?: return false
        val root = downloadsDir
        if (root != null) {
            val missing = (observed + inferred).map { it.source }.distinct().flatMap { sourceId ->
                val keys = claims.sources.filter { it.source == sourceId && claims.sourceClaimants(it.name) == setOf(sourceId) }
                    .map { it.name }.toSet()
                val titles = keys.flatMap { key ->
                    root.findFile(key)?.listFiles().orEmpty().filter { it.isDirectory }
                        .mapNotNull { it.name }.filterNot { claims.isTitleClaimed(sourceId, it) }
                }.associateBy { it.lowercase() }
                if (titles.isEmpty()) return@flatMap emptyList()
                mangaRows(sourceId).orEmpty().mapNotNull { manga ->
                    val title = titles[getMangaDirName(manga.ogTitle).lowercase()] ?: return@mapNotNull null
                    DownloadFolderOwnership.TitleFolder(sourceId, DownloadFolderOwnership.MangaOwner(manga.id, manga.url), title)
                }
            }
            if (missing.isNotEmpty() && ownership.recordTitles(missing) == null) return false
        }
        val registrationContext = currentCoroutineContext()
        synchronized(this) {
            registrationContext.ensureActive()
            mutableSourceFolderRegistration.value = SourceFolderRegistration()
        }
        return true
    }

    /** Save the departing path before the title row stops identifying it, even if a queue write is still pending. */
    internal suspend fun retainMangaFolder(manga: Manga, source: Source, newTitle: String): Boolean {
        val oldName = getMangaDirName(manga.ogTitle)
        if (manga.isLocal() || oldName == getMangaDirName(newTitle)) return true
        if (!verifiedLegacy.invalidateTitles(manga.source, oldName, getMangaDirName(newTitle))) return false
        val claims = ownership.snapshot() ?: return false
        if (claims.isTitleClaimed(manga.source, oldName)) return true
        val folders = sourceFolders(source) + sharedSourceFolders(source)
        if (sourcesRecorded && downloadsDir != null && folders.none { it.findFile(oldName)?.isDirectory == true }) return true
        return claimTitle(manga, oldName) != null
    }

    private suspend fun claimTitle(manga: Manga, name: String): DownloadFolderOwnership.Claims? {
        val known = ownership.snapshot() ?: return null
        if (known.isTitleClaimed(manga.source, name)) return known
        val peers = mangaRows(manga.source) ?: return null
        val owners = peers.asSequence()
            .filter { getMangaDirName(it.ogTitle).equals(name, ignoreCase = true) }
            .map { DownloadFolderOwnership.MangaOwner(it.id, it.url) }.toSet() +
            DownloadFolderOwnership.MangaOwner(manga.id, manga.url)
        return ownership.recordTitle(manga.source, name, owners)
    }

    private suspend fun mangaRows(sourceId: Long): List<Manga>? = try {
        mangaRepository.getMangaBySourceId(sourceId)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    internal fun hasSharedDownloadFolders(source: Source): Boolean =
        sourcesRecorded && !source.isLocal() && ownership.snapshot()?.sharedSourceNames(source.id)?.isNotEmpty() == true

    internal fun cacheSourceDirName(source: Source): String? {
        if (!sourcesRecorded || source.isLocal()) return null
        val claims = ownership.snapshot() ?: return null
        val current = getSourceDirName(source)
        return if (claims.sharedSourceNames(source.id).isNotEmpty()) {
            ownerSourceFolder(source.id)
        } else {
            current.takeIf { claims.sourceClaimants(it).all { owner -> owner == source.id } }
        }
    }

    internal fun canCountCachedTitle(sourceId: Long, sourceName: String?, title: String): Boolean {
        if (!sourcesRecorded || sourceName == null) return false
        val claims = ownership.snapshot() ?: return false
        val validSource = if (claims.sharedSourceNames(sourceId).isNotEmpty()) {
            sourceName == ownerSourceFolder(sourceId)
        } else {
            claims.sourceClaimants(sourceName) == setOf(sourceId)
        }
        return validSource && claims.titleOwners(sourceId, title).map { it.url }.distinct().size == 1
    }

    // Display-name sanitization strips leading dots, so extension display names cannot occupy this namespace.
    private fun ownerSourceFolder(sourceId: Long): String = ".kmk-source-$sourceId"

    private fun unavailableFolder(): Result<UniFile> =
        Result.failure(IOException(context.stringResource(MR.strings.storage_failed_to_create_download_directory)))

    internal fun needsOwnedFolderLookup(mangaId: Long, mangaTitle: String, source: Source, mangaUrl: String? = null): Boolean {
        if (source.isLocal()) return false
        if (!sourcesRecorded) return true
        val claims = ownership.snapshot() ?: return true
        val sourceName = getSourceDirName(source)
        val title = getMangaDirName(mangaTitle)
        return hasSharedDownloadFolders(source) || claims.sourceNames(source.id, sourceName) != listOf(sourceName) ||
            claims.titleNames(source.id, mangaId, title, mangaUrl) != listOf(title)
    }

    internal fun ownedDownloadCount(manga: Manga, source: Source): Int =
        mangaFolders(manga.id, manga.ogTitle, source, manga.url).flatMap { it.listFiles().orEmpty().asSequence() }
            .filter { it.name?.endsWith(Downloader.TMP_DIR_SUFFIX) == false && (it.isDirectory || it.name?.endsWith(".cbz") == true) }
            .mapNotNull { it.name }.distinct().count()

    internal fun hasAvailableChapter(
        name: String,
        scanlator: String?,
        chapterUrl: String,
        mangaTitle: String,
        source: Source,
        mangaId: Long,
        mangaUrl: String? = null,
    ): Boolean =
        findChapterDir(name, scanlator, chapterUrl, mangaTitle, source, mangaId, mangaUrl) != null ||
            (
                hasSharedDownloadFolders(source) && verifiedLegacy.available(
                    VerifiedLegacyDownloads.Key(source.id, mangaId, chapterUrl),
                    name,
                    scanlator,
                    mangaUrl,
                    ::downloadsDir,
                    ::ownsVerifiedLegacyLocation,
                )
                )

    internal fun verifiedLegacyCount(sourceManager: SourceManager, manga: Manga? = null): Int =
        verifiedLegacy.count(manga?.source, manga?.id, manga?.url, ::downloadsDir, ::ownsVerifiedLegacyLocation) { key, chapter ->
            findChapterDir(
                chapter.name,
                chapter.scanlator,
                key.chapterUrl,
                chapter.mangaTitle,
                sourceManager.getOrStub(key.source),
                key.manga,
                chapter.mangaUrl,
            ) != null
        }

    private fun ownsVerifiedLegacyLocation(
        key: VerifiedLegacyDownloads.Key,
        chapter: VerifiedLegacyDownloads.Chapter,
        location: VerifiedLegacyDownloads.Location,
    ): Boolean = try {
        sharedTitleIsOwned(key.source, chapter.mangaUrl, location)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private fun sharedTitleIsOwned(sourceId: Long, mangaUrl: String, location: VerifiedLegacyDownloads.Location): Boolean {
        return sharedTitleIsOwned(sourceId, mangaUrl, location.sourceFolder, location.titleFolder, location.sourceClaimants)
    }

    private fun sharedTitleIsOwned(
        sourceId: Long,
        mangaUrl: String,
        sourceFolder: String,
        titleFolder: String,
        sourceClaimants: Set<Long>,
    ): Boolean {
        if (!sourcesRecorded) return false
        val claims = ownership.snapshot() ?: return false
        val sourceIds = claims.sourceClaimants(sourceFolder)
        if (sourceIds.size < 2 || sourceIds != sourceClaimants || sourceId !in sourceIds) return false
        val currentRows = sharedTitleClaims.urlsBySource(
            sourceIds,
            titleFolder,
            libraryPreferences.disallowNonAsciiFilenames().get(),
        )
        val possible = sourceIds.flatMap { id ->
            val rememberedUrls = claims.titleOwners(id, titleFolder).map { it.url }
            (currentRows.getValue(id) + rememberedUrls).map { url -> id to url }
        }.toSet()
        return possible == setOf(sourceId to mangaUrl)
    }

    internal fun hasMangaFolderClaim(source: Source, mangaFolderName: String): Boolean =
        !source.isLocal() && (ownership.snapshot()?.isTitleClaimed(source.id, mangaFolderName) ?: true)

    /**
     * Returns the download directory for a source if it exists.
     *
     * @param source the source to query.
     */
    fun findSourceDir(source: Source): UniFile? {
        // KMK -->
        return if (source.isLocal()) {
            storageManager.getLocalSourceDirectory()
        } else {
            // KMK <--
            sourceFolders(source).firstOrNull()
        }
    }

    /**
     * Returns the download directory for a manga if it exists.
     *
     * @param manga the manga to query.
     * @param source the source of the manga.
     */
    fun findMangaDir(manga: Manga, source: Source): UniFile? = findMangaDirs(manga, source).firstOrNull()

    internal fun findMangaDirs(manga: Manga, source: Source): Sequence<UniFile> =
        if (manga.source == source.id) mangaFolders(manga.id, manga.ogTitle, source, manga.url) else emptySequence()

    private fun sourceFolders(source: Source): Sequence<UniFile> {
        if (source.isLocal()) return listOfNotNull(storageManager.getLocalSourceDirectory()).asSequence()
        if (!sourcesRecorded) return emptySequence()
        val claims = ownership.snapshot() ?: return emptySequence()
        val root = downloadsDir ?: return emptySequence()
        val names = claims.sourceNames(source.id, getSourceDirName(source))
        val readNames = if (claims.sharedSourceNames(source.id).isEmpty()) names else listOf(ownerSourceFolder(source.id)) + names
        return readNames.asSequence().mapNotNull { root.findFile(it) }.filter { it.isDirectory }
    }

    private fun sharedSourceFolders(source: Source): Sequence<UniFile> {
        if (!hasSharedDownloadFolders(source)) return emptySequence()
        val root = downloadsDir ?: return emptySequence()
        return ownership.snapshot()?.sharedSourceNames(source.id).orEmpty().asSequence()
            .mapNotNull { root.findFile(it) }.filter { it.isDirectory }
    }

    private fun mangaFolders(
        mangaId: Long,
        mangaTitle: String,
        source: Source,
        mangaUrl: String?,
        probeUnassigned: Boolean = false,
    ): Sequence<UniFile> {
        val name = getMangaDirName(mangaTitle)
        val names = if (source.isLocal()) {
            listOf(name)
        } else {
            ownership.snapshot()?.titleNames(source.id, mangaId, name, mangaUrl, probeUnassigned).orEmpty()
        }
        return sourceFolders(source).flatMap { parent ->
            names.asSequence().mapNotNull { parent.findFile(it) }.filter { it.isDirectory }
        }
    }

    fun findChapterDir(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        mangaTitle: String,
        source: Source,
        mangaId: Long,
        mangaUrl: String? = null,
    ): UniFile? = chapterFiles(chapterName, chapterScanlator, chapterUrl, mangaTitle, source, mangaId, mangaUrl).firstOrNull()

    private fun chapterFiles(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        mangaTitle: String,
        source: Source,
        mangaId: Long,
        mangaUrl: String?,
        probeUnassigned: Boolean = false,
    ): Sequence<UniFile> {
        val names = getValidChapterDirNames(chapterName, chapterScanlator, chapterUrl)
        return mangaFolders(mangaId, mangaTitle, source, mangaUrl, probeUnassigned).flatMap { mangaDir ->
            names.asSequence().mapNotNull { mangaDir.findFile(it) }
        }
    }

    internal suspend fun findOwnedChapterDir(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        manga: Manga,
        source: Source,
        allowSharedLegacy: Boolean = true,
    ): UniFile? {
        if (source.id != manga.source) return null
        val files = chapterFiles(chapterName, chapterScanlator, chapterUrl, manga.ogTitle, source, manga.id, manga.url, probeUnassigned = true)
        for (file in files) {
            if (source.isLocal()) return file
            val name = file.parentFile?.name ?: continue
            val claims = claimTitle(manga, name) ?: return null
            if (claims.titleOwners(source.id, name).all { it.url == manga.url }) return file
        }
        if (!allowSharedLegacy || source !is HttpSource || !hasSharedDownloadFolders(source)) return null
        val key = VerifiedLegacyDownloads.Key(source.id, manga.id, chapterUrl)
        val generation = verifiedLegacy.generation()
        val match = try {
            findSharedLegacyChapter(chapterName, chapterScanlator, chapterUrl, manga, source)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A failed query or storage probe did not disprove the saved hint.
            return null
        }
        if (match == null) {
            verifiedLegacy.forget(key, generation)
            return null
        }
        val (file, location) = match
        verifiedLegacy.remember(
            key,
            VerifiedLegacyDownloads.Chapter(manga.url, manga.ogTitle, chapterName, chapterScanlator),
            location,
            file,
            generation,
        )
        return file
    }

    private data class SharedLegacyChapter(val name: String, val scanlator: String?, val url: String)

    private data class SharedLegacyManga(val id: Long, val source: Long, val url: String, val title: String) {
        constructor(manga: Manga) : this(manga.id, manga.source, manga.url, manga.ogTitle)
    }

    private data class SharedLegacyDiscovery(
        val manga: SharedLegacyManga,
        val chapters: Set<SharedLegacyChapter>,
        val source: HttpSource,
    )

    internal data class DetailDownloads(
        val manga: Manga,
        val chapters: List<Chapter>,
        val childOwners: Map<Long, Manga> = emptyMap(),
    )

    private data class SharedLegacyTitle(
        val directory: UniFile,
        val sourceFolder: String,
        val titleFolder: String,
        val sourceIds: Set<Long>,
    ) {
        fun location(fileName: String) = VerifiedLegacyDownloads.Location(sourceFolder, titleFolder, fileName, sourceIds)
    }

    /** Collect from the open detail's database state, independently of cache and download events. */
    internal suspend fun observeSharedLegacyDownloads(
        details: Flow<DetailDownloads>,
        sourceManager: SourceManager,
    ) {
        details.combine(sourceFolderRegistration) { (manga, chapters, childOwners), registration ->
            if (registration == null || manga.downloadedFilter == TriState.DISABLED || chapters.isEmpty()) {
                return@combine null
            }
            val requests = chapters.groupBy { it.mangaId }.mapNotNull { (ownerId, ownedChapters) ->
                val owner = childOwners[ownerId] ?: manga.takeIf { it.id == ownerId } ?: return@mapNotNull null
                val source = sourceManager.getOrStub(owner.source) as? HttpSource ?: return@mapNotNull null
                if (!hasSharedDownloadFolders(source)) return@mapNotNull null
                SharedLegacyDiscovery(
                    SharedLegacyManga(owner),
                    ownedChapters.mapTo(mutableSetOf()) { SharedLegacyChapter(it.name, it.scanlator, it.url) },
                    source,
                )
            }.toSet()
            requests to registration
        }
            .distinctUntilChanged()
            .collectLatest { ready ->
                val (requests, registration) = ready ?: return@collectLatest
                for (request in requests) {
                    try {
                        discoverSharedLegacyDownloads(request, registration)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Inconclusive storage/ownership reads must not mark a chapter as absent.
                    }
                }
            }
    }

    private suspend fun discoverSharedLegacyDownloads(
        request: SharedLegacyDiscovery,
        registration: SourceFolderRegistration,
    ) {
        val source = request.source
        if (!hasSharedDownloadFolders(source)) return
        val manga = request.manga
        val batch = withCurrentSourceFolders(registration) { verifiedLegacy.discoveryBatch(manga.source, manga.id) }
            ?: return
        val coroutine = currentCoroutineContext()
        val chaptersByFile = buildMap<String, MutableSet<SharedLegacyChapter>> {
            for (chapter in request.chapters) {
                coroutine.ensureActive()
                for (name in getValidChapterDirNames(chapter.name, chapter.scanlator, chapter.url)) {
                    getOrPut(name) { mutableSetOf() }.add(chapter)
                }
            }
        }
        for (title in sharedLegacyTitles(manga, source)) {
            coroutine.ensureActive()
            for (file in title.directory.listFiles().orEmpty()) {
                coroutine.ensureActive()
                val fileName = file.name ?: continue
                val chapters = chaptersByFile[fileName] ?: continue
                val pending = chapters.filterNot { chapter ->
                    val key = VerifiedLegacyDownloads.Key(manga.source, manga.id, chapter.url)
                    batch.contains(key) || verifiedLegacy.available(
                        key,
                        chapter.name,
                        chapter.scanlator,
                        manga.url,
                        ::downloadsDir,
                        ::ownsVerifiedLegacyLocation,
                    )
                }
                if (pending.isEmpty()) continue
                val byWeb = chapters.mapNotNull { chapter ->
                    expectedSharedLegacyUrl(source, chapter)?.let { it to chapter }
                }.groupBy({ it.first }, { it.second })
                val location = title.location(fileName)
                val web = try {
                    verifySharedLegacyFile(file, manga, location) {
                        val chapter = byWeb[it]?.singleOrNull()
                        chapter != null && chapter in pending
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keep probing the other files if this one is temporarily inaccessible.
                    null
                } ?: continue
                val chapter = byWeb.getValue(web).single()
                coroutine.ensureActive()
                batch.stage(
                    VerifiedLegacyDownloads.Key(manga.source, manga.id, chapter.url),
                    VerifiedLegacyDownloads.Chapter(manga.url, manga.title, chapter.name, chapter.scanlator),
                    location,
                    file,
                )
            }
        }
        coroutine.ensureActive()
        batch.publish()
    }

    /** Shared legacy paths are readable only for the chapter whose stored full URL proves its origin. */
    private suspend fun findSharedLegacyChapter(
        name: String,
        scanlator: String?,
        url: String,
        manga: Manga,
        source: HttpSource,
    ): Pair<UniFile, VerifiedLegacyDownloads.Location>? {
        val expectedUrl = expectedSharedLegacyUrl(source, SharedLegacyChapter(name, scanlator, url)) ?: return null
        val identity = SharedLegacyManga(manga)
        val chapterNames = getValidChapterDirNames(name, scanlator, url)
        for (title in sharedLegacyTitles(identity, source)) {
            for (chapterName in chapterNames) {
                val file = title.directory.findFile(chapterName) ?: continue
                val fileName = file.name ?: continue
                val location = title.location(fileName)
                if (verifySharedLegacyFile(file, identity, location) { it == expectedUrl } != null) {
                    return file to location
                }
            }
        }
        return null
    }

    private fun expectedSharedLegacyUrl(source: HttpSource, chapter: SharedLegacyChapter): String? {
        if (chapter.url.isBlank()) return null
        return try {
            source.getChapterUrl(
                SChapter.create().apply {
                    url = chapter.url
                    name = chapter.name
                },
            ).trim().takeIf { it.toHttpUrlOrNull() != null }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun sharedLegacyTitles(manga: SharedLegacyManga, source: HttpSource): Sequence<SharedLegacyTitle> = sequence {
        val claims = ownership.snapshot() ?: return@sequence
        val currentTitle = getMangaDirName(manga.title)
        val titles = claims.titleNames(source.id, manga.id, currentTitle, manga.url, probeUnassigned = true)
        for (parent in sharedSourceFolders(source)) {
            val parentName = parent.name ?: continue
            val sourceIds = claims.sourceClaimants(parentName)
            if (sourceIds.size < 2 || source.id !in sourceIds) continue
            for (title in titles) {
                val directory = parent.findFile(title)?.takeIf { it.isDirectory } ?: continue
                val titleName = directory.name ?: continue
                if (sharedTitleIsOwned(source.id, manga.url, parentName, titleName, sourceIds)) {
                    yield(SharedLegacyTitle(directory, parentName, titleName, sourceIds))
                }
            }
        }
    }

    private suspend fun verifySharedLegacyFile(
        file: UniFile,
        manga: SharedLegacyManga,
        location: VerifiedLegacyDownloads.Location,
        expectedWeb: (String) -> Boolean,
    ): String? {
        val metadata = readSharedDownloadComicInfo(context, file, xml) ?: return null
        val web = metadata.web?.value?.trim()?.split(Regex("\\s+"))?.lastOrNull() ?: return null
        return web.takeIf {
            expectedWeb(web) &&
                metadata.series?.value?.let(::getMangaDirName).equals(location.titleFolder, ignoreCase = true) &&
                sharedTitleIsOwned(manga.source, manga.url, location)
        }
    }

    /**
     * Returns a list of downloaded directories for the chapters that exist.
     *
     * @param chapters the chapters to query.
     * @param manga the manga of the chapter.
     * @param source the source of the chapter.
     */
    fun findChapterDirs(
        chapters: List<Chapter>,
        manga: Manga,
        source: Source,
    ): Pair<UniFile?, List<Pair<Chapter, UniFile>>> {
        val mangaDir = findMangaDir(manga, source) ?: return null to emptyList()
        return mangaDir to chapters.mapNotNull { chapter ->
            // KMK -->
            if (source.isLocal()) {
                val splitUrl = chapter.url.split('/', limit = 2)
                if (splitUrl.size < 2) {
                    null
                } else {
                    val (mangaDirName, chapterDirName) = splitUrl
                    (
                        mangaDir.findFile(chapterDirName)
                            ?: storageManager.getLocalSourceDirectory()?.findFile(mangaDirName)?.findFile(chapterDirName)
                        )?.let { chapter to it }
                }
            } else {
                // KMK <--
                if (chapter.mangaId != manga.id) return@mapNotNull null
                findChapterDir(chapter.name, chapter.scanlator, chapter.url, manga.ogTitle, source, manga.id, manga.url)
                    ?.let { chapter to it }
            }
        }
    }

    // SY -->
    /**
     * Returns a list of all files in manga directory
     *
     * @param chapters the chapters to query.
     * @param manga the manga of the chapter.
     * @param source the source of the chapter.
     */
    fun findUnmatchedChapterDirs(
        chapters: List<Chapter>,
        manga: Manga,
        source: Source,
    ): List<UniFile> {
        val mangaDir = findMangaDir(manga, source) ?: return emptyList()
        return mangaDir.listFiles().orEmpty().asList().filter {
            chapters.find { chp ->
                getValidChapterDirNames(chp.name, chp.scanlator, chp.url).any { dir ->
                    mangaDir.findFile(dir) != null
                }
            } == null ||
                it.name?.endsWith(Downloader.TMP_DIR_SUFFIX) == true
        }
    }
    // SY <--

    /**
     * Returns the download directory name for a source.
     *
     * @param source the source to query.
     */
    fun getSourceDirName(source: Source): String {
        return DiskUtil.buildValidFilename(
            source.toString(),
            disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames().get(),
        )
    }

    /**
     * Returns the download directory name for a manga.
     *
     * @param mangaTitle the title of the manga to query.
     */
    fun getMangaDirName(mangaTitle: String): String {
        return DiskUtil.buildValidFilename(
            mangaTitle,
            disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames().get(),
        )
    }

    /**
     * Returns the chapter directory name for a chapter.
     *
     * @param chapterName the name of the chapter to query.
     * @param chapterScanlator scanlator of the chapter to query.
     * @param chapterUrl url of the chapter to query.
     */
    fun getChapterDirName(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        disallowNonAsciiFilenames: Boolean = libraryPreferences.disallowNonAsciiFilenames().get(),
        // SY -->
        includeChapterUrlHash: Boolean = downloadPreferences.includeChapterUrlHash().get(),
        // SY <--
    ): String {
        var dirName = sanitizeChapterName(chapterName)
        if (!chapterScanlator.isNullOrBlank()) {
            dirName = chapterScanlator + "_" + dirName
        }
        // Subtract 7 bytes for hash and underscore, 4 bytes for .cbz
        dirName = DiskUtil.buildValidFilename(dirName, DiskUtil.MAX_FILE_NAME_BYTES - 11, disallowNonAsciiFilenames)
        /* SY --> */ if (includeChapterUrlHash) /* SY <-- */ dirName += "_" + md5(chapterUrl).take(6)
        return dirName
    }

    /**
     * Returns list of names that might have been previously used as
     * the directory name for a chapter.
     * Add to this list if naming pattern ever changes.
     *
     * @param chapterName the name of the chapter to query.
     * @param chapterScanlator scanlator of the chapter to query.
     * @param chapterUrl url of the chapter to query.
     */
    private fun getLegacyChapterDirNames(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
    ): List<String> {
        val sanitizedChapterName = sanitizeChapterName(chapterName)
        val chapterNameV1 = DiskUtil.buildValidFilename(
            when {
                !chapterScanlator.isNullOrBlank() -> "${chapterScanlator}_$sanitizedChapterName"
                else -> sanitizedChapterName
            },
        )

        // Get the filename that would be generated if the user were
        // using the other value for the disallow non-ASCII or non-hash
        // filenames setting. This ensures that chapters downloaded
        // before the user changed the setting can still be found.
        val otherChapterDirName =
            getChapterDirName(
                chapterName,
                chapterScanlator,
                chapterUrl,
                !libraryPreferences.disallowNonAsciiFilenames().get(),
                // SY -->
                !downloadPreferences.includeChapterUrlHash().get(),
                // SY <--
            )

        return buildList(2) {
            // Chapter name without hash (unable to handle duplicate
            // chapter names)
            add(chapterNameV1)
            add(otherChapterDirName)
        }
    }

    /**
     * Return the new name for the chapter (in case it's empty or blank)
     *
     * @param chapterName the name of the chapter
     */
    private fun sanitizeChapterName(chapterName: String): String {
        return chapterName.ifBlank {
            "Chapter"
        }
    }

    fun isChapterDirNameChanged(oldChapter: Chapter, newChapter: Chapter): Boolean {
        return getChapterDirName(oldChapter.name, oldChapter.scanlator, oldChapter.url) !=
            getChapterDirName(newChapter.name, newChapter.scanlator, newChapter.url)
    }

    /**
     * Returns valid downloaded chapter directory names.
     *
     * @param chapterName the name of the chapter.
     * @param chapterScanlator the scanlator group for the chapter, if any.
     * @param chapterUrl the unique URL of the chapter.
     */
    fun getValidChapterDirNames(chapterName: String, chapterScanlator: String?, chapterUrl: String): List<String> {
        val chapterDirName = getChapterDirName(chapterName, chapterScanlator, chapterUrl)
        val legacyChapterDirNames = getLegacyChapterDirNames(chapterName, chapterScanlator, chapterUrl)

        return buildList {
            // Folder of images
            add(chapterDirName)
            // Archived chapters
            add("$chapterDirName.cbz")

            // any legacy names
            legacyChapterDirNames.forEach {
                add(it)
                add("$it.cbz")
            }
        }
    }
}

package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import app.cash.sqldelight.db.SqlDriver
import com.hippo.unifile.UniFile
import eu.kanade.domain.chapter.model.toSChapter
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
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
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.i18n.MR
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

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
    private val chapterStatusRoot: () -> UniFile? = {
        val uri = Injekt.get<StoragePreferences>().baseStorageDirectory.get().toUri()
        // StorageManager.getDownloadsDirectory can create this directory.
        UniFile.fromUri(context, uri)?.findFile("downloads")
    },
) {

    private val ownership = DownloadFolderOwnership(ownershipPreferences)
    private val verifiedLegacy = VerifiedLegacyDownloads(ownershipPreferences)
    internal val verifiedLegacyChanges = verifiedLegacy.changes
    private val sharedTitleClaims by lazy {
        SharedDownloadTitleClaims(mangaDatabase(), mangaSqlDriver(), verifiedLegacy::notifyChange)
    }
    private val xml: XML by injectLazy()

    internal sealed interface SourceFolderReadiness
    internal class SourceFolderRegistrationAttempt : SourceFolderReadiness
    private data object SourceFolderRegistrationRefused : SourceFolderReadiness
    internal class SourceFolderRegistration(val liveFolders: Map<Long, String>) : SourceFolderReadiness

    private val sourceFolderReadiness = MutableStateFlow<SourceFolderReadiness>(SourceFolderRegistrationAttempt())
    internal val currentSourceFolderRegistration: SourceFolderRegistration?
        get() = sourceFolderReadiness.value as? SourceFolderRegistration
    internal val sourceFolderRegistration = sourceFolderReadiness
        .map { it as? SourceFolderRegistration }
        .distinctUntilChanged()

    internal suspend fun awaitSourceFolderRegistration(): SourceFolderRegistration? = withTimeoutOrNull(30.seconds) {
        sourceFolderReadiness.first { it !is SourceFolderRegistrationAttempt } as? SourceFolderRegistration
    }
    private val sourcesRecorded get() = currentSourceFolderRegistration != null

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
    internal suspend fun getMangaDir(
        manga: Manga,
        source: Source,
        registration: SourceFolderRegistration? = currentSourceFolderRegistration,
    ): Result<UniFile> {
        if (source.isLocal()) {
            if (downloadsDir == null) return unavailableFolder()
            return runCatching {
                requireNotNull(storageManager.getLocalSourceDirectory()?.createDirectory(getMangaDirName(manga.ogTitle)))
            }
        }
        if (registration == null || source.id != manga.source) return unavailableFolder()
        val registeredName = registration.liveFolders[source.id] ?: return unavailableFolder()
        val coroutine = currentCoroutineContext()
        val root = withCurrentSourceFolders(registration) {
            coroutine.ensureActive()
            downloadsDir
        } ?: return unavailableFolder()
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
        val claims = claimTitle(addressed, currentName, registration) ?: return unavailableFolder()
        val sourceNames = if (claims.sharedSourceNames(source.id).isNotEmpty()) {
            listOf(ownerSourceFolder(source.id))
        } else {
            claims.sourceNames(source.id, registeredName)
        }
        val titleNames = claims.titleNames(addressed.source, addressed.id, currentName, addressed.url)
        return withCurrentSourceFolders(registration) {
            coroutine.ensureActive()
            if (!isCurrentDownloadsRoot(root)) return@withCurrentSourceFolders unavailableFolder()
            allocateMangaDir(root, sourceNames, titleNames)
        } ?: unavailableFolder()
    }

    private fun allocateMangaDir(downloadsDir: UniFile, sourceNames: List<String>, titleNames: List<String>): Result<UniFile> {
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
    internal fun beginSourceRegistration(): SourceFolderRegistrationAttempt =
        SourceFolderRegistrationAttempt().also {
            sourceFolderReadiness.value = it
            verifiedLegacy.cancelProbes()
        }

    @Synchronized
    internal fun refuseSourceRegistration(attempt: SourceFolderRegistrationAttempt) {
        if (sourceFolderReadiness.value === attempt) sourceFolderReadiness.value = SourceFolderRegistrationRefused
    }

    @Synchronized
    internal fun <T> withCurrentSourceFolders(registration: SourceFolderRegistration, publish: () -> T): T? {
        return if (currentSourceFolderRegistration === registration) publish() else null
    }

    internal fun writeToCurrentDestination(
        registration: SourceFolderRegistration,
        mangaDir: UniFile,
        write: () -> UniFile,
    ): UniFile = withCurrentDownloadFolder(registration, mangaDir, write)
        ?: unavailableFolder().getOrThrow()

    internal fun <T : Any> withCurrentDownloadFolder(
        registration: SourceFolderRegistration,
        mangaDir: UniFile,
        action: () -> T,
    ): T? = withCurrentSourceFolders(registration) {
        val root = mangaDir.parentFile?.parentFile
        if (root != null && isCurrentDownloadsRoot(root)) action() else null
    }

    private fun isCurrentDownloadsRoot(root: UniFile): Boolean {
        val current = downloadsDir ?: return false
        val path = root.filePath
        return if (path != null) current.filePath == path else current.uri == root.uri
    }

    internal suspend fun recordSourceFolders(
        live: Collection<Source>,
        stored: List<StubSource>?,
        attempt: SourceFolderRegistrationAttempt = beginSourceRegistration(),
    ): Boolean = try {
        reconcileSourceFolders(live, stored, attempt)
    } finally {
        refuseSourceRegistration(attempt)
    }

    private suspend fun reconcileSourceFolders(
        live: Collection<Source>,
        stored: List<StubSource>?,
        attempt: SourceFolderRegistrationAttempt,
    ): Boolean {
        val registrationContext = currentCoroutineContext()
        val byId = live.associateBy { it.id }
        val observed = live.filterNot { it.isLocal() }.map { DownloadFolderOwnership.SourceFolder(it.id, getSourceDirName(it)) }
        val inferred = stored.orEmpty().filter { stub ->
            !stub.isLocal() && byId[stub.id]?.let { it.name != stub.name || it.lang != stub.lang } != false
        }.map { DownloadFolderOwnership.SourceFolder(it.id, getSourceDirName(it)) }
        if (stored == null) return false
        synchronized(this) {
            registrationContext.ensureActive()
            if (sourceFolderReadiness.value !== attempt || !ownership.recordSources(observed, inferred)) return false
        }
        // Discover only on-disk, previously unassigned folders. Shared folders need chapter metadata instead.
        val claims = ownership.snapshot() ?: return false
        val root = downloadsDir
        if (root != null) {
            // KMK: most known sources have no folder. Looking for each one held back the saved download counts at every start.
            val onDisk = root.listAtOnce(context)?.mapTo(hashSetOf()) { it.name.lowercase() }
            val missing = (observed + inferred).map { it.source }.distinct().flatMap { sourceId ->
                val keys = claims.sources.filter { it.source == sourceId && claims.sourceClaimants(it.name) == setOf(sourceId) }
                    .map { it.name }.toSet()
                val titles = keys.filter { onDisk == null || it.lowercase() in onDisk }.flatMap { key ->
                    root.findFile(key)?.listFolders(context).orEmpty()
                        .mapNotNull { it.name }.filterNot { claims.isTitleClaimed(sourceId, it) }
                }.associateBy { it.lowercase() }
                if (titles.isEmpty()) return@flatMap emptyList()
                mangaRows(sourceId).orEmpty().mapNotNull { manga ->
                    val title = titles[getMangaDirName(manga.ogTitle).lowercase()] ?: return@mapNotNull null
                    DownloadFolderOwnership.TitleFolder(sourceId, DownloadFolderOwnership.MangaOwner(manga.id, manga.url), title)
                }
            }
            synchronized(this) {
                registrationContext.ensureActive()
                if (sourceFolderReadiness.value !== attempt) return false
                if (missing.isNotEmpty() && ownership.recordTitles(missing) == null) return false
            }
        }
        synchronized(this) {
            registrationContext.ensureActive()
            if (sourceFolderReadiness.value !== attempt) return false
            sourceFolderReadiness.value = SourceFolderRegistration(observed.associate { it.source to it.name })
        }
        return true
    }

    /** Save the departing path before the title row stops identifying it, even if a queue write is still pending. */
    internal suspend fun retainMangaFolder(manga: Manga, source: Source, newTitle: String): Boolean {
        val oldName = getMangaDirName(manga.ogTitle)
        val newName = getMangaDirName(newTitle)
        if (manga.isLocal() || oldName == newName) return true
        val registration = currentSourceFolderRegistration ?: return false
        val coroutine = currentCoroutineContext()
        val invalidated = withCurrentSourceFolders(registration) {
            coroutine.ensureActive()
            verifiedLegacy.invalidateTitles(manga.source, oldName, newName)
        } ?: return false
        if (!invalidated) return false
        val claims = ownership.snapshot() ?: return false
        if (claims.isTitleClaimed(manga.source, oldName)) return currentSourceFolderRegistration === registration
        val folders = sourceFolders(source) + sharedSourceFolders(source)
        if (downloadsDir != null && folders.none { it.findFile(oldName)?.isDirectory == true }) {
            return currentSourceFolderRegistration === registration
        }
        return claimTitle(manga, oldName, registration) != null
    }

    // KMK -->
    /**
     * Assigns folders in the source's own folder to the manga with that title, as registering the sources does when the app
     * starts. True when one was assigned. Without [listed] each folder is looked up first, as it may not exist.
     */
    internal suspend fun claimFoundTitles(
        registration: SourceFolderRegistration,
        sourceId: Long,
        folders: Set<String>,
        listed: Boolean = false,
    ): Boolean {
        val claims = ownership.snapshot() ?: return false
        if (claims.sharedSourceNames(sourceId).isNotEmpty()) return false
        val unassigned = folders.filterNot { claims.isTitleClaimed(sourceId, it) }
        if (unassigned.isEmpty()) return false
        val found = if (listed) {
            unassigned
        } else {
            val root = downloadsDir ?: return false
            val parents = claims.sources.filter { it.source == sourceId && claims.sourceClaimants(it.name) == setOf(sourceId) }
                .mapNotNull { root.findFile(it.name)?.takeIf(UniFile::isDirectory) }
            unassigned.mapNotNull { name ->
                parents.firstNotNullOfOrNull { parent -> parent.findFile(name)?.takeIf(UniFile::isDirectory)?.name }
            }
        }.associateBy { it.lowercase() }
        if (found.isEmpty()) return false
        val titles = mangaRows(sourceId).orEmpty().mapNotNull { manga ->
            val title = found[getMangaDirName(manga.ogTitle).lowercase()] ?: return@mapNotNull null
            DownloadFolderOwnership.TitleFolder(sourceId, DownloadFolderOwnership.MangaOwner(manga.id, manga.url), title)
        }
        if (titles.isEmpty()) return false
        val coroutine = currentCoroutineContext()
        return withCurrentSourceFolders(registration) {
            coroutine.ensureActive()
            ownership.recordTitles(titles) != null
        } == true
    }
    // KMK <--

    private suspend fun claimTitle(
        manga: Manga,
        name: String,
        registration: SourceFolderRegistration,
    ): DownloadFolderOwnership.Claims? {
        val known = ownership.snapshot() ?: return null
        if (known.isTitleClaimed(manga.source, name)) return known
        val peers = mangaRows(manga.source) ?: return null
        val owners = peers.asSequence()
            .filter { getMangaDirName(it.ogTitle).equals(name, ignoreCase = true) }
            .map { DownloadFolderOwnership.MangaOwner(it.id, it.url) }.toSet() +
            DownloadFolderOwnership.MangaOwner(manga.id, manga.url)
        val coroutine = currentCoroutineContext()
        return withCurrentSourceFolders(registration) {
            coroutine.ensureActive()
            ownership.recordTitle(manga.source, name, owners)
        }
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

    internal fun chapterStatusLookup(): ChapterStatusLookup? {
        val registration = currentSourceFolderRegistration ?: return null
        val claims = ownership.snapshot() ?: return null
        val root = readableChapterStatusRoot() ?: return null
        return ChapterStatusLookup(registration, claims, root)
    }

    private fun readableChapterStatusRoot(): UniFile? = try {
        chapterStatusRoot()?.takeIf { it.isDirectory && it.canRead() }
    } catch (_: SecurityException) {
        null
    }

    /** One conversion owns the resolved parents. Missing parents are memoized too. */
    internal inner class ChapterStatusLookup(
        private val registration: SourceFolderRegistration,
        private val claims: DownloadFolderOwnership.Claims,
        private val root: UniFile,
    ) {
        val rootUri: Uri = root.uri
        private val sourceDirs = mutableMapOf<String, UniFile?>()

        fun isCurrent(): Boolean =
            currentSourceFolderRegistration === registration && ownership.snapshot() === claims &&
                readableChapterStatusRoot()?.uri == rootUri

        /** Validate the same claimed path without scanning the source or title again. */
        fun ownsCleanupFolder(folder: UniFile, manga: Manga): Boolean {
            val parent = folder.parentFile ?: return false
            val sourceName = parent.name ?: return false
            val title = folder.name ?: return false
            if (parent.parentFile?.uri != rootUri) return false
            val sourceOwned = claims.sourceClaimants(sourceName) == setOf(manga.source) ||
                sourceName == ownerSourceFolder(manga.source)
            val owners = claims.titleOwners(manga.source, title)
            return sourceOwned && owners.isNotEmpty() && owners.all { it.url == manga.url } && isCurrent()
        }

        private fun findMangaFolder(sourceName: String, titleName: String): UniFile? {
            if (sourceName !in sourceDirs) {
                sourceDirs[sourceName] = root.findFile(sourceName)?.takeIf { it.isDirectory }
            }
            return sourceDirs[sourceName]?.findFile(titleName)?.takeIf { it.isDirectory }
        }

        suspend fun downloadedIds(
            manga: Manga,
            source: Source,
            chapters: List<Chapter>,
            indexed: (sourceName: String, titleName: String, relevant: Set<String>) -> Set<String>?,
        ): Set<Long> {
            val coroutine = currentCoroutineContext()
            val currentSource = getSourceDirName(source)
            val currentTitle = getMangaDirName(manga.ogTitle)
            val titleNames = claims.titleNames(source.id, manga.id, currentTitle, manga.url)
            val hasSharedFolders = claims.sharedSourceNames(source.id).isNotEmpty()

            val owned = if (titleNames.isEmpty()) {
                // A missing claim gives no authority to probe a display-name path.
                emptySet()
            } else {
                val exclusiveNames = claims.sourceNames(source.id, currentSource)
                val sourceNames = if (hasSharedFolders) {
                    listOf(ownerSourceFolder(source.id)) + exclusiveNames
                } else {
                    exclusiveNames
                }
                val ordinary = !hasSharedFolders && sourceNames == listOf(currentSource) && titleNames == listOf(currentTitle)
                val candidates = chapters.map { chapter ->
                    coroutine.ensureActive()
                    chapter.id to getValidChapterDirNames(chapter.name, chapter.scanlator, chapter.url)
                }
                val relevant = candidates.flatMapTo(mutableSetOf()) { it.second }
                val present = (if (ordinary) indexed(currentSource, currentTitle, relevant) else null) ?: buildSet {
                    for (sourceName in sourceNames) {
                        for (titleName in titleNames) {
                            coroutine.ensureActive()
                            val folder = findMangaFolder(sourceName, titleName) ?: continue
                            for (file in folder.listFiles().orEmpty()) {
                                coroutine.ensureActive()
                                val name = file.name ?: continue
                                if (name !in relevant && name.removeSuffix(".cbz") !in relevant) continue
                                file.chapterIndexName(name)?.takeIf(relevant::contains)?.let { add(it) }
                            }
                        }
                    }
                }
                candidates.mapNotNullTo(mutableSetOf()) { (id, names) ->
                    coroutine.ensureActive()
                    id.takeIf { names.any(present::contains) }
                }
            }

            if (!hasSharedFolders || owned.size == chapters.size) return owned
            return owned + verifiedLegacy.availableChapterIds(
                manga,
                chapters.filter { it.id !in owned },
                ::ownsVerifiedLegacyLocation,
            ) { sourceName, titleName, names ->
                val folder = findMangaFolder(sourceName, titleName)
                buildMap {
                    for (file in folder?.listFiles().orEmpty()) {
                        coroutine.ensureActive()
                        val name = file.name ?: continue
                        if (name in names) putIfAbsent(name, file)
                    }
                }
            }
        }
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
            libraryPreferences.disallowNonAsciiFilenames.get(),
        )
        val possible = sourceIds.flatMap { id ->
            val rememberedUrls = claims.titleOwners(id, titleFolder).map { it.url }
            (currentRows.getValue(id) + rememberedUrls).map { url -> id to url }
        }.toSet()
        return possible == setOf(sourceId to mangaUrl)
    }

    internal fun hasMangaFolderClaim(source: Source, mangaFolderName: String): Boolean =
        !source.isLocal() && (ownership.snapshot()?.isTitleClaimed(source.id, mangaFolderName) ?: true)

    internal fun cleanUnclaimedMangaFolder(source: Source, folder: UniFile): Int {
        val name = folder.name ?: return 0
        if (source.isLocal()) return 0
        return ownership.cleanUnclaimedTitle(source.id, name) {
            val count = 1 + folder.listFiles().orEmpty().size
            check(folder.delete()) { "The unused download folder could not be removed" }
            count
        } ?: 0
    }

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
        // Avoid a storage-provider query for every catalogue entry with no owned download folder.
        if (names.isEmpty()) return emptySequence()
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
        if (source.isLocal()) return files.firstOrNull()
        val registration = currentSourceFolderRegistration ?: return null
        for (file in files) {
            val name = file.parentFile?.name ?: continue
            val claims = claimTitle(manga, name, registration) ?: return null
            if (claims.titleOwners(source.id, name).all { it.url == manga.url }) {
                return file.takeIf { currentSourceFolderRegistration === registration }
            }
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
        val coroutine = currentCoroutineContext()
        return withCurrentSourceFolders(registration) {
            coroutine.ensureActive()
            if (match == null) {
                verifiedLegacy.forget(key, generation)
                return@withCurrentSourceFolders null
            }
            val (file, location) = match
            verifiedLegacy.remember(
                key,
                VerifiedLegacyDownloads.Chapter(manga.url, manga.ogTitle, chapterName, chapterScanlator),
                location,
                file,
                generation,
            )
            file
        }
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
        return verifiedChapterWeb(file, location.titleFolder, expectedWeb = expectedWeb)?.takeIf {
            sharedTitleIsOwned(manga.source, manga.url, location)
        }
    }

    /** A legacy display name can survive the removal or replacement of its original chapter row. */
    internal suspend fun matchesCleanupChapter(
        file: UniFile,
        folder: UniFile,
        source: Source,
        chapter: Chapter,
        customTitle: String? = null,
    ): Boolean {
        if (source !is HttpSource || file.parentFile?.uri != folder.uri) return false
        val title = folder.name ?: return false
        val expected = expectedSharedLegacyUrl(source, SharedLegacyChapter(chapter.name, chapter.scanlator, chapter.url))
            ?: return false
        return verifiedChapterWeb(file, title, customTitle?.let(::getMangaDirName)) { it == expected } != null
    }

    // KMK -->
    /**
     * Whether [file] is surely [chapter]'s download, to remove after reading: named with the chapter's URL hash, or
     * holding ComicInfo whose own address is the chapter's (the last one saved, after any tracker pages). Every download
     * this app makes saves that address. A file under a name without the hash may be another chapter's with the same
     * display name, such as one left by a deleted chapter: with missing, unreadable or other metadata it isn't. The same
     * chapter on a moved source domain still matches by path.
     */
    internal suspend fun provesQueuedChapter(file: UniFile, source: Source, chapter: Chapter): Boolean {
        if (source !is HttpSource) return false
        val name = file.name?.let { if (it.endsWith(".cbz", ignoreCase = true)) it.dropLast(4) else it } ?: return false
        val hashedNames = listOf(true, false).map { ascii ->
            getChapterDirName(chapter.name, chapter.scanlator, chapter.url, ascii, includeChapterUrlHash = true)
        }
        val hashed = hashedNames.any { it.equals(name, ignoreCase = true) }
        val expected = expectedSharedLegacyUrl(source, SharedLegacyChapter(chapter.name, chapter.scanlator, chapter.url))
        val web = readSharedDownloadComicInfo(context, file, xml)?.web?.value?.takeIf { it.isNotBlank() }
        // Named with its hash: its own, unless its metadata names another chapter (a name that only looks hashed).
        if (hashed) return web == null || expected == null || webNamesChapter(web, expected)
        return expected != null && webNamesChapter(web, expected)
    }
    // KMK <--

    /** Download Space may use the exact URL if it identifies just one chapter in the owned folder. */
    internal fun uniqueDownloadSpaceChapterUrls(source: Source, chapters: List<Chapter>): Map<Long, String> {
        if (source !is HttpSource) return emptyMap()
        val chaptersByUrl = chapters.filter { it.url.isNotBlank() }.groupBy { chapter ->
            try {
                // Use the same full chapter and URL as the metadata writer.
                source.getChapterUrl(chapter.toSChapter()).trim()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return emptyMap()
            }
        }
        return chaptersByUrl.mapNotNull { (url, matching) ->
            val chapter = matching.singleOrNull() ?: return@mapNotNull null
            if (url.toHttpUrlOrNull() == null) return@mapNotNull null
            chapter.id to url
        }.toMap()
    }

    internal suspend fun matchesDownloadSpaceChapterUrl(file: UniFile, folder: UniFile, exactUrl: String): Boolean =
        file.parentFile?.uri == folder.uri && verifiedChapterWeb(file, title = null) { it == exactUrl } != null

    private suspend fun verifiedChapterWeb(
        file: UniFile,
        title: String?,
        customTitle: String? = null,
        expectedWeb: (String) -> Boolean,
    ): String? {
        val metadata = readSharedDownloadComicInfo(context, file, xml) ?: return null
        val web = metadata.web?.value?.trim()?.split(Regex("\\s+"))?.lastOrNull() ?: return null
        if (!expectedWeb(web)) return null
        val series = metadata.series?.value?.let(::getMangaDirName) ?: return null
        return web.takeIf { title == null || series.equals(title, ignoreCase = true) || series.equals(customTitle, ignoreCase = true) }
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
    internal fun findKnownTemporaryChapterDirs(
        chapters: List<Chapter>,
        manga: Manga,
        source: Source,
    ): List<UniFile> {
        if (source.isLocal()) return emptyList()
        val mangaDir = findMangaDir(manga, source) ?: return emptyList()
        val chapterNames = chapters.asSequence()
            .filter { it.mangaId == manga.id }
            .map { getChapterDirName(it.name, it.scanlator, it.url) }
            .toSet()
        if (chapterNames.isEmpty()) return emptyList()
        return mangaDir.listFiles().orEmpty().filter { isKnownTemporaryDownload(it.name, chapterNames) }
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
            disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames.get(),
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
            disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames.get(),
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
        disallowNonAsciiFilenames: Boolean = libraryPreferences.disallowNonAsciiFilenames.get(),
        // SY -->
        includeChapterUrlHash: Boolean = downloadPreferences.includeChapterUrlHash.get(),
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
                !libraryPreferences.disallowNonAsciiFilenames.get(),
                // SY -->
                !downloadPreferences.includeChapterUrlHash.get(),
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

/** Shared by the index scan and live chapter-status reads. */
internal fun UniFile.chapterIndexName(name: String): String? = chapterIndexName(name, { isDirectory }, { isFile })

internal inline fun chapterIndexName(name: String, isDirectory: () -> Boolean, isFile: () -> Boolean): String? = when {
    name.endsWith(Downloader.TMP_DIR_SUFFIX) -> null
    isDirectory() -> name
    name.endsWith(".cbz") && isFile() -> name.removeSuffix(".cbz")
    else -> null
}

// KMK -->
/** Whether ComicInfo's [web] addresses end with [expected], allowing for a moved domain. */
internal fun webNamesChapter(web: String?, expected: String): Boolean {
    val saved = web?.trim()?.split(Regex("\\s+"))?.lastOrNull()?.takeIf { it.isNotEmpty() } ?: return false
    val place = { url: String ->
        url.toHttpUrlOrNull()?.let {
            it.encodedPath + it.encodedQuery?.let { query -> "?$query" }.orEmpty() +
                it.encodedFragment?.let { fragment -> "#$fragment" }.orEmpty()
        }
    }
    val expectedPlace = place(expected)
    return saved == expected || (expectedPlace != null && place(saved) == expectedPlace)
}
// KMK <--

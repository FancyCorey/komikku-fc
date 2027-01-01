package eu.kanade.tachiyomi.data.download

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * Cache where we dump the downloads directory from the filesystem. This class is needed because
 * directory checking is expensive and it slows down the app. The cache is invalidated by the time
 * defined in [renewInterval] as we don't have any control over the filesystem and the user can
 * delete the folders at any time without the app noticing.
 */
class DownloadCache(
    private val context: Context,
    private val provider: DownloadProvider = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val extensionManager: ExtensionManager = Injekt.get(),
    private val storageManager: StorageManager = Injekt.get(),
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO),
) {

    // KMK -->
    private val downloadPreferences: DownloadPreferences = Injekt.get()
    // KMK <--

    private val _changes: Channel<Unit> = Channel(Channel.UNLIMITED)
    val changes = merge(_changes.receiveAsFlow(), provider.verifiedLegacyChanges)
        .onStart { emit(Unit) }
        .shareIn(scope, SharingStarted.Lazily, 1)

    internal val chapterStatusChanges = merge(
        changes,
        storageManager.changes,
        provider.sourceFolderRegistration.drop(1).map { Unit },
    )

    /**
     * The interval after which this cache should be invalidated. 1 hour shouldn't cause major
     * issues, as the cache is only used for UI feedback.
     */
    private val renewInterval // = 1.hours.inWholeMilliseconds
        // KMK -->
        get() = downloadPreferences.downloadCacheRenewInterval.get()
            .hours.inWholeMilliseconds
    // KMK <--

    /**
     * The last time the cache was refreshed.
     */
    private var lastRenew = 0L
    private var renewalJob: Job? = null
    // Protected by the DownloadCache monitor, like renewalJob.
    private var renewalNeedsRegistration = false

    // KMK --> Protected by the monitor too. A screen asking for counts must not start a full listing before the saved one is read.
    private var savedListPending = true
    private var renewalWaitingForSavedList = false
    // KMK <--

    private val _isInitializing = MutableStateFlow(false)
    val isInitializing = _isInitializing
        .debounce(1000L) // Don't notify if it finishes quickly enough
        .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    private val diskCacheFile: File
        get() = File(context.cacheDir, "dl_index_cache_v3")

    private val rootDownloadsDirMutex = Mutex()
    private var rootDownloadsDir = RootDirectory(storageManager.getDownloadsDirectory())
    // Accessed under rootDownloadsDirMutex, including when reusing an uncommitted scan.
    private var indexRevision = 0L

    init {
        scope.launch {
            try {
                if (!diskCacheFile.exists()) {
                    // KMK: Android may clear the saved list. When it's only renewed by hand, downloads would seem gone.
                    if (renewInterval < 0L) {
                        provider.sourceFolderRegistration.filterNotNull().first()
                        renewCache(force = true)
                    }
                    return@launch
                }
                val registration = provider.sourceFolderRegistration.filterNotNull().first()
                val diskCache = diskCacheFile.inputStream().use {
                    ProtoBuf.decodeFromByteArray<RootDirectory>(it.readBytes())
                }
                val sources = getSourceMap()
                rootDownloadsDirMutex.withLock {
                    synchronized(this@DownloadCache) {
                        provider.withCurrentSourceFolders<Unit>(registration) {
                            if (renewalJob?.isActive == true || renewalNeedsRegistration) return@withCurrentSourceFolders
                            val root = storageManager.getDownloadsDirectory() ?: return@withCurrentSourceFolders
                            if (indexRevision == 0L && diskCache.dir?.uri == root.uri &&
                                diskCache.folderMapping?.sources == sources
                            ) {
                                rootDownloadsDir = diskCache
                                indexRevision++
                                lastRenew = System.currentTimeMillis()
                                // KMK -->
                                // Screens already showing counts read them again. The file itself hasn't changed.
                                _changes.trySend(Unit)
                                checkSavedList()
                                // KMK <--
                            } else {
                                renewCache(force = true)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logCacheFailure("disk read", e)
                // KMK -->
                // Like a missing list: nothing else would replace a damaged one until a screen asks again.
                renewCache(force = true)
            } finally {
                savedListRead()
                // KMK <--
            }
        }

        scope.launch {
            provider.sourceFolderRegistration.filterNotNull().collectLatest { registration ->
                // The active renewal handles changes it observes while scanning.
                synchronized(this@DownloadCache) { renewalJob }?.join()
                rootDownloadsDirMutex.withLock {
                    val indexed = rootDownloadsDir.folderMapping
                    val sources = getSourceMap()
                    synchronized(this@DownloadCache) {
                        provider.withCurrentSourceFolders<Unit>(registration) {
                            if (renewalNeedsRegistration || (indexed != null && indexed.sources != sources)) {
                                renewCache(force = true)
                            }
                        }
                    }
                }
            }
        }

        storageManager.changes
            .onEach { invalidateCache() }
            .launchIn(scope)
    }

    // KMK -->
    /** From here on, screens may start a listing. One asked for while the saved list was being read starts if it's still needed. */
    @Synchronized
    private fun savedListRead() {
        savedListPending = false
        if (renewalWaitingForSavedList) renewCache()
        renewalWaitingForSavedList = false
    }

    /**
     * The saved list can be older than the folder: files added or restored while the app was closed, or a chapter that finished
     * just before it closed. Reading it also restarts the renewal interval, so short visits would never look again. Look once,
     * shortly after opening, unless the list is only renewed by hand.
     */
    private fun checkSavedList() {
        if (renewInterval < 0L) return
        val loaded = lastRenew
        scope.launch {
            delay(SAVED_LIST_CHECK_DELAY)
            synchronized(this@DownloadCache) {
                if (lastRenew == loaded) renewCache(force = true)
            }
        }
    }

    /**
     * Looks at one manga's own folder, so its page doesn't depend on the last full listing. [byHand] is a refresh by the user;
     * without it nothing happens when the list is only renewed by hand.
     */
    internal suspend fun recheckManga(manga: Manga, byHand: Boolean) {
        if (manga.isLocal() || (!byHand && renewInterval < 0L)) return
        try {
            val registration = provider.currentSourceFolderRegistration ?: return
            if (storageManager.getDownloadsDirectory() == null) return
            val source = sourceManager.getOrStub(manga.source)
            val claimed = provider.claimFoundTitles(registration, manga.source, setOf(provider.getMangaDirName(manga.ogTitle)))
            // Pages read these folders directly, the index doesn't describe them.
            val changed = !provider.needsOwnedFolderLookup(manga.id, manga.ogTitle, source, manga.url) &&
                relistManga(manga, source, registration)
            // After a refresh the page always looks again: without a listing, or with its own folders, nothing here can tell.
            if (claimed || changed || byHand) notifyChanges()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logCacheFailure("manga check", e)
        }
    }

    /** True when the index changed. The folder is read without the lock, and read again if the index moved on meanwhile. */
    private suspend fun relistManga(
        manga: Manga,
        source: Source,
        registration: DownloadProvider.SourceFolderRegistration,
    ): Boolean {
        repeat(3) {
            val title = provider.getMangaDirName(manga.ogTitle)
            val (revision, indexedParent) = rootDownloadsDirMutex.withLock {
                indexRevision to rootDownloadsDir.sourceDirs[manga.source]?.dir
            }
            val folder = provider.findMangaDir(manga, source)
            // KMK: a transient failed lookup is not proof of deletion. Verify against the indexed parent.
            if (folder == null) {
                val siblings = indexedParent?.listFolders(context, requireComplete = true) ?: return false
                if (siblings.any { it.name.equals(title, ignoreCase = true) }) return false
            }
            val names = folder?.listChapterNames(context, requireComplete = true) ?: mutableSetOf()
            rootDownloadsDirMutex.withLock {
                if (indexRevision != revision) return@repeat
                // A folder that couldn't be looked up says nothing about its contents.
                if (provider.currentSourceFolderRegistration !== registration) return false
                // Without a listing there is nothing to correct: the first one finds everything.
                val mapping = rootDownloadsDir.folderMapping ?: return false
                if (rootDownloadsDir.dir?.uri != storageManager.getDownloadsDirectory()?.uri) return false
                val sourceDir = rootDownloadsDir.sourceDirs[manga.source]
                val listed = sourceDir?.mangaDirs?.get(title)
                if (listed?.chapterDirs.orEmpty() == names) return false
                if (folder == null) {
                    if (sourceDir != null) sourceDir.mangaDirs -= title
                } else {
                    val parent = folder.parentFile ?: return false
                    if (mapping.sources[parent.name?.lowercase()] != manga.source) return false
                    if (sourceDir != null && sourceDir.dir?.uri != parent.uri) return false
                    val target = sourceDir ?: SourceDirectory(parent).also { rootDownloadsDir.sourceDirs += manga.source to it }
                    target.mangaDirs += title to MangaDirectory(folder, names)
                }
                indexRevision++
                return true
            }
        }
        return false
    }
    // KMK <--

    /**
     * Returns true if the chapter is downloaded.
     *
     * @param chapterName the name of the chapter to query.
     * @param chapterScanlator scanlator of the chapter to query
     * @param chapterUrl the url of the chapter to query
     * @param mangaTitle the title of the manga to query.
     * @param sourceId the id of the source of the chapter.
     * @param skipCache whether to skip the directory cache and check in the filesystem.
     */
    fun isChapterDownloaded(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        mangaTitle: String,
        sourceId: Long,
        mangaId: Long,
        skipCache: Boolean,
    ): Boolean {
        val source = sourceManager.getOrStub(sourceId)
        if (skipCache || provider.needsOwnedFolderLookup(mangaId, mangaTitle, source)) {
            return provider.hasAvailableChapter(chapterName, chapterScanlator, chapterUrl, mangaTitle, source, mangaId)
        }

        renewCache()

        val sourceDir = rootDownloadsDir.sourceDirs[sourceId]
        if (sourceDir != null) {
            val mangaDir = sourceDir.mangaDirs[provider.getMangaDirName(mangaTitle)]
            if (mangaDir != null) {
                return provider.getValidChapterDirNames(
                    chapterName,
                    chapterScanlator,
                    chapterUrl,
                ).any { it in mangaDir.chapterDirs }
            }
        }
        return false
    }

    internal suspend fun downloadedChapterIds(
        details: DownloadProvider.DetailDownloads,
        queuedChapterIds: Set<Long>,
    ): Set<Long> {
        val (manga, chapters, childOwners) = details
        val coroutine = currentCoroutineContext()
        val byOwner = chapters.asSequence().filter { it.id !in queuedChapterIds }
            .groupBy { childOwners[it.mangaId] ?: manga }
        if (byOwner.keys.all { it.isLocal() }) return emptySet()

        return try {
            val lookup = provider.chapterStatusLookup() ?: return emptySet()
            val sources = mutableMapOf<Long, Source>()
            val downloaded = buildSet {
                for ((owner, ownedChapters) in byOwner) {
                    coroutine.ensureActive()
                    if (owner.isLocal()) continue
                    val source = sources.getOrPut(owner.source) { sourceManager.getOrStub(owner.source) }
                    addAll(
                        lookup.downloadedIds(owner, source, ownedChapters) { sourceName, titleName, relevant ->
                            val sourceKey = sourceName.lowercase()
                            // An in-flight index scan must not block the manga screen.
                            if (!rootDownloadsDirMutex.tryLock()) return@downloadedIds null
                            try {
                                val index = rootDownloadsDir
                                if (index.dir?.uri != lookup.rootUri ||
                                    index.folderMapping?.sources?.get(sourceKey) != owner.source ||
                                    !isChapterStatusIndexFresh()
                                ) {
                                    return@downloadedIds null
                                }
                                val names = index.sourceDirs[owner.source]?.mangaDirs?.get(titleName)?.chapterDirs.orEmpty()
                                if (names.isEmpty()) return@downloadedIds emptySet()
                                relevant.filterTo(mutableSetOf()) { it in names }
                            } finally {
                                rootDownloadsDirMutex.unlock()
                            }
                        },
                    )
                }
            }
            if (downloaded.isEmpty() || lookup.isCurrent()) downloaded else emptySet()
        } catch (_: SecurityException) {
            // Permissions can change during folder resolution.
            emptySet()
        }
    }

    @Synchronized
    private fun isChapterStatusIndexFresh(): Boolean =
        lastRenew != 0L && (renewInterval < 0L || lastRenew + renewInterval >= System.currentTimeMillis())

    /**
     * Returns the amount of downloaded chapters.
     */
    fun getTotalDownloadCount(): Int {
        renewCache()

        return rootDownloadsDir.sourceDirs.entries.sumOf { (sourceId, sourceDir) ->
            sourceDir.mangaDirs.entries.sumOf { (title, mangaDir) ->
                if (provider.canCountCachedTitle(sourceId, sourceDir.dir?.name, title)) mangaDir.chapterDirs.size else 0
            }
        } + provider.verifiedLegacyCount(sourceManager)
    }

    /**
     * Returns the amount of downloaded chapters for a manga.
     * This method is quick, but might count other junk files
     * It's still maybe useful while developing the clean-up features
     *
     * @param manga the manga to check.
     */
    fun getDownloadCount(manga: Manga): Int {
        val source = sourceManager.getOrStub(manga.source)
        if (provider.needsOwnedFolderLookup(manga.id, manga.ogTitle, source, manga.url)) {
            return provider.ownedDownloadCount(manga, source) + provider.verifiedLegacyCount(sourceManager, manga)
        }
        renewCache()

        val sourceDir = rootDownloadsDir.sourceDirs[manga.source]
        if (sourceDir != null) {
            val mangaDir = sourceDir.mangaDirs[
                provider.getMangaDirName(/* SY --> */ manga.ogTitle /* SY <-- */),
            ]
            if (mangaDir != null) {
                return mangaDir.chapterDirs.size
            }
        }
        return 0
    }

    /**
     * Adds a chapter that has just been download to this cache.
     *
     * @param chapterDirName the downloaded chapter's directory name.
     * @param mangaUniFile the directory of the manga.
     * @param manga the manga of the chapter.
     */
    suspend fun addChapter(chapterDirName: String, mangaUniFile: UniFile, manga: Manga) {
        rootDownloadsDirMutex.withLock {
            val sourceUniFile = mangaUniFile.parentFile ?: return
            val mapping = rootDownloadsDir.folderMapping
            val folder = sourceUniFile.name?.lowercase()
            if (mapping != null &&
                (
                    folder == null || mapping.sources[folder] != manga.source ||
                        sourceUniFile.parentFile?.uri != rootDownloadsDir.dir?.uri
                    )
            ) {
                return
            }
            indexRevision++
            var sourceDir = rootDownloadsDir.sourceDirs[manga.source]
            if (sourceDir == null) {
                sourceDir = SourceDirectory(sourceUniFile)
                rootDownloadsDir.sourceDirs += manga.source to sourceDir
            } else if (sourceDir.dir?.uri != sourceUniFile.uri) {
                // The index has one directory per source. Historical paths use the provider lookup.
                return
            }

            val mangaDirName = mangaUniFile.name ?: return
            var mangaDir = sourceDir.mangaDirs[mangaDirName]
            if (mangaDir == null) {
                mangaDir = MangaDirectory(mangaUniFile)
                sourceDir.mangaDirs += mangaDirName to mangaDir
            }

            // Save the chapter directory
            mangaDir.chapterDirs += chapterDirName
        }

        notifyChanges()
    }

    /**
     * Removes a chapter that has been deleted from this cache.
     *
     * @param chapter the chapter to remove.
     * @param manga the manga of the chapter.
     */
    suspend fun removeChapter(chapter: Chapter, manga: Manga) {
        rootDownloadsDirMutex.withLock {
            indexRevision++
            val sourceDir = rootDownloadsDir.sourceDirs[manga.source] ?: return
            val mangaDir = sourceDir.mangaDirs[
                provider.getMangaDirName(
                    // SY -->
                    manga.ogTitle,
                    // SY <--
                ),
            ] ?: return
            provider.getValidChapterDirNames(chapter.name, chapter.scanlator, chapter.url).forEach {
                if (it in mangaDir.chapterDirs) {
                    mangaDir.chapterDirs -= it
                }
            }
        }

        notifyChanges()
    }

    /**
     * Removes a list of chapters that have been deleted from this cache.
     *
     * @param chapters the list of chapter to remove.
     * @param manga the manga of the chapter.
     */
    suspend fun removeChapters(chapters: List<Chapter>, manga: Manga) {
        rootDownloadsDirMutex.withLock {
            indexRevision++
            val sourceDir = rootDownloadsDir.sourceDirs[manga.source] ?: return
            val mangaDir = sourceDir.mangaDirs[
                provider.getMangaDirName(
                    // SY -->
                    manga.ogTitle,
                    // SY <--
                ),
            ] ?: return
            chapters.forEach { chapter ->
                provider.getValidChapterDirNames(chapter.name, chapter.scanlator, chapter.url).forEach {
                    if (it in mangaDir.chapterDirs) {
                        mangaDir.chapterDirs -= it
                    }
                }
            }
        }

        notifyChanges()
    }

    /** Evict only folders whose deletion the storage provider confirmed. */
    internal suspend fun removeMangaFolders(sourceId: Long, deletedUris: Set<Uri>) {
        if (deletedUris.isEmpty()) return
        rootDownloadsDirMutex.withLock {
            indexRevision++
            val sourceDir = rootDownloadsDir.sourceDirs[sourceId]
            if (sourceDir != null) {
                sourceDir.mangaDirs = sourceDir.mangaDirs.filterValues { it.dir?.uri !in deletedUris }
            }
        }
        // Historical paths use the provider rather than this index, but still need a UI update.
        notifyChanges()
    }

    @Synchronized
    fun invalidateCache() {
        resetRenewal()
        renewCache(force = true)
    }

    @Synchronized
    fun cleanInvalidDownloads() {
        resetRenewal()
        renewCache()
    }

    /** KMK: waits for a listing that is under way, so downloads aren't taken for missing before they were looked at. */
    suspend fun awaitListed() {
        withTimeoutOrNull(30.seconds) { provider.sourceFolderRegistration.filterNotNull().first() }
        renewCache(force = lastRenew == 0L)
        synchronized(this) { renewalJob }?.join()
    }

    private fun resetRenewal() {
        lastRenew = 0L
        renewalJob?.cancel()
        renewalJob = null
        updateDiskCacheJob?.cancel()
        _isInitializing.value = false
    }

    @Synchronized
    private fun renewCache(force: Boolean = false) {
        // KMK -->
        if (!force && savedListPending) {
            renewalWaitingForSavedList = true
            return
        }
        // KMK <--
        if (renewalJob?.isActive == true ||
            (!force && (renewInterval < 0L || lastRenew + renewInterval >= System.currentTimeMillis()))
        ) {
            return
        }

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val renewal = currentCoroutineContext()
            try {
                var scan: CacheScan? = null
                var supersededScans = 0
                while (true) {
                    val registration = synchronized(this@DownloadCache) {
                        renewal.ensureActive()
                        provider.currentSourceFolderRegistration.also { renewalNeedsRegistration = it == null }
                    } ?: return@launch
                    withTimeoutOrNull(30.seconds) {
                        extensionManager.isInitialized.first { it }
                        sourceManager.isInitialized.first { it }
                    } ?: return@launch
                    val sourceMap = getSourceMap()
                    if (provider.currentSourceFolderRegistration !== registration) continue

                    // KMK: never make a newly downloaded chapter wait behind a complete storage scan.
                    val revision = rootDownloadsDirMutex.withLock { indexRevision }
                    val root = storageManager.getDownloadsDirectory()
                    if (root == null) {
                        // An unavailable root gives us no evidence about its contents.
                        synchronized(this@DownloadCache) {
                            renewal.ensureActive()
                            lastRenew = 0L
                        }
                        return@launch
                    }
                    val updated = scan?.takeIf {
                        it.sources == sourceMap && it.root.dir?.uri == root.uri && it.revision == revision
                    } ?: run {
                        synchronized(this@DownloadCache) {
                            renewal.ensureActive()
                            if (lastRenew == 0L) _isInitializing.value = true
                        }
                        CacheScan(sourceMap, scanDownloads(root, sourceMap), revision).also { scan = it }
                    }

                    val published = rootDownloadsDirMutex.withLock {
                        if (revision != indexRevision) {
                            // Do not repeatedly rescan a busy download queue. Keep the live index.
                            if (++supersededScans >= 2) {
                                synchronized(this@DownloadCache) {
                                    renewal.ensureActive()
                                    if (lastRenew == 0L) retryInitialListing(renewal[Job])
                                }
                                return@launch
                            }
                            return@withLock false
                        }
                        synchronized(this@DownloadCache) {
                            renewal.ensureActive()
                            provider.withCurrentSourceFolders(registration) {
                                // Storage changes can precede delivery of the invalidation event.
                                if (root.uri != storageManager.getDownloadsDirectory()?.uri) return@withCurrentSourceFolders false
                                rootDownloadsDir = updated.root
                                indexRevision++
                                lastRenew = System.currentTimeMillis()
                                notifyChanges()
                                true
                            } == true
                        }
                    }
                    if (published) {
                        // KMK -->
                        // Folders of manga added since the app started, such as after restoring a backup or choosing the folder
                        var claimed = false
                        scan?.root?.sourceDirs.orEmpty().forEach { (sourceId, sourceDir) ->
                            if (provider.claimFoundTitles(registration, sourceId, sourceDir.mangaDirs.keys.toSet(), listed = true)) claimed = true
                        }
                        if (claimed) notifyChanges()
                        // KMK <--
                        break
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logCacheFailure("renewal", e)
            } finally {
                synchronized(this@DownloadCache) {
                    if (renewalJob == renewal[Job]) _isInitializing.value = false
                }
            }
        }
        renewalJob = job
        job.start()
    }

    // KMK: without a saved index, manual renewal still needs one complete initial listing.
    // Wait for a quiet interval outside the lock. A reset or newer scan supersedes this retry.
    private fun retryInitialListing(previous: Job?) {
        scope.launch {
            var revision = rootDownloadsDirMutex.withLock { indexRevision }
            while (true) {
                delay(SAVED_LIST_CHECK_DELAY)
                val current = rootDownloadsDirMutex.withLock { indexRevision }
                synchronized(this@DownloadCache) {
                    if (renewalJob !== previous || lastRenew != 0L) return@launch
                    if (revision == current) {
                        renewCache(force = true)
                        return@launch
                    }
                }
                revision = current
            }
        }
    }

    private data class CacheScan(val sources: Map<String, Long>, val root: RootDirectory, val revision: Long)

    private suspend fun scanDownloads(root: UniFile, sourceMap: Map<String, Long>): RootDirectory = coroutineScope {
        val result = RootDirectory(root, folderMapping = FolderMapping(sourceMap))
        result.sourceDirs = awaitFolderListing { root.listFolders(context, requireComplete = true) }
            .mapNotNull { dir ->
                val sourceId = sourceMap[dir.name!!.lowercase()]
                sourceId?.let { it to SourceDirectory(dir) }
            }
            .toMap()

        val scanSlots = Semaphore(2)
        result.sourceDirs.values.map { sourceDir ->
            async {
                scanSlots.withPermit {
                    sourceDir.mangaDirs = awaitFolderListing { sourceDir.dir?.listFolders(context, requireComplete = true) }.orEmpty()
                        .associate { it.name!! to MangaDirectory(it) }

                    sourceDir.mangaDirs.values.forEach { mangaDir ->
                        ensureActive()
                        mangaDir.chapterDirs = awaitFolderListing {
                            mangaDir.dir?.listChapterNames(context, requireComplete = true)
                        } ?: mutableSetOf()
                    }
                }
            }
        }.awaitAll()
        result
    }

    private fun getSources(): List<Source> {
        // SY -->
        return sourceManager.getVisibleOnlineSources() + sourceManager.getStubSources()
        // SY <--
    }

    private fun getSourceMap(): Map<String, Long> =
        getSources().mapNotNull { source ->
            provider.cacheSourceDirName(source)?.lowercase()?.let { it to source.id }
        }.toMap()

    @Synchronized
    private fun notifyChanges() {
        _changes.trySend(Unit)
        updateDiskCacheJob?.cancel()
        val registration = provider.currentSourceFolderRegistration ?: return
        updateDiskCacheJob = scope.launch {
            delay(1000)
            try {
                writeDiskCache(registration)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logCacheFailure("disk write", e)
            }
        }
    }

    private data class DiskSnapshot(val root: Uri, val revision: Long, val bytes: ByteArray)

    private suspend fun writeDiskCache(registration: DownloadProvider.SourceFolderRegistration) {
        val writer = currentCoroutineContext()
        val snapshot = rootDownloadsDirMutex.withLock {
            // KMK: saved with the sources it was made for, and compared with the current ones when it's read. Another source
            // can become known at any time; not saving after that lost the chapters downloaded in the meantime.
            if (rootDownloadsDir.folderMapping == null || provider.currentSourceFolderRegistration !== registration) return
            val root = rootDownloadsDir.dir?.uri ?: return
            DiskSnapshot(root, indexRevision, ProtoBuf.encodeToByteArray(rootDownloadsDir))
        }
        writer.ensureActive()
        val target = diskCacheFile
        val staging = File.createTempFile("dl_index_cache_", ".tmp", target.parentFile)
        try {
            staging.writeBytes(snapshot.bytes)
            rootDownloadsDirMutex.withLock {
                if (indexRevision != snapshot.revision) return@withLock
                synchronized(this@DownloadCache) {
                    writer.ensureActive()
                    provider.withCurrentSourceFolders<Unit>(registration) {
                        if (snapshot.root != storageManager.getDownloadsDirectory()?.uri) return@withCurrentSourceFolders
                        writer.ensureActive()
                        Files.move(staging.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                    }
                }
            }
        } finally {
            staging.delete()
        }
    }

    private fun logCacheFailure(operation: String, error: Exception) {
        val cause = when (error) {
            is IOException -> "I/O"
            is SerializationException -> "serialization"
            is SecurityException -> "access"
            else -> "unexpected"
        }
        logcat(LogPriority.ERROR) { "DownloadCache: $operation failed ($cause)" }
    }

    private var updateDiskCacheJob: Job? = null

    // KMK -->
    private companion object {
        /** Long enough to stay out of the way while the app opens. */
        val SAVED_LIST_CHECK_DELAY = 5.seconds
    }
    // KMK <--
}

/**
 * Class to store the files under the root downloads directory.
 */
@Serializable
private class RootDirectory(
    @Serializable(with = UniFileAsStringSerializer::class)
    val dir: UniFile?,
    var sourceDirs: Map<Long, SourceDirectory> = mapOf(),
    // Older files have no proof and are rebuilt once. An empty mapping can still be proven.
    val folderMapping: FolderMapping? = null,
)

@Serializable
private class FolderMapping(val sources: Map<String, Long> = emptyMap())

/**
 * Class to store the files under a source directory.
 */
@Serializable
private class SourceDirectory(
    @Serializable(with = UniFileAsStringSerializer::class)
    val dir: UniFile?,
    var mangaDirs: Map<String, MangaDirectory> = mapOf(),
)

/**
 * Class to store the files under a manga directory.
 */
@Serializable
private class MangaDirectory(
    @Serializable(with = UniFileAsStringSerializer::class)
    val dir: UniFile?,
    var chapterDirs: MutableSet<String> = mutableSetOf(),
)

private object UniFileAsStringSerializer : KSerializer<UniFile?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("UniFile", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: UniFile?) {
        return if (value == null) {
            encoder.encodeNull()
        } else {
            encoder.encodeString(value.uri.toString())
        }
    }

    override fun deserialize(decoder: Decoder): UniFile? {
        return if (decoder.decodeNotNullMark()) {
            UniFile.fromUri(Injekt.get<Application>(), decoder.decodeString().toUri())
        } else {
            decoder.decodeNull()
        }
    }
}

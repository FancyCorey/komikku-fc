package eu.kanade.tachiyomi.ui.reader.bridge

import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.model.SChapter
import exh.recs.matching.SameMangaCandidateEvidenceAttacher
import exh.recs.matching.SameMangaCandidateSearcher
import exh.recs.matching.SameMangaMatchSettings
import exh.recs.matching.SameMangaNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetAlternateSourceBridge
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.AlternateSourceBridge
import tachiyomi.domain.taste.model.AlternateSourceBridgeMapping
import tachiyomi.domain.taste.model.AlternateSourceBridgePolicy
import tachiyomi.domain.taste.model.AlternateSourceBridgeReviewState
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

data class AlternateSourceReaderCandidateRequest(
    val primaryRoute: AlternateSourceReaderRoute,
    val precedingPrimaryChapterId: Long,
    val followingPrimaryChapterId: Long?,
)

enum class AlternateSourceReaderCandidateOrigin {
    CURRENT_BRIDGE,
    CONFIRMED_PAIR,
    LEGACY_GROUP,
    LIVE_SEARCH,
}

/** Whether an edition can be opened, known without asking its source. The order is the order in the chooser. */
enum class AlternateSourceReaderAvailability {
    READY,

    /** The extension is missing, but chapters downloaded earlier can still be read. */
    DOWNLOADED_ONLY,

    /** Installed, but it failed just now or several times in a row. It may work again, so it stays a choice. */
    NOT_RESPONDING,
}

data class AlternateSourceReaderMangaCandidate internal constructor(
    val manga: Manga,
    val sourceLabel: String?,
    val origin: AlternateSourceReaderCandidateOrigin,
    val requiresPairConfirmation: Boolean,
    val availability: AlternateSourceReaderAvailability = AlternateSourceReaderAvailability.READY,
)

/** A saved edition that cannot be opened because its extension is missing. It stays saved; it is just not a choice. */
data class AlternateSourceReaderMissingEdition(
    val record: CrossSourceRecordKey,
    val sourceLabel: String?,
    val confirmed: Boolean,
)

data class AlternateSourceReaderCandidateDiscovery(
    val candidates: List<AlternateSourceReaderMangaCandidate>,
    val failedSourceCount: Int,
    val unresolvedConfirmedCount: Int = 0,
    // KMK: Share discovery coverage between the reader and the checker.
    val searchedInstalledSources: Boolean = false,
    /** Saved editions left out of [candidates] because their extension is not installed. */
    val missing: List<AlternateSourceReaderMissingEdition> = emptyList(),
) {
    val incomplete: Boolean get() = failedSourceCount > 0 || unresolvedConfirmedCount > 0

    init {
        require(failedSourceCount >= 0)
    }
}

data class AlternateSourceReaderChapterCandidate internal constructor(
    val url: String,
    val name: String,
    val chapterNumber: Float,
    val scanlator: String? = null,
)

sealed interface AlternateSourceReaderChapterDiscovery {
    data class Available(
        val chapters: List<AlternateSourceReaderChapterCandidate>,
        val downloadedOnly: Boolean = false,
    ) : AlternateSourceReaderChapterDiscovery
    data object Empty : AlternateSourceReaderChapterDiscovery
    data object SourceUnavailable : AlternateSourceReaderChapterDiscovery
    data object Failed : AlternateSourceReaderChapterDiscovery
}

internal data class AlternateSourceReaderCandidateContext(
    val origin: Manga,
    val preceding: Chapter,
    val following: Chapter?,
)

internal interface AlternateSourceReaderCandidateReads {
    suspend fun resolveContext(request: AlternateSourceReaderCandidateRequest): AlternateSourceReaderCandidateContext?
    suspend fun bridges(): List<AlternateSourceBridge>
    suspend fun mappings(): List<AlternateSourceBridgeMapping>
    suspend fun links(): List<CrossSourceMangaLink>
    suspend fun confirmedRecords(origin: CrossSourceRecordKey): List<CrossSourceRecordKey>
    suspend fun manga(record: CrossSourceRecordKey): Manga?
    suspend fun isConfirmed(origin: CrossSourceRecordKey, candidate: CrossSourceRecordKey): Boolean
    fun sourceLabel(sourceId: Long): String?
    fun isInstalled(sourceId: Long): Boolean = sourceLabel(sourceId) != null
    fun isNotResponding(sourceId: Long): Boolean = false
    suspend fun hasDownloads(manga: Manga): Boolean = false

    /** Searches for [origin], and under the names of [otherVersions] in sources that don't know it by its own. */
    suspend fun liveSearch(origin: Manga, otherVersions: List<Manga> = emptyList()): List<AlternateSourceReaderLiveCandidateRead>
    suspend fun retryLiveSearch(
        origin: Manga,
        otherVersions: List<Manga> = emptyList(),
    ): List<AlternateSourceReaderLiveCandidateRead> = liveSearch(origin, otherVersions)
    fun cancelLiveSearch() {}
    suspend fun chapters(manga: Manga): AlternateSourceReaderChapterDiscovery
    suspend fun retryChapters(manga: Manga): AlternateSourceReaderChapterDiscovery = chapters(manga)

    // KMK v0.8.25: the same lookup that writes nothing to the library
    suspend fun chaptersWithoutSaving(manga: Manga): AlternateSourceReaderChapterDiscovery = chapters(manga)
    suspend fun prepareManualRetry(sourceId: Long) {}
}

internal sealed interface AlternateSourceReaderLiveCandidateRead {
    data class Candidate(val manga: Manga) : AlternateSourceReaderLiveCandidateRead
    data object SourceFailure : AlternateSourceReaderLiveCandidateRead
}

internal class AlternateSourceReaderLiveCandidateResults {
    private val results = java.util.concurrent.ConcurrentLinkedQueue<AlternateSourceReaderLiveCandidateRead>()

    fun add(result: AlternateSourceReaderLiveCandidateRead) {
        results.add(result)
    }

    fun snapshot(): List<AlternateSourceReaderLiveCandidateRead> = results.toList()
}

class AlternateSourceReaderCandidateGateway internal constructor(
    private val reads: AlternateSourceReaderCandidateReads,
) {
    suspend fun candidateFromSelectedManga(
        request: AlternateSourceReaderCandidateRequest,
        manga: Manga,
    ): AlternateSourceReaderMangaCandidate? {
        val context = reads.resolveContext(request) ?: return null
        val origin = CrossSourceRecordKey(context.origin.source, context.origin.url)
        val record = CrossSourceRecordKey(manga.source, manga.url)
        if (record == origin || manga.url.isBlank() || manga.source <= 0L) return null

        return AlternateSourceReaderMangaCandidate(
            manga = manga,
            sourceLabel = reads.sourceLabel(manga.source),
            origin = AlternateSourceReaderCandidateOrigin.LIVE_SEARCH,
            requiresPairConfirmation = !reads.isConfirmed(origin, record),
            availability = availability(manga) ?: return null,
        )
    }

    suspend fun discover(
        request: AlternateSourceReaderCandidateRequest,
        includeLiveSearch: Boolean,
        explicitRetry: Boolean = false,
        searchIfEmpty: Boolean = false,
    ): AlternateSourceReaderCandidateDiscovery {
        val context = reads.resolveContext(request)
            ?: return AlternateSourceReaderCandidateDiscovery(emptyList(), 0)
        val originKey = CrossSourceRecordKey(context.origin.source, context.origin.url)
        val candidates = LinkedHashMap<CrossSourceRecordKey, AlternateSourceReaderMangaCandidate>()
        val confirmedRecords = mutableSetOf<CrossSourceRecordKey>()
        val missing = LinkedHashMap<CrossSourceRecordKey, AlternateSourceReaderMissingEdition>()

        val projectedMappings = AlternateSourceBridgePolicy.projectConflicts(reads.mappings())
            .groupBy { it.key.bridge }
        reads.bridges()
            .asSequence()
            .filter { bridge ->
                (bridge.key.primary == originKey || bridge.key.alternate == originKey) &&
                    bridge.version == AlternateSourceBridgePolicy.CURRENT_VERSION &&
                    bridge.deletedAt == null &&
                    bridge.reviewState == AlternateSourceBridgeReviewState.CURRENT
            }
            .sortedByDescending { bridge ->
                maxOf(
                    bridge.updatedAt,
                    projectedMappings[bridge.key].orEmpty().maxOfOrNull { it.updatedAt } ?: Long.MIN_VALUE,
                )
            }
            .forEach { bridge ->
                val record = if (bridge.key.primary == originKey) {
                    bridge.key.alternate
                } else {
                    bridge.key.primary
                }
                if (bridge.key.alternate == originKey && !reads.isConfirmed(originKey, record)) return@forEach
                if (record != originKey) confirmedRecords.add(record)
                addCandidate(
                    candidates = candidates,
                    missing = missing,
                    origin = originKey,
                    record = record,
                    candidateOrigin = AlternateSourceReaderCandidateOrigin.CURRENT_BRIDGE,
                    requiresPairConfirmation = false,
                )
            }

        val links = reads.links()
        val originLink = links.singleOrNull { it.source == originKey.source && it.url == originKey.url }
        if (originLink != null) {
            links.asSequence()
                .filter { it.groupId == originLink.groupId }
                .map { CrossSourceRecordKey(it.source, it.url) }
                .filter { it != originKey }
                .distinct()
                .forEach { record ->
                    val confirmed = reads.isConfirmed(originKey, record)
                    if (confirmed) confirmedRecords.add(record)
                    addCandidate(
                        candidates = candidates,
                        missing = missing,
                        origin = originKey,
                        record = record,
                        candidateOrigin = if (confirmed) {
                            AlternateSourceReaderCandidateOrigin.CONFIRMED_PAIR
                        } else {
                            AlternateSourceReaderCandidateOrigin.LEGACY_GROUP
                        },
                        requiresPairConfirmation = !confirmed,
                    )
                }
        }

        reads.confirmedRecords(originKey).forEach { record ->
            if (record != originKey) confirmedRecords.add(record)
            addCandidate(
                candidates = candidates,
                missing = missing,
                origin = originKey,
                record = record,
                candidateOrigin = AlternateSourceReaderCandidateOrigin.CONFIRMED_PAIR,
                requiresPairConfirmation = false,
            )
        }

        var failedSources = 0
        // Saved editions with a missing extension still count as known, so they do not start a search nobody asked for.
        val searchInstalled = includeLiveSearch || (searchIfEmpty && candidates.isEmpty() && missing.isEmpty())
        if (searchInstalled) {
            val otherVersions = SameMangaNames.otherNames(
                context.origin,
                links.filter { originLink != null && it.groupId == originLink.groupId }
                    .mapNotNull { reads.manga(CrossSourceRecordKey(it.source, it.url)) },
            )
            val liveResults = if (explicitRetry) {
                reads.retryLiveSearch(context.origin, otherVersions)
            } else {
                reads.liveSearch(context.origin, otherVersions)
            }
            liveResults.forEach { result ->
                when (result) {
                    is AlternateSourceReaderLiveCandidateRead.Candidate -> {
                        val manga = result.manga
                        val record = CrossSourceRecordKey(manga.source, manga.url)
                        if (record != originKey &&
                            (listOf(context.origin) + otherVersions).any { SameMangaCandidateEvidenceAttacher.isPlausible(it, manga) }
                        ) {
                            val confirmed = reads.isConfirmed(originKey, record)
                            addCandidate(
                                candidates = candidates,
                                missing = missing,
                                origin = originKey,
                                record = record,
                                candidateOrigin = AlternateSourceReaderCandidateOrigin.LIVE_SEARCH,
                                requiresPairConfirmation = !confirmed,
                                resolved = manga,
                            )
                        }
                    }
                    AlternateSourceReaderLiveCandidateRead.SourceFailure -> failedSources++
                }
            }
        }

        return AlternateSourceReaderCandidateDiscovery(
            candidates = candidates.values.sortedWith(
                compareBy<AlternateSourceReaderMangaCandidate> { it.availability }
                    .thenBy { it.origin.ordinal }
                    .thenByDescending { it.manga.favorite }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.manga.title }
                    .thenBy { it.manga.source }
                    .thenBy { it.manga.url },
            ),
            failedSourceCount = failedSources,
            searchedInstalledSources = searchInstalled,
            unresolvedConfirmedCount = confirmedRecords.count { it !in candidates && it !in missing },
            missing = missing.values.toList(),
        )
    }

    suspend fun chapters(
        candidate: AlternateSourceReaderMangaCandidate,
        explicitRetry: Boolean = false,
    ): AlternateSourceReaderChapterDiscovery =
        if (explicitRetry) reads.retryChapters(candidate.manga) else reads.chapters(candidate.manga)

    /**
     * KMK v0.8.25: a version's chapter numbers for the "is anything ahead" check. Unlike [chapters] this never saves the list, so
     * checking in the background cannot add or remove chapters of, or change the update timing of, a manga the user did not open.
     */
    suspend fun chaptersWithoutSaving(candidate: AlternateSourceReaderMangaCandidate): AlternateSourceReaderChapterDiscovery =
        reads.chaptersWithoutSaving(candidate.manga)

    suspend fun prepareManualRetry(sourceId: Long) = reads.prepareManualRetry(sourceId)

    fun cancelLiveSearch() = reads.cancelLiveSearch()

    /** Null when the edition cannot be opened at all. Reads only what is on the device. */
    private suspend fun availability(manga: Manga): AlternateSourceReaderAvailability? = when {
        reads.isInstalled(manga.source) ->
            if (reads.isNotResponding(manga.source)) {
                AlternateSourceReaderAvailability.NOT_RESPONDING
            } else {
                AlternateSourceReaderAvailability.READY
            }
        reads.hasDownloads(manga) -> AlternateSourceReaderAvailability.DOWNLOADED_ONLY
        else -> null
    }

    private suspend fun addCandidate(
        candidates: LinkedHashMap<CrossSourceRecordKey, AlternateSourceReaderMangaCandidate>,
        missing: LinkedHashMap<CrossSourceRecordKey, AlternateSourceReaderMissingEdition>,
        origin: CrossSourceRecordKey,
        record: CrossSourceRecordKey,
        candidateOrigin: AlternateSourceReaderCandidateOrigin,
        requiresPairConfirmation: Boolean,
        resolved: Manga? = null,
    ) {
        if (record == origin || record in candidates || record in missing) return
        val manga = (resolved ?: reads.manga(record))?.takeIf { it.source == record.source && it.url == record.url }
        val availability = manga?.let { availability(it) }
        if (availability == null) {
            if (!reads.isInstalled(record.source)) {
                missing[record] = AlternateSourceReaderMissingEdition(
                    record,
                    reads.sourceLabel(record.source),
                    confirmed = !requiresPairConfirmation,
                )
            }
            return
        }
        candidates[record] = AlternateSourceReaderMangaCandidate(
            manga = manga,
            sourceLabel = reads.sourceLabel(record.source),
            origin = candidateOrigin,
            requiresPairConfirmation = requiresPairConfirmation,
            availability = availability,
        )
    }
}

internal class DefaultAlternateSourceReaderCandidateReads(
    private val getManga: GetManga,
    private val getMangaByUrlAndSourceId: GetMangaByUrlAndSourceId,
    private val getChapter: GetChapter,
    private val getBridge: GetAlternateSourceBridge,
    private val getLinks: GetCrossSourceMangaLinks,
    private val getIdentityDecisions: GetCrossSourceIdentityDecisions,
    private val identityResolver: exh.recs.matching.CrossSourceIdentityAuthorizationResolver,
    private val sourceManager: SourceManager,
    sourcePreferences: SourcePreferences,
    networkToLocalManga: NetworkToLocalManga,
    private val syncChaptersWithSource: SyncChaptersWithSource,
    private val downloadManager: DownloadManager,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val dispatcher: CoroutineDispatcher,
    scope: CoroutineScope,
) : AlternateSourceReaderCandidateReads {
    private val searcher = SameMangaCandidateSearcher(
        sourcePreferences = sourcePreferences,
        sourceManager = sourceManager,
        networkToLocalManga = networkToLocalManga,
        coroutineDispatcher = dispatcher,
        getIdentityDecisions = getIdentityDecisions,
    )
    private val settings = SameMangaMatchSettings(
        resultsPerSource = SameMangaMatchSettings.DEFAULT_RESULT_CAP,
        preselectResults = false,
        previewSampleSize = SameMangaMatchSettings.DEFAULT_SAMPLE_SIZE,
        avoidFirstPages = true,
    )
    private val liveSearch = AlternateSourceReaderLiveSearch(
        scope = scope,
        searcher = searcher,
        settings = settings,
        // Someone looking for another source wants every source they use, not For You's first few.
        sourceProvider = { searcher.getGlobalSearchSources() },
    )

    override suspend fun resolveContext(
        request: AlternateSourceReaderCandidateRequest,
    ): AlternateSourceReaderCandidateContext? {
        val route = request.primaryRoute
        if (
            route.role != AlternateSourceReaderRouteRole.PRIMARY ||
            route.chapterId != request.precedingPrimaryChapterId ||
            request.precedingPrimaryChapterId <= 0L ||
            request.followingPrimaryChapterId?.let { it <= 0L || it == request.precedingPrimaryChapterId } == true
        ) {
            return null
        }
        val manga = getManga.await(route.mangaId) ?: return null
        if (manga.source != route.record.source || manga.url != route.record.url) return null
        val preceding = getChapter.await(request.precedingPrimaryChapterId) ?: return null
        val following = request.followingPrimaryChapterId?.let { getChapter.await(it) ?: return null }
        if (
            preceding.mangaId != manga.id ||
            following?.mangaId?.let { it != manga.id } == true ||
            preceding.url != route.chapterUrl ||
            following?.url?.isBlank() == true
        ) {
            return null
        }
        return AlternateSourceReaderCandidateContext(manga, preceding, following)
    }

    override suspend fun bridges(): List<AlternateSourceBridge> = getBridge.awaitAllBridges()

    override suspend fun mappings(): List<AlternateSourceBridgeMapping> = getBridge.awaitAllMappings()

    override suspend fun links(): List<CrossSourceMangaLink> = getLinks.awaitAll()

    override suspend fun confirmedRecords(origin: CrossSourceRecordKey): List<CrossSourceRecordKey> =
        getIdentityDecisions.awaitAll()
            .asSequence()
            .filter(CrossSourceIdentityDecisionPolicy::isAuthoritativeConfirmation)
            .mapNotNull { decision ->
                when (origin) {
                    decision.pair.left -> decision.pair.right
                    decision.pair.right -> decision.pair.left
                    else -> null
                }
            }
            .distinct()
            .toList()

    override suspend fun manga(record: CrossSourceRecordKey): Manga? =
        getMangaByUrlAndSourceId.await(record.url, record.source)

    override suspend fun isConfirmed(origin: CrossSourceRecordKey, candidate: CrossSourceRecordKey): Boolean =
        identityResolver.isConfirmed(origin.source, origin.url, candidate.source, candidate.url)

    // The saved name of a missing extension is what tells the reader which one to install.
    override fun sourceLabel(sourceId: Long): String? =
        (sourceManager.get(sourceId) ?: sourceManager.getOrStub(sourceId)).name.takeIf(String::isNotBlank)

    override fun isInstalled(sourceId: Long): Boolean = installedSource(sourceId) != null

    override fun isNotResponding(sourceId: Long): Boolean =
        SourceRuntimeFailureRegistry.isTemporarilyUnavailable(sourceId) ||
            SourceRuntimeFailureRegistry.isHeldUntilRefresh(sourceId)

    override suspend fun hasDownloads(manga: Manga): Boolean = withContext(dispatcher) { downloadManager.getDownloadCount(manga) > 0 }

    private fun installedSource(sourceId: Long): Source? = sourceManager.get(sourceId)?.takeUnless { it is StubSource }

    /** Chapters on the device for an edition whose extension is missing. Nothing is requested or saved. */
    private suspend fun downloadedChapters(manga: Manga): AlternateSourceReaderChapterDiscovery = withContext(dispatcher) {
        if (downloadManager.getDownloadCount(manga) == 0) {
            return@withContext AlternateSourceReaderChapterDiscovery.SourceUnavailable
        }
        val chapters = getChaptersByMangaId.await(manga.id)
            .filter {
                downloadManager.isChapterDownloaded(it.name, it.scanlator, it.url, manga.ogTitle, manga.source, manga.id)
            }
            .map { it.toSChapter() }
        visibleChapters(manga, chapters, downloadedOnly = true).takeIf { it is AlternateSourceReaderChapterDiscovery.Available }
            ?: AlternateSourceReaderChapterDiscovery.SourceUnavailable
    }

    override suspend fun liveSearch(origin: Manga, otherVersions: List<Manga>): List<AlternateSourceReaderLiveCandidateRead> =
        liveSearch.search(origin, otherVersions)

    override suspend fun retryLiveSearch(origin: Manga, otherVersions: List<Manga>): List<AlternateSourceReaderLiveCandidateRead> =
        liveSearch.search(origin, otherVersions, explicitRetry = true)

    override fun cancelLiveSearch() = liveSearch.cancel()

    override suspend fun chapters(manga: Manga): AlternateSourceReaderChapterDiscovery {
        val source = installedSource(manga.source) ?: return downloadedChapters(manga)
        return discoverChapters(source, manga)
    }

    override suspend fun chaptersWithoutSaving(manga: Manga): AlternateSourceReaderChapterDiscovery {
        val source = installedSource(manga.source) ?: return downloadedChapters(manga)
        return discoverChapters(source, manga, save = false)
    }

    override suspend fun retryChapters(manga: Manga): AlternateSourceReaderChapterDiscovery {
        val source = installedSource(manga.source) ?: return downloadedChapters(manga)
        currentCoroutineContext().ensureActive()
        SourceRuntimeFailureRegistry.clear(source.id)
        return discoverChapters(source, manga)
    }

    override suspend fun prepareManualRetry(sourceId: Long) {
        val source = sourceManager.get(sourceId) ?: return
        currentCoroutineContext().ensureActive()
        SourceRuntimeFailureRegistry.clear(source.id)
    }

    private suspend fun discoverChapters(
        source: Source,
        manga: Manga,
        save: Boolean = true,
    ): AlternateSourceReaderChapterDiscovery {
        return SourceRuntime.run(source, SourceRuntimeOperation.MangaUpdate, dispatcher) {
            getMangaUpdate(
                manga = manga.toSManga(),
                chapters = emptyList(),
                fetchDetails = false,
                fetchChapters = true,
            ).chapters.also { chapters ->
                if (save) syncChaptersWithSource.await(chapters, manga, source, manualFetch = true)
            }
        }.fold(
            onSuccess = { chapters -> visibleChapters(manga, chapters) },
            onFailure = { AlternateSourceReaderChapterDiscovery.Failed },
        )
    }

    private fun visibleChapters(
        manga: Manga,
        chapters: List<SChapter>,
        downloadedOnly: Boolean = false,
    ): AlternateSourceReaderChapterDiscovery {
        val visible = AlternateSourceReaderChapterPolicy.normalizeAndSort(manga.title, chapters)
            .map {
                AlternateSourceReaderChapterCandidate(
                    url = it.url,
                    name = it.name,
                    chapterNumber = it.chapter_number,
                    scanlator = it.scanlator,
                )
            }
            .toList()
        if (visible.isEmpty()) return AlternateSourceReaderChapterDiscovery.Empty
        return AlternateSourceReaderChapterDiscovery.Available(visible, downloadedOnly)
    }
}

package eu.kanade.tachiyomi.ui.reader.bridge

import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import exh.recs.matching.SameMangaCandidateEvidenceAttacher
import exh.recs.matching.SameMangaCandidateSearcher
import exh.recs.matching.SameMangaMatchSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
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

data class AlternateSourceReaderMangaCandidate internal constructor(
    val manga: Manga,
    val sourceLabel: String?,
    val origin: AlternateSourceReaderCandidateOrigin,
    val requiresPairConfirmation: Boolean,
)

data class AlternateSourceReaderCandidateDiscovery(
    val candidates: List<AlternateSourceReaderMangaCandidate>,
    val failedSourceCount: Int,
    val unresolvedConfirmedCount: Int = 0,
    // KMK: Share discovery coverage between the reader and the checker.
    val searchedInstalledSources: Boolean = false,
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
    data class Available(val chapters: List<AlternateSourceReaderChapterCandidate>) : AlternateSourceReaderChapterDiscovery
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
    suspend fun liveSearch(origin: Manga): List<AlternateSourceReaderLiveCandidateRead>
    suspend fun retryLiveSearch(origin: Manga): List<AlternateSourceReaderLiveCandidateRead> = liveSearch(origin)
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
                origin = originKey,
                record = record,
                candidateOrigin = AlternateSourceReaderCandidateOrigin.CONFIRMED_PAIR,
                requiresPairConfirmation = false,
            )
        }

        var failedSources = 0
        val searchInstalled = includeLiveSearch || (searchIfEmpty && candidates.isEmpty())
        if (searchInstalled) {
            val liveResults = if (explicitRetry) reads.retryLiveSearch(context.origin) else reads.liveSearch(context.origin)
            liveResults.forEach { result ->
                when (result) {
                    is AlternateSourceReaderLiveCandidateRead.Candidate -> {
                        val manga = result.manga
                        val record = CrossSourceRecordKey(manga.source, manga.url)
                        if (record != originKey && SameMangaCandidateEvidenceAttacher.isPlausible(context.origin, manga)) {
                            val confirmed = reads.isConfirmed(originKey, record)
                            addCandidate(
                                candidates = candidates,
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
                compareBy<AlternateSourceReaderMangaCandidate> { it.origin.ordinal }
                    .thenByDescending { it.manga.favorite }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.manga.title }
                    .thenBy { it.manga.source }
                    .thenBy { it.manga.url },
            ),
            failedSourceCount = failedSources,
            searchedInstalledSources = searchInstalled,
            unresolvedConfirmedCount = confirmedRecords.count { it !in candidates },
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

    private suspend fun addCandidate(
        candidates: LinkedHashMap<CrossSourceRecordKey, AlternateSourceReaderMangaCandidate>,
        origin: CrossSourceRecordKey,
        record: CrossSourceRecordKey,
        candidateOrigin: AlternateSourceReaderCandidateOrigin,
        requiresPairConfirmation: Boolean,
        resolved: Manga? = null,
    ) {
        if (record == origin || record in candidates) return
        val manga = resolved ?: reads.manga(record) ?: return
        if (manga.source != record.source || manga.url != record.url) return
        candidates[record] = AlternateSourceReaderMangaCandidate(
            manga = manga,
            sourceLabel = reads.sourceLabel(record.source),
            origin = candidateOrigin,
            requiresPairConfirmation = requiresPairConfirmation,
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
        sourceProvider = { searcher.getMatchingSources() },
        maxSources = MAX_LIVE_SOURCES,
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

    override fun sourceLabel(sourceId: Long): String? = sourceManager.get(sourceId)?.name

    override suspend fun liveSearch(origin: Manga): List<AlternateSourceReaderLiveCandidateRead> = liveSearch.search(origin)

    override suspend fun retryLiveSearch(origin: Manga): List<AlternateSourceReaderLiveCandidateRead> =
        liveSearch.search(origin, explicitRetry = true)

    override fun cancelLiveSearch() = liveSearch.cancel()

    override suspend fun chapters(manga: Manga): AlternateSourceReaderChapterDiscovery {
        val source: Source = sourceManager.get(manga.source)
            ?: return AlternateSourceReaderChapterDiscovery.SourceUnavailable
        return discoverChapters(source, manga)
    }

    override suspend fun chaptersWithoutSaving(manga: Manga): AlternateSourceReaderChapterDiscovery {
        val source: Source = sourceManager.get(manga.source)
            ?: return AlternateSourceReaderChapterDiscovery.SourceUnavailable
        return discoverChapters(source, manga, save = false)
    }

    override suspend fun retryChapters(manga: Manga): AlternateSourceReaderChapterDiscovery {
        val source: Source = sourceManager.get(manga.source)
            ?: return AlternateSourceReaderChapterDiscovery.SourceUnavailable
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
            onSuccess = { chapters ->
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
                if (visible.isEmpty()) AlternateSourceReaderChapterDiscovery.Empty else AlternateSourceReaderChapterDiscovery.Available(visible)
            },
            onFailure = { AlternateSourceReaderChapterDiscovery.Failed },
        )
    }

    private companion object {
        const val MAX_LIVE_SOURCES = 12
    }
}

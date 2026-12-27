package eu.kanade.tachiyomi.ui.reader.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// KMK v0.8.25 -->
/**
 * Asks the confirmed linked versions of the manga being read whether they have anything after the chapter just finished.
 *
 * Only versions the user has confirmed are asked (never a guess from a search), at most six, two at a time, each through the
 * source's own request limits and a timeout. A version that cannot answer is simply left out, so a failure never invents a
 * chapter and the screen stays what it was. The answer for one finished chapter is reused for half an hour.
 */
class AlternateSourceReaderAheadChecker internal constructor(
    private val discover: suspend (AlternateSourceReaderCandidateRequest) -> AlternateSourceReaderCandidateDiscovery,
    private val chapters: suspend (AlternateSourceReaderMangaCandidate) -> AlternateSourceReaderChapterDiscovery,
    private val now: () -> Long = System::currentTimeMillis,
    private val perVersionTimeoutMillis: Long = 20_000L,
    // network work, and its timeout, run here rather than on the caller's dispatcher
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    data class Report(
        val offer: AlternateSourceReaderAheadPolicy.Offer,
        /** The newest chapter of every version that answered, ahead or not, by [keyOf]. */
        val latestByKey: Map<String, Float>,
        val aheadByKey: Map<String, AlternateSourceReaderAheadPolicy.Ahead>,
        val candidatesByKey: Map<String, AlternateSourceReaderMangaCandidate>,
        val coverage: Coverage = Coverage.UNKNOWN,
    ) {
        companion object {
            val Empty = Report(AlternateSourceReaderAheadPolicy.Offer.None, emptyMap(), emptyMap(), emptyMap())
        }
    }

    enum class Coverage { UNKNOWN, PARTIAL, COMPLETE }

    private data class CacheKey(val mangaId: Long, val finishedChapterId: Long, val finishedChapterNumber: Float)

    private val cache = HashMap<CacheKey, Pair<Long, Report>>()

    suspend fun check(request: AlternateSourceReaderCandidateRequest, finishedChapterNumber: Float): Report {
        val cacheKey = CacheKey(
            request.primaryRoute.mangaId,
            request.precedingPrimaryChapterId,
            finishedChapterNumber,
        )
        synchronized(cache) {
            cache[cacheKey]?.takeIf { now() - it.first < AlternateSourceReaderAheadPolicy.CACHE_MILLIS }?.let { return it.second }
        }

        val discovery = try {
            discover(request)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return Report.Empty.copy(coverage = Coverage.PARTIAL)
        }
        val eligible = discovery.candidates
            .filter { candidate ->
                !candidate.requiresPairConfirmation &&
                    (
                        candidate.origin == AlternateSourceReaderCandidateOrigin.CONFIRMED_PAIR ||
                            candidate.origin == AlternateSourceReaderCandidateOrigin.CURRENT_BRIDGE
                        )
            }
            .distinctBy { keyOf(it) }
        // KMK: Do not claim complete coverage when discovery failed.
        // A confirmed edition without its extension could have more, so the answer stays partial.
        return checkVisible(finishedChapterNumber, eligible, discovery.incomplete || discovery.missing.any { it.confirmed }).also {
            if (eligible.isNotEmpty()) remember(cacheKey, it)
        }
    }

    // Manual search can include unconfirmed editions. Never cache them as eligible for automatic continuation.
    internal suspend fun checkVisible(
        finishedChapterNumber: Float,
        eligible: List<AlternateSourceReaderMangaCandidate>,
        discoveryIncomplete: Boolean,
    ): Report {
        if (eligible.isEmpty()) {
            return if (discoveryIncomplete) Report.Empty.copy(coverage = Coverage.PARTIAL) else Report.Empty
        }
        val candidates = eligible.take(AlternateSourceReaderAheadPolicy.MAX_VERSIONS)

        val gate = Semaphore(AlternateSourceReaderAheadPolicy.MAX_CONCURRENT)
        val answered = coroutineScope {
            candidates.map { candidate ->
                async {
                    gate.withPermit {
                        val result = try {
                            withContext(ioDispatcher) { withTimeoutOrNull(perVersionTimeoutMillis) { chapters(candidate) } }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        (result as? AlternateSourceReaderChapterDiscovery.Available)?.let { candidate to it }
                    }
                }
            }.mapNotNull { it.await() }
        }

        val versions = answered.map { (candidate, available) ->
            AlternateSourceReaderAheadPolicy.VersionChapters(
                key = keyOf(candidate),
                chapterNumbers = available.chapters.map { it.chapterNumber },
            )
        }
        // Downloads can prove a later chapter exists, never that the source has no more.
        // The extension can also disappear between discovery and the chapter read.
        val hasDownloadsOnly = answered.any { (candidate, available) ->
            candidate.availability == AlternateSourceReaderAvailability.DOWNLOADED_ONLY || available.downloadedOnly
        }
        val ahead = AlternateSourceReaderAheadPolicy.ahead(finishedChapterNumber, versions)
        val complete = !discoveryIncomplete &&
            !hasDownloadsOnly &&
            versions.size == eligible.size &&
            AlternateSourceReaderAheadPolicy.hasComparableChapters(listOf(finishedChapterNumber)) &&
            versions.all { AlternateSourceReaderAheadPolicy.hasComparableChapters(it.chapterNumbers) }
        val report = Report(
            offer = AlternateSourceReaderAheadPolicy.offer(ahead),
            latestByKey = AlternateSourceReaderAheadPolicy.latestByVersion(versions),
            aheadByKey = ahead.associateBy { it.key },
            candidatesByKey = answered.associate { (candidate, _) -> keyOf(candidate) to candidate },
            coverage = if (complete) Coverage.COMPLETE else Coverage.PARTIAL,
        )
        return report
    }

    fun clear() = synchronized(cache) { cache.clear() }

    private fun remember(key: CacheKey, report: Report) = synchronized(cache) { cache[key] = now() to report }

    companion object {
        fun keyOf(candidate: AlternateSourceReaderMangaCandidate): String = "${candidate.manga.source}:${candidate.manga.url}"
    }
}

/** The answer for one finished chapter, so a screen never shows an answer meant for a different chapter. */
data class AlternateSourceReaderAheadState(
    val finishedChapterId: Long,
    val report: AlternateSourceReaderAheadChecker.Report,
)
// KMK <--

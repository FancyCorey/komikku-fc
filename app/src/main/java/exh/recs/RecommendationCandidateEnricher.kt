package exh.recs

// KMK -->
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mihon.domain.manga.model.toDomainManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * KMK v0.9.0: what one source's search may spend on detail pages in one refresh. Present in the coroutine context of that
 * search, so the search steps share it without new parameters.
 *
 * - [limit] detail pages for the whole search. Before, every search step had its own allowance, so a setting of 5 became 26
 *   detail pages for one source (tablet log 2026-11-16).
 * - [slot] is the refresh's source slot held by this search. It is given back while detail pages load, so a source that is slow
 *   to answer them no longer keeps a fast source waiting (five sources held every slot for 17 s in the same log).
 */
internal class EnrichmentBudget(limit: Int, private val slot: Semaphore? = null) : AbstractCoroutineContextElement(EnrichmentBudget) {
    companion object Key : CoroutineContext.Key<EnrichmentBudget>

    private val remaining = AtomicInteger(limit.coerceAtLeast(0))

    /** Takes one detail page from the allowance; false when it is used up. */
    fun take(): Boolean {
        while (true) {
            val left = remaining.get()
            if (left <= 0) return false
            if (remaining.compareAndSet(left, left - 1)) return true
        }
    }

    fun hasLeft(): Boolean = remaining.get() > 0

    private val slotLock = Mutex()
    private var released = false
    private var reclaimed = false

    /**
     * Runs [block] without holding the source slot, and holds it again afterwards, also when cancelled. After [reclaim] the
     * slot is left alone, so a search that outlives its worker can never give back a slot it no longer has.
     */
    suspend fun <T> withoutSlot(block: suspend () -> T): T {
        val held = slot ?: return block()
        val gaveBack = slotLock.withLock {
            if (reclaimed || released) {
                false
            } else {
                held.release()
                released = true
                true
            }
        }
        try {
            return block()
        } finally {
            if (gaveBack) withContext(NonCancellable) { takeBack(held) }
        }
    }

    /** Called by the worker that owns the slot before it lets the slot go: makes sure the slot is held exactly once. */
    suspend fun reclaim() {
        val held = slot ?: return
        slotLock.withLock { reclaimed = true }
        takeBack(held)
    }

    private suspend fun takeBack(held: Semaphore) {
        slotLock.withLock {
            if (released) {
                // Other sources return permits under their own locks. Our worker must
                // wait here too if its cancelled search is already reacquiring this slot.
                held.acquire()
                released = false
            }
        }
    }
}

/**
 * Fetches full manga details for a bounded set of candidates that have weak metadata.
 *
 * Enrichment is sequential per source so it does not multiply network requests.
 * At most [limit] candidates are enriched. Detail call failures keep the original candidate.
 * Never enriches candidates that were filtered out before scoring.
 */
internal class RecommendationCandidateEnricher(
    private val networkToLocalManga: NetworkToLocalManga,
    private val coroutineDispatcher: CoroutineDispatcher,
) {
    suspend fun enrich(
        source: Source,
        candidates: List<Manga>,
        smangaByUrl: Map<String, SManga>,
        limit: Int,
    ): List<Manga> {
        if (limit <= 0 || !ForYouVisibility.process.isVisible) return candidates
        // KMK v0.9.0: the allowance is shared by every step of this source's search when the search carries one
        val budget = currentCoroutineContext()[EnrichmentBudget]
        val wanted = candidates.filter { it.needsEnrichment() && smangaByUrl.containsKey(it.url) }
        if (wanted.isEmpty() || budget?.hasLeft() == false) return candidates
        return if (budget != null) {
            budget.withoutSlot { enrichWanted(source, candidates, wanted, smangaByUrl, limit, budget) }
        } else {
            enrichWanted(source, candidates, wanted, smangaByUrl, limit, null)
        }
    }

    private suspend fun enrichWanted(
        source: Source,
        candidates: List<Manga>,
        wanted: List<Manga>,
        smangaByUrl: Map<String, SManga>,
        limit: Int,
        budget: EnrichmentBudget?,
    ): List<Manga> {
        val enrichedByUrl = mutableMapOf<String, Manga>()
        var enrichCount = 0

        for (manga in wanted) {
            // Optional details share the source deadline. Keep the list entry instead of waiting in the background.
            if (enrichCount >= limit || !ForYouVisibility.process.isVisible) break
            val smanga = smangaByUrl[manga.url] ?: continue
            if (budget != null && !budget.take()) break

            // KMK v0.8.10-fix4: routed through SourceRuntime instead of runCatching -- the behavior contract's
            // explicit instruction is that runCatching must not be the source boundary because it
            // does not record the failure registry. SourceRuntime still rethrows
            // CancellationException and any genuinely fatal Error, exactly as runCatching should
            // have but does not by default.
            val enriched = SourceRuntime.run(source, SourceRuntimeOperation.MangaUpdate, coroutineDispatcher) {
                getMangaUpdate(
                    manga = smanga,
                    chapters = emptyList(),
                    fetchDetails = true,
                    fetchChapters = false,
                ).manga
            }.getOrNull()?.let { details ->
                networkToLocalManga(listOf(details.toDomainManga(source.id))).firstOrNull()
            }
            if (enriched != null) {
                enrichedByUrl[manga.url] = enriched
            }
            enrichCount++
        }

        return if (enrichedByUrl.isEmpty()) {
            candidates
        } else {
            candidates.map { enrichedByUrl[it.url] ?: it }
        }
    }

    companion object {
        /**
         * True when the manga's details were never fetched and its list entry came without tags. KMK v0.9.0: scoring only reads
         * the tags, so an entry that already has them is not fetched again.
         */
        fun Manga.needsEnrichment(): Boolean = !initialized && genre.orEmpty().count(String::isNotBlank) <= 1
    }
}
// KMK <--

package exh.recs

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.manga.model.Manga

internal class ForYouShownChapterCounts(
    private val checker: RecommendationChapterCountChecker,
    private val localCounts: suspend (Collection<Long>) -> Map<Long, Long>,
    private val currentGeneration: () -> Long,
    private val savingData: () -> Boolean,
    private val removeTooShort: (Long, Int, Map<Long, Long>) -> Unit,
) {
    // Eager and viewport batches share the checker's concurrency ceiling and read the
    // preceding batch's persisted successes. Unknown counts remain eligible on revisit.
    private val batches = Mutex()

    suspend fun check(
        generation: Long,
        minimum: Int,
        rows: List<List<Manga>>,
        limit: Int,
        viewport: Boolean = false,
    ) {
        if (minimum <= 0 || limit <= 0) return
        batches.withLock {
            if (generation != currentGeneration()) return
            val ids = rows.flatten().map { it.id }.filter { it > 0 }.distinct()
            checker.checkShown(
                rows,
                localCounts(ids),
                limit,
                mayLoad = { generation == currentGeneration() && (!viewport || !savingData()) },
            ) { counts ->
                if (generation == currentGeneration()) removeTooShort(generation, minimum, counts)
            }
        }
    }
}

package exh.recs

// KMK -->
/** Only temporary failures get a short retry burst. The source window survives feed reloads. */
internal object ForYouAutomaticRetryPolicy {
    const val MAX_AUTOMATIC_RETRIES = 3

    /** The failed sources that still have an automatic retry left in this failure window. */
    fun sourcesToRetry(
        failed: Set<Long>,
        used: Map<Long, Int>,
        canRetry: Boolean,
        limit: Int = MAX_AUTOMATIC_RETRIES,
    ): Set<Long> = if (!canRetry || limit <= 0) {
        emptySet()
    } else {
        failed.filterTo(LinkedHashSet()) { (used[it] ?: 0) < limit }
    }

    /** Waits longer before each attempt so a busy or rate-limited site gets time to recover. */
    fun delayMillis(attempt: Int): Long = when {
        attempt <= 1 -> 2_000L
        attempt == 2 -> 5_000L
        else -> 10_000L
    }
}
// KMK <--

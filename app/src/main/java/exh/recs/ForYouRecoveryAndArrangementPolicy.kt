package exh.recs

internal enum class ForYouSettledPresentation {
    Feed,
    NoMatches,
    SourceFailures,
}

internal fun forYouSettledPresentation(
    isSettled: Boolean,
    hasResults: Boolean,
    /** Failed rows and sources that are resting after repeated failures. */
    failedSourceCount: Int,
): ForYouSettledPresentation = when {
    !isSettled || hasResults -> ForYouSettledPresentation.Feed
    failedSourceCount > 0 -> ForYouSettledPresentation.SourceFailures
    else -> ForYouSettledPresentation.NoMatches
}

internal data class ForYouArrangementSnapshot(
    val order: List<Long>,
    val excludedIds: Set<Long>,
) {
    companion object {
        fun from(
            order: List<Long>,
            disabledIds: Set<Long>,
            dislikedIds: Set<Long>,
            qualityDislikedIds: Set<Long>,
        ) = ForYouArrangementSnapshot(order, disabledIds + dislikedIds + qualityDislikedIds)
    }
}

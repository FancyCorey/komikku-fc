package exh.recs

/**
 * Pure resolver for the user-configurable Latest-catalogue exploration budget.
 *
 * The stored value is a **percentage of the refresh's attempted sources** that may additionally be
 * probed for Latest, converted here into an absolute attempt count. It is expressed as a percentage
 * (rather than a raw count) so the exploration share stays proportional as the user's enabled-source
 * list grows or shrinks, which is what the owning proposal's "controlled exploration, not
 * deterministic repetition" decision requires.
 *
 * Mirrors the established [ForYouResultBudgetPolicy] / `GroupPreviewBudgetPolicy` shape: a bounded
 * value set, an explicit default, and a `validate()` that falls back rather than crashing on a
 * corrupt or future/legacy preference value. Enablement is intentionally separate from the value.
 *
 * ## Default choice
 *
 * The packet proposed 20% as the starting point, decision-gated on fixture calibration. `20` is
 * therefore [DEFAULT]: with the pipeline's existing `MAX_SOURCE_ATTEMPTS` this yields a small
 * single-digit number of extra single-page probes per refresh, which keeps personalized search
 * clearly dominant while still giving Latest a real chance to contribute. The separate enabled
 * preference is the behavior kill switch; the percentage remains a meaningful 1-100 value while
 * disabled so re-enabling does not lose the user's last choice.
 */
object RecommendationLatestBudgetPolicy {

    const val MIN_PERCENT = 1
    const val MAX_PERCENT = 100

    /** Percentages accepted by the numeric control. Enablement is stored separately. */
    val SUPPORTED_VALUES = (MIN_PERCENT..MAX_PERCENT).toList()

    /** Default exploration share, per the owning packet. */
    const val DEFAULT = 20

    /**
     * Never probe more than this many sources for Latest in a single refresh, regardless of
     * percentage or source count -- a hard ceiling so a large enabled-source list plus a high
     * percentage can never turn a bounded exploration probe into a crawl.
     */
    const val MAX_ATTEMPTS_PER_REFRESH = 6

    /** Validates a stored/raw preference value, falling back to [DEFAULT]. */
    fun validate(configuredPercent: Int): Int =
        configuredPercent.takeIf { it in MIN_PERCENT..MAX_PERCENT } ?: DEFAULT

    /**
     * Resolves the absolute number of Latest attempts allowed in one refresh.
     *
     * @param configuredPercent the raw preference value (validated internally).
     * @param attemptedSourceCount how many sources this refresh will actually try.
     * @return `0` when the lane is disabled or when the source count is too small to justify a
     * probe; otherwise at least 1 and never more than [MAX_ATTEMPTS_PER_REFRESH].
     */
    fun resolveAttempts(configuredPercent: Int, attemptedSourceCount: Int): Int {
        if (configuredPercent == 0) return 0
        return resolveAttempts(enabled = true, configuredPercent = configuredPercent, attemptedSourceCount = attemptedSourceCount)
    }

    fun resolveAttempts(enabled: Boolean, configuredPercent: Int, attemptedSourceCount: Int): Int {
        if (!enabled) return 0
        val percent = validate(configuredPercent)
        if (attemptedSourceCount <= 0) return 0
        val raw = (attemptedSourceCount * percent) / 100
        // A non-zero percentage over at least one source always earns at least one probe, otherwise
        // small source lists would silently never explore at all.
        return raw.coerceIn(1, MAX_ATTEMPTS_PER_REFRESH)
    }

    /** True when the user has switched the Latest lane off entirely. */
    fun isDisabled(configuredPercent: Int): Boolean = configuredPercent == 0

    /**
     * Never let more than this many Latest-catalogue candidates compete for one source's displayed
     * row when personalized results are already available. This is the hard ceiling that keeps
     * Latest strictly additive: it bounds the *input* pool handed to the shared scoring/merge step,
     * not just an expected output share, so Latest's maximum possible contribution to a row is fixed
     * regardless of how highly any individual candidate happens to score.
     */
    const val MAX_ADDITIVE_SLOTS_PER_SOURCE = 2

    /**
     * Resolves how many Latest candidates may additionally compete for one source's row when
     * personalized results were already found for that source in the same refresh.
     *
     * Bounded two ways: as a fraction of [displayLimit] (so a bigger visible-card budget can admit
     * proportionally more exploration) and by the absolute [MAX_ADDITIVE_SLOTS_PER_SOURCE] ceiling
     * (so a large budget can never turn exploration into a crawl). Floored at 1 once the lane is
     * enabled, mirroring [resolveAttempts], so a low configured percentage is never silently a no-op.
     *
     * Across every supported [ForYouResultBudgetPolicy] display limit (5/10/15/20/30) and every
     * supported percentage (10/20/30/50), the result never exceeds 2 -- so Latest's worst-case share
     * of one row is 2/5 = 40% (the smallest display limit at the largest percentage) and personalized
     * results always remain the majority. See `RecommendationLatestBudgetPolicyTest` for the
     * exhaustive proof across every supported combination.
     *
     * @return `0` when the lane is disabled or [displayLimit] is non-positive.
     */
    fun resolveAdditiveSlotsPerSource(displayLimit: Int, configuredPercent: Int): Int {
        if (configuredPercent == 0) return 0
        return resolveAdditiveSlotsPerSource(enabled = true, displayLimit = displayLimit, configuredPercent = configuredPercent)
    }

    fun resolveAdditiveSlotsPerSource(enabled: Boolean, displayLimit: Int, configuredPercent: Int): Int {
        if (!enabled) return 0
        val percent = validate(configuredPercent)
        if (displayLimit <= 0) return 0
        val raw = (displayLimit * percent) / 100
        return raw.coerceIn(1, MAX_ADDITIVE_SLOTS_PER_SOURCE)
    }
    // KMK <--

    /**
     * Applies source-row quotas after scoring, memory merge and exposure ordering. Because Loved
     * and Something Different share one quota. In a mixed row with Personalized or Popular
     * results, each Latest slot needs a matching core slot. A Latest-only rescue may fill the row.
     * Zero slots disable the corresponding lanes, including Latest rescue.
     */
    fun enforcePersonalizedMajority(
        ordered: List<PersonalRecommendation>,
        limit: Int,
        latestSlots: Int = MAX_ADDITIVE_SLOTS_PER_SOURCE,
        explorationSlots: Int = RecommendationExplorationPlanner.slots(limit),
    ): List<PersonalRecommendation> {
        if (limit <= 0) return emptyList()
        val latest = RecommendationDiscoveryLane.LATEST_CATALOGUE
        val allowedExploration = explorationSlots.coerceIn(0, RecommendationExplorationPlanner.slots(limit))
        val eligible = ordered.filter { (latestSlots > 0 || it.lane != latest) && (allowedExploration > 0 || !it.lane.isExploration) }
        if (eligible.all { it.lane == latest }) return eligible.take(limit)

        val coreCount = eligible.count { it.lane != latest && !it.lane.isExploration }
        val latestCap = latestSlots.coerceIn(0, MAX_ADDITIVE_SLOTS_PER_SOURCE)
        val latestCount = eligible.count { it.lane == latest }
        // Preserve the mixed-row Latest allocation even when every core result ranks ahead of it.
        // Reserve one core slot for each allocated Latest slot.
        val reservedLatest = minOf(latestCount, latestCap, coreCount, limit / 2)
        val allowedLatest = if (coreCount == 0) latestCap else reservedLatest
        val out = ArrayList<PersonalRecommendation>(minOf(limit, eligible.size))
        var latestTaken = 0
        var coreTaken = 0
        var explorationTaken = 0
        for (candidate in eligible) {
            if (out.size == limit) break
            val slotsAfter = limit - out.size - 1
            val latestNeeded = (reservedLatest - latestTaken).coerceAtLeast(0)
            val coreNeeded = (reservedLatest - coreTaken).coerceAtLeast(0)
            when {
                candidate.lane == latest -> {
                    if (latestTaken == allowedLatest) continue
                    latestTaken++
                }
                candidate.lane.isExploration -> {
                    if (explorationTaken == allowedExploration || latestNeeded + coreNeeded > slotsAfter) continue
                    explorationTaken++
                }
                else -> {
                    if (coreNeeded == 0 && latestNeeded > slotsAfter) continue
                    coreTaken++
                }
            }
            out += candidate
        }
        return out
    }
    // KMK <--
}
// KMK <--

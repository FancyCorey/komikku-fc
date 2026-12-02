package exh.recs.evaluation

import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.source.Source
import exh.recs.SourceFitStats
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import tachiyomi.domain.taste.model.RecommendationQualityVerdict
import tachiyomi.domain.taste.model.SourceEvaluation
import tachiyomi.domain.taste.model.SourceRecommendationFit
import java.util.concurrent.TimeUnit

// KMK v0.8.24 -->
/** Selection and evidence freshness for installed-only automatic For You compatibility checks. */
object SourceAutoRecheckPolicy {

    const val DEFAULT_ENABLED = false
    const val DEFAULT_INTERVAL_DAYS = 14
    const val MIN_INTERVAL_DAYS = 1
    const val MAX_INTERVAL_DAYS = 90
    const val DEFAULT_UNMETERED_ONLY = true
    const val DEFAULT_BATTERY_GUARD = true

    /** Whether check results act on For You (only while the automatic check itself is on). */
    const val DEFAULT_APPLY_TO_FOR_YOU = true

    /** Preset choices shown in the picker; anything else is "Custom". */
    val PRESET_DAYS: List<Int> = listOf(7, 14, 30)

    fun coerceIntervalDays(days: Int): Int = days.coerceIn(MIN_INTERVAL_DAYS, MAX_INTERVAL_DAYS)

    fun isPreset(days: Int): Boolean = days in PRESET_DAYS

    /** Epoch millis of the next check, or null when no check has run yet (the first one is due as soon as WorkManager allows). */
    fun nextDueMillis(lastRunMillis: Long, intervalDays: Int): Long? =
        if (lastRunMillis <= 0L) null else lastRunMillis + TimeUnit.DAYS.toMillis(coerceIntervalDays(intervalDays).toLong())

    /** Matches the reassessment threshold on the Source Evaluation screen. */
    const val TASTE_CHANGE_RATED_THRESHOLD = 100
    internal const val FIT_TTL_MS = 30L * 24 * 60 * 60 * 1000
    internal const val RECOVERY_COOLDOWN_MS = 24L * 60 * 60 * 1000
    private const val TESTED_VERSION_KEY = "testedExtensionVersionCode"

    data class InstalledSourceIdentity(val pkgName: String, val signatureHash: String, val versionCode: Long)

    /** Duplicate source IDs are ambiguous and cannot supply evidence for automatic suppression. */
    fun installedSourceIdentities(extensions: Collection<Extension.Installed>): Map<Long, InstalledSourceIdentity> =
        extensions.flatMap { extension ->
            val identity = InstalledSourceIdentity(extension.pkgName, extension.signatureHash, extension.versionCode)
            extension.sources.map { it.id to identity }
        }.groupBy({ it.first }, { it.second }).mapNotNull { (sourceId, matches) ->
            matches.singleOrNull()?.let { sourceId to it }
        }.toMap()

    fun tasteChanged(ratedNow: Int, ratedAtLastCheck: Int): Boolean =
        ratedAtLastCheck > 0 && kotlin.math.abs(ratedNow - ratedAtLastCheck) >= TASTE_CHANGE_RATED_THRESHOLD

    internal fun resolveInstalledSource(
        evaluation: SourceEvaluation,
        installed: Collection<Extension.Installed>,
    ): Pair<Extension.Installed, Source>? {
        val extension = installed.singleOrNull {
            it.pkgName == evaluation.extensionPkgName && it.signatureHash == evaluation.signatureHash
        } ?: return null
        val source = if (evaluation.sourceId != null) {
            extension.sources.singleOrNull { it.id == evaluation.sourceId }
        } else {
            val resolved = SourceRecommendationQualitySourceResolver.resolve(extension, evaluation)
            (resolved as? SourceRecommendationQualitySourceResolver.ResolveResult.Found)?.source
        } ?: return null
        return if (source.lang == evaluation.lang) extension to source else null
    }

    internal fun automaticTargets(
        evaluations: List<SourceEvaluation>,
        fits: Collection<SourceRecommendationFit>,
        installed: Collection<Extension.Installed>,
        tasteChanged: Boolean,
        nowMillis: Long,
    ): List<SourceEvaluation> {
        val installedSources = installedSourceIdentities(installed)
        val fitsById = fits.groupBy { it.sourceId }
        val seen = mutableSetOf<Long>()
        return evaluations.sortedByDescending { it.evaluatedAt }.filter { evaluation ->
            val source = resolveInstalledSource(evaluation, installed)?.second ?: return@filter false
            val identity = installedSources[source.id] ?: return@filter false
            if (!seen.add(source.id) || !SourceRecommendationFitEligibility.isProbeEligible(evaluation)) {
                return@filter false
            }
            val fit = newestApplicableFit(fitsById[source.id].orEmpty(), identity)
            tasteChanged || fit == null || testedExtensionVersion(fit) != identity.versionCode || !isRecentFit(fit, nowMillis) ||
                (fit.isSuppressingVerdict() && nowMillis - fit.evaluatedAt >= RECOVERY_COOLDOWN_MS)
        }
    }

    // Store the tested version with the probe evidence in its existing JSON payload. Legacy arrays
    // contain only reason strings and are valid display records, but cannot attest to an installed version.
    internal fun fitReasonsJson(reasons: List<String>, versionCode: Long): String =
        JsonArray(reasons.map(::JsonPrimitive) + JsonObject(mapOf(TESTED_VERSION_KEY to JsonPrimitive(versionCode)))).toString()

    internal fun testedExtensionVersion(fit: SourceRecommendationFit): Long? {
        val reasons = try {
            Json.parseToJsonElement(fit.reasonsJson) as? JsonArray
        } catch (_: IllegalArgumentException) {
            null
        }
        val metadata = reasons?.lastOrNull() as? JsonObject
        return (metadata?.get(TESTED_VERSION_KEY) as? JsonPrimitive)?.longOrNull
    }

    /**
     * For You must have tried a source at least this many times in its recent window, and shown nothing from it, before a
     * check result may skip it. The check alone is not trusted (user decision 2026-10-17): a source can probe badly because
     * its search or Latest list is poor while still holding plenty of good manga.
     */
    const val MIN_RECENT_FOR_YOU_RUNS_TO_SKIP = 3

    /**
     * Sources For You should skip. Deliberately loose: a source is skipped only when BOTH (1) its latest current check found
     * it unusable (no matches at all, or every probe query failed) AND (2) For You itself tried it at least
     * [MIN_RECENT_FOR_YOU_RUNS_TO_SKIP] times recently and showed nothing from it. Out-of-date, expired, inconclusive or
     * unresolved check results never skip, a weak or mixed result never skips, and any recent success keeps the source.
     * Nothing here edits the user's own source order or disabled list; the skip is a separate, visible and reversible
     * layer (see Troubleshooting), and the next check of the source re-decides it.
     */
    fun skippedSourceIds(
        fits: Collection<SourceRecommendationFit>,
        forYouHistory: Map<Long, SourceFitStats>,
        nowMillis: Long,
        installedSources: Map<Long, InstalledSourceIdentity>? = null,
    ): Set<Long> = recoveryDueTimes(fits, forYouHistory, nowMillis, installedSources)
        .filterValues { nowMillis < it }.keys

    /**
     * Sources due a recovery attempt. A completed For You run after the cooldown consumes that
     * fit's recovery opportunity. Callers may prioritize one eligible source within their request budget.
     */
    fun recoverySourceIds(
        fits: Collection<SourceRecommendationFit>,
        forYouHistory: Map<Long, SourceFitStats>,
        nowMillis: Long,
        installedSources: Map<Long, InstalledSourceIdentity>,
    ): Set<Long> = recoveryDueTimes(fits, forYouHistory, nowMillis, installedSources)
        .filter { (sourceId, dueAt) -> nowMillis >= dueAt && forYouHistory.getValue(sourceId).updatedAt < dueAt }.keys

    private fun recoveryDueTimes(
        fits: Collection<SourceRecommendationFit>,
        forYouHistory: Map<Long, SourceFitStats>,
        nowMillis: Long,
        installedSources: Map<Long, InstalledSourceIdentity>?,
    ): Map<Long, Long> = fits.groupBy { it.sourceId }.mapNotNull { (sourceId, sourceFits) ->
        if (sourceId == null) return@mapNotNull null
        val history = forYouHistory[sourceId] ?: return@mapNotNull null
        if (history.windowStartAt !in 1..nowMillis || nowMillis - history.windowStartAt >= FIT_TTL_MS ||
            history.recentRunCount < MIN_RECENT_FOR_YOU_RUNS_TO_SKIP || history.recentShownCount > 0
        ) {
            return@mapNotNull null
        }
        val identity = installedSources?.get(sourceId)
        if (installedSources != null && identity == null) return@mapNotNull null
        val fit = newestApplicableFit(sourceFits, identity) ?: return@mapNotNull null
        if (identity != null && testedExtensionVersion(fit) != identity.versionCode) return@mapNotNull null
        if (!isRecentFit(fit, nowMillis) || !fit.isSuppressingVerdict()) return@mapNotNull null
        sourceId to (fit.evaluatedAt + RECOVERY_COOLDOWN_MS)
    }.toMap()

    private fun newestApplicableFit(
        fits: List<SourceRecommendationFit>,
        identity: InstalledSourceIdentity?,
    ): SourceRecommendationFit? = fits.asSequence()
        .filter { fit ->
            if (identity == null) return@filter true
            if (fit.extensionPkgName != identity.pkgName || fit.signatureHash != identity.signatureHash) return@filter false
            val testedVersion = testedExtensionVersion(fit)
            testedVersion == null || testedVersion == identity.versionCode
        }
        // Equal-resolution timestamps are possible. Prefer evidence that leaves the source available.
        .maxWithOrNull(
            compareBy<SourceRecommendationFit> { it.evaluatedAt }.thenBy { !it.isSuppressingVerdict() },
        )

    private fun isRecentFit(fit: SourceRecommendationFit, nowMillis: Long): Boolean =
        fit.evaluationVersion == SourceRecommendationFit.CURRENT_VERSION &&
            SourceRecommendationFitEligibility.isFitCurrent(fit, nowMillis) &&
            fit.evaluatedAt in 1..nowMillis && nowMillis - fit.evaluatedAt < FIT_TTL_MS

    private fun SourceRecommendationFit.isSuppressingVerdict(): Boolean = when (verdict) {
        RecommendationQualityVerdict.NO_MATCHES ->
            queryCount > 0 && noMatchesCount > 0 &&
                rawResultCount == 0 && errorCount == 0
        RecommendationQualityVerdict.ERROR ->
            queryCount > 0 && errorCount > 0 &&
                querySuccessCount == 0 && noMatchesCount == 0
        else -> false
    }

    /** The skip set after eligibility and the all-sources fallback. */
    fun effectiveSkippedSourceIds(eligible: Set<Long>, skipped: Set<Long>): Set<Long> =
        if (eligible.all { it in skipped }) emptySet() else eligible.intersect(skipped)

    /** Applies [skipped] to eligible sources, retaining the list if all sources would be skipped. */
    fun <T> withoutSkipped(items: List<T>, skipped: Set<Long>, idOf: (T) -> Long): List<T> {
        if (skipped.isEmpty()) return items
        val effective = effectiveSkippedSourceIds(items.mapTo(HashSet(), idOf), skipped)
        return if (effective.isEmpty()) items else items.filterNot { idOf(it) in effective }
    }
}
// KMK <--

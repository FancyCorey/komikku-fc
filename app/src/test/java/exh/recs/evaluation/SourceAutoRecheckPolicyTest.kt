package exh.recs.evaluation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.RecommendationQualityVerdict
import tachiyomi.domain.taste.model.SourceRecommendationFit
import java.io.File
import java.util.concurrent.TimeUnit

class SourceAutoRecheckPolicyTest {

    @Test
    fun `automatic re-check is off by default and the safe guards are on`() {
        assertFalse(SourceAutoRecheckPolicy.DEFAULT_ENABLED)
        assertTrue(SourceAutoRecheckPolicy.DEFAULT_UNMETERED_ONLY)
        assertTrue(SourceAutoRecheckPolicy.DEFAULT_BATTERY_GUARD)
        assertEquals(14, SourceAutoRecheckPolicy.DEFAULT_INTERVAL_DAYS)
    }

    @Test
    fun `interval is clamped to 1 to 90 days and presets are recognised`() {
        assertEquals(1, SourceAutoRecheckPolicy.coerceIntervalDays(0))
        assertEquals(90, SourceAutoRecheckPolicy.coerceIntervalDays(400))
        assertEquals(45, SourceAutoRecheckPolicy.coerceIntervalDays(45))
        assertTrue(SourceAutoRecheckPolicy.isPreset(7))
        assertTrue(SourceAutoRecheckPolicy.isPreset(14))
        assertTrue(SourceAutoRecheckPolicy.isPreset(30))
        assertFalse(SourceAutoRecheckPolicy.isPreset(21))
    }

    @Test
    fun `next check is the last run plus the interval, and unknown before the first run`() {
        assertNull(SourceAutoRecheckPolicy.nextDueMillis(0L, 14))
        assertEquals(1_000L + TimeUnit.DAYS.toMillis(14), SourceAutoRecheckPolicy.nextDueMillis(1_000L, 14))
        assertEquals(1_000L + TimeUnit.DAYS.toMillis(90), SourceAutoRecheckPolicy.nextDueMillis(1_000L, 500))
    }

    private fun fit(
        sourceId: Long?,
        verdict: RecommendationQualityVerdict,
        queries: Int = 3,
        successes: Int = 0,
        version: Int = SourceRecommendationFit.CURRENT_VERSION,
        expiresAt: Long? = null,
    ) = SourceRecommendationFit(
        fitKey = "k$sourceId", evaluationKey = "e$sourceId", sourceId = sourceId, extensionPkgName = "p", signatureHash = "s",
        extensionName = "x", sourceName = "n$sourceId", lang = "en", evaluatedAt = 900L, queryCount = queries, querySuccessCount = successes,
        rawResultCount = 0, visibleCandidateCount = 0, filteredOutCount = 0, blockedTagCandidateCount = 0, matchedGroupCount = 0,
        topPicksContribution = 0,
        noMatchesCount = if (verdict == RecommendationQualityVerdict.NO_MATCHES) 1 else 0,
        errorCount = if (verdict == RecommendationQualityVerdict.ERROR) 1 else 0,
        avgCandidateScore = 0.0, recommendationQualityScore = 0.0,
        verdict = verdict, reasonsJson = "[]", errorMessage = null, evaluationVersion = version, expiresAt = expiresAt,
    )

    private fun history(sourceId: Long, recentRuns: Int, recentShown: Int) = exh.recs.SourceFitStats(
        sourceId = sourceId, runCount = recentRuns, shownCount = recentShown, noMatchCount = 0, filteredOutCount = 0, errorCount = 0,
        hiddenByDuplicateCount = 0, totalVisibleCandidates = 0, lastSuccessAt = 0L, lastErrorAt = 0L, updatedAt = 0L,
        recentRunCount = recentRuns, recentShownCount = recentShown, windowStartAt = 800L,
    )

    private val emptyHistory = (1L..9L).associateWith { history(it, recentRuns = 5, recentShown = 0) }

    @Test
    fun `only current no-match or all-queries-failed results skip a source`() {
        val now = 1_000L
        val skipped = SourceAutoRecheckPolicy.skippedSourceIds(
            listOf(
                fit(1, RecommendationQualityVerdict.NO_MATCHES),
                fit(2, RecommendationQualityVerdict.ERROR, queries = 3, successes = 0),
                fit(3, RecommendationQualityVerdict.ERROR, queries = 3, successes = 1),
                fit(4, RecommendationQualityVerdict.GOOD),
                fit(5, RecommendationQualityVerdict.WEAK),
                fit(6, RecommendationQualityVerdict.TOO_LITTLE_EVIDENCE),
                fit(7, RecommendationQualityVerdict.NO_MATCHES, version = 0),
                fit(8, RecommendationQualityVerdict.NO_MATCHES, expiresAt = 500L),
                fit(null, RecommendationQualityVerdict.NO_MATCHES),
                fit(9, RecommendationQualityVerdict.ERROR, queries = 0, successes = 0),
            ),
            emptyHistory,
            now,
        )
        assertEquals(setOf(1L, 2L), skipped)
    }

    @Test
    fun `a bad check alone never skips a source that For You has not also found empty`() {
        val fits = listOf(fit(1, RecommendationQualityVerdict.NO_MATCHES))
        val now = 1_000L
        assertEquals(emptySet<Long>(), SourceAutoRecheckPolicy.skippedSourceIds(fits, emptyMap(), now), "no For You history")
        assertEquals(
            emptySet<Long>(),
            SourceAutoRecheckPolicy.skippedSourceIds(fits, mapOf(1L to history(1, recentRuns = 2, recentShown = 0)), now),
            "too few recent For You refreshes",
        )
        assertEquals(
            emptySet<Long>(),
            SourceAutoRecheckPolicy.skippedSourceIds(fits, mapOf(1L to history(1, recentRuns = 10, recentShown = 1)), now),
            "For You showed something from it recently",
        )
        assertEquals(
            setOf(1L),
            SourceAutoRecheckPolicy.skippedSourceIds(fits, mapOf(1L to history(1, recentRuns = 3, recentShown = 0)), now),
        )
    }

    @Test
    fun `newer applicable evidence wins across evaluation keys`() {
        val installed = mapOf(1L to SourceAutoRecheckPolicy.InstalledSourceIdentity("p", "s", 12L))
        val evidence = SourceAutoRecheckPolicy.fitReasonsJson(emptyList(), 12L)
        val bad = fit(1, RecommendationQualityVerdict.NO_MATCHES).copy(reasonsJson = evidence)
        val good = bad.copy(evaluationKey = "new", evaluatedAt = 950L, verdict = RecommendationQualityVerdict.GOOD)
        assertEquals(emptySet<Long>(), SourceAutoRecheckPolicy.skippedSourceIds(listOf(bad, good), emptyHistory, 1_000L, installed))
        val newerLegacy = good.copy(reasonsJson = "[]")
        assertEquals(emptySet<Long>(), SourceAutoRecheckPolicy.skippedSourceIds(listOf(bad, newerLegacy), emptyHistory, 1_000L, installed))
        val otherSignature = good.copy(signatureHash = "other")
        assertEquals(setOf(1L), SourceAutoRecheckPolicy.skippedSourceIds(listOf(bad, otherSignature), emptyHistory, 1_000L, installed))
        val updated = mapOf(1L to SourceAutoRecheckPolicy.InstalledSourceIdentity("p", "s", 13L))
        assertEquals(emptySet<Long>(), SourceAutoRecheckPolicy.skippedSourceIds(listOf(bad), emptyHistory, 1_000L, updated))
    }

    @Test
    fun `old fit or expired run history cannot keep a source skipped`() {
        val bad = fit(1, RecommendationQualityVerdict.NO_MATCHES)
        val recoveryAt = bad.evaluatedAt + SourceAutoRecheckPolicy.RECOVERY_COOLDOWN_MS
        assertEquals(setOf(1L), SourceAutoRecheckPolicy.skippedSourceIds(listOf(bad), emptyHistory, recoveryAt - 1))
        assertEquals(emptySet<Long>(), SourceAutoRecheckPolicy.skippedSourceIds(listOf(bad), emptyHistory, recoveryAt))
        val historyExpiredAt = 800L + SourceAutoRecheckPolicy.FIT_TTL_MS
        val freshBad = bad.copy(evaluatedAt = historyExpiredAt - 1)
        assertEquals(emptySet<Long>(), SourceAutoRecheckPolicy.skippedSourceIds(listOf(freshBad), emptyHistory, historyExpiredAt))
    }

    @Test
    fun `an eligible recovery opportunity expires after one completed run`() {
        val bad = fit(1, RecommendationQualityVerdict.NO_MATCHES)
            .copy(reasonsJson = SourceAutoRecheckPolicy.fitReasonsJson(emptyList(), 12L))
        val installed = mapOf(1L to SourceAutoRecheckPolicy.InstalledSourceIdentity("p", "s", 12L))
        val dueAt = bad.evaluatedAt + SourceAutoRecheckPolicy.RECOVERY_COOLDOWN_MS
        assertEquals(emptySet<Long>(), SourceAutoRecheckPolicy.recoverySourceIds(listOf(bad), emptyHistory, dueAt - 1, installed))
        assertEquals(setOf(1L), SourceAutoRecheckPolicy.recoverySourceIds(listOf(bad), emptyHistory, dueAt, installed))
        val checked = mapOf(1L to emptyHistory.getValue(1L).copy(updatedAt = dueAt))
        assertEquals(emptySet<Long>(), SourceAutoRecheckPolicy.recoverySourceIds(listOf(bad), checked, dueAt, installed))
    }

    @Test
    fun `metadata and filters cannot make a source unhealthy`() {
        val empty = fit(1, RecommendationQualityVerdict.NO_MATCHES)
        val fits = listOf(
            empty.copy(sourceId = 2, verdict = RecommendationQualityVerdict.NO_TAGS, rawResultCount = 4),
            empty.copy(sourceId = 3, verdict = RecommendationQualityVerdict.WEAK, filteredOutCount = 4),
            empty.copy(sourceId = 4, verdict = RecommendationQualityVerdict.ERROR, errorCount = 1),
            empty.copy(sourceId = 5, noMatchesCount = 0),
        )
        assertEquals(emptySet<Long>(), SourceAutoRecheckPolicy.skippedSourceIds(fits, emptyHistory, 1_000L))
    }

    @Test
    fun `skipping never leaves For You without a source`() {
        assertEquals(listOf(2L, 3L), SourceAutoRecheckPolicy.withoutSkipped(listOf(1L, 2L, 3L), setOf(1L)) { it })
        assertEquals(listOf(1L, 2L), SourceAutoRecheckPolicy.withoutSkipped(listOf(1L, 2L), setOf(1L, 2L)) { it })
        assertEquals(listOf(1L, 2L), SourceAutoRecheckPolicy.withoutSkipped(listOf(1L, 2L), emptySet()) { it })
    }

    @Test
    fun `results only act while the automatic check is on, and the screen model fails open`() {
        val model = File("src/main/java/exh/recs/BrowsePersonalRecommendationsScreenModel.kt").readText()
        assertTrue(model.contains("recommendationAutoRecheckEnabled().get()"))
        assertTrue(model.contains("recommendationAutoRecheckApplyToForYou().get()"))
        val lookup = model.substringAfter("private suspend fun loadAutomaticSourceCheck").substringBefore("private suspend fun loadVersionSeparations")
        assertTrue(model.contains("SourceAutoRecheckPolicy.withoutSkipped("))
        assertTrue(model.contains("sourceCheck.skipped - retryOnly.orEmpty()"))
        assertTrue(model.contains("installed?.let { loadAutomaticSourceCheck(it) } ?: AutomaticSourceCheck()"))
        assertTrue(lookup.contains("installed: Map<Long, SourceAutoRecheckPolicy.InstalledSourceIdentity>"))
        assertTrue(lookup.contains("SourceAutoRecheckPolicy.skippedSourceIds(fits, history, now, installed)"))
        assertTrue(lookup.substringAfter("catch (e: Exception)").contains("AutomaticSourceCheck()"))
        assertTrue(SourceAutoRecheckPolicy.DEFAULT_APPLY_TO_FOR_YOU)
        assertFalse(SourceAutoRecheckPolicy.DEFAULT_ENABLED)
    }

    @Test
    fun `diagnostic skips agree with the feed after eligibility and fallback`() {
        assertEquals(emptySet<Long>(), SourceAutoRecheckPolicy.effectiveSkippedSourceIds(setOf(1), setOf(1, 9)))
        assertEquals(setOf(1L), SourceAutoRecheckPolicy.effectiveSkippedSourceIds(setOf(1, 2), setOf(1, 9)))
        assertEquals(listOf(2L), SourceAutoRecheckPolicy.withoutSkipped(listOf(1L, 2L), setOf(1, 9)) { it })
    }
}

package exh.recs.evaluation

import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.source.Source
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.RecommendationQualityVerdict
import tachiyomi.domain.taste.model.SourceEvaluation
import tachiyomi.domain.taste.model.SourceEvaluationKeys
import tachiyomi.domain.taste.model.SourceEvaluationVerdict
import tachiyomi.domain.taste.model.SourceRecommendationFit
import java.io.File

/**
 * v0.8.25: besides missing and out-of-date results, the automatic check also re-checks sources whose result is current when
 * the taste changed a lot or the installed extension was updated since it was evaluated. It still never installs anything.
 */
class SourceAutoRecheckTriggersTest {

    @Test
    fun `a large change in the number of rated manga counts as a change in taste`() {
        assertFalse(SourceAutoRecheckPolicy.tasteChanged(ratedNow = 150, ratedAtLastCheck = 100))
        assertTrue(SourceAutoRecheckPolicy.tasteChanged(ratedNow = 200, ratedAtLastCheck = 100))
        assertTrue(SourceAutoRecheckPolicy.tasteChanged(ratedNow = 50, ratedAtLastCheck = 150), "removing many ratings is a change too")
        assertFalse(SourceAutoRecheckPolicy.tasteChanged(ratedNow = 500, ratedAtLastCheck = 0), "the first run only records a baseline")
    }

    @Test
    fun `the threshold matches the manual reassessment prompt`() {
        assertEquals(100, SourceAutoRecheckPolicy.TASTE_CHANGE_RATED_THRESHOLD)
        val screen = File("src/main/java/exh/recs/evaluation/SourceEvaluationScreen.kt").readText()
        assertTrue(screen.contains("private const val REASSESSMENT_THRESHOLD = 100"))
    }

    @Test
    fun `automatic targets use the installed version actually tested across evaluation keys`() {
        val source = mockk<Source> {
            every { id } returns 1L
            every { lang } returns "en"
        }
        val installed = mockk<Extension.Installed> {
            every { pkgName } returns "pkg"
            every { signatureHash } returns "sig"
            every { versionCode } returns 12L
            every { sources } returns listOf(source)
        }
        val evaluation = mockk<SourceEvaluation> {
            every { sourceId } returns 1L
            every { lang } returns "en"
            every { extensionPkgName } returns "pkg"
            every { signatureHash } returns "sig"
            every { evaluatedAt } returns 10L
            every { extensionVersionCode } returns 10L
            every { evaluationVersion } returns SourceEvaluationKeys.CURRENT_VERSION
            every { verdict } returns SourceEvaluationVerdict.STRONG_FIT
            every { sampleCount } returns 3
        }
        val previous = mockk<SourceRecommendationFit> {
            every { sourceId } returns 1L
            every { extensionPkgName } returns "pkg"
            every { signatureHash } returns "sig"
            every { evaluatedAt } returns 100L
            every { evaluationVersion } returns SourceRecommendationFit.CURRENT_VERSION
            every { expiresAt } returns null
            every { verdict } returns RecommendationQualityVerdict.GOOD
        }
        every { previous.reasonsJson } returns SourceAutoRecheckPolicy.fitReasonsJson(emptyList(), 11L)
        assertEquals(
            listOf(evaluation),
            SourceAutoRecheckPolicy.automaticTargets(listOf(evaluation), listOf(previous), listOf(installed), false, 200L),
        )
        every { previous.reasonsJson } returns SourceAutoRecheckPolicy.fitReasonsJson(emptyList(), 12L)
        assertTrue(
            SourceAutoRecheckPolicy.automaticTargets(listOf(evaluation), listOf(previous), listOf(installed), false, 200L).isEmpty(),
        )
        assertTrue(
            SourceAutoRecheckPolicy.automaticTargets(listOf(evaluation), emptyList(), emptyList(), true, 200L).isEmpty(),
        )
        assertEquals(
            listOf(evaluation),
            SourceAutoRecheckPolicy.automaticTargets(listOf(evaluation), listOf(previous), listOf(installed), true, 200L),
        )
        assertEquals(
            listOf(evaluation),
            SourceAutoRecheckPolicy.automaticTargets(
                listOf(evaluation),
                listOf(previous),
                listOf(installed),
                false,
                100L + SourceAutoRecheckPolicy.FIT_TTL_MS,
            ),
        )
    }

    @Test
    fun `only a completed automatic probe can consume the ratings baseline`() {
        val completed = SourceRecommendationQualityQueueState(
            status = SourceRecommendationQualityQueueState.Status.Completed,
            completedCount = 2,
            nonInstalledSkippedCount = 1,
        )
        assertTrue(shouldRecordAutomaticCheck(200, completed))
        assertFalse(shouldRecordAutomaticCheck(200, completed.copy(status = SourceRecommendationQualityQueueState.Status.Cancelled)))
        assertFalse(shouldRecordAutomaticCheck(200, completed.copy(nonInstalledSkippedCount = 2)))
        assertFalse(shouldRecordAutomaticCheck(-1, completed))
    }
}

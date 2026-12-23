package exh.recs.evaluation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SuggestionFreshnessPolicyTest {
    @Test
    fun `threshold scales from the count at evaluation and rounds up`() {
        assertEquals(1, SuggestionFreshnessPolicy.threshold(0))
        assertEquals(5, SuggestionFreshnessPolicy.threshold(25))
        assertEquals(6, SuggestionFreshnessPolicy.threshold(26))
        assertEquals(100, SuggestionFreshnessPolicy.threshold(500))
        assertEquals(429496730, SuggestionFreshnessPolicy.threshold(Int.MAX_VALUE))
    }

    @Test
    fun `one new rating triggers at two ratings but two new ratings fall below the threshold at one hundred`() {
        assertFalse(SuggestionFreshnessPolicy.needsReevaluation(2, 2))
        assertTrue(SuggestionFreshnessPolicy.needsReevaluation(3, 2))
        assertFalse(SuggestionFreshnessPolicy.needsReevaluation(102, 100))
    }

    @Test
    fun `the threshold applies to additions and removals`() {
        assertFalse(SuggestionFreshnessPolicy.needsReevaluation(59, 50))
        assertTrue(SuggestionFreshnessPolicy.needsReevaluation(60, 50))
        assertTrue(SuggestionFreshnessPolicy.needsReevaluation(40, 50))
    }

    @Test
    fun `the shown change count is the net difference from the baseline`() {
        assertEquals(0, SuggestionFreshnessPolicy.changeCount(2040, 2040))
        assertEquals(37, SuggestionFreshnessPolicy.changeCount(2077, 2040))
        assertEquals(10, SuggestionFreshnessPolicy.changeCount(40, 50))
        assertEquals(Int.MAX_VALUE, SuggestionFreshnessPolicy.changeCount(Int.MAX_VALUE, -1))
    }

    @Test
    fun `completed reassessment takes precedence including a zero rating baseline`() {
        assertEquals(50, SuggestionFreshnessPolicy.baseline(-2, 0, 0L, 50))
        assertEquals(0, SuggestionFreshnessPolicy.baseline(-2, 0, 1L, 50))
        assertNull(SuggestionFreshnessPolicy.baseline(-2, 0, 0L, -1))
    }

    @Test
    fun `completed and reset baselines override legacy timestamps on reopen`() {
        assertEquals(2, SuggestionFreshnessPolicy.baseline(2, 60, 1L, 50))
        assertNull(SuggestionFreshnessPolicy.baseline(SuggestionFreshnessPolicy.RESET_BASELINE, 60, 1L, 50))
        assertEquals(0, SuggestionFreshnessPolicy.baseline(0, 60, 1L, 50))
    }

    @Test
    fun `only completed checks commit the rating count captured at start`() {
        val completed = SourceEvaluationQueueState.Status.Completed
        assertEquals(2, SuggestionFreshnessPolicy.completedBaseline(completed, 2))
        assertNull(SuggestionFreshnessPolicy.completedBaseline(completed, null))
        SourceEvaluationQueueState.Status.entries.filter { it != completed }.forEach { status ->
            assertNull(SuggestionFreshnessPolicy.completedBaseline(status, 2), status.name)
        }
    }
}

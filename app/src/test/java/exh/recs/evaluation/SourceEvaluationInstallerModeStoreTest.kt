package exh.recs.evaluation

import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// KMK v0.9.2 -->
class SourceEvaluationInstallerModeStoreTest {

    @Test
    fun `a store starts on Private and keeps the last mode set`() {
        val store = SourceEvaluationInstallerModeStore()
        assertEquals(SourceEvaluationInstallerPolicy.InstallerMode.PRIVATE, store.mode.value)
        store.set(SourceEvaluationInstallerPolicy.InstallerMode.SHIZUKU)
        assertEquals(SourceEvaluationInstallerPolicy.InstallerMode.SHIZUKU, store.mode.value)
        store.set(SourceEvaluationInstallerPolicy.InstallerMode.CURRENT)
        assertEquals(SourceEvaluationInstallerPolicy.InstallerMode.CURRENT, store.mode.value)
        // a separate store is not affected
        assertEquals(SourceEvaluationInstallerPolicy.InstallerMode.PRIVATE, SourceEvaluationInstallerModeStore().mode.value)
    }

    @Test
    fun `the Refresh suggestions row keeps manual refresh and only words the reminder`() {
        val ready = SourceEvaluationScreenModel.State(isLoadingCandidates = false)
        val candidate = EvaluationCandidate(extension = mockk(), priorityRank = 0)
        assertEquals(RefreshSuggestionsRowState.NOTHING, refreshSuggestionsRowState(ready))
        assertEquals(RefreshSuggestionsRowState.AVAILABLE, refreshSuggestionsRowState(ready.copy(savedResultsCandidates = listOf(candidate))))
        assertEquals(RefreshSuggestionsRowState.AVAILABLE, refreshSuggestionsRowState(ready.copy(updatedEvaluatedExtensionCount = 1)))
        assertEquals(RefreshSuggestionsRowState.AVAILABLE, refreshSuggestionsRowState(ready.copy(staleCandidates = listOf(candidate))))
        val saved = ready.copy(savedResultsCandidates = listOf(candidate), reassessmentBaselineCount = 10)
        assertEquals(RefreshSuggestionsRowState.AVAILABLE, refreshSuggestionsRowState(saved.copy(currentRatedCount = 109)))
        assertEquals(RefreshSuggestionsRowState.STALE_REMINDER, refreshSuggestionsRowState(saved.copy(currentRatedCount = 110)))
        // The reminder is about saved results; ratings alone with only outdated work keep the plain wording.
        assertEquals(
            RefreshSuggestionsRowState.AVAILABLE,
            refreshSuggestionsRowState(ready.copy(staleCandidates = listOf(candidate), currentRatedCount = 500)),
        )
        assertEquals(RefreshSuggestionsRowState.LOADING, refreshSuggestionsRowState(ready.copy(isLoadingCandidates = true)))
        val running = saved.copy(queueState = SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Running))
        assertEquals(RefreshSuggestionsRowState.RUNNING, refreshSuggestionsRowState(running))
    }

    @Test
    fun `anchor keys start with Refresh suggestions and follow a running check`() {
        val idle = SourceEvaluationScreenModel.State(isLoadingCandidates = false)
        assertEquals(listOf("refresh_suggestions"), sourceEvaluationUpdateKeys(idle))
        val running = idle.copy(queueState = SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Running))
        assertEquals(listOf("refresh_suggestions", "reassess_progress"), sourceEvaluationUpdateKeys(running))
        assertEquals(emptyList<String>(), sourceEvaluationLeftoverKeys(idle))
        assertEquals(listOf("leftover_ext_warning"), sourceEvaluationLeftoverKeys(idle.copy(leftoverPkgName = "pkg")))
    }
}
// KMK <--

package exh.recs.evaluation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// KMK v0.9.2 -->
/**
 * The installer chosen in settings for source checks, shared by every [SourceEvaluationScreenModel] that is given the
 * same store. The app uses [shared], so Find new sources, Check new sources and the other pages that embed a check all
 * follow one setting.
 *
 * The setting lives as long as the app process. It is not saved, so after Android closes the app every check starts
 * on [SourceEvaluationInstallerPolicy.InstallerMode.PRIVATE] again. A one-run choice such as "Use for this run" is kept
 * by the screen model, not here.
 */
class SourceEvaluationInstallerModeStore(
    initial: SourceEvaluationInstallerPolicy.InstallerMode = SourceEvaluationInstallerPolicy.InstallerMode.PRIVATE,
) {
    private val current = MutableStateFlow(initial)

    val mode: StateFlow<SourceEvaluationInstallerPolicy.InstallerMode> = current.asStateFlow()

    fun set(mode: SourceEvaluationInstallerPolicy.InstallerMode) {
        current.value = mode
    }

    companion object {
        /** The store the app's screens use. Tests create their own store instead of touching this one. */
        val shared = SourceEvaluationInstallerModeStore()
    }
}

/** KMK v0.9.2: which kind of check a run was, so Retry repeats the same kind instead of starting new-source checks. */
enum class SourceEvaluationRunKind {
    NEW_SOURCES,
    CONTINUED_NEW_SOURCES,
    ALL_ELIGIBLE,
    SAVED_RESULTS,
    UPDATED_VERSIONS,
    OUTDATED,
}
// KMK <--

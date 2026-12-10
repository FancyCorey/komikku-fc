package exh.recs.evaluation

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.main.MainActivity
import tachiyomi.core.common.Constants

// KMK -->
internal const val SOURCE_CHECK_STATUS_ANCHOR = "source_check_status"

abstract class SourceCheckScreen(val anchor: String?) : Screen() {
    @Transient
    private var focusState: MutableIntState? = null

    private fun notificationFocusState(): MutableIntState =
        focusState ?: mutableIntStateOf(0).also { focusState = it }

    internal val notificationFocus: Int get() = notificationFocusState().intValue

    internal fun focusSourceCheckStatus() {
        notificationFocusState().intValue++
    }
}

internal enum class SourceCheckNotificationTarget(val action: String) {
    EVALUATION(Constants.OPEN_SOURCE_EVALUATION),
    REFRESH_SUGGESTIONS("eu.kanade.tachiyomi.OPEN_SOURCE_SUGGESTION_CHECK"),
    SOURCE_MATCH("eu.kanade.tachiyomi.OPEN_FOR_YOU_SOURCE_CHECK"),
    ;

    fun pendingIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).apply {
            action = this@SourceCheckNotificationTarget.action
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        fun forRun(kind: SourceEvaluationRunKind?): SourceCheckNotificationTarget = when (kind) {
            SourceEvaluationRunKind.SAVED_RESULTS,
            SourceEvaluationRunKind.UPDATED_VERSIONS,
            SourceEvaluationRunKind.OUTDATED,
            -> REFRESH_SUGGESTIONS
            else -> EVALUATION
        }
    }
}
// KMK <--

package exh.recs.evaluation

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import eu.kanade.tachiyomi.ui.main.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class SourceCheckNotificationTargetTest {
    @Test
    fun eachNotificationKeepsItsOwnDestination() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val targets = SourceCheckNotificationTarget.entries
        val intents = targets.associateWith { it.pendingIntent(context) }
        assertEquals(targets.size, intents.values.toSet().size)
        intents.forEach { (target, pendingIntent) ->
            val intent = shadowOf(pendingIntent).savedIntent
            assertEquals(target.action, intent.action)
            assertEquals(MainActivity::class.java.name, intent.component?.className)
            assertFalse(intent.action.isNullOrBlank())
        }
    }

    @Test
    fun refreshesOpenFindNewSourcesAndNewChecksOpenEvaluation() {
        for (kind in SourceEvaluationRunKind.entries) {
            val expected = when (kind) {
                SourceEvaluationRunKind.SAVED_RESULTS,
                SourceEvaluationRunKind.UPDATED_VERSIONS,
                SourceEvaluationRunKind.OUTDATED,
                -> SourceCheckNotificationTarget.REFRESH_SUGGESTIONS
                else -> SourceCheckNotificationTarget.EVALUATION
            }
            assertEquals(expected, SourceCheckNotificationTarget.forRun(kind))
        }
    }
}

package exh.recs.evaluation

import android.app.Application
import android.content.ClipboardManager
import androidx.core.content.getSystemService
import androidx.test.core.app.ApplicationProvider
import eu.kanade.tachiyomi.util.system.copyToClipboard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class SourceEvaluationDiagnosticsClipboardTest {
    @Test
    fun copiesTheMaskedReportAndShowsConfirmation() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val report = SourceEvaluationDiagnosticsBuilder.build(
            kmkVersion = "test",
            installerMode = "PRIVATE",
            batchSize = 5,
            skipAlreadyEvaluated = true,
            includeExplicit = false,
            candidateCount = 6,
            evalResultCount = 2,
            unsafeCount = 0,
            unsafeHiddenCount = 0,
            queuePhase = "SEARCHING",
            currentExtension = "Private extension",
            currentSource = "Private source",
            shizukuInstalled = false,
            shizukuBinderAlive = false,
            shizukuPermGranted = false,
            lastError = "https://private.example/token",
            lastProbeMarker = null,
            evaluationModeEnabled = true,
            now = 0L,
        )
        context.copyToClipboard("Source Evaluation Diagnostics", report)

        val clipboard = requireNotNull(context.getSystemService<ClipboardManager>())
        val copied = requireNotNull(clipboard.primaryClip).getItemAt(0).text.toString()
        assertEquals(report, copied)
        assertFalse(copied.contains("Private extension"))
        assertFalse(copied.contains("Private source"))
        assertFalse(copied.contains("private.example"))
        assertTrue(ShadowToast.getTextOfLatestToast().toString().startsWith("Copied to clipboard:"))
    }
}

package eu.kanade.presentation.components

import android.app.Application
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import eu.kanade.tachiyomi.util.export.SafArtifactOutcome
import eu.kanade.tachiyomi.util.export.SafCleanupOffer
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.i18n.kmk.KMR

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
class SafArtifactCleanupDialogComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun debugSuccessAndProviderFailureShowTheirOwnCopy() {
        val outcome = mutableStateOf(SafArtifactOutcome.SUCCESS)
        val uri = Uri.parse("content://fixture/export.zip")
        compose.setContent {
            MaterialTheme {
                SafArtifactCleanupDialog(
                    context = LocalContext.current,
                    offer = SafCleanupOffer("fixture", uri, outcome.value, allowSuccessfulRemoval = true),
                    successTitleRes = KMR.strings.extension_export_cleanup_bulk_title,
                    successBodyRes = KMR.strings.extension_export_cleanup_bulk_body,
                    incompleteTitleRes = KMR.strings.extension_export_cleanup_bulk_incomplete_title,
                    incompleteBodyRes = KMR.strings.extension_export_cleanup_bulk_incomplete_body,
                    removeRes = KMR.strings.extension_export_cleanup_remove,
                    keepRes = KMR.strings.extension_export_cleanup_keep,
                    removedRes = KMR.strings.extension_export_cleanup_removed,
                    removeFailedRes = KMR.strings.extension_export_cleanup_failed,
                    onRemoved = { error("No fixture document should be removed") },
                    onKept = {},
                    onDismissed = {},
                )
            }
        }

        val successBody = "The archive was exported successfully. You can remove the exported archive now, or keep it."
        val failureBody =
            "The export didn’t finish. The archive you chose may be empty or incomplete. Remove it or keep it to check later."

        compose.onNodeWithText("Remove exported archive?").assertIsDisplayed()
        compose.onNodeWithText(successBody).assertIsDisplayed()
        compose.onNodeWithText("Remove incomplete export file?").assertDoesNotExist()
        compose.onNodeWithText(failureBody).assertDoesNotExist()

        compose.runOnIdle { outcome.value = SafArtifactOutcome.FAILED }
        compose.onNodeWithText("Remove incomplete export file?").assertIsDisplayed()
        compose.onNodeWithText(failureBody).assertIsDisplayed()
        compose.onNodeWithText("Remove exported archive?").assertDoesNotExist()
        compose.onNodeWithText(successBody).assertDoesNotExist()
    }
}

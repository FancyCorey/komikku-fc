package eu.kanade.presentation.manga

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.manga.components.DownloadFromScanlatorDialog
import eu.kanade.tachiyomi.data.download.ScanlatorBranchPolicy
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h760dp-xxhdpi")
class DownloadFromScanlatorRecoveryComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun partialAdmissionKeepsBranchChapterChoiceAndFilterForRetry() {
        var submitting by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
        val submissions = mutableListOf<Triple<String, Boolean, Boolean>>()
        compose.setContent {
            MaterialTheme {
                DownloadFromScanlatorDialog(
                    branches = listOf(
                        ScanlatorBranchPolicy.Branch("Alpha", unreadLeft = 1, allLeft = 2),
                        ScanlatorBranchPolicy.Branch("Beta", unreadLeft = 3, allLeft = 4),
                    ),
                    preselected = "Alpha",
                    onlyBranch = null,
                    submitting = submitting,
                    errorMessage = error,
                    onDismissRequest = {},
                    onDownload = { branch, unreadOnly, useOnly ->
                        submissions += Triple(branch, unreadOnly, useOnly)
                        submitting = true
                    },
                )
            }
        }

        compose.onNodeWithText("Beta").performClick()
        compose.onNodeWithText("All").performClick()
        compose.onNodeWithText("Use only Beta for this manga").performClick()
        compose.onNodeWithText("Download 4").performClick()
        compose.onNodeWithText("Download 4").assertIsNotEnabled()

        compose.runOnIdle {
            submitting = false
            error = "Queued 2 of 4 chapters. Check the source, then retry the remaining chapters. Your chapter filter hasn’t changed."
        }
        compose.onNodeWithText("Queued 2 of 4 chapters. Check the source, then retry the remaining chapters. Your chapter filter hasn’t changed.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle {
            assertEquals(List(2) { Triple("Beta", false, true) }, submissions)
        }
    }
}

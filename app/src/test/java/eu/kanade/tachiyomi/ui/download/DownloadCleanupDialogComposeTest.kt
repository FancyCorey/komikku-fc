package eu.kanade.tachiyomi.ui.download

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h568dp-mdpi", fontScale = 2f)
class DownloadCleanupDialogComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun choosingAScopeIsRequiredAndEachChoiceCallsTheRightCleanup() {
        val actions = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                DownloadCleanupDialog(
                    onDismiss = { actions += "cancel" },
                    onDeleteRead = { actions += "read" },
                    onDeleteOutsideLibrary = { actions += "outside" },
                )
            }
        }
        val delete = compose.onNodeWithText("Delete")
        delete.assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Read chapters").performScrollTo().performClick()
        delete.performClick()
        compose.onNodeWithText("Manga outside your library").performScrollTo().performClick()
        delete.performClick()
        assertEquals(listOf("cancel", "read", "outside"), actions)
    }
}

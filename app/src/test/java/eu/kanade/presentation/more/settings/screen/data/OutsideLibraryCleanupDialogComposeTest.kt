package eu.kanade.presentation.more.settings.screen.data

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.data.download.OutsideLibraryDownloads
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
class OutsideLibraryCleanupDialogComposeTest {

    @get:Rule
    val compose = createComposeRule()

    private val found = mutableStateOf<OutsideLibraryDownloads?>(null)
    private val confirmed = mutableListOf<OutsideLibraryDownloads>()
    private var closed = 0

    private fun show() = compose.setContent {
        MaterialTheme { OutsideLibraryCleanupDialog(found.value, onConfirm = { confirmed += it }, onDismiss = { closed++ }) }
    }

    @Test
    fun nothingCanBeDeletedUntilTheCountIsShown() = confirmFlow()

    @Test
    @Config(fontScale = 2f)
    fun largestTextKeepsEveryWarningReachable() = confirmFlow()

    private fun confirmFlow() {
        show()
        compose.onNodeWithText("Checking your downloads").assertIsDisplayed()
        compose.onNodeWithText("Delete 214 downloads").assertDoesNotExist()

        val result = OutsideLibraryDownloads(214, 12, incomplete = true, found = setOf("a"))
        compose.runOnIdle { found.value = result }
        compose.onNodeWithText("Delete 214 downloads?").assertIsDisplayed()
        for (text in listOf("Found in 12 manga", "are kept.", "This can’t be undone.", "They’re kept.")) {
            compose.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, closed)
        assertEquals(emptyList<Any>(), confirmed)
        compose.onNodeWithText("Delete 214 downloads").performClick()
        assertEquals(listOf(result), confirmed)
    }

    @Test
    fun nothingFoundOnlyCloses() {
        found.value = OutsideLibraryDownloads(0, 0, incomplete = false, found = emptySet())
        show()
        compose.onNodeWithText("Nothing to delete").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
        compose.onNodeWithText("OK").performClick()
        assertEquals(1, closed)
    }
}

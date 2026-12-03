package exh.gettingstarted

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// KMK v0.9.0: new readers learn where manga comes from, without any store being named
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h800dp-xxhdpi")
class GettingStartedComposeTest {

    @get:Rule
    val compose = createComposeRule()

    private fun guide(installGranted: Boolean, events: MutableList<String>) {
        compose.setContent {
            MaterialTheme {
                GettingStartedContent(
                    installGranted = installGranted,
                    onBack = { events += "back" },
                    onOpenStores = { events += "stores" },
                    onAllowInstalls = { events += "allow" },
                    onOpenExtensions = { events += "extensions" },
                    onOpenUrl = { events += it },
                )
            }
        }
    }

    @Test
    fun guideExplainsStoresWarnsAndOpensEachStep() {
        val events = mutableListOf<String>()
        guide(installGranted = true, events)

        compose.onNodeWithText("How to get manga").assertIsDisplayed()
        compose.onNodeWithText("doesn’t include manga, extensions, or extension stores", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Get the store address from its maintainers.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("If their site offers Add repository", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Add only stores you trust", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Allow installs").assertDoesNotExist()

        compose.onNodeWithText("Open extension stores").performClick()
        compose.onNodeWithText("Open Extensions").performScrollTo().performClick()
        compose.onNodeWithText("Local source guide").performScrollTo().performClick()
        compose.onNodeWithText("More help with extensions").performScrollTo().performClick()
        assertEquals(listOf("stores", "extensions", LOCAL_SOURCE_GUIDE_URL, EXTENSIONS_FAQ_URL), events)
    }

    @Test
    fun missingInstallPermissionOffersAllowInstallsBeforeOpeningExtensions() {
        val events = mutableListOf<String>()
        guide(installGranted = false, events)

        compose.onNodeWithText("Android needs your permission", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Allow installs").performScrollTo().performClick()
        assertEquals(listOf("allow"), events)
    }

    private fun card(progress: GetStartedProgress, events: MutableList<String>) {
        compose.setContent {
            MaterialTheme {
                GetStartedCard(
                    progress = progress,
                    onHide = { events += "hide" },
                    onOpenStores = { events += "stores" },
                    onOpenExtensions = { events += "extensions" },
                    onOpenBrowse = { events += "browse" },
                    onOpenGuide = { events += "guide" },
                )
            }
        }
    }

    @Test
    fun cardOffersOnlyTheNextStepAndShowsProgress() {
        val events = mutableListOf<String>()
        card(GetStartedProgress(storeAdded = true, extensionInstalled = false), events)

        compose.onNodeWithText("1 of 3 done").assertIsDisplayed()
        compose.onNodeWithContentDescription("Done: Add an extension store").assertIsDisplayed()
        compose.onNodeWithContentDescription("To do: Install an extension").assertIsDisplayed()
        compose.onNodeWithText("Open extension stores").assertDoesNotExist()
        compose.onNodeWithText("Go to Browse").assertDoesNotExist()

        compose.onNodeWithText("Open Extensions").performClick()
        compose.onNodeWithText("How to get manga").performClick()
        compose.onNodeWithText("Hide").performClick()
        assertEquals(listOf("extensions", "guide", "hide"), events)
    }

    @Test
    fun aNewReaderStartsAtTheStoreStep() {
        val events = mutableListOf<String>()
        card(GetStartedProgress(storeAdded = false, extensionInstalled = false), events)

        compose.onNodeWithText("0 of 3 done").assertIsDisplayed()
        compose.onNodeWithText("Open extension stores").performClick()
        assertEquals(listOf("stores"), events)
    }

    @Test
    fun noExtensionsHelpExplainsAndOpensTheGuide() {
        var opened = false
        compose.setContent { MaterialTheme { NoExtensionsHelp(onOpenGuide = { opened = true }) } }

        compose.onNodeWithText("doesn't include manga sources", substring = true).assertIsDisplayed()
        compose.onNodeWithText("How to get manga").performClick()
        assertEquals(true, opened)
    }
}

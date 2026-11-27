package eu.kanade.presentation.crash

import android.app.Application
import androidx.activity.ComponentDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.more.settings.PreferenceItem
import eu.kanade.presentation.more.settings.screen.SettingsAdvancedScreen
import eu.kanade.tachiyomi.util.collectAndShareCrashLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
class CrashLogShareConfirmationComposeTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun crashScreenRequiresExplicitConfirmation() {
        val exception = IllegalStateException("Synthetic diagnostic")
        verifyConfirmation(expected = exception) { export ->
            CrashScreen(
                exception = exception,
                exportCrashLogs = export,
                onRestartClick = { error("Unexpected restart") },
            )
        }
    }

    @Test
    fun advancedPreferenceRequiresExplicitConfirmation() {
        verifyConfirmation(expected = null) { export ->
            PreferenceItem(
                item = SettingsAdvancedScreen.crashLogSharePreference(exportCrashLogs = export),
                highlightKey = null,
            )
        }
    }

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun disposedScreenCannotShareAfterCollectionHasStarted() {
        val file = temporaryFolder.newFile("synthetic-crash.txt")
        val collectionStarted = CompletableDeferred<Unit>()
        val finishCollection = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Boolean>()
        var showScreen by mutableStateOf(true)
        var shareAttempts = 0
        compose.setContent {
            MaterialTheme {
                if (showScreen) {
                    CrashScreen(
                        exception = IllegalStateException("Synthetic diagnostic"),
                        exportCrashLogs = {
                            try {
                                collectAndShareCrashLog(
                                    file = file,
                                    collect = { output ->
                                        withContext(NonCancellable) {
                                            output.writeText("synthetic diagnostic only")
                                            collectionStarted.complete(Unit)
                                            finishCollection.await()
                                            0
                                        }
                                    },
                                    share = { shareAttempts++ },
                                )
                                cancelled.complete(false)
                            } catch (e: CancellationException) {
                                cancelled.complete(true)
                                throw e
                            }
                        },
                        onRestartClick = {},
                    )
                }
            }
        }

        try {
            compose.onNodeWithText("Share crash logs").performClick()
            compose.onNodeWithText("Continue to share").performClick()
            compose.waitUntil(timeoutMillis = 5_000) { collectionStarted.isCompleted }
            assertTrue(file.exists())
            compose.runOnIdle { showScreen = false }
            compose.onNodeWithText("Share crash logs").assertDoesNotExist()
        } finally {
            finishCollection.complete(Unit)
        }
        compose.waitUntil(timeoutMillis = 5_000) { cancelled.isCompleted }
        assertTrue(runBlocking { cancelled.await() })
        assertFalse(file.exists())
        compose.runOnIdle { assertEquals(0, shareAttempts) }
    }

    @Test
    fun nonzeroCollectorExitDiscardsOnlyTheFailedAttempt() {
        val prior = temporaryFolder.newFile("prior-export.txt").apply { writeText("prior synthetic export") }
        val failed = temporaryFolder.newFile("failed-attempt.txt")
        var shareAttempts = 0

        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                collectAndShareCrashLog(
                    file = failed,
                    collect = { output ->
                        output.writeText("partial synthetic output")
                        1
                    },
                    share = { shareAttempts++ },
                )
            }
        }

        assertEquals("Logcat exited with status 1", error.message)
        assertEquals(0, shareAttempts)
        assertFalse(failed.exists())
        assertEquals("prior synthetic export", prior.readText())
    }

    private fun verifyConfirmation(
        expected: Throwable?,
        entry: @Composable (suspend (Throwable?) -> Unit) -> Unit,
    ) {
        val exports = mutableListOf<Throwable?>()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MaterialTheme { entry { exports += it } }
        }
        val request = compose.onNodeWithText("Share crash logs")
        val warning = compose.onNodeWithText("Share diagnostic information?")

        fun openWarning() {
            request.performClick()
            warning.assertIsDisplayed()
            compose.onNodeWithText(
                "Crash logs can contain device, extension, source, and activity details. Review the receiving app before sharing.",
            ).assertIsDisplayed()
            compose.runOnIdle { assertEquals(emptyList<Throwable?>(), exports) }
        }

        openWarning()
        compose.onNodeWithText("Cancel").performClick()
        warning.assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<Throwable?>(), exports) }

        openWarning()
        compose.runOnIdle {
            val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
            assertTrue(dialog.isShowing)
            dialog.onBackPressedDispatcher.onBackPressed()
        }
        warning.assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<Throwable?>(), exports) }

        openWarning()
        restoration.emulateSavedInstanceStateRestore()
        warning.assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<Throwable?>(), exports) }

        openWarning()
        compose.onNodeWithText("Continue to share").performClick()
        warning.assertDoesNotExist()
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { assertEquals(listOf(expected), exports) }
    }
}

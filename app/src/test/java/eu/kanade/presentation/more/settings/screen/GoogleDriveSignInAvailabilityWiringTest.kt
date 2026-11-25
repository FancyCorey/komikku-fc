package eu.kanade.presentation.more.settings.screen

import android.content.Intent
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class GoogleDriveSignInAvailabilityWiringTest {
    @Test
    fun `sign-in has readable loading and unavailable states without a click action`() {
        val settings = File("src/main/java/eu/kanade/presentation/more/settings/screen/SettingsDataScreen.kt")
            .readText()
            .substringAfter("private fun getGoogleDrivePreferences()")
            .substringBefore("private fun getGoogleDrivePurge()")

        assertTrue(settings.contains("withIOContext { googleDriveSync.isSignInAvailable() }"))
        assertTrue(settings.contains("null -> stringResource(MR.strings.loading)"))
        assertTrue(settings.contains("false -> signInUnavailableMessage"))
        assertTrue(settings.contains("onClick = if (signInAvailable == true && !launching)"))
        assertTrue(settings.contains("signInAvailable = false"))
        assertFalse(settings.contains("google_drive_not_signed_in"))
    }

    @Test
    fun `no client after initial probe does not attempt a browser launch`() = runTest {
        assertEquals(DriveAuthorization.UNCONFIGURED, openDriveAuthorization({ null }, { error("unexpected launch") }))
    }

    @Test
    fun `browser rejection can be retried with a fresh intent`() = runTest {
        val intent = mockk<Intent>()
        assertEquals(DriveAuthorization.NO_BROWSER, openDriveAuthorization({ intent }, { throw SecurityException() }))
        assertEquals(DriveAuthorization.OPENED, openDriveAuthorization({ intent }, { assertEquals(intent, it) }))
    }
}

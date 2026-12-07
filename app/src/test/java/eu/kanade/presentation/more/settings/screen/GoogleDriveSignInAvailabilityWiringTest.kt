package eu.kanade.presentation.more.settings.screen

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class GoogleDriveSignInAvailabilityWiringTest {
    @Test
    fun `Drive sign-in checks device availability and opens only an internal activity`() {
        val settings = File("src/main/java/eu/kanade/presentation/more/settings/screen/SettingsDataScreen.kt")
            .readText()
            .substringAfter("private fun getGoogleDrivePreferences()")
            .substringBefore("private fun getGoogleDrivePurge()")
        val manifest = File("src/main/AndroidManifest.xml").readText()

        assertTrue(settings.contains("googleDriveSync.isSignInAvailable()"))
        assertTrue(settings.contains("onClick = if (signInAvailable)"))
        assertTrue(settings.contains("Intent(context, GoogleDriveLoginActivity::class.java)"))
        assertTrue(settings.contains("kmk_google_drive_play_services_required"))
        assertTrue(manifest.substringAfter("GoogleDriveLoginActivity").substringBefore("/>").contains("exported=\"false\""))
        assertFalse(manifest.contains("eu.kanade.google.oauth"))
    }
}

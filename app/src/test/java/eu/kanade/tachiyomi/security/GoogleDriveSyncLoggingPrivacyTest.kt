package eu.kanade.tachiyomi.security

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class GoogleDriveSyncLoggingPrivacyTest {
    @Test
    fun `Google Drive diagnostics do not expose identifiers metadata or throwable payloads`() {
        val source = File(
            "src/main/java/eu/kanade/tachiyomi/data/sync/service/GoogleDriveSyncService.kt",
        ).readText()
        val activitySource = File(
            "src/main/java/eu/kanade/tachiyomi/ui/setting/track/GoogleDriveLoginActivity.kt",
        ).readText()

        val forbiddenFragments = listOf(
            "Local device ID:",
            "Last sync device ID:",
            "Google Drive File ID:",
            "AppData folder file list: ${'$'}fileList",
            "with file ID: ${'$'}fileId",
            "with file ID: ${'$'}{uploadedFile.id}",
            "throwable = e",
            "Error syncing: ${'$'}{e.message}",
            "Failed to refresh access token ${'$'}{e.message}",
            "onFailure(e.localizedMessage",
        )
        forbiddenFragments.forEach { fragment ->
            assertFalse(source.contains(fragment), "Sensitive Google Drive log fragment remains: $fragment")
        }

        listOf(
            "Google Drive sync failed",
            "Google Drive sync file located",
            "Google Drive app-data sync file count=\${files.size}",
            "Google Drive sync download failed",
        ).forEach { marker ->
            assertTrue(source.contains(marker), "Expected generic Google Drive marker is missing: $marker")
        }

        assertTrue(
            source.contains("throw Exception(\"Failed to download Google Drive sync data\")"),
            "Unreadable existing Drive data must abort the transfer with a generic failure",
        )
        assertFalse(
            activitySource.contains("e.message"),
            "Provider errors must not be shown directly to the user",
        )
        assertTrue(
            activitySource.contains("SYMR.strings.google_drive_not_signed_in"),
            "Authorization failure must use the stable localized fallback",
        )
    }

    @Test
    fun `Google Drive restore and cleanup use the same private backup lookup`() {
        val source = File(
            "src/main/java/eu/kanade/tachiyomi/data/sync/service/GoogleDriveSyncService.kt",
        ).readText()

        assertTrue(source.contains("val fileList = getAppDataFileList(drive)"))
        assertTrue(source.contains("val appDataFileList = getAppDataFileList(drive)"))
        assertTrue(source.contains(".setSpaces(\"appDataFolder\")"))
        assertTrue(source.contains("name = '\$remoteFileName' and trashed = false"))
        assertTrue(source.contains(".setQ(\"name = '\$remoteFileName' and trashed = false\")"))
        assertTrue(source.contains("it.mimeType == \"application/x-gzip\" || it.mimeType == \"application/octet-stream\""))
        assertTrue(source.contains("needsDriveMerge(sameDevice, checkNotNull(local.backup), backup)"))
        assertTrue(source.contains("fileList.singleOrNull()"))
    }
}

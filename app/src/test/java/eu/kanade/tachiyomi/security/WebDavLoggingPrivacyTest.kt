package eu.kanade.tachiyomi.security

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class WebDavLoggingPrivacyTest {
    @Test
    fun `WebDAV diagnostics do not expose URLs ETags response bodies or throwables`() {
        val source = File(
            "src/main/java/eu/kanade/tachiyomi/data/sync/service/WebDavSyncService.kt",
        ).readText()

        val snapshotSource = File(
            "src/main/java/eu/kanade/tachiyomi/data/sync/service/HttpSyncSnapshot.kt",
        ).readText()

        val forbiddenFragments = listOf(
            "Failed to create folder: ${'$'}currentPath",
            "ETag(%s)",
            "xLogE(\"WebDAV sync error:\", e)",
            "xLogE(\"Invalid backup format:\", e)",
            "Failed to download: ${'$'}body",
            "Upload failed: ${'$'}bodyStr",
            "remote data unavailable; using local data",
        )
        forbiddenFragments.forEach { fragment ->
            assertFalse(source.contains(fragment) || snapshotSource.contains(fragment), "Sensitive WebDAV diagnostic fragment remains: $fragment")
        }

        listOf(
            "WebDAV sync failed",
            "WebDAV sync file changed before upload",
            "Failed to upload WebDAV sync data (HTTP ",
            "readHttpSyncSnapshot(",
        ).forEach { marker ->
            assertTrue(source.contains(marker), "Expected generic WebDAV marker is missing: $marker")
        }

        assertTrue(
            snapshotSource.contains("throw IOException(\"Could not read existing sync data (HTTP \$code)\")"),
            "Failed reads must propagate with only the HTTP status",
        )
        assertHttpSyncDiagnosticLiteralsAreGeneric(source)
        assertHttpSyncDiagnosticLiteralsAreGeneric(snapshotSource)
    }
}

internal fun assertHttpSyncDiagnosticLiteralsAreGeneric(source: String) {
    val diagnosticLiterals = Regex(
        """\b(?:xLog[DEIW]\(\s*|logcat(?:\([^)\r\n]*\))?\s*\{\s*|""" +
            """(?:IOException|WebDavException|SyncYomiException)\(\s*)("[^"\r\n]*")""",
    )
    val httpStatus = Regex("""\${'$'}(?:code\b|\{response\.code})""")
    diagnosticLiterals.findAll(source).forEach { match ->
        val literal = match.groupValues[1]
        assertFalse('$' in httpStatus.replace(literal, ""), "HTTP sync diagnostics may interpolate only the status code: $literal")
    }
}

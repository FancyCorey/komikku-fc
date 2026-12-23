package eu.kanade.tachiyomi.security

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class SourceStoreTrackingDownloadLoggingPrivacyTest {
    @Test
    fun `source store tracking and download diagnostics use generic markers`() {
        val sources = mapOf(
            "TrustExtensionRepositoryMigration.kt" to
                "src/main/java/mihon/core/migration/migrations/TrustExtensionRepositoryMigration.kt",
            "DelayedTrackingStore.kt" to
                "src/main/java/eu/kanade/domain/track/store/DelayedTrackingStore.kt",
            "BackupRestorer.kt" to "src/main/java/eu/kanade/tachiyomi/data/backup/restore/BackupRestorer.kt",
            "PreferenceRestorer.kt" to
                "src/main/java/eu/kanade/tachiyomi/data/backup/restore/restorers/PreferenceRestorer.kt",
            "ExtensionStoreService.kt" to "../data/src/main/java/mihon/data/extension/service/ExtensionStoreService.kt",
            "ExtensionStoreRepositoryImpl.kt" to
                "../data/src/main/java/mihon/data/extension/repository/ExtensionStoreRepositoryImpl.kt",
            "SourcePagingSource.kt" to "../data/src/main/java/tachiyomi/data/source/SourcePagingSource.kt",
            "RecommendationPagingSource.kt" to
                "src/main/java/exh/recs/sources/RecommendationPagingSource.kt",
            "Downloader.kt" to "src/main/java/eu/kanade/tachiyomi/data/download/Downloader.kt",
        )

        val contents = sources.mapValues { (_, path) -> File(path).readText() }
        assertFalse(contents.getValue("DelayedTrackingStore.kt").contains("logcat"))
        listOf(
            "baseUrl: ${'$'}source",
            "${'$'}trackId",
            "${'$'}lastChapterRead",
            "Failed to restore preference <${'$'}key>",
            "${'$'}updatedIndexUrl",
            "${'$'}{this::class.simpleName}: Failed to load paging source",
            "${'$'}{this::class.simpleName}: Failed to load paging source (extension linkage failure)",
            "logcat { name +",
            "${'$'}{store.indexUrl}",
        ).forEach { fragment ->
            contents.forEach { (file, source) ->
                assertFalse(source.contains(fragment), "Sensitive diagnostic fragment remains in $file: $fragment")
            }
        }

        val throwableLogging = Regex("""\blogcat\s*\(\s*(?:(?:priority\s*=\s*)?LogPriority\.\w+\s*,|throwable\s*=)|\.printStackTrace\s*\(""")
        contents.forEach { (file, source) ->
            assertFalse(throwableLogging.containsMatchIn(source), "Throwable logging remains in $file")
        }

        listOf(
            "Extension repository migration failed",
            "Preference restore failed",
            "Extension store fetch failed",
            "Extension store identity changed",
            "Extension listing failed",
            "Source paging load failed",
            "Source paging linkage failure",
            "Recommendation results loaded count=",
            "Recommendation results failed",
        ).forEach { marker ->
            assertTrue(contents.values.any { it.contains(marker) }, "Expected generic marker is missing: $marker")
        }

        val downloader = contents.getValue("Downloader.kt")
        listOf(
            "Unable to restore the download queue",
            "Download job failed",
            "Downloaded image split failed",
            "Unable to prioritize the download",
        ).forEach { marker ->
            assertTrue(downloader.contains(marker), "Expected downloader marker is missing: $marker")
        }
        val sanitizedChapterFailure = Regex(
            """val reason = DownloadFailureMessage\.of\(context, error\)\s+logcat\(LogPriority\.ERROR\)\s*\{\s*"Chapter download failed: \${'$'}reason"\s*\}""",
        )
        assertTrue(sanitizedChapterFailure.containsMatchIn(downloader), "Chapter logging must use the generic download reason")
    }
}

package eu.kanade.tachiyomi.security

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class MangaScreenLoggingPrivacyTest {
    @Test
    fun `manga detail diagnostics do not expose URLs IDs or throwable payloads`() {
        val source = File(
            "src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreenModel.kt",
        ).readText()

        listOf(
            "Found accepted manga %s",
            "logcat(LogPriority.ERROR, e)",
            "logcat(LogPriority.ERROR, error)",
            "logcat(LogPriority.ERROR, it)",
            "mangaId=${'$'}mangaId for service ${'$'}{track!!.id}",
        ).forEach { fragment ->
            assertFalse(source.contains(fragment), "Sensitive manga-detail fragment remains: $fragment")
        }
        // No priority may log a throwable: its message can carry a title, address or ID. Any second
        // positional argument is one (only a named `tag =` may follow the priority), and so is a
        // named `throwable =`. Raw strings, character literals and strings are blanked first so
        // text inside them can't match.
        val code = source
            .replace(Regex("\"\"\"[\\s\\S]*?\"\"\""), "\"\"")
            .replace(Regex("""'(?:\\.|[^'\\])'"""), "' '")
            .replace(Regex(""""(?:\\.|[^"\\\n])*""""), "\"\"")
        val throwableLogs = listOf(
            Regex("""logcat\(\s*(?:priority\s*=\s*)?LogPriority\.[A-Z]+\s*,(?!\s*tag\s*=)\s*[^\s)]"""),
            Regex("""logcat\([^{}]*?\bthrowable\s*="""),
        ).flatMap { regex -> regex.findAll(code).map { it.value } }
        assertTrue(throwableLogs.isEmpty(), "Manga-detail logs pass a throwable: $throwableLogs")

        listOf(
            "Accepted manga root found",
            "Accepted chapter-chain loading failed",
            "Manga remote refresh failed",
            "Manga folder opening failed",
            "Manga tracker observation failed",
            "Manga tracker state observation failed",
            "Related manga unavailable (",
            "Manga tracker refresh failed",
            "Manga chapter deletion failed",
            "Manga downloaded-data deletion failed",
            "Manga chapter-record deletion failed",
            "Manga tracker stream failed",
            "Local tracking group consolidation failed (",
            "Local tracking progress reconciliation failed (",
        ).forEach { marker ->
            assertTrue(source.contains(marker), "Expected manga-detail marker is missing: $marker")
        }
    }
}

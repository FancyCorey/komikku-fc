package eu.kanade.tachiyomi.ui.main

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class MainActivityNavigationIntentSourceTest {

    @Test
    fun `new navigation intent replaces the activity intent before delivery`() {
        val source = source("app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt")
        val block = source.substringAfter("override fun onNewIntent(intent: Intent)")
            .substringBefore("private val libraryPreferences")
        assertTrue(block.contains("setIntent(intent)"))
        assertTrue(block.contains("incomingIntents.trySend(intent)"))
    }

    private fun source(relativePath: String): String {
        val direct = Path.of(relativePath)
        val fromParent = Path.of("..").resolve(relativePath)
        val path = listOf(direct, fromParent)
            .map(Path::toAbsolutePath)
            .firstOrNull(Files::isRegularFile)
            ?: error("Unable to resolve source file: $relativePath")
        return String(Files.readAllBytes(path), Charsets.UTF_8)
    }
}

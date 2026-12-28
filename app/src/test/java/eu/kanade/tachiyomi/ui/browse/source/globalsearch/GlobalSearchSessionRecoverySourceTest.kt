package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class GlobalSearchSessionRecoverySourceTest {

    @Test
    fun `global search saves query and result scroll independently of the screen model`() {
        val screen = source("app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/globalsearch/GlobalSearchScreen.kt")
        assertTrue(screen.contains("rememberSaveable { mutableStateOf(searchQuery) }"))
        assertTrue(screen.contains("restoredSearchQuery = query.orEmpty()"))

        val presentation = source("app/src/main/java/eu/kanade/presentation/browse/GlobalSearchScreen.kt")
        assertTrue(presentation.contains("val listState = rememberLazyListState()"))
        assertTrue(presentation.contains("state = listState"))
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

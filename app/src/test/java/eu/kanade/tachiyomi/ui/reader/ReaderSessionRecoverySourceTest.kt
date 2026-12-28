package eu.kanade.tachiyomi.ui.reader

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class ReaderSessionRecoverySourceTest {

    @Test
    fun `reader recovery is saved only for non incognito loaded pages`() {
        val source = source("app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt")
        val pageSelection = source.substringAfter("val pageSaves = pageLoaded")
            .substringBefore("updateChapterProgress")

        assertTrue(pageSelection.contains("!route.incognitoMode"))
        assertTrue(pageSelection.contains("if (pageSaves) chapterPageIndex = page.index"))
        assertTrue(source.contains("if (!incognitoMode) chapterId = currentChapter.chapter.id!!"))
    }

    @Test
    fun `deliberate replacement clears the saved reader route`() {
        val activity = source("app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt")
        val replacement = activity.substringAfter("override fun onNewIntent(intent: Intent)")
            .substringBefore("val route = parseReaderRouteIntent")
        assertTrue(!replacement.substringBefore("viewModel.openFromIntent(").contains("clearSessionRecovery()"))
        assertTrue(activity.contains("if (!isChangingConfigurations) viewModel.clearSessionRecovery()"))

        val viewModel = source("app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt")
        assertTrue(viewModel.contains("savedState.remove<Long>(\"chapter_id\")"))
        assertTrue(viewModel.contains("savedState.remove<Int>(\"page_index\")"))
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

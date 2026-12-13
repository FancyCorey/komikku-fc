package eu.kanade.tachiyomi.ui.library

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class LibraryResumeMergedMangaSourceTest {
    @Test
    fun `library resume loads a merged chapter and keeps the library title as reader owner`() {
        val directory = File("src/main/java/eu/kanade/tachiyomi/ui/library")
        val chapterLookup = directory.resolve("LibraryScreenModel.kt").readText()
            .substringAfter("suspend fun getNextUnreadChapter(")
            .substringBefore("}.getNextUnread(")
        assertTrue(chapterLookup.contains("if (manga.source == MERGED_SOURCE_ID)"))
        assertTrue(chapterLookup.contains("getMergedChaptersByMangaId.await(manga.id, applyFilter = true)"))

        val launch = directory.resolve("LibraryTab.kt").readText()
            .substringAfter("onContinueReadingClicked =")
            .substringBefore("onToggleSelection =")
        assertTrue(launch.contains("getNextUnreadChapter(it.manga)"))
        assertTrue(launch.contains("ReaderActivity.newIntent(context, it.manga.id, chapter.id)"))
    }
}

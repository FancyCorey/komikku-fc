package eu.kanade.tachiyomi.ui.reader

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK: after process death the saved chapter may belong to an edition opened inside the reader.
class ReaderRouteRestoreSourceTest {

    private val viewModel = File("src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt").readText()

    @Test
    fun `every committed route saves its own manga`() {
        val commit = viewModel.substringAfter("commitReaderRoute(candidate, generation)").substringBefore("},")
        assertTrue(commit.contains("savedState[KEY_ROUTE_MANGA_ID] = candidate.manga.id"))
    }

    @Test
    fun `restore reopens the saved edition exactly and falls back to the intent`() {
        val init = viewModel.substringAfter("    suspend fun init(").substringBefore("    suspend fun openFromIntent(")
        assertTrue(init.contains("val recoveryId = savedState.get<Long>(KEY_ROUTE_MANGA_ID) ?: mangaId"))
        assertTrue(init.contains("val recoveryAllowed = !preview && chapterId >= 0 &&"))
        assertTrue(init.contains("!getIncognitoState.await(getManga.await(recoveryId)?.source)"))
        assertTrue(init.contains("val restoredMangaId = savedState.get<Long>(KEY_ROUTE_MANGA_ID)"))
        assertTrue(init.contains("?.takeIf { chapterId >= 0 && recoveryAllowed && it != mangaId }"))
        assertTrue(init.contains("restoredMangaId ?: mangaId"))
        assertTrue(init.contains("requireExactChapter = restoredMangaId != null"))
        assertTrue(init.contains("ocrTarget = ocrTarget?.takeIf { restoredMangaId == null && it.chapterId == requestedChapterId }"))
        assertTrue(init.contains("(restoredMangaId != null || requestedChapterId != initialChapterId)"))
        val fallback = init.substringAfter("replacement = replaceReaderRoute(").substringAfter("replacement = replaceReaderRoute(")
        assertTrue(fallback.trimStart().startsWith("mangaId,"))
        assertTrue(fallback.contains("initialChapterId,"))
        assertTrue(fallback.contains("preview = preview,"))
        assertTrue(fallback.contains("ocrTarget = ocrTarget,"))
        assertTrue(fallback.contains("requireExactChapter = comparisonOriginId != null,"))
        assertTrue(fallback.contains("comparisonOriginId = comparisonOriginId,"))
    }
}

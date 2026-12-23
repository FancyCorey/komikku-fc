package eu.kanade.tachiyomi.ui.manga

import android.content.Context
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.Source
import exh.util.FakePreferenceStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentSetOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class MangaChapterListPerformanceTest {
    @Test
    fun `direct state copies with dialog and manga title changes reuse the sorted list and gaps`() = withPreferences {
        val state = state()
        val updated = state.copy(
            manga = state.manga.copy(ogTitle = "Updated title"),
            dialog = MangaScreenModel.Dialog.TrackSheet,
        ).reuseChapterListFrom(state)

        assertEquals(listOf(3L, 1L), state.processedChapters.map { it.id })
        assertEquals(1, state.chapterListItems.filterIsInstance<ChapterList.MissingCount>().size)
        assertSame(state.processedChapters, updated.processedChapters)
        assertSame(state.chapterListItems, updated.chapterListItems)
        assertSame(state.chapterPresentation, updated.chapterPresentation)
    }

    @Test
    fun `filter sort selection and download changes use the current chapter snapshot`() = withPreferences {
        val state = state()
        assertEquals(listOf(3L, 1L), state.processedChapters.map { it.id })

        val ascending = state.copy(
            manga = state.manga.copy(chapterFlags = Manga.CHAPTER_SORTING_NUMBER or Manga.CHAPTER_SORT_ASC),
            hideMissingChapters = true,
        ).reuseChapterListFrom(state)
        assertEquals(listOf(1L, 3L), ascending.processedChapters.map { it.id })
        assertEquals(ascending.processedChapters, ascending.chapterListItems)

        val downloaded = state.copy(
            manga = state.manga.copy(chapterFlags = Manga.CHAPTER_SORTING_NUMBER or Manga.CHAPTER_SHOW_DOWNLOADED),
        ).reuseChapterListFrom(state)
        assertEquals(listOf(1L), downloaded.processedChapters.map { it.id })

        val newItems = state.chapters.map { item ->
            if (item.id == 3L) item.copy(selected = true, downloadState = Download.State.DOWNLOADED, downloadProgress = 100) else item
        }
        val selected = downloaded.copy(chapters = newItems).reuseChapterListFrom(downloaded)
        assertEquals(listOf(3L, 1L), selected.processedChapters.map { it.id })
        assertFalse(downloaded.isAnySelected)
        assertTrue(selected.isAnySelected)
        assertEquals(listOf(3L), selected.processedChapters.filter { it.selected }.map { it.id })
        assertEquals(100, selected.processedChapters.first().downloadProgress)

        val readItems = selected.chapters.map { item ->
            if (item.id == 1L) item.copy(chapter = item.chapter.copy(read = true)) else item
        }
        val afterRead = selected.copy(chapters = readItems).reuseChapterListFrom(selected)
        assertEquals(1L, afterRead.chapterPresentation.lastReadChapterTarget?.chapterId)
    }

    @Test
    fun `publishing rebuilt rows keeps selection changes made during the rebuild`() = withPreferences {
        val initial = state()
        val beforeRebuild = initial.copy(chapters = initial.chapters.map { it.copy(selected = it.id == 1L) })
        val rebuilt = beforeRebuild.chapters.map { row -> row.copy(downloadProgress = 75) } +
            chapter(4, Download.State.DOWNLOADED).copy(selected = true)

        val current = beforeRebuild.copy(chapters = beforeRebuild.chapters.map { it.copy(selected = it.id == 3L) })
        val published = current.reconcileChapterSelection(rebuilt)

        assertEquals(listOf(3L, 4L), published.filter { it.selected }.map { it.id })
        assertEquals(listOf(75, 75, 0), published.map { it.downloadProgress })
    }

    @Test
    fun `global downloaded only preference invalidates the reused presentation`() = withPreferences { preferences ->
        val state = state()
        assertEquals(listOf(3L, 1L), state.processedChapters.map { it.id })
        val updated = state.copy(dialog = MangaScreenModel.Dialog.TrackSheet).reuseChapterListFrom(state)
        preferences.downloadedOnly.set(true)

        assertEquals(listOf(1L), updated.processedChapters.map { it.id })
    }

    @Test
    fun `queue index keeps the first entry per chapter across merged manga and refreshes with the queue`() {
        val first = Download(mockk(), Manga.create().copy(id = 10), Chapter.create().copy(id = 1, mangaId = 10))
        val second = Download(mockk(), Manga.create().copy(id = 20), Chapter.create().copy(id = 2, mangaId = 20))
        val duplicate = first.copy()
        val oldQueue = indexMangaChapterDownloads(listOf(first, second, duplicate))

        assertSame(first, oldQueue[1L])
        assertSame(second, oldQueue[2L])
        assertEquals(setOf(1L), indexMangaChapterDownloads(listOf(duplicate)).keys)
    }

    @Test
    fun `long merged lists resolve each visible label once and respect later preference changes`() {
        val first = mockk<Source> { every { id } returns 1L }
        val duplicate = mockk<Source> { every { id } returns 1L }
        val unused = mockk<Source> { every { id } returns 2L }
        val sources = listOf(first, duplicate, unused)
        var reads = 0
        val labels = indexChapterSourceNames(sources) {
            assertSame(first, it)
            reads++
            "Original"
        }
        repeat(1_000) { assertEquals("Original", labels[1L]?.value) }
        assertEquals(1, reads)
        assertEquals(null, labels[3L])
        assertEquals("Source A", indexChapterSourceNames(sources) { "Source A" }[1L]?.value)
    }

    private fun state(): MangaScreenModel.State.Success = MangaScreenModel.State.Success(
        manga = Manga.create().copy(source = 7L, chapterFlags = Manga.CHAPTER_SORTING_NUMBER),
        source = mockk(),
        isFromSource = false,
        chapters = listOf(
            chapter(1, Download.State.DOWNLOADED),
            chapter(3, Download.State.NOT_DOWNLOADED),
        ),
        availableScanlators = persistentSetOf(),
        excludedScanlators = persistentSetOf(),
        meta = null,
        mergedData = null,
        showRecommendationsInOverflow = false,
        showMergeInOverflow = false,
        showMergeWithAnother = false,
        pagePreviewsState = PagePreviewState.Unused,
        alwaysShowReadingProgress = false,
        previewsRowCount = 0,
        seedColor = null,
    )

    private fun chapter(id: Long, downloadState: Download.State) = ChapterList.Item(
        chapter = Chapter.create().copy(id = id, chapterNumber = id.toDouble()),
        downloadState = downloadState,
        downloadProgress = 0,
        sourceName = null,
        showScanlator = true,
    )

    private fun withPreferences(block: (BasePreferences) -> Unit) {
        val previous = Injekt
        val preferences = BasePreferences(mockk<Context>(relaxed = true), FakePreferenceStore())
        Injekt = InjektScope(DefaultRegistrar()).apply { addSingleton(preferences) }
        try {
            block(preferences)
        } finally {
            Injekt = previous
        }
    }
}

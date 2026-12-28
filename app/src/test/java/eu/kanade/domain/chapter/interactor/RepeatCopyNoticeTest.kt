package eu.kanade.domain.chapter.interactor

import exh.util.FakePreferenceStore
import mihon.domain.source.models.RemoteMangaUpdate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import kotlin.concurrent.thread

class RepeatCopyNoticeTest {
    private fun row(id: Long, number: Double, team: String) = Chapter.create().copy(
        id = id,
        chapterNumber = number,
        scanlator = team,
    )

    @Test
    fun laterTranslationSkipsTheAlertButStillDownloads() {
        val old = sequenceOf(row(1, 7.0, "Blue"), row(2, -1.0, "Green"))
        val arrivals = listOf(row(3, 7.0, "Red"), row(4, 7.5, "Red"), row(5, -1.0, "Red"))
        val update = RemoteMangaUpdate(Manga.create(), arrivals, repeatCopyIds(old, arrivals))
        assertEquals(listOf(4L, 5L), update.chaptersToNotify.map { it.id })
        assertEquals(arrivals, update.newChapters)
        assertEquals(arrivals, RemoteMangaUpdate(Manga.create(), arrivals).chaptersToNotify)
    }

    @Test
    fun concurrentUpdatesShareTheBadge() {
        val preferences = LibraryPreferences(FakePreferenceStore())
        val workers = List(5) { thread { repeat(100) { preferences.addUnseenUpdates(1) } } }
        workers.forEach { it.join() }
        assertEquals(500, preferences.newUpdatesCount.get())
        preferences.clearUnseenUpdates()
        assertEquals(0, preferences.newUpdatesCount.get())
    }

    @Test
    fun partsFromTheSameGroupStillCount() {
        val prior = sequenceOf(row(1, 8.5, "Blue "), row(2, 8.5, "Red"))
        val arrivals = listOf(row(3, 8.5, "Blue"), row(4, 9.0, "Blue"))
        assertEquals(emptySet<Long>(), repeatCopyIds(prior, arrivals))
    }
}

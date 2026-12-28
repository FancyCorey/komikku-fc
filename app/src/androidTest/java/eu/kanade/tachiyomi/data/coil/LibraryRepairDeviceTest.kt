package eu.kanade.tachiyomi.data.coil

import eu.kanade.domain.chapter.interactor.repeatCopyIds
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import kotlinx.coroutines.runBlocking
import mihon.domain.source.models.RemoteMangaUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK: exercise the source runtime on Android with no real network or database writes.
class LibraryRepairDeviceTest {
    @Test
    fun expiredCoverRecoversOnceAndASecondFailureDoesNotCrash() = runBlocking {
        val old = "https://example.invalid/expired"
        val fresh = "https://example.invalid/current"
        val item = Manga.create().copy(id = 9000000042L, source = 919191L, ogThumbnailUrl = old, url = "/sample")
        var saved: MangaUpdate? = null
        var calls = 0
        val repository = object : MangaRepository by Injekt.get<MangaRepository>() {
            override suspend fun getMangaById(id: Long) = item

            override suspend fun update(update: MangaUpdate): Boolean {
                saved = update
                return true
            }
        }
        val source = object : Source by StubSource(item.source, "en", "Sample") {
            override suspend fun getMangaUpdate(
                manga: SManga,
                chapters: List<SChapter>,
                fetchDetails: Boolean,
                fetchChapters: Boolean,
            ): SMangaUpdate {
                check(fetchDetails && !fetchChapters)
                if (++calls > 1) throw NoClassDefFoundError("Sample extension")
                manga.thumbnail_url = fresh
                return SMangaUpdate(manga, emptyList())
            }
        }
        val cover = MangaCover(item.id, item.source, false, old, 1L)
        suspend fun attempt(now: Long) = MangaCoverUrlRepair.repair(cover, old, source, repository, true, true, now)
        assertEquals(fresh, attempt(1000L))
        assertEquals(fresh, saved?.thumbnailUrl)
        saved = null
        assertNull(attempt(1001L))
        assertEquals(1, calls)
        assertNull(attempt(1001L + MangaCoverUrlRepair.COOLDOWN_MS))
        assertEquals(2, calls)
        assertNull(saved)
    }

    @Test
    fun laterTranslationStillDownloadsWithoutAnotherAlert() {
        fun row(id: Long, number: Double, team: String) = Chapter.create().copy(
            id = id,
            chapterNumber = number,
            scanlator = team,
        )

        val old = sequenceOf(row(1, 42.0, "Blue"))
        val arrivals = listOf(row(2, 42.0, "Red"), row(3, 42.5, "Red"))
        val update = RemoteMangaUpdate(Manga.create(), arrivals, repeatCopyIds(old, arrivals))
        assertEquals(listOf(3L), update.chaptersToNotify.map { it.id })
        assertEquals(arrivals, update.newChapters)
    }
}

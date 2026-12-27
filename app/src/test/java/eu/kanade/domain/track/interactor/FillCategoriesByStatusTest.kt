package eu.kanade.domain.track.interactor

import eu.kanade.tachiyomi.data.track.TrackStatus
import exh.recs.TestInjektSupport
import exh.util.FakePreferenceStore
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryReadingStatus
import tachiyomi.domain.category.model.categoriesForStatus
import tachiyomi.domain.category.model.chooseReadingStatus
import tachiyomi.domain.category.model.chosenReadingStatus
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository

class FillCategoriesByStatusTest {
    private val tracks = MutableStateFlow<List<Track>>(emptyList())
    private val membership = mutableMapOf<Long, List<Long>>()
    private val library = LibraryPreferences(FakePreferenceStore())
    private lateinit var fill: FillCategoriesByStatus

    @BeforeEach
    fun setUp() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        val repository = mockk<TrackRepository> {
            every { getTracksAsFlow() } returns tracks
            coEvery { getTracks() } answers { tracks.value }
        }
        val favorites = mockk<GetFavorites> {
            coEvery { await() } returns listOf(1L, 2L, 3L).map { Manga.create().copy(id = it, favorite = true) }
        }
        val getCategories = mockk<GetCategories> {
            coEvery { await(any<Long>()) } answers {
                membership[firstArg()].orEmpty().map { Category(id = it, name = "$it", order = it, flags = 0, hidden = false) }
            }
        }
        val setCategories = mockk<SetMangaCategories> {
            coEvery { await(any(), any()) } answers {
                membership[firstArg()] = secondArg<List<Long>>().sorted()
                true
            }
        }
        fill = FillCategoriesByStatus(repository, favorites, getCategories, setCategories, library) { _, status ->
            TrackStatus.entries.find { it.int.toLong() == status }
        }
    }

    private fun track(mangaId: Long, status: TrackStatus, trackerId: Long = 1) = Track(
        id = mangaId * 10 + trackerId, mangaId = mangaId, trackerId = trackerId, remoteId = mangaId, libraryId = null,
        title = "", lastChapterRead = 0.0, totalChapters = 0, status = status.int.toLong(), score = 0.0, remoteUrl = "",
        startDate = 0, finishDate = 0, private = false,
    )

    private fun TestScope.save(vararg saved: Track) {
        tracks.value = saved.toList()
        advanceTimeBy(2_000)
        runCurrent()
    }

    @Test
    fun `a manga moves when its status changes, and only between categories that chose a status`() = runTest {
        library.chooseReadingStatus(READING, CategoryReadingStatus.READING)
        library.chooseReadingStatus(DONE, CategoryReadingStatus.COMPLETED)
        membership[1] = listOf(READING, OWN)
        membership[2] = listOf(OWN)
        tracks.value = listOf(track(1, TrackStatus.READING), track(2, TrackStatus.COMPLETED))
        backgroundScope.launch { fill.follow() }
        save(*tracks.value.toTypedArray())
        // What was already there isn't touched by starting the app
        membership[2] shouldBe listOf(OWN)

        save(track(1, TrackStatus.COMPLETED), track(2, TrackStatus.COMPLETED))
        membership[1] shouldBe listOf(OWN, DONE).sorted()
        membership[2] shouldBe listOf(OWN)

        // Moved by hand: it stays until the status changes again
        membership[1] = listOf(OWN)
        save(track(1, TrackStatus.COMPLETED).copy(score = 9.0), track(2, TrackStatus.COMPLETED))
        membership[1] shouldBe listOf(OWN)

        // Not in the library
        save(track(1, TrackStatus.COMPLETED), track(2, TrackStatus.COMPLETED), track(8, TrackStatus.READING))
        membership[8] shouldBe null
    }

    @Test
    fun `nothing moves while no category uses it`() = runTest {
        membership[1] = listOf(OWN)
        backgroundScope.launch { fill.follow() }
        save(track(1, TrackStatus.READING))
        save(track(1, TrackStatus.COMPLETED))
        membership[1] shouldBe listOf(OWN)
    }

    @Test
    fun `setting it up adds what is missing and can be undone`() = runTest {
        membership[1] = listOf(OWN)
        membership[2] = listOf(DONE)
        tracks.value = listOf(
            track(1, TrackStatus.COMPLETED),
            track(2, TrackStatus.COMPLETED),
            track(8, TrackStatus.COMPLETED),
            // The first tracker decides
            track(3, TrackStatus.READING, trackerId = 1),
            track(3, TrackStatus.COMPLETED, trackerId = 2),
        )
        val missing = fill.missingFrom(DONE, CategoryReadingStatus.COMPLETED)
        missing shouldBe listOf(1L)
        fill.add(DONE, missing) shouldBe listOf(1L)
        membership[1] shouldBe listOf(OWN, DONE).sorted()
        fill.remove(DONE, missing)
        membership[1] shouldBe listOf(OWN)
    }

    @Test
    fun `a category has one status, and backups know these settings hold category IDs`() {
        library.chooseReadingStatus(DONE, CategoryReadingStatus.READING)
        library.chooseReadingStatus(DONE, CategoryReadingStatus.COMPLETED)
        library.chosenReadingStatus(DONE) shouldBe CategoryReadingStatus.COMPLETED
        library.categoriesByReadingStatus.getValue(CategoryReadingStatus.READING).get() shouldBe emptySet()
        library.categoriesByReadingStatus.values.all { it.key() in LibraryPreferences.categoryPreferenceKeys } shouldBe true
        library.chooseReadingStatus(DONE, null)
        library.chosenReadingStatus(DONE) shouldBe null
        categoriesForStatus(setOf(OWN), emptyMap(), CategoryReadingStatus.READING) shouldBe setOf(OWN)
    }

    private companion object {
        const val READING = 11L
        const val DONE = 12L
        const val OWN = 20L
    }
}

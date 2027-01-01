package exh.recs.trackerlists

import exh.util.FakePreferenceStore
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class TrackerListsScreenModelTest {
    private val preferences = TrackerListsPreferences(FakePreferenceStore())
    private val asked = CopyOnWriteArrayList<Pair<TrackerListService, TrackerListSort>>()
    private val getList = mockk<GetTrackerList> {
        coEvery { await(any(), any()) } answers {
            asked += firstArg<TrackerListService>() to secondArg()
            if (firstArg<TrackerListService>() == TrackerListService.KITSU) throw IOException("fixture")
            listOf(TrackerListEntry(1, firstArg<TrackerListService>().title, null, null))
        }
    }

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private suspend fun TrackerListsScreenModel.until(check: (TrackerListsScreenModel.State) -> Boolean) =
        withTimeout(5_000) { state.first(check) }

    @Test
    fun `without a choice only AniList shows, at the end`() {
        val state = TrackerListsScreenModel(preferences, getList).state.value
        state.place shouldBe TrackerListsPlace.BOTTOM
        state.shown shouldBe listOf(TrackerListService.ANILIST)
        state.service shouldBe TrackerListService.ANILIST
        state.sort shouldBe TrackerListSort.TRENDING
        asked.size shouldBe 0
    }

    @Test
    fun `only the chosen tracker is loaded, and one that fails leaves the others alone`(): Unit = runBlocking {
        val model = TrackerListsScreenModel(preferences, getList)
        model.load()
        model.until { it.entries != null }
        model.setEnabled(TrackerListService.KITSU, true)
        model.until { it.shown.size == 2 }
        asked shouldBe listOf(TrackerListService.ANILIST to TrackerListSort.TRENDING)
        model.choose(TrackerListService.KITSU)
        model.until { it.failed }.entries shouldBe null
        model.choose(TrackerListService.ANILIST)
        model.until { it.entries != null }.failed shouldBe false
    }

    @Test
    fun `a sort the tracker lacks falls back to one it has`(): Unit = runBlocking {
        val model = TrackerListsScreenModel(preferences, getList)
        model.load()
        model.setEnabled(TrackerListService.SHIKIMORI, true)
        model.choose(TrackerListService.SHIKIMORI)
        model.until { it.entries?.single()?.title == "Shikimori" }.sort shouldBe TrackerListSort.POPULAR
        model.choose(TrackerListService.ANILIST)
        model.state.value.sort shouldBe TrackerListSort.TRENDING
    }

    @Test
    fun `turning off the tracker on screen shows the next one`(): Unit = runBlocking {
        val model = TrackerListsScreenModel(preferences, getList)
        model.load()
        model.setEnabled(TrackerListService.MANGABAKA, true)
        model.setEnabled(TrackerListService.ANILIST, false)
        model.until { it.entries?.single()?.title == "MangaBaka" }
        model.setEnabled(TrackerListService.MANGABAKA, false)
        model.until { it.service == null }.visible shouldBe false
    }

    @Test
    fun `undo puts hidden lists back where they were`() {
        val model = TrackerListsScreenModel(preferences, getList)
        model.place(TrackerListsPlace.TOP)
        model.place(TrackerListsPlace.HIDDEN)
        model.state.value.visible shouldBe false
        model.undoHide()
        model.state.value.place shouldBe TrackerListsPlace.TOP
    }

    @Test
    fun `lists put between two sources stay there, also after hiding`() {
        val model = TrackerListsScreenModel(preferences, getList)
        model.place(TrackerListsSpot(TrackerListsPlace.BETWEEN, 3))
        model.place(TrackerListsPlace.HIDDEN)
        model.undoHide()
        TrackerListsScreenModel(preferences, getList).state.value.spot shouldBe TrackerListsSpot(TrackerListsPlace.BETWEEN, 3)
    }

    @Test
    fun `a spot counts only the sources on the page`() {
        val sources = listOf(1L, 2L, 3L, 4L, 5L)
        val displayed = setOf(1L, 3L, 5L)
        fun at(index: Int, shown: Set<Long> = displayed) = TrackerListsSpot.at(index, sources, shown)
        at(0) shouldBe TrackerListsSpot(TrackerListsPlace.TOP)
        at(1) shouldBe TrackerListsSpot(TrackerListsPlace.BETWEEN, 1)
        at(2) shouldBe at(1)
        at(3) shouldBe TrackerListsSpot(TrackerListsPlace.BETWEEN, 2)
        at(5) shouldBe TrackerListsSpot(TrackerListsPlace.BOTTOM)
        at(2, emptySet()) shouldBe TrackerListsSpot(TrackerListsPlace.BETWEEN, 2)
        (0..5).forEach { at(at(it).indexAmong(sources, displayed)) shouldBe at(it) }
        TrackerListsSpot(TrackerListsPlace.BETWEEN, 9).indexAmong(sources, displayed) shouldBe 5
    }

    @Test
    fun `the order is kept, and unknown or missing trackers do no harm`() {
        val model = TrackerListsScreenModel(preferences, getList)
        model.move(1, 0)
        model.move(0, -1)
        TrackerListsScreenModel(preferences, getList).state.value.all.take(2) shouldBe listOf(TrackerListService.KITSU, TrackerListService.ANILIST)
        TrackerListsPreferences.ordered("SHIKIMORI,GONE,SHIKIMORI").let {
            it.first() shouldBe TrackerListService.SHIKIMORI
            it.toSet() shouldBe TrackerListService.entries.toSet()
            it.size shouldBe TrackerListService.entries.size
        }
    }
}

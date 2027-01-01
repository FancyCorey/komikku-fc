package exh.recs

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.Source
import exh.recs.settings.RecommendationsSettingsScreenModel
import exh.recs.trackerlists.TrackerListService
import exh.recs.trackerlists.TrackerListsPlace
import exh.recs.trackerlists.TrackerListsPreferences
import exh.recs.trackerlists.TrackerListsScreenModel
import exh.recs.trackerlists.TrackerListsSpot
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.source.model.StubSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

/** The tracker lists are dragged among the sources without changing the order of the sources. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], application = Application::class, qualifiers = "w384dp-h800dp-xhdpi")
class ForYouArrangeSourcesComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var previousBindings: InjektScope
    private lateinit var trackerLists: TrackerListsScreenModel
    private val settingsState = MutableStateFlow(
        RecommendationsSettingsScreenModel.State(
            orderedSources = (1..4).map { StubSource(it.toLong(), "en", "Source $it") as Source }.toPersistentList(),
            sourceSelectionReady = true,
        ),
    )
    private val moved = mutableListOf<Long?>()
    private val settings = mockk<RecommendationsSettingsScreenModel>(relaxed = true) {
        every { state } returns settingsState
        coEvery { readForYouArrangement() } returns ForYouArrangementSnapshot(listOf(1, 2, 3, 4), emptySet())
        every { setSourceOrder(any(), any()) } answers {
            moved += secondArg<Long?>()
            val byId = settingsState.value.orderedSources.associateBy { it.id }
            settingsState.value = settingsState.value.copy(orderedSources = firstArg<List<Long>>().map { byId.getValue(it) }.toPersistentList())
        }
    }

    @Before
    fun setUp() {
        previousBindings = Injekt
        Injekt = InjektScope(DefaultRegistrar())
        val preferences = FakePreferenceStore()
        Injekt.addSingleton<PreferenceStore>(preferences)
        Injekt.addSingleton(SourcePreferences(preferences))
        Injekt.addSingleton(
            mockk<TrackerManager> {
                every { aniList } returns mockk(relaxed = true) { every { getLogo() } returns eu.kanade.tachiyomi.R.drawable.brand_anilist }
                every { kitsu } returns mockk(relaxed = true) { every { getLogo() } returns eu.kanade.tachiyomi.R.drawable.brand_kitsu }
                every { mangaUpdates } returns mockk(relaxed = true) { every { getLogo() } returns eu.kanade.tachiyomi.R.drawable.brand_mangaupdates }
                every { mangaBaka } returns mockk(relaxed = true) { every { getLogo() } returns eu.kanade.tachiyomi.R.drawable.brand_mangabaka }
                every { shikimori } returns mockk(relaxed = true) { every { getLogo() } returns eu.kanade.tachiyomi.R.drawable.brand_shikimori }
            },
        )
        trackerLists = TrackerListsScreenModel(TrackerListsPreferences(preferences), mockk())
    }

    @After
    fun tearDown() {
        Injekt = previousBindings
    }

    private var onTrackerTab by mutableStateOf(false)

    private fun show() {
        compose.setContent {
            MaterialTheme {
                Surface {
                    ForYouArrangeSources(
                        screenModel = settings,
                        trackerLists = trackerLists,
                        showTrackerLists = onTrackerTab,
                        onShowTrackerLists = { onTrackerTab = it },
                        displayedSourceIds = listOf(1, 2, 3, 4),
                        onDone = {},
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun order() = (listOf(TITLE) + (1..4).map { "Source $it" })
        .sortedBy { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }

    private fun move(title: String, label: String) {
        val action = compose.onNodeWithContentDescription("Reorder $title", substring = true).fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.CustomActions).orEmpty().first { it.label == label }
        compose.runOnIdle { action.action() }
        compose.waitForIdle()
    }

    @Test
    fun theListsCanBeDraggedBetweenTwoSources() {
        show()
        assertEquals(listOf("Source 1", "Source 2", "Source 3", "Source 4", TITLE), order())
        val rowHeight = with(compose.onNodeWithText("Source 2").fetchSemanticsNode().boundsInRoot.top) {
            this - compose.onNodeWithText("Source 1").fetchSemanticsNode().boundsInRoot.top
        }
        compose.onNodeWithContentDescription("Reorder $TITLE", substring = true).performTouchInput {
            down(center)
            repeat(25) {
                moveBy(Offset(0f, -rowHeight * 2 / 25))
                advanceEventTime(40)
            }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("Source 1", "Source 2", TITLE, "Source 3", "Source 4"), order())
        assertEquals(TrackerListsSpot(TrackerListsPlace.BETWEEN, 2), trackerLists.state.value.spot)
        assertEquals(emptyList<Long?>(), moved)
    }

    @Test
    fun movingASourcePastTheListsKeepsTheSourceOrder() {
        trackerLists.place(TrackerListsSpot(TrackerListsPlace.BETWEEN, 2))
        show()
        move("Source 3", "Move up")
        assertEquals(listOf("Source 1", "Source 2", "Source 3", TITLE, "Source 4"), order())
        assertEquals(emptyList<Long?>(), moved)
        move("Source 3", "Move up")
        assertEquals(listOf("Source 1", "Source 3", "Source 2", TITLE, "Source 4"), order())
        assertEquals(listOf<Long?>(3L), moved)
        move(TITLE, "Move up")
        assertEquals(listOf("Source 1", "Source 3", TITLE, "Source 2", "Source 4"), order())
    }

    @Test
    fun middleIsAChoiceAndHiddenListsHaveNoRow() {
        show()
        compose.onNodeWithText("Tracker lists").performClick()
        compose.onNodeWithText("Middle").performClick()
        compose.onNodeWithText("Sources").performClick()
        assertEquals(listOf("Source 1", "Source 2", TITLE, "Source 3", "Source 4"), order())
        compose.runOnIdle { trackerLists.setEnabled(TrackerListService.ANILIST, false) }
        compose.onNodeWithText(TITLE).assertDoesNotExist()
    }

    private companion object {
        const val TITLE = "Popular on trackers"
    }
}

package exh.recs.links

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.manga.track.BatchExternalTrackingScreen
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS")
class BatchTrackerTagNavigationComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var previousInjekt: InjektScope
    private val manga = Manga.create().copy(id = 7L, source = 10L, ogTitle = "Edition")
    private val trackers = listOf(tracker(1L, "MyAnimeList"), tracker(2L, "AniList"))

    @Before
    fun setUp() {
        previousInjekt = Injekt
        val saved = mockk<Track> {
            every { id } returns 11L
            every { remoteId } returns 101L
            every { trackerId } returns 1L
            every { title } returns "Saved edition"
        }
        val trackRepository = mockk<TrackRepository> {
            every { getTracksByMangaIdAsFlow(manga.id) } returns flowOf(listOf(saved))
        }
        Injekt = InjektScope(DefaultRegistrar()).apply {
            addSingleton(trackRepository)
            addSingleton(GetTracks(trackRepository))
            addSingleton(mockk<GetManga> { coEvery { await(manga.id) } returns null })
            addSingleton(mockk<ConfirmedMangaGroupTargets>())
            addSingleton(SourcePreferences(FakePreferenceStore()))
            addSingleton(mockk<SourceManager> { every { getOrStub(manga.source) } returns mockk() })
            addSingleton(
                mockk<TrackerManager> {
                    every { loggedInTrackers() } returns this@BatchTrackerTagNavigationComposeTest.trackers
                    every { loggedInTrackersFlow() } returns flowOf(this@BatchTrackerTagNavigationComposeTest.trackers)
                },
            )
        }
    }

    @After
    fun tearDown() {
        Injekt = previousInjekt
    }

    @Test
    fun linkedTrackerTagOpensOnlyItsSavedLink() {
        showBatchRow()
        compose.onNodeWithContentDescription("Edition. MyAnimeList: linked").performClick()

        compose.onNodeWithText("MyAnimeList").assertIsDisplayed()
        compose.onNodeWithText("Saved edition").assertIsDisplayed()
        compose.onNodeWithText("Sync").assertIsDisplayed()
        compose.onNodeWithText("AniList").assertDoesNotExist()
        compose.onNodeWithText("Find a match").assertDoesNotExist()
    }

    @Test
    fun failedTrackerTagOpensOnlyItsManualMatchAction() {
        showBatchRow()
        compose.onNodeWithContentDescription("Edition. AniList: link failed").performTouchInput { click() }

        compose.onNodeWithText("AniList").assertIsDisplayed()
        compose.onNodeWithText("Find a match").assertIsDisplayed()
        compose.onNodeWithText("MyAnimeList").assertDoesNotExist()
        compose.onNodeWithText("Sync").assertDoesNotExist()
    }

    private fun showBatchRow() {
        val run = TrackerAutoLinker.Run(
            total = 2,
            done = 2,
            finished = true,
            failed = 1,
            failures = setOf(TrackerAutoLinker.Key(manga.id, 2L)),
        )
        val row = object : Screen() {
            @Composable
            override fun Content() {
                val navigator = LocalNavigator.currentOrThrow
                BatchRow(
                    row = TrackLocallyRow(manga, "Source", matching = false),
                    running = false,
                    sourceLabel = "Source",
                    onChooseGroup = {},
                    onInclude = {},
                    onFindOtherVersions = {},
                    onSkip = {},
                    onExternalTracking = { trackerId ->
                        navigator.push(BatchExternalTrackingScreen(manga.id, manga.title, manga.source, trackerId))
                    },
                    trackers = trackers,
                    linkedTrackers = setOf(1L),
                    hideCovers = true,
                    linkRun = run,
                )
            }
        }
        compose.setContent {
            MaterialTheme {
                Navigator(row) { navigator ->
                    key(navigator.lastItem.key) { navigator.lastItem.Content() }
                }
            }
        }
    }

    private fun tracker(serviceId: Long, label: String): BaseTracker = mockk {
        every { id } returns serviceId
        every { name } returns label
    }
}

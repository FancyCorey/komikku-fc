package exh.recs

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.source.Source
import exh.recs.links.GroupingFixtureCoverShadow
import exh.recs.trackerlists.TrackerListsPlace
import exh.recs.trackerlists.TrackerListsSpot
import exh.util.FakePreferenceStore
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.source.model.StubSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

/** A full For You feed on a tablet: 20 sources with 13 manga each, real covers and the real card state. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "w1280dp-h800dp-land-xhdpi",
    instrumentedPackages = ["exh.debug"],
    shadows = [GroupingFixtureCoverShadow::class],
)
class ForYouScrollComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var previousBindings: InjektScope
    private lateinit var previousLoader: ImageLoader
    private lateinit var loader: ImageLoader
    private val built = mutableListOf<String>()
    private val shown = mutableListOf<String>()

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @Before
    fun setUp() {
        previousBindings = Injekt
        Injekt = InjektScope(DefaultRegistrar())
        val preferences = FakePreferenceStore()
        Injekt.addSingleton<PreferenceStore>(preferences)
        Injekt.addSingleton(SourcePreferences(preferences))
        Injekt.addSingleton(UiPreferences(preferences))
        GroupingFixtureCoverShadow.hideArtwork = false
        val context = ApplicationProvider.getApplicationContext<Application>()
        previousLoader = SingletonImageLoader.get(context)
        loader = ImageLoader.Builder(context)
            .components {
                add(Keyer<MangaCover> { data, _ -> data.url })
                add(object : Fetcher.Factory<MangaCover> {
                    override fun create(data: MangaCover, options: Options, imageLoader: ImageLoader) = Fetcher {
                        val bitmap = Bitmap.createBitmap(192, 288, Bitmap.Config.ARGB_8888)
                        ImageFetchResult(bitmap.asImage(), false, DataSource.MEMORY)
                    }
                })
            }
            .build()
        SingletonImageLoader.setUnsafe(loader)
    }

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @After
    fun tearDown() {
        SingletonImageLoader.setUnsafe(previousLoader)
        loader.shutdown()
        GroupingFixtureCoverShadow.hideArtwork = true
        Injekt = previousBindings
    }

    private val sources = (1..20).map { StubSource(it * 10L, "en", "Source $it") }

    private fun showFeed(trackerLists: TrackerListsSpot? = null) {
        val rows = sources.associate { source ->
            val cards = (0 until 13).map {
                val manga = Manga.create().copy(
                    id = source.id * 1000 + it,
                    source = source.id,
                    url = "/${source.id}/$it",
                    ogTitle = "A fairly long manga title $it from ${source.name}",
                    ogThumbnailUrl = "https://example.invalid/${source.id}/$it.jpg",
                )
                PersonalRecommendation(manga, 1.0, emptyList())
            }
            (source as Source) to (PersonalRecommendationResult.Success(cards) as PersonalRecommendationResult)
        }
        val state = BrowsePersonalRecommendationsScreenModel.State(
            items = rows.toPersistentMap(),
            sourceOrder = sources.map { it as Source }.toPersistentList(),
            isLoading = false,
            resultGeneration = 5L,
        )
        val derived = ForYouDerived.build(state, RecommendationFocusPolicy.FocusCriteria.EMPTY)
        compose.setContent {
            MaterialTheme {
                PersonalRecommendationsContent(
                    state = state,
                    derived = derived,
                    getManga = { manga ->
                        DisposableEffect(manga.url) {
                            built += manga.url
                            onDispose {}
                        }
                        forYouCardState(
                            manga,
                            state.resultGeneration,
                            onShown = { card, _ -> shown += card.url },
                            subscribe = { _, _ -> flowOf(manga) },
                        )
                    },
                    onClickItem = {},
                    onClickSource = {},
                    onClickTopPicks = {},
                    onRetrySource = { _, _ -> },
                    onRetryFailedSources = { _, _ -> },
                    trackerListsRow = trackerLists?.let { { _ -> Text("Tracker lists here") } },
                    trackerListsSpot = trackerLists ?: TrackerListsSpot(TrackerListsPlace.BOTTOM),
                    contentPadding = PaddingValues(),
                )
            }
        }
        compose.waitForIdle()
    }

    private val feed: SemanticsNodeInteraction
        get() = compose.onNode(hasScrollAction() and !hasAnyAncestor(hasScrollAction()))

    /** Drags the feed by [pixels] in finger-sized steps; negative moves down the feed. */
    private fun drag(pixels: Float) {
        feed.performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(0f, pixels / 20)) }
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun trackerListsAppearAfterTheChosenNumberOfSources() {
        showFeed(TrackerListsSpot(TrackerListsPlace.BETWEEN, 1))
        fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top("Source 1") < top("Tracker lists here"))
        assertTrue(top("Tracker lists here") < top("Source 2"))
    }

    @Test
    fun scrollingBackReusesTheRowsJustPassed() {
        showFeed()
        drag(-600f)
        drag(-600f)
        val before = built.size
        drag(600f)
        assertEquals("No card was built again", before, built.size)
    }

    @Test
    fun rowsBuiltAheadAreNotCountedAsShownUntilTheyAreOnScreen() {
        showFeed()
        fun rowsOnScreen(): Set<String> {
            val height = feed.fetchSemanticsNode().boundsInRoot
            return sources.filter { source ->
                compose.onAllNodes(hasText(source.name)).fetchSemanticsNodes()
                    .any { it.boundsInRoot.overlaps(height) && it.boundsInRoot.height > 0f }
            }.mapTo(HashSet()) { it.id.toString() }
        }
        val before = rowsOnScreen()
        val shownRows = shown.mapTo(HashSet()) { it.split('/')[1] }
        assertTrue(before.isNotEmpty())
        // The last row on screen can show its cards with its header out of view, never the reverse.
        assertTrue("$shownRows are on screen: $before", before.containsAll(shownRows))
        drag(-900f)
        assertTrue("Rows count once they are on screen", shown.mapTo(HashSet()) { it.split('/')[1] }.size > shownRows.size)
    }
}

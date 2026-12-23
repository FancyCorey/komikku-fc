package exh.recs

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.UiPreferences
import exh.recs.links.GroupingFixtureCoverShadow
import exh.util.FakePreferenceStore
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.StubSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

/** Only cards that settle on screen count as shown (Lower repeated picks), on a phone-sized feed. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "w360dp-h800dp-xxhdpi",
    instrumentedPackages = ["exh.debug"],
    shadows = [GroupingFixtureCoverShadow::class],
)
class ForYouVisibleExposureComposeTest {
    private lateinit var previousBindings: InjektScope

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun isolateBindings() {
        previousBindings = Injekt
        Injekt = InjektScope(DefaultRegistrar())
        val preferences = FakePreferenceStore()
        Injekt.addSingleton<PreferenceStore>(preferences)
        Injekt.addSingleton(SourcePreferences(preferences))
        Injekt.addSingleton(UiPreferences(preferences))
    }

    @After
    fun restoreBindings() {
        Injekt = previousBindings
    }

    private val sources = (1..6).map { StubSource(it * 10L, "en", "Source $it") }

    private fun card(source: Long, url: String, genre: String = "Action") = PersonalRecommendation(
        Manga.create().copy(id = (source * 1000) + url.hashCode().toLong().mod(1000L), source = source, url = url, ogTitle = "Title $url", ogGenre = listOf(genre)),
        1.0,
        emptyList(),
    )

    private fun rows(genreOf: (Int) -> String = { "Action" }): Map<StubSource, List<PersonalRecommendation>> =
        sources.associateWith { source -> (0 until 10).map { card(source.id, "/${source.id}/$it", genreOf(it)) } }

    private fun settled(rows: Map<StubSource, List<PersonalRecommendation>>, topPicks: List<PersonalRecommendation>) =
        BrowsePersonalRecommendationsScreenModel.State(
            items = rows.mapValues { PersonalRecommendationResult.Success(it.value) as PersonalRecommendationResult }
                .mapKeys { it.key as eu.kanade.tachiyomi.source.Source }.toPersistentMap(),
            sourceOrder = sources.toPersistentList(),
            combinedResult = PersonalRecommendationResult.Success(topPicks),
            isLoading = false,
            resultGeneration = 5L,
        )

    private fun show(
        state: BrowsePersonalRecommendationsScreenModel.State,
        focus: RecommendationFocusPolicy.FocusCriteria = RecommendationFocusPolicy.FocusCriteria.EMPTY,
    ): MutableList<List<PersonalRecommendation>> {
        val reports = mutableListOf<List<PersonalRecommendation>>()
        compose.setContent {
            MaterialTheme {
                PersonalRecommendationsContent(
                    state = state,
                    derived = ForYouDerived.build(state, focus),
                    focusCriteria = focus,
                    getManga = { rememberUpdatedState(it) },
                    onVisibleResultsRendered = { reports += it },
                    onClickItem = {},
                    onClickSource = {},
                    onClickTopPicks = {},
                    onRetrySource = { _, _ -> },
                    onRetryFailedSources = { _, _ -> },
                    contentPadding = PaddingValues(),
                )
            }
        }
        settle()
        return reports
    }

    /** Let layout finish, then pass the settle interval a card must stay on screen. */
    private fun settle() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ForYouCardVisibility.SETTLE_MILLIS + 100)
        compose.waitForIdle()
    }

    private val feed: SemanticsNodeInteraction
        get() = compose.onNode(hasScrollAction() and !hasAnyAncestor(hasScrollAction()))

    private fun cardRow(index: Int) = compose.onAllNodes(hasScrollAction() and hasAnyAncestor(hasScrollAction()))[index]

    private fun List<List<PersonalRecommendation>>.urls() = flatten().map { it.manga.url }

    @Test
    fun onlyCardsOnScreenCountAndScrollingAddsEachNewCardOnce() {
        val rows = rows()
        // Top Picks repeats the first card of Source 1.
        val shared = rows.getValue(sources[0]).first()
        val topPicks = listOf(shared) + (1 until 10).map { card(99L, "/top/$it") }
        val reports = show(settled(rows, topPicks))

        val first = reports.urls()
        assertTrue("Top Picks' first card was on screen", shared.manga.url in first)
        assertFalse("The tenth Top Pick is past the row's edge", "/top/9" in first)
        assertFalse("The last row is below the fold", rows.getValue(sources[5]).any { it.manga.url in first })
        assertEquals("Each title once", first.distinct(), first)

        // Swipe Top Picks to its end: the newly shown cards are reported, nothing twice.
        cardRow(0).performScrollToIndex(9)
        settle()
        val afterRow = reports.urls()
        assertTrue("/top/9" in afterRow)
        assertEquals(afterRow.distinct(), afterRow)

        // Scroll the feed to the last row.
        feed.performScrollToNode(hasText("Source 6"))
        feed.performScrollToIndex(sources.size)
        settle()
        val all = reports.urls()
        assertTrue(rows.getValue(sources[5]).first().manga.url in all)
        assertEquals(all.distinct(), all)
        // Cards further along a row that was never swiped stay unreported.
        assertFalse(rows.getValue(sources[2])[9].manga.url in all)
    }

    @Test
    fun focusReportsOnlyTheFocusedCardsThatAreShown() {
        // Even cards match the focus; odd ones are hidden by it.
        val rows = rows { if (it % 2 == 0) "Romance" else "Action" }
        val topPicks = rows.getValue(sources[1]).take(4)
        val focus = RecommendationFocusPolicy.FocusCriteria(include = setOf("Romance"))
        val reports = show(settled(rows, topPicks), focus)

        val urls = reports.urls()
        assertTrue(urls.isNotEmpty())
        val byUrl = rows.values.flatten().associateBy { it.manga.url }
        assertTrue("Only focused cards: $urls", urls.all { byUrl.getValue(it).manga.ogGenre == listOf("Romance") })
        assertEquals(urls.distinct(), urls)
    }

    @Test
    fun aFeedThatIsStillLoadingReportsNothing() {
        val loading = settled(rows(), emptyList()).copy(isLoading = true, combinedResult = null)
        val reports = show(loading)
        assertEquals(emptyList<String>(), reports.urls())
    }
}

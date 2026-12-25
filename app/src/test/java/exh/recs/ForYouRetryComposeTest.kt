package exh.recs

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.browse.components.GlobalSearchCardRow
import eu.kanade.tachiyomi.source.Source
import exh.recs.links.GroupingFixtureCoverShadow
import exh.util.FakePreferenceStore
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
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
import tachiyomi.domain.source.model.StubSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "w360dp-h800dp-xxhdpi",
    instrumentedPackages = ["exh.debug"],
    shadows = [GroupingFixtureCoverShadow::class],
)
class ForYouRetryComposeTest {
    private lateinit var previousBindings: InjektScope

    @Before
    fun isolateBindings() {
        previousBindings = Injekt
        Injekt = InjektScope(DefaultRegistrar())
    }

    @After
    fun restoreBindings() {
        Injekt = previousBindings
    }

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun settledFeedWaitsForItsDerivedRowsAndDoesNotReportAnUnrelatedRecomposition() {
        installPreferenceBindings()
        val source = StubSource(10L, "en", "Source")
        val oldManga = Manga.create().copy(id = 101L, source = source.id, url = "/old", ogTitle = "Old manga")
        val newManga = oldManga.copy(id = 102L, url = "/new", ogTitle = "New manga")
        val stale = BrowsePersonalRecommendationsScreenModel.State(
            items = persistentMapOf(source to success(oldManga)),
            sourceOrder = persistentListOf(source),
            isLoading = false,
            resultGeneration = 7L,
        )
        val settled = stale.copy(items = persistentMapOf(source to success(newManga)), resultGeneration = 8L)
        val noFocus = RecommendationFocusPolicy.FocusCriteria.EMPTY
        var derived by mutableStateOf(ForYouDerived.build(stale, noFocus))
        var topPadding by mutableStateOf(0.dp)
        val rendered = mutableListOf<List<Long>>()

        compose.setContent {
            MaterialTheme {
                PersonalRecommendationsContent(
                    state = settled,
                    derived = derived,
                    getManga = { rememberUpdatedState(it) },
                    onVisibleResultsRendered = { cards -> rendered += cards.map { it.manga.id } },
                    onClickItem = {},
                    onClickSource = {},
                    onClickTopPicks = {},
                    onRetrySource = { _, _ -> },
                    onRetryFailedSources = { _, _ -> },
                    contentPadding = PaddingValues(top = topPadding),
                )
            }
        }
        compose.onNodeWithText("Old manga").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(emptyList<List<Long>>(), rendered)
            derived = ForYouDerived.build(settled, noFocus)
        }
        // A card counts once it has stayed on screen for the settle interval.
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ForYouCardVisibility.SETTLE_MILLIS + 100)
        compose.runOnIdle {
            assertEquals(listOf(listOf(newManga.id)), rendered)
            topPadding = 8.dp
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ForYouCardVisibility.SETTLE_MILLIS + 100)
        compose.runOnIdle { assertEquals(listOf(listOf(newManga.id)), rendered) }
    }

    @Test
    fun restingSourcesAreOneCardWithNamesAReasonAndRetry() {
        var retries = 0
        var enabled by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                ForYouRestingSources(
                    names = listOf("First source", "Second source"),
                    siteCheckCount = 1,
                    nothingElse = false,
                    retryEnabled = enabled,
                    onRetry = { retries++ },
                )
            }
        }
        compose.onNodeWithText("2 sources are resting").assertIsDisplayed()
        compose.onNodeWithText("First source, Second source").assertIsDisplayed()
        compose.onNodeWithText("1 may need you to open its website first. Tap Retry to see how.").assertIsDisplayed()
        compose.onNodeWithText("They failed several times in a row", substring = true).assertDoesNotExist()
        compose.onNodeWithText("2 sources are resting").performClick()
        compose.onNodeWithText("They failed several times in a row", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Retry resting sources").performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            enabled = false
        }
        compose.onNodeWithContentDescription("Retry resting sources").assertIsNotEnabled()
    }

    @Test
    fun restingSourcesComeAfterTheRowsAndAloneTheyExplainAnEmptyPage() {
        installPreferenceBindings()
        val working = StubSource(10L, "en", "Working")
        val resting = StubSource(20L, "en", "Broken one")
        val manga = Manga.create().copy(id = 101L, source = working.id, url = "/a", ogTitle = "A manga")
        val full = BrowsePersonalRecommendationsScreenModel.State(
            items = persistentMapOf(working to success(manga)),
            sourceOrder = persistentListOf(working),
            resting = persistentMapOf(resting to ForYouSourceFailurePolicy.Cause.UNKNOWN),
            isLoading = false,
            resultGeneration = 3L,
        )
        var state by mutableStateOf(full)
        val retried = mutableListOf<Pair<Set<Long>, Long>>()
        compose.setContent {
            MaterialTheme {
                PersonalRecommendationsContent(
                    state = state,
                    derived = ForYouDerived.build(state, RecommendationFocusPolicy.FocusCriteria.EMPTY),
                    getManga = { rememberUpdatedState(it) },
                    onVisibleResultsRendered = {},
                    onClickItem = {},
                    onClickSource = {},
                    onClickTopPicks = {},
                    onRetrySource = { _, _ -> },
                    onRetryFailedSources = { ids, generation -> retried += ids to generation },
                    contentPadding = PaddingValues(),
                )
            }
        }
        val row = compose.onNodeWithText("A manga").getBoundsInRoot()
        val card = compose.onNodeWithText("1 source is resting").assertIsDisplayed().getBoundsInRoot()
        assertTrue("the working rows come first", card.top > row.top)
        compose.onNodeWithContentDescription("Retry resting sources").performClick()
        compose.runOnIdle {
            assertEquals(listOf(setOf(20L) to 3L), retried)
            state = full.copy(items = persistentMapOf(), sourceOrder = persistentListOf())
        }
        compose.onNodeWithText("Nothing to show yet. 1 source is resting.").assertIsDisplayed()
        compose.onNodeWithText("Broken one").assertIsDisplayed()
    }

    @Test
    fun filteredRowReplacesThePreviousSubscriptionEvenForUnsavedTitles() {
        installPreferenceBindings()
        val first = Manga.create().copy(source = 10L, url = "/first", ogTitle = "First edition")
        val next = first.copy(url = "/next", ogTitle = "Next edition")
        var titles by mutableStateOf(listOf(first, next))
        val opened = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                GlobalSearchCardRow(
                    titles = titles,
                    getManga = { manga -> remember { mutableStateOf(manga) } },
                    onClick = { opened += it.url },
                    onLongClick = {},
                    selection = emptyList(),
                )
            }
        }
        compose.onNodeWithText("First edition").assertIsDisplayed()
        compose.runOnIdle { titles = listOf(next) }
        compose.onNodeWithText("First edition").assertDoesNotExist()
        compose.onNodeWithText("Next edition").performClick()
        compose.runOnIdle { assertEquals(listOf("/next"), opened) }
    }

    @Test
    fun rankedSourceOrderReordersAlreadyLoadedRows() {
        installPreferenceBindings()
        val first = StubSource(10L, "en", "First source")
        val second = StubSource(20L, "en", "Second source")
        val firstManga = Manga.create().copy(id = 101L, source = first.id, url = "/first", ogTitle = "First manga")
        val secondManga = Manga.create().copy(id = 102L, source = second.id, url = "/second", ogTitle = "Second manga")
        var state by mutableStateOf(
            BrowsePersonalRecommendationsScreenModel.State(
                items = persistentMapOf(first to success(firstManga), second to success(secondManga)),
                sourceOrder = persistentListOf(first, second),
                isLoading = false,
            ),
        )

        compose.setContent {
            MaterialTheme {
                PersonalRecommendationsContent(
                    state = state,
                    getManga = { rememberUpdatedState(it) },
                    onClickItem = {},
                    onClickSource = {},
                    onClickTopPicks = {},
                    onRetrySource = { _, _ -> },
                    onRetryFailedSources = { _, _ -> },
                    contentPadding = PaddingValues(),
                )
            }
        }

        fun awaitRowOrder(firstTitle: String, secondTitle: String) {
            compose.waitUntil(timeoutMillis = 5_000) {
                val firstRow = compose.onAllNodes(hasText(firstTitle)).fetchSemanticsNodes().singleOrNull()
                val secondRow = compose.onAllNodes(hasText(secondTitle)).fetchSemanticsNodes().singleOrNull()
                firstRow != null && secondRow != null && firstRow.boundsInRoot.top < secondRow.boundsInRoot.top
            }
        }
        awaitRowOrder("First source", "Second source")
        compose.runOnIdle {
            state = state.copy(configuredSourceOrder = persistentListOf(second.id, first.id))
        }
        awaitRowOrder("Second source", "First source")
        compose.onNodeWithText("First manga").assertIsDisplayed()
        compose.onNodeWithText("Second manga").assertIsDisplayed()
    }

    private fun installPreferenceBindings() {
        val preferences = FakePreferenceStore()
        Injekt.addSingleton<PreferenceStore>(preferences)
        Injekt.addSingleton(SourcePreferences(preferences))
        Injekt.addSingleton(UiPreferences(preferences))
    }

    @Test
    fun mixedFeedRetriesDisplayedFailuresAndKeepsBothCardRowsInteractive() {
        installPreferenceBindings()
        val healthy = StubSource(10L, "en", "Healthy source")
        val first = StubSource(20L, "en", "First failing source")
        val second = StubSource(30L, "en", "Second failing source")
        val third = StubSource(40L, "en", "Third failing source")
        val sourceManga = Manga.create().copy(id = 101L, source = healthy.id, url = "/source", ogTitle = "Source manga")
        val topPick = sourceManga.copy(id = 102L, url = "/top", ogTitle = "Top pick manga")
        val failure = PersonalRecommendationResult.Error(IllegalStateException("Temporary source failure"))
        var state by mutableStateOf(
            BrowsePersonalRecommendationsScreenModel.State(
                items = persistentMapOf(healthy to success(sourceManga), first to failure),
                sourceOrder = persistentListOf(healthy, first),
                combinedResult = success(topPick),
                isLoading = true,
                resultGeneration = 7L,
            ),
        )
        val singleRequests = mutableListOf<Pair<Long, Long>>()
        val batchRequests = mutableListOf<Pair<Set<Long>, Long>>()
        val opened = mutableListOf<Long>()
        var refreshes = 0

        compose.setContent {
            MaterialTheme {
                PersonalRecommendationsContent(
                    state = state,
                    getManga = { rememberUpdatedState(it) },
                    derived = ForYouDerived.build(state, RecommendationFocusPolicy.FocusCriteria.EMPTY),
                    onClickItem = { opened += it.id },
                    onClickSource = {},
                    onClickTopPicks = {},
                    onRetrySource = { id, generation -> singleRequests += id to generation },
                    onRetryFailedSources = { ids, generation -> batchRequests += ids to generation },
                    onRefresh = { refreshes++ },
                    contentPadding = PaddingValues(),
                )
            }
        }

        scrollTo("Try again").performClick()
        compose.runOnIdle {
            assertEquals(listOf(first.id to 7L), singleRequests)
            assertEquals(0, refreshes)
            state = state.copy(queuedRetrySourceIds = setOf(first.id))
        }
        scrollTo("Retry queued…").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Try again").assertDoesNotExist()
        openCards(topPick, sourceManga)

        compose.runOnIdle {
            state = state.copy(
                items = state.items.put(second, failure).put(third, failure),
                sourceOrder = state.sourceOrder.add(second).add(third),
            )
        }
        compose.onNode(hasScrollAction() and !hasAnyAncestor(hasScrollAction())).performScrollToNode(hasContentDescription("Retry failed sources"))
        compose.onNodeWithContentDescription("Retry failed sources").performClick()
        compose.runOnIdle {
            assertEquals(listOf(setOf(second.id, third.id) to 7L), batchRequests)
            assertEquals(0, refreshes)
            state = state.copy(
                items = state.items.put(first, PersonalRecommendationResult.Loading),
                queuedRetrySourceIds = emptySet(),
                activeRetrySourceIds = setOf(first.id, second.id, third.id),
                resultGeneration = 8L,
            )
        }
        scrollTo("Retrying…").assertIsDisplayed()
        compose.runOnIdle {
            state = state.copy(activeRetrySourceIds = emptySet())
        }
        scrollTo("Loading…").assertIsDisplayed()
        compose.onNodeWithText("Retrying…").assertDoesNotExist()
        compose.onNodeWithText("Retry queued…").assertDoesNotExist()
        openCards(topPick, sourceManga)

        compose.runOnIdle {
            assertEquals(listOf(topPick.id, sourceManga.id, topPick.id, sourceManga.id), opened)
            state = state.copy(
                items = state.items.put(first, failure),
                isLoading = false,
                isOffline = true,
                activeRetrySourceIds = emptySet(),
            )
        }
        scrollTo("Retry").performClick()
        compose.runOnIdle {
            assertEquals(1, refreshes)
            assertEquals(1, singleRequests.size)
            assertEquals(1, batchRequests.size)
        }
    }

    @Test
    fun aRetryThatFailsAgainShowsTheFailureSummaryAboveAnUnscrolledFeed() {
        installPreferenceBindings()
        val healthy = StubSource(10L, "en", "Healthy source")
        val failing = StubSource(20L, "en", "Failing source")
        val sourceManga = Manga.create().copy(id = 101L, source = healthy.id, url = "/source", ogTitle = "Source manga")
        val topPick = sourceManga.copy(id = 102L, url = "/top", ogTitle = "Top pick manga")
        val failure = PersonalRecommendationResult.Error(IllegalStateException("Temporary source failure"))
        // Enough rows that the feed is taller than the screen, as on a phone.
        val more = (1..4).map { StubSource(30L + it, "en", "More source $it") }
        val moreItems = more.associateWith { source ->
            success(sourceManga.copy(id = 200L + source.id, source = source.id, url = "/more-${source.id}", ogTitle = "More manga ${source.id}"))
        }
        val failed = BrowsePersonalRecommendationsScreenModel.State(
            items = (mapOf<Source, PersonalRecommendationResult>(healthy to success(sourceManga), failing to failure) + moreItems).toPersistentMap(),
            sourceOrder = (listOf<Source>(healthy, failing) + more).toPersistentList(),
            combinedResult = success(topPick),
            isLoading = false,
            resultGeneration = 7L,
        )
        var state by mutableStateOf(failed)

        compose.setContent {
            MaterialTheme {
                PersonalRecommendationsContent(
                    state = state,
                    getManga = { rememberUpdatedState(it) },
                    derived = rememberForYouDerived(state, RecommendationFocusPolicy.FocusCriteria.EMPTY).value,
                    onClickItem = {},
                    onClickSource = {},
                    onClickTopPicks = {},
                    onRetrySource = { _, _ -> },
                    onRetryFailedSources = { _, _ -> },
                    onRefresh = {},
                    contentPadding = PaddingValues(),
                )
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Top pick manga").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Retry failed sources").assertIsDisplayed()

        // Retry from the summary: the summary leaves while the source is retried.
        compose.runOnIdle {
            state = failed.copy(
                items = failed.items.put(failing, PersonalRecommendationResult.Loading),
                activeRetrySourceIds = setOf(failing.id),
                retryDisplayParent = 7L,
                resultGeneration = 8L,
                isLoading = true,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Retry failed sources").assertDoesNotExist()

        // The retry fails again. The summary returns where the reader can see it.
        compose.runOnIdle {
            state = state.copy(items = failed.items, activeRetrySourceIds = emptySet(), isLoading = false)
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithContentDescription("Retry failed sources").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Retry failed sources").assertIsDisplayed()
    }

    @Test
    fun aReaderBackAtTheTopSeesTheFailureSummaryReturnAfterARetryFails() {
        installPreferenceBindings()
        val healthy = StubSource(10L, "en", "Healthy source")
        val failing = StubSource(20L, "en", "Failing source")
        val sourceManga = Manga.create().copy(id = 101L, source = healthy.id, url = "/source", ogTitle = "Source manga")
        val topPick = sourceManga.copy(id = 102L, url = "/top", ogTitle = "Top pick manga")
        val failure = PersonalRecommendationResult.Error(IllegalStateException("Temporary source failure"))
        // Enough rows that the feed is taller than the screen, as on a phone.
        val more = (1..4).map { StubSource(30L + it, "en", "More source $it") }
        val moreItems = more.associateWith { source ->
            success(sourceManga.copy(id = 200L + source.id, source = source.id, url = "/more-${source.id}", ogTitle = "More manga ${source.id}"))
        }
        val failed = BrowsePersonalRecommendationsScreenModel.State(
            items = (mapOf<Source, PersonalRecommendationResult>(healthy to success(sourceManga), failing to failure) + moreItems).toPersistentMap(),
            sourceOrder = (listOf<Source>(healthy, failing) + more).toPersistentList(),
            combinedResult = success(topPick),
            isLoading = false,
            resultGeneration = 7L,
        )
        var state by mutableStateOf(failed)

        compose.setContent {
            MaterialTheme {
                PersonalRecommendationsContent(
                    state = state,
                    getManga = { rememberUpdatedState(it) },
                    derived = rememberForYouDerived(state, RecommendationFocusPolicy.FocusCriteria.EMPTY).value,
                    onClickItem = {},
                    onClickSource = {},
                    onClickTopPicks = {},
                    onRetrySource = { _, _ -> },
                    onRetryFailedSources = { _, _ -> },
                    onRefresh = {},
                    contentPadding = PaddingValues(),
                )
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Top pick manga").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Retry failed sources").assertIsDisplayed()
        // The reader scrolls down the feed and back to the very top first.
        scrollTo("More source 4").assertIsDisplayed()
        compose.onNode(hasScrollAction() and !hasAnyAncestor(hasScrollAction())).performScrollToIndex(0)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Retry failed sources").assertIsDisplayed()

        // Retry from the summary: the summary leaves while the source is retried.
        compose.runOnIdle {
            state = failed.copy(
                items = failed.items.put(failing, PersonalRecommendationResult.Loading),
                activeRetrySourceIds = setOf(failing.id),
                retryDisplayParent = 7L,
                resultGeneration = 8L,
                isLoading = true,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Retry failed sources").assertDoesNotExist()

        // The retry fails again. The summary returns where the reader can see it.
        compose.runOnIdle {
            state = state.copy(items = failed.items, activeRetrySourceIds = emptySet(), isLoading = false)
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithContentDescription("Retry failed sources").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Retry failed sources").assertIsDisplayed()
    }

    @Test
    fun aRetryThatFailsAgainLeavesAScrolledFeedWhereTheReaderIs() {
        installPreferenceBindings()
        val healthy = StubSource(10L, "en", "Healthy source")
        val failing = StubSource(20L, "en", "Failing source")
        val sourceManga = Manga.create().copy(id = 101L, source = healthy.id, url = "/source", ogTitle = "Source manga")
        val topPick = sourceManga.copy(id = 102L, url = "/top", ogTitle = "Top pick manga")
        val failure = PersonalRecommendationResult.Error(IllegalStateException("Temporary source failure"))
        // Enough rows that the feed is taller than the screen, as on a phone.
        val more = (1..4).map { StubSource(30L + it, "en", "More source $it") }
        val moreItems = more.associateWith { source ->
            success(sourceManga.copy(id = 200L + source.id, source = source.id, url = "/more-${source.id}", ogTitle = "More manga ${source.id}"))
        }
        val failed = BrowsePersonalRecommendationsScreenModel.State(
            items = (mapOf<Source, PersonalRecommendationResult>(healthy to success(sourceManga), failing to failure) + moreItems).toPersistentMap(),
            sourceOrder = (listOf<Source>(healthy, failing) + more).toPersistentList(),
            combinedResult = success(topPick),
            isLoading = false,
            resultGeneration = 7L,
        )
        var state by mutableStateOf(failed)

        compose.setContent {
            MaterialTheme {
                PersonalRecommendationsContent(
                    state = state,
                    getManga = { rememberUpdatedState(it) },
                    derived = rememberForYouDerived(state, RecommendationFocusPolicy.FocusCriteria.EMPTY).value,
                    onClickItem = {},
                    onClickSource = {},
                    onClickTopPicks = {},
                    onRetrySource = { _, _ -> },
                    onRetryFailedSources = { _, _ -> },
                    onRefresh = {},
                    contentPadding = PaddingValues(),
                )
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Top pick manga").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Retry failed sources").assertIsDisplayed()

        // The reader scrolls down and retries the failed row itself.
        scrollTo("Try again").assertIsDisplayed()
        compose.runOnIdle {
            state = failed.copy(
                items = failed.items.put(failing, PersonalRecommendationResult.Loading),
                activeRetrySourceIds = setOf(failing.id),
                retryDisplayParent = 7L,
                resultGeneration = 8L,
                isLoading = true,
            )
        }
        compose.waitForIdle()
        compose.runOnIdle { state = state.copy(items = failed.items, activeRetrySourceIds = emptySet(), isLoading = false) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        // The failed row stays in view; the feed does not jump back to the top.
        compose.onNodeWithText("Try again").assertIsDisplayed()
    }

    @Test
    fun emptyPagesPullToRefreshInsteadOfTurningTheTabPager() {
        installPreferenceBindings()
        val source = StubSource(10L, "en", "Source")
        val emptyProfile = BrowsePersonalRecommendationsScreenModel.State(isLoading = false, profileIsEmpty = true)
        val noMatches = BrowsePersonalRecommendationsScreenModel.State(
            items = persistentMapOf(source to PersonalRecommendationResult.Success(emptyList())),
            sourceOrder = persistentListOf(source),
            isLoading = false,
        )
        var state by mutableStateOf(emptyProfile)
        var refreshes = 0
        var page = -1

        compose.setContent {
            MaterialTheme {
                // For You sits in the Browse tab pager, which would take a drag that nothing inside consumed.
                val pager = rememberPagerState { 2 }
                page = pager.currentPage
                HorizontalPager(state = pager) { index ->
                    if (index == 0) {
                        PersonalRecommendationsContent(
                            state = state,
                            getManga = { rememberUpdatedState(it) },
                            onClickItem = {},
                            onClickSource = {},
                            onClickTopPicks = {},
                            onRetrySource = { _, _ -> },
                            onRetryFailedSources = { _, _ -> },
                            onRefresh = { refreshes++ },
                            contentPadding = PaddingValues(),
                        )
                    } else {
                        Text("Next tab")
                    }
                }
            }
        }

        for ((expected, next) in listOf(1 to noMatches, 2 to null)) {
            val pageList = hasScrollAction() and hasAnyAncestor(hasScrollAction())
            compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodes(pageList).fetchSemanticsNodes().size == 1 }
            if (expected == 2) {
                compose.waitUntil(timeoutMillis = 5_000) {
                    compose.onAllNodes(hasText("No results found")).fetchSemanticsNodes().isNotEmpty()
                }
            }
            compose.onNode(pageList).performTouchInput { swipeDown() }
            compose.runOnIdle {
                assertEquals(expected, refreshes)
                assertEquals(0, page)
                if (next != null) state = next
            }
        }
    }

    private fun openCards(vararg cards: Manga) {
        cards.forEach { manga -> scrollTo(manga.title).performTouchInput { click() } }
    }

    private fun scrollTo(text: String) = compose.onNode(
        hasScrollAction() and !hasAnyAncestor(hasScrollAction()),
    ).performScrollToNode(hasText(text)).let { compose.onNodeWithText(text) }

    private fun success(manga: Manga) =
        PersonalRecommendationResult.Success(listOf(PersonalRecommendation(manga, 1.0, emptyList())))
}

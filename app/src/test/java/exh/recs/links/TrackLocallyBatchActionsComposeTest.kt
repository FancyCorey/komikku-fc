package exh.recs.links

import android.app.Application
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.track.Tracker
import exh.recs.bestversion.BEST_VERSION_FIXTURE
import exh.recs.bestversion.exportBestVersionFixture
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.model.Manga

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "en-rUS-w320dp-h640dp-xhdpi",
    fontScale = 2f,
)
class TrackLocallyBatchActionsComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun destinationLabelOpensPickerByTouchAndAccessibilityAndDisablesWhileBusy() {
        val enabled = mutableStateOf(true)
        var opened = 0
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(104.dp)) {
                    BatchTargetLabel("Choose a group", canChooseGroup = true, enabled = enabled.value) { opened++ }
                }
            }
        }

        val label = compose.onNodeWithText("Choose a group")
        label.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        assertEquals("Choose a group", label.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        label.performTouchInput { click() }
        label.performClick()
        compose.runOnIdle {
            assertEquals(2, opened)
            enabled.value = false
        }
        label.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(2, opened) }
    }

    @Test
    fun externalTrackingIsAvailableForAnAlreadyTrackedRow() {
        val row = TrackLocallyRow(
            manga = Manga.create().copy(ogTitle = "Tracked title"),
            sourceLabel = "Source B",
            matching = false,
            result = TrackLocallyResult.TRACKED,
        )
        var opened = 0
        compose.setContent {
            MaterialTheme {
                BatchRow(
                    row = row,
                    running = false,
                    sourceLabel = row.sourceLabel,
                    onChooseGroup = {},
                    onInclude = {},
                    onFindOtherVersions = {},
                    onSkip = {},
                    onExternalTracking = { opened++ },
                )
            }
        }

        compose.onNodeWithContentDescription("Actions for Tracked title").assertIsEnabled().performClick()
        compose.onNodeWithText("External tracking").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h731dp-420dpi", fontScale = 1f)
    fun phoneBatchRowShowsEditionAndDestinationSuffixesBeforeSkipping() {
        val title = "Fixture Shared Work perf-group-98 (5)"
        val destination = "Already in $title"
        val group = GroupChoice(
            groupId = "group-98",
            label = title,
            names = listOf(title),
            versionCount = 2,
            otherName = null,
            cover = null,
            rejected = false,
        )
        val row = mutableStateOf(
            TrackLocallyRow(Manga.create().copy(ogTitle = title), "Source B", matching = false, existingGroup = group),
        )
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(411.dp)) {
                    BatchRow(
                        row = row.value,
                        running = false,
                        sourceLabel = row.value.sourceLabel,
                        onChooseGroup = {},
                        onInclude = {},
                        onFindOtherVersions = {},
                        onSkip = { row.value = row.value.copy(target = TrackLocallyTarget.Skip) },
                    )
                }
            }
        }

        for (label in listOf(title, destination)) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse("Clipped label: $label", layouts.single().hasVisualOverflow)
        }

        val menu = compose.onNodeWithContentDescription("Actions for $title")
        menu.assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp).performClick()
        compose.onNodeWithText("Track on its own").assertDoesNotExist()
        compose.onNodeWithText("Skip").assertIsEnabled().performClick()
        compose.onNodeWithText("Skip").assertIsDisplayed()
        compose.onNodeWithText(destination).assertDoesNotExist()
        menu.assertIsDisplayed().assertHasClickAction()
    }

    @Test
    fun standaloneRowTracksByDefaultAndCanBeSkippedThenIncluded() {
        val manga = Manga.create().copy(id = 94, ogTitle = "Batch title")
        val row = mutableStateOf(TrackLocallyRow(manga, "Source", matching = false))
        compose.setContent {
            MaterialTheme {
                BatchRow(
                    row = row.value,
                    running = false,
                    sourceLabel = "Source",
                    onChooseGroup = {},
                    onInclude = { row.value = row.value.copy(target = TrackLocallyTarget.OnItsOwn) },
                    onFindOtherVersions = {},
                    onSkip = { row.value = row.value.copy(target = TrackLocallyTarget.Skip) },
                )
            }
        }

        val menu = compose.onNodeWithContentDescription("Actions for Batch title")
        menu.performClick()
        compose.onNodeWithText("Track on its own").assertDoesNotExist()
        compose.onNodeWithText("Skip").performClick()
        menu.performClick()
        compose.onNodeWithText("Include").performClick()
        compose.runOnIdle { assertEquals(TrackLocallyTarget.OnItsOwn, row.value.target) }
    }

    @Test
    fun staleJoinWithNoGroupExposesBothRecoveryChoicesAtLargeFont() {
        val stale = row(1L, TrackLocallyResult.NEEDS_GROUP).copy(
            target = TrackLocallyTarget.ChooseGroup,
            groupChanged = true,
        )
        var choice: TrackLocallyTarget? = null
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(320.dp)) {
                    BatchSetupStatus(
                        row = stale,
                        finishing = false,
                        retryEnabled = true,
                        onRetry = { error("Stale setup cannot be retried") },
                        onTrack = { choice = TrackLocallyTarget.OnItsOwn },
                        onSkip = { choice = TrackLocallyTarget.Skip },
                    )
                }
            }
        }

        compose.onNodeWithText("Group setup changed. Review this title before tracking it again.").assertIsDisplayed()
        compose.onNodeWithText("Track on its own").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(TrackLocallyTarget.OnItsOwn, choice) }
        compose.onNodeWithText("Skip").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(TrackLocallyTarget.Skip, choice) }
    }

    @Test
    fun previouslyTrackedStandaloneOffersDistinctGroupAndVersionRecovery() {
        val group = GroupChoice("known", "Known group", listOf("Known group", "Known alias"), 2, null, null, false)
        val matches = GroupMatches(listOf(group), emptyList(), listOf(group), group.groupId)
        val tracked = TrackLocallyRow(
            Manga.create().copy(id = 8, ogTitle = "Known alias"),
            "Source A",
            matching = false,
            matches = matches,
            result = TrackLocallyResult.TRACKED,
            trackedBeforeBatch = true,
        )
        val calls = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(360.dp)) {
                    BatchRow(
                        row = tracked,
                        running = false,
                        sourceLabel = "Source A",
                        onChooseGroup = { calls += "group" },
                        onInclude = {},
                        onFindOtherVersions = { calls += "versions" },
                        onSkip = {},
                    ) {
                        BatchRecoveryActions(
                            tracked,
                            busy = false,
                            onFindGroup = { calls += "group" },
                            onFindOtherVersions = { calls += "versions" },
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Already tracked").assertIsDisplayed()
        compose.onNodeWithText("Find group").assertIsEnabled().performClick()
        compose.onNodeWithText("Create a group").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Actions for Known alias").performClick()
        compose.onNodeWithText("Choose a group").assertDoesNotExist()
        // The menu doesn't repeat the inline Create a group
        compose.onAllNodesWithText("Create a group").assertCountEquals(1)
        compose.runOnIdle { assertEquals(listOf("group", "versions"), calls) }
    }

    @Test
    fun untrackedStandaloneIsClearlyLabeledAsTrackingOff() {
        val row = TrackLocallyRow(Manga.create().copy(id = 9), "Source B", matching = false, trackedBeforeBatch = false)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(360.dp)) {
                    BatchRow(
                        row = row,
                        running = false,
                        sourceLabel = "Source B",
                        onChooseGroup = {},
                        onInclude = {},
                        onFindOtherVersions = {},
                        onSkip = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Tracking off").assertIsDisplayed()
        compose.onNodeWithText("Already tracked").assertDoesNotExist()
    }

    @Test
    fun doneReturnsToCallerAndOffersStayWhenUnresolvedChoicesRemain() {
        val finished = row(1L, TrackLocallyResult.ADDED)
        val other = row(2L, TrackLocallyResult.FAILED)
        val state = mutableStateOf(TrackLocallyBatchScreenModel.State(rows = listOf(finished, other)))
        val pressBack = openBatch(state)

        val done = compose.onNodeWithText("Done")
        done.assertDoesNotExist()
        compose.onNodeWithText("Track 1 manga").assertIsEnabled()
        compose.onNodeWithContentDescription("Navigate up").performClick()
        compose.onNodeWithText("Leave without tracking?").assertIsDisplayed()
        compose.onNodeWithText("Stay").performClick()
        done.assertDoesNotExist()
        compose.onNodeWithContentDescription("Navigate up").performClick()
        compose.onNodeWithText("Leave").performClick()
        compose.onNodeWithText("Open batch").assertIsDisplayed().performClick()

        compose.runOnIdle {
            state.value = state.value.copy(
                rows = listOf(finished, other.copy(target = TrackLocallyTarget.ChooseGroup, result = TrackLocallyResult.NEEDS_GROUP)),
            )
        }
        done.assertIsEnabled().performClick()
        compose.onNodeWithText("Leave without tracking?").assertIsDisplayed()
        compose.onNodeWithText("Stay").performClick()

        compose.runOnIdle {
            state.value = state.value.copy(rows = listOf(finished, other.copy(result = TrackLocallyResult.TRACKED)), running = true)
        }
        done.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { pressBack() }
        compose.onNodeWithContentDescription("Navigate up").assertDoesNotExist()
        compose.onNodeWithText("Open batch").assertDoesNotExist()

        compose.runOnIdle { state.value = state.value.copy(running = false) }
        done.assertIsEnabled().performTouchInput { click() }
        compose.onNodeWithText("Open batch").assertIsDisplayed()
        compose.onNodeWithText("Open caller").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h731dp-420dpi", fontScale = 1f)
    fun skippedEditionIsExcludedFromTheBatchAction() {
        val skipped = row(1L, null).copy(target = TrackLocallyTarget.Skip)
        val group = GroupChoice("group-98", "Fixture Shared Work perf-group-98 (5)", emptyList(), 2, null, null, false)
        val ready = row(2L, null).copy(existingGroup = group)
        val state = mutableStateOf(TrackLocallyBatchScreenModel.State(rows = listOf(skipped, ready)))
        openBatch(state)

        compose.onNodeWithText("Track all").assertDoesNotExist()
        compose.onNodeWithText("Track 1 manga").assertIsDisplayed().assertIsEnabled()

        compose.runOnIdle {
            val retryable = row(3L, TrackLocallyResult.FAILED)
            val unresolved = row(4L, TrackLocallyResult.NEEDS_GROUP).copy(target = TrackLocallyTarget.ChooseGroup)
            state.value = state.value.copy(rows = listOf(skipped, ready, retryable, unresolved))
        }
        compose.onNodeWithText("Track 2 manga").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun summaryCountsOnlySuccessfulIncludedTitlesOnce() {
        val skipped = row(1, TrackLocallyResult.SKIPPED).copy(trackedBeforeBatch = true)
        val excluded = row(2, TrackLocallyResult.TRACKED).copy(target = TrackLocallyTarget.Skip)
        val rows = mutableStateOf(listOf(skipped, excluded))
        compose.setContent { MaterialTheme { BatchResultsSummary(rows.value) } }

        compose.onAllNodesWithText("complete", substring = true).assertCountEquals(0)
        compose.runOnIdle {
            rows.value = rows.value + listOf(
                row(3, TrackLocallyResult.TRACKED),
                row(4, TrackLocallyResult.TRACKED).copy(trackedBeforeBatch = true),
                row(5, TrackLocallyResult.ADDED).copy(trackedBeforeBatch = true),
                row(6, TrackLocallyResult.FAILED).copy(trackedBeforeBatch = true),
            )
        }
        compose.onNodeWithText("3 titles complete · 1 title needs review").assertIsDisplayed()
        compose.onNodeWithText("1 newly tracked · 1 already tracked · 1 added to a group").assertIsDisplayed()
    }

    @Test
    fun failedGroupChoiceTakesPriorityOverPriorTracking() {
        val result = mutableStateOf(TrackLocallyResult.FAILED)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BatchRow(
                        row = row(1, result.value).copy(trackedBeforeBatch = true),
                        running = false,
                        sourceLabel = "Source",
                        onChooseGroup = {},
                        onInclude = {},
                        onFindOtherVersions = {},
                        onSkip = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Not added: something went wrong").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Already tracked").assertDoesNotExist()
        compose.runOnIdle { result.value = TrackLocallyResult.NEEDS_GROUP }
        compose.onNodeWithText("Not added: choose a group").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { result.value = TrackLocallyResult.NEEDS_STATUS }
        compose.onNodeWithText("Choose a tracking status to retry this title.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun allSkippedRowsOfferDoneAndReturnWithoutAWarning() {
        val state = mutableStateOf(TrackLocallyBatchScreenModel.State())
        openBatch(state)
        val done = compose.onNodeWithText("Done")
        done.assertDoesNotExist()

        val skipped = row(1L, null).copy(target = TrackLocallyTarget.Skip)
        compose.runOnIdle {
            state.value = state.value.copy(
                rows = listOf(skipped, skipped.copy(manga = skipped.manga.copy(id = 2L), result = TrackLocallyResult.SKIPPED)),
            )
        }
        val title = compose.onNodeWithText("Track locally (2)").fetchSemanticsNode()
        assertTrue(done.fetchSemanticsNode().boundsInRoot.top >= title.boundsInRoot.bottom)
        done.assertIsEnabled().performTouchInput { click() }
        compose.onNodeWithText("Leave without tracking?").assertDoesNotExist()
        compose.onNodeWithText("Open batch").assertIsDisplayed()
    }

    @Composable
    private fun Modifier.trackerFixture(): Modifier {
        if (System.getenv("KMK_BEST_VERSION_SCREENSHOT_DIR").isNullOrBlank()) return this
        return testTag(BEST_VERSION_FIXTURE).background(MaterialTheme.colorScheme.surface)
    }

    private fun tracker(serviceId: Long, label: String): Tracker = mockk {
        every { id } returns serviceId
        every { name } returns label
        every { isLoggedIn } returns true
        every { signInRevision } returns 1L
    }

    @Test
    fun narrowRowStacksDestinationBelowAccessibleTrackerTags() {
        val services = listOf(tracker(1, "MyAnimeList"), tracker(2, "AniList"))
        val group = GroupChoice("group", "Destination", emptyList(), 2, null, null, false)
        val item = TrackLocallyRow(
            Manga.create().copy(ogTitle = "Selected edition"),
            "Source A",
            matching = false,
            target = TrackLocallyTarget.Group(group),
        )
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(320.dp).trackerFixture().verticalScroll(rememberScrollState())) {
                    BatchRow(
                        row = item,
                        running = false,
                        sourceLabel = item.sourceLabel,
                        onChooseGroup = {},
                        onInclude = {},
                        onFindOtherVersions = {},
                        onSkip = {},
                        trackers = services,
                        linkedTrackers = setOf(1L),
                        hideCovers = true,
                    )
                }
            }
        }
        compose.onNodeWithContentDescription("MyAnimeList: linked").assertIsDisplayed()
        val lastTag = compose.onNodeWithContentDescription("AniList: not linked").fetchSemanticsNode()
        val destination = compose.onNodeWithText("Destination").fetchSemanticsNode()
        assertTrue(destination.boundsInRoot.top >= lastTag.boundsInRoot.bottom)
        compose.onNodeWithText("MyAnimeList").assertDoesNotExist()
        compose.exportBestVersionFixture("aggregator-tracker-tags-phone")
        for (label in listOf("Selected edition", "Destination")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label).performScrollTo()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            // Compose rounds measured sizes to physical pixels. Check actual line extents.
            val last = layout.lineCount - 1
            assertEquals(label, label.length, layout.getLineEnd(last))
            assertTrue(label, layout.getLineBottom(last) <= layout.size.height + 1f)
            for (line in 0..last) {
                assertFalse(label, layout.isLineEllipsized(line))
                val right = layout.getLineRight(line)
                assertTrue("$label ($right of ${layout.size.width})", right <= layout.size.width + 1f)
                assertTrue(label, layout.getLineLeft(line) >= -1f)
            }
        }
    }

    @Test
    fun directTrackerTagsOpenTheSelectedServiceAndDisableWhileBusy() {
        val services = listOf(tracker(1, "MyAnimeList"), tracker(2, "AniList"))
        val busy = mutableStateOf(false)
        val opened = mutableListOf<Long?>()
        val run = TrackerAutoLinker.Run(
            total = 2,
            done = 2,
            finished = true,
            failed = 1,
            ids = setOf(7L),
            revisions = mapOf(1L to 1L, 2L to 1L),
            failures = setOf(TrackerAutoLinker.Key(7, 2)),
        )
        compose.setContent {
            MaterialTheme {
                BatchRow(
                    row = TrackLocallyRow(Manga.create().copy(id = 7L, ogTitle = "Edition"), "Source", matching = false),
                    running = busy.value,
                    sourceLabel = "Source",
                    onChooseGroup = {},
                    onInclude = {},
                    onFindOtherVersions = {},
                    onSkip = {},
                    trackers = services,
                    onExternalTracking = { opened.add(it) },
                    linkRun = run,
                    hideCovers = true,
                )
            }
        }
        compose.onNodeWithContentDescription("Edition. MyAnimeList: not linked").performClick()
        val failed = compose.onNodeWithContentDescription("Edition. AniList: link failed")
        failed.performClick()
        compose.runOnIdle {
            assertEquals(listOf(1L, 2L), opened)
            busy.value = true
        }
        failed.assertIsNotEnabled()
    }

    @Test
    fun largeTextRowNamesEachAffectedServiceWithoutFlaggingOtherTitles() {
        val services = listOf(tracker(1, "MyAnimeList"), tracker(2, "AniList"))
        val run = TrackerAutoLinker.Run(
            total = 4,
            done = 4,
            finished = true,
            failed = 1,
            needsReview = 1,
            ids = setOf(7L, 8L),
            revisions = mapOf(1L to 1L, 2L to 1L),
            reviewKeys = setOf(TrackerAutoLinker.Key(7, 1)),
            failures = setOf(TrackerAutoLinker.Key(7, 2)),
        )
        val selected = mutableStateOf(7L)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                    BatchRow(
                        row = TrackLocallyRow(Manga.create().copy(id = selected.value, ogTitle = "Edition"), "Source", matching = false),
                        running = false,
                        sourceLabel = "Source",
                        onChooseGroup = {},
                        onInclude = {},
                        onFindOtherVersions = {},
                        onSkip = {},
                        trackers = services,
                        linkRun = run,
                    )
                }
            }
        }
        val statuses = listOf("MyAnimeList: check link", "AniList: link failed")
        for (status in statuses) {
            compose.onNodeWithContentDescription("Edition. $status").performScrollTo().assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(status, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse(status, layouts.single().hasVisualOverflow)
        }
        compose.runOnIdle { selected.value = 8L }
        for (status in statuses) compose.onNodeWithContentDescription("Edition. $status").assertDoesNotExist()
        compose.onNodeWithContentDescription("MyAnimeList: not linked").assertExists()
        compose.onNodeWithContentDescription("AniList: not linked").assertExists()
    }

    @Test
    fun reviewOverridesLinkedTagUntilTheReviewClears() {
        val services = listOf(tracker(1, "MyAnimeList"), tracker(2, "AniList"))
        val review = TrackerAutoLinker.Run(
            total = 2,
            done = 2,
            finished = true,
            needsReview = 1,
            ids = setOf(7L),
            revisions = mapOf(1L to 1L, 2L to 1L),
            reviewKeys = setOf(TrackerAutoLinker.Key(7, 1)),
        )
        val run = mutableStateOf(review)
        compose.setContent {
            MaterialTheme {
                TrackerLinkTags(services, setOf(1L, 2L), 7L, "Edition", run.value)
            }
        }

        val warning = compose.onNodeWithContentDescription("Edition. MyAnimeList: check link")
        val linked = compose.onNodeWithContentDescription("MyAnimeList: linked")
        warning.assertIsDisplayed()
        compose.onNodeWithText("MyAnimeList: check link", useUnmergedTree = true).assertIsDisplayed()
        linked.assertDoesNotExist()
        compose.onNodeWithContentDescription("AniList: linked").assertIsDisplayed()

        compose.runOnIdle { run.value = review.copy(needsReview = 0, reviewKeys = emptySet()) }
        warning.assertDoesNotExist()
        linked.assertIsDisplayed()
    }

    @Test
    fun trackerCardScopesCountsAndRetryToIncludedTitlesAndCurrentAccounts() {
        val services = listOf(tracker(1, "MyAnimeList"), tracker(2, "AniList"))
        val included = row(7, TrackLocallyResult.TRACKED)
        val ids = TrackLocallyBatchPolicy.externalIds(
            listOf(row(8, null).copy(target = TrackLocallyTarget.Skip), row(9, TrackLocallyResult.SKIPPED), included, included),
        )
        assertEquals(listOf(7L), ids)
        val finished = TrackerAutoLinker.Run(
            total = 2,
            done = 2,
            failed = 1,
            finished = true,
            needsReview = 1,
            ids = ids.toSet(),
            revisions = mapOf(1L to 1L, 2L to 1L),
            reviewKeys = setOf(TrackerAutoLinker.Key(7, 1)),
            failures = setOf(TrackerAutoLinker.Key(7, 2)),
        )
        val other = finished.copy(ids = setOf(42L))
        val run = mutableStateOf(other.copy(finished = false))
        var retries = 0
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(320.dp).trackerFixture().verticalScroll(rememberScrollState())) {
                    TrackerLinksCard(
                        trackers = services,
                        links = mapOf(8L to setOf(1L)),
                        mangaIds = ids,
                        tried = emptySet(),
                        run = run.value,
                        onLink = { error("Unexpected link") },
                        onTryAgain = { retries++ },
                        onOpenSettings = {},
                    )
                }
            }
        }
        val link = compose.onNodeWithText("Link on all trackers")
        val retry = compose.onNodeWithText("Try again")
        val review = compose.onNodeWithText("link needs review", substring = true)
        compose.onNodeWithText("MyAnimeList 0 of 1 linked").assertExists()
        compose.onNodeWithText("AniList 0 of 1 linked").assertExists()
        link.assertDoesNotExist()
        review.assertDoesNotExist()
        retry.assertDoesNotExist()
        compose.runOnIdle { run.value = other }
        compose.onNodeWithText("Links included titles on the accounts above.").assertExists()
        compose.exportBestVersionFixture("aggregator-tracker-card-phone")
        link.performScrollTo().assertIsEnabled()
        retry.assertDoesNotExist()
        compose.runOnIdle { run.value = finished.copy(revisions = mapOf(1L to 2L, 2L to 1L)) }
        retry.assertDoesNotExist()
        review.assertDoesNotExist()
        compose.runOnIdle { run.value = finished }
        link.assertDoesNotExist()
        review.assertExists()
        compose.onNodeWithText("1 failed link.").assertExists()
        retry.performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            run.value = finished.copy(failed = 0, failures = emptySet(), linked = 1)
        }
        review.assertExists()
        retry.assertDoesNotExist()
        link.assertDoesNotExist()
    }

    private fun openBatch(state: State<TrackLocallyBatchScreenModel.State>): () -> Unit {
        val batch = object : Screen() {
            @Composable
            override fun Content() {
                TrackLocallyBatchTopBar(state.value, key, onTrackAll = {})
            }
        }
        val caller = LaunchScreen("Open batch", batch)
        val root = LaunchScreen("Open caller", caller)
        lateinit var pressBack: () -> Unit
        compose.setContent {
            val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            SideEffect { pressBack = dispatcher::onBackPressed }
            MaterialTheme {
                Navigator(root) { navigator ->
                    key(navigator.lastItem.key) { navigator.lastItem.Content() }
                }
            }
        }
        compose.onNodeWithText("Open caller").performClick()
        compose.onNodeWithText("Open batch").performClick()

        return pressBack
    }

    private fun row(id: Long, result: TrackLocallyResult?): TrackLocallyRow =
        TrackLocallyRow(Manga.create().copy(id = id), "Source", matching = false, result = result)

    private class LaunchScreen(private val label: String, private val next: Screen) : Screen() {
        @Composable
        override fun Content() {
            val navigator = LocalNavigator.currentOrThrow
            TextButton(onClick = { navigator.push(next) }) { Text(label) }
        }
    }

    // KMK v0.9.0: a tracked manga in a group can still move to another group or leave it
    @Test
    fun trackedMangaInAGroupOffersMoveAndRemove() {
        val group = GroupChoice("group-1", "Wrong group", listOf("Wrong group"), 2, null, null, false)
        val tracked = TrackLocallyRow(
            Manga.create().copy(id = 5, ogTitle = "Nano Machine"),
            "Source A",
            matching = false,
            existingGroup = group,
            result = TrackLocallyResult.TRACKED,
        )
        val calls = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(411.dp)) {
                    BatchRow(
                        row = tracked,
                        running = false,
                        sourceLabel = "Source A",
                        onChooseGroup = { calls += "choose" },
                        onInclude = { calls += "include" },
                        onFindOtherVersions = {},
                        onSkip = { calls += "skip" },
                        onChangeGroup = { calls += "move" },
                        onRemoveFromGroup = { calls += "remove" },
                    )
                }
            }
        }

        compose.onNodeWithText("Tracked").assertIsDisplayed()
        compose.onNodeWithText("Already in Wrong group").assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(listOf("move"), calls) }

        compose.onNodeWithContentDescription("Actions for Nano Machine").assertIsEnabled().performClick()
        compose.onNodeWithText("Skip").assertDoesNotExist()
        compose.onNodeWithText("Remove from group").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("move", "remove"), calls) }

        compose.onNodeWithContentDescription("Actions for Nano Machine").performClick()
        compose.onNodeWithText("Move to another group").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("move", "remove", "move"), calls) }
    }
}

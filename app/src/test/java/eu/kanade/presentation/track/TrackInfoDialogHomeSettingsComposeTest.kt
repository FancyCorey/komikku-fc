package eu.kanade.presentation.track

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.inspector.WindowInspector
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.presentation.components.TRACKING_SHEET_DISMISS_FRACTION
import eu.kanade.tachiyomi.ui.manga.track.LocalTrackingRemovalDialog
import eu.kanade.tachiyomi.ui.manga.track.TrackItem
import eu.kanade.tachiyomi.ui.manga.track.TrackerEntry
import eu.kanade.test.DummyTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import java.io.File
import java.time.format.DateTimeFormatter

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h640dp-xxhdpi")
class TrackInfoDialogHomeSettingsComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun localRemovalRequiresConfirmationAndDisablesDuplicateSubmission() {
        var confirmations = 0
        val show = mutableStateOf(true)
        val busy = mutableStateOf(false)
        composeTestRule.setContent {
            if (show.value) {
                LocalTrackingRemovalDialog(
                    inProgress = busy.value,
                    onConfirm = {
                        confirmations++
                        busy.value = true
                    },
                    onDismiss = { show.value = false },
                )
            }
        }

        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.runOnIdle {
            assertEquals(0, confirmations)
            show.value = true
        }
        val confirm = composeTestRule.onNode(
            androidx.compose.ui.test.hasText("Remove local tracking") and
                androidx.compose.ui.test.hasClickAction(),
        )
        confirm.performClick()
        confirm.assertIsNotEnabled()
        composeTestRule.onNodeWithText("Cancel").assertIsNotEnabled()
        composeTestRule.runOnIdle { assertEquals(1, confirmations) }
    }

    @Test
    fun trackingSheetPhoneActions() = checkPhoneSheet("360dp")

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun trackingSheetNarrowPhoneLargeTextActions() = checkPhoneSheet("320dp-large-text")

    private fun checkPhoneSheet(size: String) {
        val work = LocalTrackedWork(
            id = "local-work", title = "A Long Manga Title with Several Tracked Editions", normalizedTitle = "a long manga title",
            status = LocalTrackedWorkStatus.READING, lastChapterSource = null, lastChapterNumber = 126.0, lastChapterUrl = null,
            lastChapterLabel = null, lastProgressAt = null, createdAt = 1L, updatedAt = 1L,
        )
        val track = Track(
            id = 1L, mangaId = 1L, trackerId = 2L, remoteId = 1L, libraryId = null, title = work.title,
            lastChapterRead = 126.0, totalChapters = 200, status = 1L, score = 8.0, remoteUrl = "",
            startDate = 1_735_732_800_000L, finishDate = 0L, private = false,
        )
        val entries = TrackerEntry.build(
            listOf(
                TrackItem(track, DummyTracker(2L, "Online tracker", supportsReadingDates = true)),
                TrackItem(null, DummyTracker(3L, "Second tracker")),
            ),
            work,
        )
        var versions = 0
        var groups = 0
        var dismissals = 0
        composeTestRule.setContent {
            AdaptiveSheet(onDismissRequest = { dismissals++ }) {
                TrackInfoDialogHome(
                    entries = entries, dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
                    onStatusClick = {}, onChapterClick = {}, onScoreClick = {}, onStartDateEdit = {}, onEndDateEdit = {},
                    onNewSearch = {}, onOpenInBrowser = {}, onRemoved = {}, onCopyLink = {}, onTogglePrivate = {}, onLocalClick = {},
                    onLocalOtherVersionsClick = { versions++ }, onMangaGroupClick = { groups++ },
                )
            }
        }
        composeTestRule.onNodeWithText("Your progress").assertIsDisplayed()
        fun capture(position: String) = composeTestRule.runOnIdle {
            val window = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 && it.height > 0 }
            saveWindows(listOf(window), "manga-tracking-$size-$position")
        }
        capture("top")
        repeat(3) { composeTestRule.onNode(hasScrollAction()).performTouchInput { swipeUp() } }
        capture("bottom")
        if (size == "320dp-large-text") {
            for (label in listOf("Score", "Find a different match", work.title)) {
                val layouts = mutableListOf<TextLayoutResult>()
                composeTestRule.onAllNodesWithText(label, useUnmergedTree = true)[0]
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
                val layout = layouts.single()
                val lastLine = layout.lineCount - 1
                assertEquals(label, label.length, layout.getLineEnd(lastLine))
                for (line in 0..lastLine) {
                    assertTrue(label, !layout.isLineEllipsized(line))
                    assertTrue("$label left", layout.getLineLeft(line) >= -1f)
                    assertTrue("$label right: ${layout.getLineRight(line)} of ${layout.size.width}", layout.getLineRight(line) <= layout.size.width + 1f)
                }
                assertTrue("$label height", layout.getLineBottom(lastLine) <= layout.size.height + 1f)
                if (label == "Score") assertEquals(1, layout.lineCount)
            }
        }
        composeTestRule.onNodeWithText("Track on other sources").assertIsDisplayed().performTouchInput { click() }
        composeTestRule.onNodeWithText("Manga group").assertIsDisplayed().performTouchInput { click() }
        composeTestRule.runOnIdle {
            assertEquals(1, versions)
            assertEquals(1, groups)
            assertEquals(0, dismissals)
        }
    }

    @Test
    fun releasingHalfwayDownTheTrackingListClosesThePhoneSheetOnce() {
        checkTrackingPull(onlineRows = 9, shouldClose = true)
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun halfwayPullWithLargeTextStillClosesTheSheet() {
        checkTrackingPull(onlineRows = 9, shouldClose = true)
    }

    @Test
    @Config(qualifiers = "en-rUS-w412dp-h880dp-xhdpi")
    fun aShorterTrackingSheetUsesItsOwnHeight() {
        checkTrackingPull(onlineRows = 1, shouldClose = true)
    }

    @Test
    fun aTrackerSubpageWithSwipeDisabledStaysOpen() {
        checkTrackingPull(onlineRows = 9, shouldClose = false, enableSwipe = false)
    }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1120dp-xhdpi")
    fun aCenteredTabletTrackingDialogStaysOpen() {
        checkTrackingPull(onlineRows = 1, shouldClose = false)
    }

    private fun checkTrackingPull(onlineRows: Int, shouldClose: Boolean, enableSwipe: Boolean = true) {
        val entries = TrackerEntry.build(
            List(onlineRows) {
                TrackItem(track(it + 2L).takeIf { onlineRows > 1 }, DummyTracker(it + 2L, "Online tracker $it", supportsReadingDates = true))
            },
            null,
        )
        var closed = 0
        composeTestRule.setContent {
            AdaptiveSheet(
                onDismissRequest = { closed++ },
                enableSwipeDismiss = enableSwipe,
                nestedDismissFraction = TRACKING_SHEET_DISMISS_FRACTION,
            ) {
                TrackInfoDialogHome(
                    entries = entries, dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
                    onStatusClick = {}, onChapterClick = {}, onScoreClick = {}, onStartDateEdit = {}, onEndDateEdit = {},
                    onNewSearch = {}, onOpenInBrowser = {}, onRemoved = {}, onCopyLink = {}, onTogglePrivate = {}, onLocalClick = {},
                )
            }
        }
        val list = composeTestRule.onNode(hasScrollAction())
        list.assertIsDisplayed()
        fun pull(start: Float, end: Float) {
            list.performTouchInput {
                down(Offset(center.x, height * start))
                for (step in 1..20) {
                    moveTo(Offset(center.x, height * (start + (end - start) * step / 20)), 32L)
                }
                // Pause so the distance alone must complete the gesture.
                advanceEventTime(180L)
                up()
            }
            composeTestRule.waitForIdle()
        }
        pull(0.2f, 0.3f)
        composeTestRule.runOnIdle { assertEquals("A small pull should snap back", 0, closed) }
        pull(0.2f, 0.55f)
        composeTestRule.runOnIdle { assertEquals("A partial pull should snap back", 0, closed) }
        list.performTouchInput {
            down(Offset(center.x, height * 0.2f))
            moveTo(Offset(center.x, height * 0.75f), 200L)
            moveTo(Offset(center.x, height * 0.35f), 200L)
            advanceEventTime(180L)
            up()
        }
        composeTestRule.runOnIdle { assertEquals("Reversing the drag should cancel dismissal", 0, closed) }
        if (onlineRows > 1) {
            pull(0.8f, 0.2f)
            pull(0.2f, 0.7f)
            composeTestRule.runOnIdle { assertEquals("Scrolling back through trackers should keep the sheet open", 0, closed) }
            pull(0.2f, 0.35f)
        }
        pull(0.2f, 0.7f)
        composeTestRule.runOnIdle { assertEquals("Halfway release", if (shouldClose) 1 else 0, closed) }
    }

    @Test
    fun untrackedLocalRowExposesSettingsWithoutStartingLocalTracking() {
        var localClicks = 0
        var settingsClicks = 0

        composeTestRule.setContent {
            TrackInfoDialogHome(
                entries = listOf(TrackerEntry.Local(work = null)),
                dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
                onStatusClick = {},
                onChapterClick = {},
                onScoreClick = {},
                onStartDateEdit = {},
                onEndDateEdit = {},
                onNewSearch = {},
                onOpenInBrowser = {},
                onRemoved = {},
                onCopyLink = {},
                onTogglePrivate = {},
                onLocalClick = { localClicks++ },
                onLocalSettingsClick = { settingsClicks++ },
            )
        }

        composeTestRule.onNodeWithText("Track locally").assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription("Settings")
            .assertIsDisplayed()
            .performClick()

        assertEquals("settings should be independently available for the empty Local row", 1, settingsClicks)
        assertEquals("opening settings must not create local work", 0, localClicks)
    }

    @Test
    fun trackedTitleAndStatusHaveSeparateTouchAndAccessibilityActions() {
        val work = LocalTrackedWork(
            id = "work-1",
            title = "Old work title",
            normalizedTitle = "old work title",
            status = LocalTrackedWorkStatus.READING,
            lastChapterSource = null,
            lastChapterNumber = null,
            lastChapterUrl = null,
            lastChapterLabel = null,
            lastProgressAt = null,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val displayedTitle = "Fixture Pair A Ãƒâ€šÃ‚Â· Alpha"
        var versionsClicks = 0
        var statusClicks = 0
        composeTestRule.setContent {
            TrackInfoDialogHome(
                entries = listOf(TrackerEntry.Local(work)),
                dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
                onStatusClick = {},
                onChapterClick = {},
                onScoreClick = {},
                onStartDateEdit = {},
                onEndDateEdit = {},
                onNewSearch = {},
                onOpenInBrowser = {},
                onRemoved = {},
                onCopyLink = {},
                onTogglePrivate = {},
                onLocalClick = { statusClicks++ },
                onLocalTitleClick = { versionsClicks++ },
                localTitle = displayedTitle,
            )
        }

        // KMK v0.9.0: the header says what this is ("Your progress"); the manga's own title is already on the screen behind it
        val title = composeTestRule.onNodeWithText("Your progress")
        val status = composeTestRule.onNodeWithText("Reading")
        title.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        status.assertIsDisplayed().assertHasClickAction()
        composeTestRule.onNodeWithText(work.title).assertDoesNotExist()
        composeTestRule.onNodeWithText(displayedTitle).assertDoesNotExist()
        assertEquals("View this manga's sources", title.fetchSemanticsNode().config[SemanticsActions.OnClick].label)

        fun assertClicks(versions: Int, statuses: Int) {
            composeTestRule.runOnIdle {
                assertEquals("versions action count", versions, versionsClicks)
                assertEquals("status action count", statuses, statusClicks)
            }
        }

        title.performTouchInput { click() }
        assertClicks(versions = 1, statuses = 0)
        status.performTouchInput { click() }
        assertClicks(versions = 1, statuses = 1)

        title.performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
        assertClicks(versions = 2, statuses = 1)
        status.performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
        assertClicks(versions = 2, statuses = 2)
    }

    /** Draws the [windows], a menu above its sheet for example, as they lie on the screen. */
    private fun saveWindows(windows: List<View>, name: String) {
        val bitmap = Bitmap.createBitmap(windows.first().width, windows.first().height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (window in windows) {
            val place = IntArray(2).also(window::getLocationOnScreen)
            canvas.save()
            canvas.translate(place[0].toFloat(), place[1].toFloat())
            window.draw(canvas)
            canvas.restore()
        }
        val directory = File("build/reports/roborazzi").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    private fun saveMenu(name: String) = composeTestRule.runOnIdle {
        saveWindows(WindowInspector.getGlobalWindowViews().filter { it.isShown && it.width > 0 && it.height > 0 }.takeLast(2), name)
    }

    private fun track(tracker: Long) = Track(
        id = tracker, mangaId = 1L, trackerId = tracker, remoteId = 1L, libraryId = null, title = "Match $tracker",
        lastChapterRead = 40.0, totalChapters = 0, status = 1L, score = 0.0, remoteUrl = "",
        startDate = 0L, finishDate = 0L, private = false,
    )

    private val local = LocalTrackedWork(
        id = "work", title = "Work", normalizedTitle = "work", status = LocalTrackedWorkStatus.READING, lastChapterSource = null,
        lastChapterNumber = 42.0, lastChapterUrl = null, lastChapterLabel = null, lastProgressAt = null, createdAt = 1L, updatedAt = 1L,
    )

    private fun top(text: String) = composeTestRule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

    private fun showSheet(linked: List<Long>, notLinked: List<Long>) {
        val items = linked.map { TrackItem(track(it), DummyTracker(it, "Tracker $it")) } +
            notLinked.map { TrackItem(null, DummyTracker(it, "Tracker $it")) }
        composeTestRule.setContent {
            AdaptiveSheet(onDismissRequest = {}) {
                TrackInfoDialogHome(
                    entries = TrackerEntry.build(items, local, first.value),
                    dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
                    onStatusClick = {}, onChapterClick = {}, onScoreClick = {}, onStartDateEdit = {}, onEndDateEdit = {},
                    onNewSearch = { searched += it.tracker.id }, onOpenInBrowser = {}, onRemoved = {}, onCopyLink = {},
                    onTogglePrivate = {}, onLocalClick = {},
                    onLocalReconcileClick = { opened += "sync" }, onLocalSettingsClick = { opened += "settings" },
                    onLocalRemoveClick = { opened += "remove" },
                    onEarlierValuesClick = { opened += "earlier" },
                    firstTrackerId = first.value,
                    onShowFirstChange = { item, show -> first.value = if (show) item.tracker.id else 0L },
                )
            }
        }
    }

    private val first = mutableStateOf(0L)
    private val searched = mutableListOf<Long>()
    private val opened = mutableListOf<String>()

    @Test
    fun yourProgressIsVisibleFirstAndTheSheetLeavesThePageVisible() {
        showSheet(linked = listOf(2L, 3L), notLinked = (4L..10L).toList())
        composeTestRule.onNodeWithText("Your progress").assertIsDisplayed()
        // Only helps before tracking starts
        composeTestRule.onNodeWithText("No account needed", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("42").assertIsDisplayed()
        assertTrue(top("Your progress") < top("Match 2"))
        val list = composeTestRule.onNode(hasScrollAction()).fetchSemanticsNode()
        assertTrue("${list.size.height}", list.size.height <= with(composeTestRule.density) { 487.dp.toPx() })
        // The seven services not added yet share lines, and each is still one tap
        composeTestRule.onNodeWithText("Tracker 10").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        composeTestRule.onNodeWithText("Tracker 4").performScrollTo()
        assertEquals(top("Tracker 4"), top("Tracker 5"))
        assertEquals(listOf(10L), searched)
    }

    @Test
    @Config(qualifiers = "en-rUS-w740dp-h360dp-land-xhdpi")
    fun aLowScreenGivesTheSheetItsWholeHeight() {
        showSheet(linked = listOf(2L, 3L), notLinked = listOf(4L))
        val list = composeTestRule.onNode(hasScrollAction()).fetchSemanticsNode()
        assertTrue("${list.size.height}", list.size.height > with(composeTestRule.density) { 290.dp.toPx() })
    }

    @Test
    fun showFirstMovesATrackerUpAndCanBeTakenBack() {
        showSheet(linked = listOf(2L, 3L), notLinked = emptyList())
        assertTrue(top("Match 2") < top("Match 3"))
        composeTestRule.onNodeWithContentDescription("More actions for Tracker 3").performScrollTo().performClick()
        saveMenu("manga-tracking-menu-tracker")
        composeTestRule.onNodeWithText("Show first").performClick()
        composeTestRule.waitForIdle()
        assertTrue(top("Your progress") < top("Match 3") && top("Match 3") < top("Match 2"))
        composeTestRule.onNodeWithContentDescription("More actions for Tracker 3").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Don’t show first").performClick()
        composeTestRule.waitForIdle()
        assertTrue(top("Match 2") < top("Match 3"))
        assertEquals(0L, first.value)
    }

    @Test
    fun oneTrackerHasNothingToMoveAhead() {
        showSheet(linked = listOf(2L), notLinked = listOf(3L))
        composeTestRule.onNodeWithContentDescription("More actions for Tracker 2").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Open in browser").assertIsDisplayed()
        composeTestRule.onNodeWithText("Show first").assertDoesNotExist()
    }

    @Test
    fun yourProgressMenuHoldsSyncSettingsAndRemove() {
        showSheet(linked = listOf(2L), notLinked = emptyList())
        for (label in listOf("Sync with your trackers", "Earlier values", "Local tracking settings", "Remove local tracking")) {
            composeTestRule.onNodeWithText(label).assertDoesNotExist()
            composeTestRule.onNodeWithContentDescription("More actions for Your progress").performClick()
            saveMenu("manga-tracking-menu-progress")
            composeTestRule.onNodeWithText(label).performClick()
        }
        assertEquals(listOf("sync", "earlier", "settings", "remove"), opened)
    }
}

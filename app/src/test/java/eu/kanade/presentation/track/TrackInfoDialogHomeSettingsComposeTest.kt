package eu.kanade.presentation.track

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.ui.manga.track.TrackerEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import java.time.format.DateTimeFormatter

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h640dp-xxhdpi")
class TrackInfoDialogHomeSettingsComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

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
        val displayedTitle = "Fixture Pair A · Alpha"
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

        val title = composeTestRule.onNodeWithText(displayedTitle)
        val status = composeTestRule.onNodeWithText("Reading")
        title.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        status.assertIsDisplayed().assertHasClickAction()
        composeTestRule.onNodeWithText(work.title).assertDoesNotExist()
        assertEquals("View tracked versions", title.fetchSemanticsNode().config[SemanticsActions.OnClick].label)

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
}

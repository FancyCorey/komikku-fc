package eu.kanade.presentation.manga.components

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.TimeZone

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
class LocalTrackingDateDialogsTest {

    @get:Rule
    val compose = createComposeRule()

    private val calendarDate = Instant.parse("2024-11-26T00:00:00Z").toEpochMilli()
    private val automaticStart = Instant.parse("2024-11-27T00:40:00Z").toEpochMilli()
    private val automaticFinish = Instant.parse("2024-11-25T16:40:00Z").toEpochMilli()
    private var saveLabel = ""
    private var startLabel = ""
    private var finishLabel = ""
    private var okLabel = ""

    @Test
    fun pickingAnotherCalendarDateKeepsItsDayAndStoresUtcMidnight() {
        val saved = editDetails(start = calendarDate) {
            compose.onNodeWithText("2024-11-26").assertIsDisplayed()
            compose.onNodeWithText(startLabel).performClick()
            compose.onNode(hasText("Monday, November 25, 2024") and hasClickAction())
                .assertIsDisplayed()
                .assertIsEnabled()
                .performClick()
            confirmDate("2024-11-25")
        }
        assertEquals(Instant.parse("2024-11-25T00:00:00Z").toEpochMilli(), saved.start)
    }

    @Test
    fun automaticStartUsesLocalDayAndReconfirmingKeepsItsInstant() {
        val saved = editDetails(start = automaticStart) {
            compose.onNodeWithText("2024-11-26").assertIsDisplayed()
            compose.onNodeWithText(startLabel).performClick()
            confirmDate("2024-11-26")
        }
        assertEquals(automaticStart, saved.start)
    }

    @Test
    fun sameDayFinishCanBeConfirmedWithoutMovingTheAutomaticStart() {
        val saved = editDetails(start = automaticStart) {
            compose.onNodeWithText(finishLabel).performClick()
            confirmDate("2024-11-26 • 2024-11-26")
        }
        assertEquals(SavedDetails(null, automaticStart, automaticStart), saved)
    }

    @Test
    fun sameDayStartCanBeConfirmedWithoutMovingTheAutomaticFinish() {
        val saved = editDetails(finish = automaticFinish, zone = "Asia/Tokyo") {
            compose.onNodeWithText(startLabel).performClick()
            confirmDate("2024-11-26 • 2024-11-26")
        }
        assertEquals(SavedDetails(null, automaticFinish, automaticFinish), saved)
    }

    @Test
    fun scoreOnlySaveRetainsBothRawValuesOfALegacyReversedPair() {
        val saved = editDetails(start = automaticStart, finish = calendarDate) {
            compose.onNodeWithText("2024-11-26 • 2024-11-26").assertIsDisplayed()
            compose.onNode(hasSetTextAction()).performTextReplacement("42")
        }
        assertEquals(SavedDetails(42.0, automaticStart, calendarDate), saved)
    }

    private fun confirmDate(display: String) {
        compose.onNodeWithText(saveLabel).assertDoesNotExist()
        compose.onNodeWithText(okLabel).assertIsEnabled().performClick()
        compose.onNodeWithText(display).assertIsDisplayed()
        compose.onNodeWithText(saveLabel).assertIsDisplayed()
    }

    private fun editDetails(
        start: Long? = null,
        finish: Long? = null,
        zone: String = "America/Jamaica",
        edit: () -> Unit,
    ): SavedDetails {
        val originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        try {
            val work = LocalTrackedWork(
                id = "work",
                title = "Work",
                normalizedTitle = "work",
                status = LocalTrackedWorkStatus.READING,
                lastChapterSource = null,
                lastChapterNumber = 2.5,
                lastChapterUrl = null,
                lastChapterLabel = null,
                lastProgressAt = null,
                startDate = start,
                finishDate = finish,
                createdAt = 1L,
                updatedAt = 1L,
            )
            val saved = mutableListOf<SavedDetails>()
            compose.setContent {
                val save = stringResource(MR.strings.action_save)
                val startDate = stringResource(MR.strings.track_started_reading_date)
                val finishDate = stringResource(MR.strings.track_finished_reading_date)
                val ok = stringResource(MR.strings.action_ok)
                SideEffect {
                    saveLabel = save
                    startLabel = startDate
                    finishLabel = finishDate
                    okLabel = ok
                }
                MaterialTheme {
                    LocalTrackDetailsEditor(
                        work = work,
                        dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
                        onSave = { score, startMillis, finishMillis -> saved.add(SavedDetails(score, startMillis, finishMillis)) },
                        onDismissRequest = {},
                        renderDialog = inlineLocalTrackingEditorDialog,
                    )
                }
            }
            compose.waitForIdle()
            edit()
            compose.onNodeWithText(saveLabel).performClick()
            return compose.runOnIdle { saved.single() }
        } finally {
            TimeZone.setDefault(originalTimeZone)
        }
    }

    private data class SavedDetails(val score: Double?, val start: Long?, val finish: Long?)
}

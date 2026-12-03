package eu.kanade.presentation.manga.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone

@RunWith(AndroidJUnit4::class)
class LocalTrackingDateDialogsDeviceTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val calendarDate = Instant.parse("2024-11-26T00:00:00Z").toEpochMilli()
    private val automaticStart = Instant.parse("2024-11-27T00:40:00Z").toEpochMilli()
    private val automaticFinish = Instant.parse("2024-11-25T16:40:00Z").toEpochMilli()
    private var saveLabel = ""
    private var startLabel = ""
    private var finishLabel = ""
    private var okLabel = ""

    @Test
    fun pickingAnotherCalendarDateKeepsItsDayAndStoresUtcMidnight() {
        val saved = editDetails(start = calendarDate, focus = LocalTrackDetailsFocus.START_DATE) {
            assertSelectedDate()
            dateCell("Monday, November 25, 2024")
                .assertIsDisplayed()
                .assertIsEnabled()
                .performClick()
            assertSelectedDate("Monday, November 25, 2024")
            confirmDate(startLabel)
        }
        assertEquals(SavedDetails(null, Instant.parse("2024-11-25T00:00:00Z").toEpochMilli(), null), saved)
    }

    @Test
    fun automaticStartUsesLocalDayAndReconfirmingKeepsItsInstant() {
        val saved = editDetails(start = automaticStart, focus = LocalTrackDetailsFocus.START_DATE) {
            assertSelectedDate()
            confirmDate(startLabel)
        }
        assertEquals(SavedDetails(null, automaticStart, null), saved)
    }

    @Test
    fun sameDayFinishCanBeConfirmedWithoutMovingTheAutomaticStart() {
        val saved = editDetails(start = automaticStart, focus = LocalTrackDetailsFocus.FINISH_DATE) {
            assertSelectedDate()
            confirmDate(finishLabel)
        }
        assertEquals(SavedDetails(null, automaticStart, automaticStart), saved)
    }

    @Test
    fun sameDayStartCanBeConfirmedWithoutMovingTheAutomaticFinish() {
        val saved = editDetails(finish = automaticFinish, zone = "Asia/Tokyo", focus = LocalTrackDetailsFocus.START_DATE) {
            assertSelectedDate()
            confirmDate(startLabel)
        }
        assertEquals(SavedDetails(null, automaticFinish, automaticFinish), saved)
    }

    @Test
    fun scoreOnlySaveRetainsBothRawValuesOfALegacyReversedPair() {
        val saved = editDetails(start = automaticStart, finish = calendarDate, focus = LocalTrackDetailsFocus.SCORE) {
            compose.onNodeWithText(startLabel).assertDoesNotExist()
            compose.onNodeWithText(finishLabel).assertDoesNotExist()
            compose.onNode(hasSetTextAction()).performTextReplacement("42")
            compose.onNodeWithText(saveLabel).assertIsDisplayed().assertIsEnabled().performClick()
        }
        assertEquals(SavedDetails(42.0, automaticStart, calendarDate), saved)
    }

    private fun dateCell(label: String) = compose.onNode(
        (hasText(label, substring = true) or hasContentDescription(label, substring = true)) and hasClickAction(),
    )

    private fun assertSelectedDate(label: String = "Tuesday, November 26, 2024") {
        dateCell(label).assertIsDisplayed().assertIsSelected()
    }

    private fun confirmDate(title: String) {
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.onNodeWithText(saveLabel).assertDoesNotExist()
        compose.onNodeWithText(okLabel).assertIsDisplayed().assertIsEnabled().performClick()
    }

    private fun editDetails(
        start: Long? = null,
        finish: Long? = null,
        zone: String = "America/Jamaica",
        focus: LocalTrackDetailsFocus,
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
            compose.setMeasuredTrackingDialogContent(Locale.US) {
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
                LocalTrackDetailsDialog(
                    work = work,
                    dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
                    focus = focus,
                    onSave = { score, startMillis, finishMillis -> saved.add(SavedDetails(score, startMillis, finishMillis)) },
                    onDismissRequest = {},
                )
            }
            compose.waitForIdle()
            edit()
            return compose.runOnIdle { saved.single() }
        } finally {
            TimeZone.setDefault(originalTimeZone)
        }
    }

    private data class SavedDetails(val score: Double?, val start: Long?, val finish: Long?)
}

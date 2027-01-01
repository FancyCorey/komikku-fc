package eu.kanade.presentation.track

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.ui.manga.track.TrackItem
import eu.kanade.tachiyomi.ui.manga.track.TrackingSyncPolicy.Value
import eu.kanade.test.DummyTracker
import exh.util.TrackWriteField
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.EarlierTrackingValue
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import java.time.format.DateTimeFormatter

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
class TrackingDialogsComposeTest {

    @get:Rule
    val compose = createComposeRule()

    private val day = 86_400_000L
    private val work = LocalTrackedWork(
        id = "work", title = "Work", normalizedTitle = "work", status = LocalTrackedWorkStatus.READING, lastChapterSource = null,
        lastChapterNumber = 42.0, lastChapterUrl = null, lastChapterLabel = null, lastProgressAt = null, startDate = 18_000 * day,
        createdAt = 1L, updatedAt = 1L,
    )

    private fun item(id: Long, name: String, chapter: Double = 42.0, start: Long = 0L) = TrackItem(
        Track(
            id = id, mangaId = 1L, trackerId = id, remoteId = id, libraryId = null, title = "T", lastChapterRead = chapter,
            totalChapters = 0, status = 1L, score = 0.0, remoteUrl = "", startDate = start, finishDate = 0L, private = false,
        ),
        DummyTracker(id, name, supportsReadingDates = true, val10PointScore = 0.0),
    )

    private val choices = mutableStateOf(emptyMap<TrackWriteField, Value>())
    private val skipped = mutableStateOf(emptySet<TrackWriteField>())
    private var updates = 0

    private fun showSync(items: List<TrackItem>, failed: Set<Long> = emptySet()) = compose.setContent {
        MaterialTheme {
            TrackingSyncDialog(
                work = work,
                entries = items,
                dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
                choices = choices.value,
                onChoose = { field, value -> choices.value = if (value == null) choices.value - field else choices.value + (field to value) },
                onUpdate = { updates++ },
                onDismissRequest = {},
                skipped = skipped.value,
                onSkip = { field, skip -> skipped.value = if (skip) skipped.value + field else skipped.value - field },
                failed = failed,
            )
        }
    }

    @Test
    fun whatIsFilledIsShownBeforeAnythingIsSent() {
        showSync(listOf(item(2L, "MyAnimeList", chapter = 40.0), item(3L, "Kitsu", start = 18_000 * day)))
        compose.onNodeWithText("40 → 42").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Not set → 2019-04-14").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Update").assertIsEnabled().performClick()
        assertEquals(1, updates)
    }

    @Test
    fun aDetailCanBeLeftOut() {
        showSync(listOf(item(2L, "MyAnimeList")))
        compose.onNodeWithText("Start date").assertIsOn().assertHeightIsAtLeast(48.dp).performClick().assertIsOff()
        compose.onNodeWithText("Update").assertIsNotEnabled()
    }

    @Test
    fun differentDatesStartAsLeaveThem() = chooseDate()

    @Test
    @Config(fontScale = 2f)
    fun largestTextKeepsEveryChoiceReachable() = chooseDate()

    private fun chooseDate() {
        showSync(listOf(item(2L, "MyAnimeList", start = 19_000 * day)))
        compose.onNodeWithText("Leave them as they are").performScrollTo().assertIsSelected().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Update").assertIsNotEnabled()
        compose.onNodeWithText("This device").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2022-01-08").performScrollTo().performClick().assertIsSelected()
        assertEquals(mapOf<Any, Any>(TrackWriteField.START_DATE to Value.Day(19_000 * day)), choices.value)
        compose.onNodeWithText("Update").assertIsEnabled()
    }

    @Test
    fun aFailureNamesTheTracker() {
        showSync(listOf(item(2L, "MyAnimeList")), failed = setOf(2L))
        compose.onNodeWithText("Not updated: MyAnimeList").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertIsEnabled()
    }

    @Test
    fun matchingTrackersOnlyNeedClosing() {
        showSync(listOf(item(2L, "MyAnimeList", start = 18_000 * day)))
        compose.onNodeWithText("Everything matches.").assertIsDisplayed()
        compose.onNodeWithText("Update").assertDoesNotExist()
        compose.onNodeWithText("OK").assertIsDisplayed()
    }

    @Test
    fun earlierValuesSayWhatWhereAndWhen() {
        val restored = mutableListOf<EarlierTrackingValue>()
        val values = listOf(
            EarlierTrackingValue(2L, 2L, EarlierTrackingValue.Field.START_DATE, "${18_000 * day}", 20_000 * day),
            EarlierTrackingValue(null, null, EarlierTrackingValue.Field.SCORE, "80.0", 20_000 * day),
            EarlierTrackingValue(null, null, EarlierTrackingValue.Field.STATUS, "PLANNED", 20_000 * day),
        )
        val shown = mutableStateOf<List<EarlierTrackingValue>?>(values)
        compose.setContent {
            MaterialTheme {
                EarlierTrackingValuesDialog(
                    values = shown.value,
                    entries = listOf(item(2L, "MyAnimeList")),
                    dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
                    inProgress = false,
                    onRestore = { restored += it },
                    onDismissRequest = {},
                )
            }
        }
        compose.onNodeWithText("Start date · MyAnimeList").assertIsDisplayed()
        compose.onNodeWithText("2019-04-14, replaced 2024-10-04").assertIsDisplayed()
        compose.onNodeWithText("Score · This device").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("80, replaced 2024-10-04").assertIsDisplayed()
        compose.onAllNodesWithText("Restore")[1].performScrollTo().performClick()
        assertEquals(listOf(values[1]), restored)

        compose.runOnIdle { shown.value = emptyList() }
        compose.onNodeWithText("No tracking details have been replaced.").assertIsDisplayed()
    }
}

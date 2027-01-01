package exh.recs.links

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.more.settings.widget.TrackingPreferenceWidget
import eu.kanade.presentation.track.TrackInfoDialogHome
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.ui.manga.track.TrackItem
import eu.kanade.tachiyomi.ui.manga.track.TrackerEntry
import eu.kanade.test.DummyTracker
import exh.recs.bestversion.BEST_VERSION_FIXTURE
import exh.recs.bestversion.exportBestVersionFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import java.time.format.DateTimeFormatter

/** The tracking pages as they look and respond with every tracker signed in. No accounts or network. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
class EveryTrackerSignedInComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private fun service(id: Long, name: String, logo: Int) =
        DummyTracker(id, name, supportsReadingDates = true, isLoggedIn = true, valLogo = logo)

    private val linkable = listOf(
        service(1, "MyAnimeList", R.drawable.brand_myanimelist),
        service(2, "AniList", R.drawable.brand_anilist),
        service(3, "Kitsu", R.drawable.brand_kitsu),
        service(4, "Shikimori", R.drawable.brand_shikimori),
        service(5, "Bangumi", R.drawable.brand_bangumi),
        service(7, "MangaUpdates", R.drawable.brand_mangaupdates),
        service(11, "MangaBaka", R.drawable.brand_mangabaka),
        service(12, "Comick", R.drawable.brand_comick),
    )
    private val everyTracker = linkable + listOf(
        service(60, "MDList", R.drawable.brand_mangadex),
        service(6, "Komga", R.drawable.brand_komga),
        service(8, "Kavita", R.drawable.brand_kavita),
        service(9, "Suwayomi", R.drawable.brand_suwayomi),
    )

    @Composable
    private fun Page(content: @Composable () -> Unit) {
        MaterialTheme {
            Column(
                Modifier.fillMaxWidth().testTag(BEST_VERSION_FIXTURE).background(MaterialTheme.colorScheme.surface)
                    .verticalScroll(rememberScrollState()),
            ) { content() }
        }
    }

    private val titles = listOf(
        "Solo Farming in the Tower",
        "A Very Long Manga Title That Needs More Than One Line to Read",
        "Second Edition",
        "Kiss",
        "Last One",
    )

    private var opened: Pair<Long, Long?>? = null

    @Composable
    private fun TrackLocally(services: List<Tracker>, rows: Int = titles.size) {
        val links = titles.indices.associate { index -> index + 1L to services.filterIndexed { i, _ -> i % (index + 2) == 0 }.mapTo(HashSet()) { it.id } }
        TrackerLinksCard(services, links, links.keys.toList(), emptySet(), null, {}, {}, {})
        titles.take(rows).forEachIndexed { index, title ->
            val row = TrackLocallyRow(
                Manga.create().copy(id = index + 1L, source = 1L, ogTitle = title),
                "Source ${index + 1}",
                matching = false,
                matches = GroupMatches(emptyList(), emptyList(), emptyList(), null),
            )
            BatchRow(
                row = row,
                running = false,
                sourceLabel = row.sourceLabel,
                onChooseGroup = {},
                onInclude = {},
                onFindOtherVersions = {},
                onSkip = {},
                onExternalTracking = { opened = row.manga.id to it },
                trackers = services,
                linkedTrackers = links.getValue(row.manga.id),
                hideCovers = true,
            ) {
                BatchRecoveryActions(row, busy = false, onFindGroup = {}, onFindOtherVersions = {})
            }
        }
    }

    private fun checkTrackLocally(name: String) {
        compose.setContent { Page { TrackLocally(linkable) } }
        compose.exportBestVersionFixture(name)
        for (service in linkable) {
            // Every tag stays large enough to tap and opens its own tracker
            compose.onNodeWithContentDescription("${titles.last()}. ${service.name}: ", substring = true)
                .performScrollTo().assertIsDisplayed().assertHasClickAction()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(24.dp)
                .performClick()
            compose.runOnIdle { assertEquals(titles.size.toLong() to service.id, opened) }
        }
    }

    @Test
    fun trackLocallyOnAPhone() = checkTrackLocally("every-tracker-track-locally-phone")

    @Test
    @Config(qualifiers = "en-rUS-w1280dp-h800dp-land-xhdpi")
    fun trackLocallyOnATablet() = checkTrackLocally("every-tracker-track-locally-tablet")

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h740dp-xhdpi", fontScale = 2f)
    fun trackLocallyWithLargeText() = checkTrackLocally("every-tracker-track-locally-large-text")

    @Test
    @Config(qualifiers = "en-rUS-w1000dp-h700dp-land-xhdpi")
    fun wideRowKeepsGroupActionsWithTheDestinationAndApartFromTrackerTags() {
        val ungrouped = TrackLocallyRow(
            Manga.create().copy(id = 8, source = 1L, ogTitle = "Selected edition"),
            "Source A",
            matching = false,
            matches = GroupMatches(emptyList(), emptyList(), emptyList(), null),
        )
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(900.dp).testTag(BEST_VERSION_FIXTURE).background(MaterialTheme.colorScheme.surface)) {
                    BatchRow(
                        row = ungrouped,
                        running = false,
                        sourceLabel = "Source A",
                        onChooseGroup = {},
                        onInclude = {},
                        onFindOtherVersions = {},
                        onSkip = {},
                        trackers = linkable.take(2),
                    ) {
                        BatchRecoveryActions(ungrouped, busy = false, onFindGroup = {}, onFindOtherVersions = {})
                    }
                }
            }
        }
        compose.exportBestVersionFixture("track-locally-group-actions-wide")
        fun bounds(text: String) = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val lastTag = compose.onNodeWithContentDescription("AniList: not linked").fetchSemanticsNode().boundsInRoot
        val destination = bounds("Not in a group")
        for (action in listOf("Find group", "Create a group")) {
            assertTrue(action, bounds(action).left >= destination.left - 1f && bounds(action).left > lastTag.right)
            assertTrue(action, bounds(action).top >= destination.bottom)
        }
    }

    private fun sheetEntries(services: List<Tracker>, isLinked: (Int) -> Boolean = { it % 3 != 2 }): List<TrackerEntry> {
        val work = LocalTrackedWork(
            id = "work", title = titles[0], normalizedTitle = "solo", status = LocalTrackedWorkStatus.READING,
            lastChapterSource = null, lastChapterNumber = 126.0, lastChapterUrl = null, lastChapterLabel = null,
            lastProgressAt = null, createdAt = 1L, updatedAt = 1L,
        )
        return TrackerEntry.build(
            services.mapIndexed { index, service ->
                val track = Track(
                    id = index + 1L, mangaId = 1L, trackerId = service.id, remoteId = 1L, libraryId = null, title = titles[0],
                    lastChapterRead = 126.0, totalChapters = 200, status = 1L, score = 8.0, remoteUrl = "",
                    startDate = 1_735_732_800_000L, finishDate = 0L, private = false,
                )
                TrackItem(track.takeIf { isLinked(index) }, service)
            },
            work,
        )
    }

    @Composable
    private fun Sheet(entries: List<TrackerEntry>) = TrackInfoDialogHome(
        entries = entries, dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
        onStatusClick = {}, onChapterClick = {}, onScoreClick = {}, onStartDateEdit = {}, onEndDateEdit = {},
        onNewSearch = {}, onOpenInBrowser = {}, onRemoved = {}, onCopyLink = {}, onTogglePrivate = {}, onLocalClick = {},
        onMangaGroupClick = {},
    )

    private fun checkSheet(name: String, isLinked: (Int) -> Boolean = { it % 3 != 2 }) {
        val entries = sheetEntries(everyTracker, isLinked)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.testTag(BEST_VERSION_FIXTURE).background(MaterialTheme.colorScheme.surface)) { Sheet(entries) }
            }
        }
        compose.exportBestVersionFixture("$name-top")
        for ((index, service) in everyTracker.withIndex()) {
            // Services not added yet are buttons with their name
            val node = if (isLinked(index)) compose.onNodeWithContentDescription(service.name) else compose.onNodeWithText(service.name)
            node.performScrollTo().assertIsDisplayed()
        }
        compose.exportBestVersionFixture("$name-bottom")
    }

    @Test
    fun trackingSheetWithMostTrackersNotAdded() = checkSheet("every-tracker-sheet-two-linked") { it < 2 }

    @Test
    fun trackingSheetOnAPhone() = checkSheet("every-tracker-sheet-phone")

    @Test
    @Config(qualifiers = "en-rUS-w600dp-h800dp-xhdpi")
    fun trackingSheetOnATablet() = checkSheet("every-tracker-sheet-tablet")

    @Test
    fun trackingSettingsOnAPhone() {
        compose.setContent { Page { everyTracker.forEach { TrackingPreferenceWidget(tracker = it, checked = true) } } }
        compose.exportBestVersionFixture("every-tracker-settings-phone")
        compose.onNodeWithContentDescription(everyTracker.last().name).performScrollTo().assertIsDisplayed()
    }
}

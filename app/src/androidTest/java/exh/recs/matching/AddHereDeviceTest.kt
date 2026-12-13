package exh.recs.matching

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.presentation.theme.TachiyomiTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.repository.TasteRepository
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AddHereDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun addHerePersistsGroupAndTrackingWhenMatcherReopens() = checkAddHere(alreadyTracked = false)

    @Test
    fun addHerePreservesExistingLocalTrackingWhenMatcherReopens() = checkAddHere(alreadyTracked = true)

    private fun checkAddHere(alreadyTracked: Boolean) {
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        val manga = Injekt.get<MangaRepository>()
        val taste = Injekt.get<TasteRepository>()
        val tracking = Injekt.get<LocalTrackerRepository>()
        val group = UUID.randomUUID().toString()
        val title = "Matcher check $group"
        val url = "/device-check/$group"
        val original = CrossSourceRecordKey(930000000000000001L, url)
        val edition = CrossSourceRecordKey(930000000000000002L, url)
        val now = System.currentTimeMillis()
        val autoLink = Injekt.get<TrackPreferences>().autoLinkExternalTrackersFromLocalTracking()
        val wasAutoLinkEnabled = autoLink.get()
        val open = mutableStateOf(true)
        val saved = runBlocking {
            manga.insertNetworkManga(
                listOf(Manga.create().copy(source = original.source, url = url, ogTitle = title, initialized = true)),
                updateInfo = false,
            ).single()
        }
        try {
            // This UI test uses the preserved profile without contacting its signed-in trackers.
            autoLink.set(false)
            val existingWork = LocalTrackedWork(
                id = group,
                title = title,
                normalizedTitle = title.lowercase(java.util.Locale.ROOT),
                status = LocalTrackedWorkStatus.READING,
                lastChapterSource = original.source,
                lastChapterNumber = 12.0,
                lastChapterUrl = "$url/12",
                lastChapterLabel = "Chapter 12",
                lastProgressAt = now,
                createdAt = now,
                updatedAt = now,
            )
            runBlocking {
                taste.upsertCrossSourceMangaLinks(listOf(CrossSourceMangaLink(edition.source, url, group, title, now, now)))
                assertNull(tracking.getWorkIdBySourceUrl(original.source, url))
                if (alreadyTracked) {
                    val source = LocalTrackedWorkSource(
                        workId = existingWork.id,
                        source = original.source,
                        url = url,
                        title = title,
                        confidence = 100,
                        confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                        createdAt = now,
                        updatedAt = now,
                    )
                    tracking.migrateSourceRelationship(source, null, existingWork)
                }
            }
            val mode = CrossExtensionMatchMode.LocalTracking(LocalTrackedWorkStatus.READING)
            compose.setContent {
                TachiyomiTheme {
                    if (open.value) Navigator(CrossExtensionMatchScreen.fromMode(saved.id, mode))
                }
            }
            compose.waitUntil(30_000) { compose.onAllNodesWithText("Add here").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Add here").performClick()
            compose.waitUntil(30_000) {
                compose.onAllNodesWithText("Added to $title", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.runOnIdle { open.value = false }
            compose.waitForIdle()
            compose.runOnIdle { open.value = true }
            compose.waitUntil(30_000) {
                compose.onAllNodesWithText("Track on other sources", ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
            }
            runBlocking {
                assertEquals(group, taste.getCrossSourceMangaLinkBySourceUrl(original.source, url)?.groupId)
                val workId = tracking.getWorkIdBySourceUrl(original.source, url)
                assertNotNull(workId)
                val work = tracking.getWork(requireNotNull(workId))
                assertEquals(LocalTrackedWorkStatus.READING, work?.status)
                if (alreadyTracked) {
                    assertEquals(existingWork.id, workId)
                    assertEquals(existingWork.lastChapterNumber, work?.lastChapterNumber)
                }
            }
        } finally {
            autoLink.set(wasAutoLinkEnabled)
            compose.runOnIdle { open.value = false }
            compose.waitForIdle()
            runBlocking {
                val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(original, edition)
                taste.getCrossSourceIdentityDecision(pair)?.let { taste.replaceCrossSourceIdentityDecision(it, null) }
                taste.deleteCrossSourceMangaLinksByGroupId(group)
                taste.deleteCrossSourceGroupPrimary(group)
                tracking.getWorkIdBySourceUrl(original.source, url)?.let { tracking.deleteWork(it) }
                manga.deleteManga(saved.id)
            }
        }
    }
}

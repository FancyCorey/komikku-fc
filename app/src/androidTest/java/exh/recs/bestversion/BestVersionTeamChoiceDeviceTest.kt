package exh.recs.bestversion

import android.os.Build
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.source.model.SChapter
import exh.recs.matching.MangaIdentityKey
import exh.recs.matching.SameMangaCandidateResult
import kotlinx.collections.immutable.persistentMapOf
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.StubSource

/**
 * KMK 0.9.6: Best Version on a device with synthetic data. One source has two releases of chapter 42 from
 * different teams: the comparison must ask for a version, the picker must open at chapter 42 and name both
 * teams, and the chosen release is the one that opens.
 */
@RunWith(AndroidJUnit4::class)
class BestVersionTeamChoiceDeviceTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun guard() {
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(context.packageName == "app.komikku.dev")
    }

    @Test
    fun twoReleasesOfOneChapterAskForATeamAndOpenTheChosenRelease() {
        val origin = manga(1, 10)
        val match = manga(2, 20)
        val northStar = chapter("/42-north-star", 42f, "North Star")
        val flame = chapter("/42-flame", 42f, "Flame")
        val chapters = (120 downTo 1).filter { it != 42 }.map { chapter("/$it", it.toFloat(), "North Star") } +
            listOf(northStar, flame)
        var state by mutableStateOf(
            BestVersionCompareScreenModel.State(
                originManga = origin,
                candidates = persistentMapOf(StubSource(20, "en", "Source B") to SameMangaCandidateResult.Success(listOf(match))),
                selectedKeys = setOf(match.key),
                selectedChapterNumber = 42.0,
                candidateChapters = persistentMapOf(
                    origin.key to CandidateChapterState.Unavailable,
                    match.key to CandidateChapterState.Available(northStar, chapters.size),
                ),
                candidateChapterLists = persistentMapOf(match.key to chapters),
            ),
        )
        var opened: SChapter? = null
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    SelectChapterContent(
                        state = state,
                        sourceName = { if (it == 10L) "Source A" else "Source B" },
                        languageLabel = { "English" },
                        onStartPreview = null,
                        onPreview = {},
                        onRead = { _, chapter -> opened = chapter },
                        onMigrate = null,
                        onReviewMatches = {},
                        onChooseComparisonChapter = {},
                        onSelectManualChapter = { key, chapter ->
                            state = state.copy(
                                candidateChapters = state.candidateChapters.put(
                                    key,
                                    CandidateChapterState.Available(chapter, chapters.size, ChapterMatchDisclosure.Manual),
                                ),
                            )
                        },
                        onRetryFailedChapterLoads = {},
                    )
                }
            }
        }
        val read = context.getString(R.string.kmk_compare_read_named, "Chapter 42")

        // Two releases match chapter 42, so nothing opens until a version is chosen.
        compose.onNodeWithText(read).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.kmk_compare_pick_version)).performClick()

        // The picker opens at chapter 42 (no scrolling through 120 chapters) and names both teams.
        val of2 = { position: Int -> context.getString(R.string.kmk_compare_edition_number, position, 2) }
        compose.onNodeWithText("North Star · ${of2(1)}", substring = true, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Flame · ${of2(2)}", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()

        // The chosen team is shown and is the release that opens.
        compose.onNodeWithText("Flame", substring = true).assertIsDisplayed()
        compose.onNodeWithText(read).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(flame.url, opened?.url) }

        // Reopening the picker marks the chosen release.
        compose.onNodeWithText(context.getString(R.string.kmk_compare_change_chapter)).performClick()
        compose.onNodeWithText(
            "Flame · ${of2(2)} · ${context.getString(R.string.kmk_compare_selected)}",
            useUnmergedTree = true,
        ).assertIsDisplayed()
    }

    private val Manga.key get() = MangaIdentityKey(source, url)

    private fun manga(id: Long, source: Long) =
        Manga.create().copy(id = id, source = source, ogTitle = "The Paper Lantern", url = "/$id")

    private fun chapter(address: String, number: Float, team: String) = SChapter.create().apply {
        url = address
        name = "Chapter ${number.toInt()}"
        chapter_number = number
        scanlator = team
    }
}

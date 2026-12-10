package exh.recs.bestversion

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.model.SChapter
import exh.recs.links.GroupingFixtureCoverShadow
import exh.recs.matching.MangaIdentityKey
import exh.recs.matching.SameMangaCandidateResult
import exh.util.FakePreferenceStore
import kotlinx.collections.immutable.persistentMapOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.StubSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.io.File

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "w360dp-h780dp",
    shadows = [GroupingFixtureCoverShadow::class],
)
class BestVersionResultsComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var previousBindings: InjektScope

    @Before
    fun setUpCoverPreferences() {
        previousBindings = Injekt
        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton(SourcePreferences(FakePreferenceStore()))
    }

    @After
    fun restoreCoverPreferences() {
        Injekt = previousBindings
    }

    @Test
    fun showsDirectReadOnlyForResolvedEdition() = render("best-version-comparison-phone")

    @Test
    @Config(qualifiers = "w800dp-h780dp")
    fun showsComparisonResultsOnTablet() = render("best-version-comparison-tablet")

    private fun render(screenshot: String) {
        val current = manga(1, 10)
        val match = manga(2, 20)
        val near = manga(3, 30)
        val exactChapter = chapter("/24", "Chapter 24", 24f)
        val otherChapter = chapter("/23", "Chapter 23", 23f)
        val state = BestVersionCompareScreenModel.State(
            originManga = current,
            candidates = persistentMapOf(
                StubSource(20, "en", "Source B") to SameMangaCandidateResult.Success(listOf(match)),
                StubSource(30, "en", "Source C") to SameMangaCandidateResult.Success(listOf(near)),
            ),
            selectedKeys = setOf(match.key, near.key),
            selectedChapterNumber = 24.0,
            candidateChapters = persistentMapOf(
                current.key to CandidateChapterState.Unavailable,
                match.key to CandidateChapterState.Available(exactChapter, 1),
                near.key to CandidateChapterState.Available(
                    otherChapter,
                    1,
                    ChapterMatchDisclosure.Nearest(24.0, 23.0),
                ),
            ),
            candidateChapterLists = persistentMapOf(near.key to listOf(otherChapter)),
        )
        var readFrom = 0L
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    SelectChapterContent(
                        state = state,
                        sourceName = {
                            if (it == 10L) {
                                "Source A"
                            } else if (it == 20L) {
                                "Source B"
                            } else {
                                "Source C"
                            }
                        },
                        languageLabel = { "English" },
                        onStartPreview = null,
                        onPreview = {},
                        onRead = { manga, _ -> readFrom = manga.id },
                        onMigrate = null,
                        onReviewMatches = {},
                        onChooseComparisonChapter = {},
                        onSelectManualChapter = { _, _ -> },
                        onRetryFailedChapterLoads = {},
                    )
                }
            }
        }
        val source = compose.onNodeWithText("Source B").getUnclippedBoundsInRoot()
        val chapter = compose.onNodeWithText("Chapter 24 · English · North Star").getUnclippedBoundsInRoot()
        val preview = compose.onNodeWithText("Preview").getUnclippedBoundsInRoot()
        assertTrue("Chapter details need visual separation from the edition header", chapter.top - source.bottom >= 8.dp)
        assertTrue("Actions need visual separation from chapter details", preview.top - chapter.bottom >= 8.dp)
        compose.onNodeWithText("Read Chapter 24").assertIsDisplayed().performClick()
        assertEquals(match.id, readFrom)
        compose.onNodeWithText("Read Chapter 23").assertDoesNotExist()
        compose.runOnIdle {
            val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 && it.height > 0 }
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val directory = File("build/reports/roborazzi").apply { mkdirs() }
            File(directory, "$screenshot.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
    }

    private val Manga.key get() = MangaIdentityKey(source, url)

    private fun manga(id: Long, source: Long) =
        Manga.create().copy(id = id, source = source, ogTitle = "The Paper Lantern", url = "/$id")

    private fun chapter(address: String, label: String, number: Float) = SChapter.create().apply {
        url = address
        name = label
        chapter_number = number
        scanlator = "North Star"
    }
}

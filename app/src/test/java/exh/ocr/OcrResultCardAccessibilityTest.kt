package exh.ocr

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w960dp-h720dp-xhdpi")
class OcrResultCardAccessibilityTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun resultMenusIdentifyThePageAndCanBeActivatedIndependentlyOfOpeningTheHit() {
        val first = OcrSearchResult(
            indexedPageId = 10L,
            mangaId = 20L,
            mangaTitle = "Example",
            sourceId = 30L,
            sourceName = null,
            chapterId = 40L,
            chapterName = "Chapter One",
            pageIndex = 0,
            snippet = "result text",
            matchType = OcrMatchType.EXACT,
            matchedWords = listOf("result"),
            missingWords = emptyList(),
            matchScore = 1.0,
        )
        val hits = listOf(first, first.copy(indexedPageId = 11L, pageIndex = 1))
        val opened = mutableListOf<Long>()
        val requestedClear = mutableListOf<Long>()
        compose.setContent {
            MaterialTheme {
                Column {
                    hits.forEach { hit ->
                        OcrResultCard(
                            result = hit,
                            canOpen = true,
                            onClick = { opened += hit.indexedPageId },
                            onClearChapter = { requestedClear += hit.indexedPageId },
                            onClearManga = {},
                        )
                    }
                }
            }
        }

        compose.onNodeWithContentDescription("More actions for Example, Chapter One, Page 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("More actions for Example, Chapter One, Page 2").assertIsDisplayed().performClick()
        compose.onNodeWithText("Clear searchable text for this chapter").performClick()
        compose.runOnIdle {
            assertEquals(listOf(11L), requestedClear)
            assertEquals(emptyList<Long>(), opened)
        }
        compose.onNodeWithText("Page 1").performClick()
        compose.runOnIdle { assertEquals(listOf(10L), opened) }
    }
}

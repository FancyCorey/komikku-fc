package eu.kanade.presentation.manga

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.manga.components.HiddenChaptersDialog
import kotlinx.collections.immutable.toImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.chapter.model.Chapter

@RunWith(AndroidJUnit4::class)
@Config(sdk = [30], application = Application::class)
class HiddenChaptersComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun tappingAChapterShowsItAgainAndTheWindowClosesWithTheLastOne() {
        var chapters by mutableStateOf(
            listOf(
                Chapter.create().copy(id = 1, name = "Notice", scanlator = "Group"),
                Chapter.create().copy(id = 2, name = "Wrong upload"),
            ),
        )
        var closed = false
        compose.setContent {
            HiddenChaptersDialog(
                chapters = chapters.toImmutableList(),
                onDismissRequest = { closed = true },
                onShow = { shown -> chapters = chapters - shown.toSet() },
            )
        }
        compose.onNodeWithText("Group").assertExists()
        compose.onNodeWithText("Notice").performClick()
        compose.onNodeWithText("Notice").assertDoesNotExist()
        compose.runOnIdle { assertEquals(false, closed) }
        compose.onNodeWithText("Show all").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }
}

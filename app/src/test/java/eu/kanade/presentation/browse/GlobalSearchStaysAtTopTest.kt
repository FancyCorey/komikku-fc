package eu.kanade.presentation.browse

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchItemResult
import exh.util.EvaluationModeFormatter
import exh.util.LocalEvaluationMode
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.toImmutableMap
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Sources with results sort to the top while others still load. They have to come into view there, not above it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [30], application = Application::class)
class GlobalSearchStaysAtTopTest {
    @get:Rule
    val compose = createComposeRule()

    private val sources = (1L..20L).map { id ->
        mockk<Source> {
            every { this@mockk.id } returns id
            every { name } returns "Source $id"
            every { lang } returns "en"
        }
    }

    @Test
    fun aSourceThatMovesToTheTopComesIntoView() {
        var order by mutableStateOf(sources)
        var alsoSearched by mutableStateOf(emptyList<String>())
        compose.setContent {
            // Source labels need no extension manager in this mode
            CompositionLocalProvider(LocalEvaluationMode provides true) {
                GlobalSearchContent(
                    items = order.associateWith { SearchItemResult.Loading }.toImmutableMap(),
                    contentPadding = PaddingValues(),
                    getManga = { remember { mutableStateOf(it) } },
                    onClickSource = {},
                    onClickItem = {},
                    onLongClickItem = {},
                    selection = emptyList(),
                    alsoSearched = alsoSearched,
                )
            }
        }
        compose.onNodeWithText(EvaluationModeFormatter.sourceLabel(1)).assertIsDisplayed()

        compose.runOnIdle {
            order = listOf(sources.last()) + sources.dropLast(1)
            alsoSearched = listOf("Other name")
        }

        compose.onNodeWithText(EvaluationModeFormatter.sourceLabel(20)).assertIsDisplayed()
        compose.onNodeWithText("Other name", substring = true).assertIsDisplayed()
    }
}

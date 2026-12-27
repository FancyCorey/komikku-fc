package eu.kanade.presentation.manga

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.domain.chapter.interactor.PageBookmark
import eu.kanade.presentation.manga.components.BookmarkedPagesDialog
import kotlinx.collections.immutable.toImmutableList
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [30], application = Application::class)
class PageBookmarksComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aRemovedPageCanBePutBackAndTappingOneOpensIt() {
        val page = PageBookmark(chapterId = 11, chapterName = "Ch 1", page = 4)
        var pages by mutableStateOf(listOf(page))
        var opened: PageBookmark? = null
        compose.setContent {
            BookmarkedPagesDialog(
                pages = pages.toImmutableList(),
                onDismissRequest = {},
                onOpen = { opened = it },
                onBookmark = { changed, bookmarked -> pages = if (bookmarked) pages + changed else pages - changed },
            )
        }
        compose.onNodeWithText("Page: 5").assertExists()
        compose.onNodeWithContentDescription("Remove bookmark").performClick()
        compose.runOnIdle { assertEquals(emptyList<PageBookmark>(), pages) }
        compose.onNodeWithContentDescription("Bookmark page").performClick()
        compose.runOnIdle { assertEquals(listOf(page), pages) }
        compose.onNodeWithText("Ch 1").performClick()
        compose.runOnIdle { assertEquals(page, opened) }
    }
}

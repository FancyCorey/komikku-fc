package eu.kanade.presentation.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.reader.appbars.NavBarType
import eu.kanade.presentation.reader.appbars.ReaderAppBars
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import kotlinx.collections.immutable.persistentSetOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class ReaderSnackbarPlacementComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private val host = SnackbarHostState()
    private var visible by mutableStateOf(true)
    private var navBar by mutableStateOf(NavBarType.Bottom)
    private var result: SnackbarResult? = null

    @Test
    fun undoStaysClearOfTheBottomControlsAndWorks() {
        show(NavBarType.Bottom)
        assertAboveControls()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(SnackbarResult.ActionPerformed, result)
    }

    @Test
    fun undoStaysClearOfTheControlsWithASideSlider() {
        show(NavBarType.VerticalRight)
        assertAboveControls()
    }

    @Test
    fun undoStaysAtTheBottomWhenTheControlsAreHidden() {
        show(NavBarType.Bottom)
        visible = false
        for (type in listOf(NavBarType.Bottom, NavBarType.VerticalLeft)) {
            navBar = type
            compose.waitForIdle()
            val screen = compose.onNodeWithTag("screen").getUnclippedBoundsInRoot()
            val message = compose.onNodeWithText("Undo").getUnclippedBoundsInRoot()
            assertTrue("$type: $message in $screen", message.bottom > screen.bottom - 40.dp && message.bottom <= screen.bottom)
        }
    }

    private fun assertAboveControls() {
        val message = compose.onNodeWithText("Undo").getUnclippedBoundsInRoot()
        val settings = compose.onNodeWithContentDescription("Settings").getUnclippedBoundsInRoot()
        val screen = compose.onNodeWithTag("screen").getUnclippedBoundsInRoot()
        assertTrue("$message above $settings", message.bottom <= settings.top)
        assertTrue("$message in the lower half of $screen", message.top > screen.bottom / 2)
    }

    private fun show(type: NavBarType) {
        navBar = type
        compose.setContent {
            MaterialTheme {
                LaunchedEffect(Unit) { result = host.showSnackbar("Saved", "Undo", duration = SnackbarDuration.Indefinite) }
                Box(Modifier.fillMaxSize().testTag("screen")) { Bars() }
            }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun Bars() = ReaderAppBars(
        visible = visible,
        mangaTitle = "Title",
        chapterTitle = "Chapter",
        navigateUp = {},
        onClickTopAppBar = {},
        bookmarked = false,
        onToggleBookmarked = {},
        onOpenInWebView = null,
        onOpenInBrowser = null,
        onShare = null,
        onUseAsMain = null,
        onReturnToPrimarySource = null,
        onCorrectAlternateSourceMapping = null,
        onSkipAlternateSourceChapter = null,
        onAddAlternateSourceToLibrary = null,
        onRemoveAlternateSourceFromLibrary = null,
        viewer = null,
        onNextChapter = {},
        enabledNext = true,
        onPreviousChapter = {},
        enabledPrevious = true,
        currentPage = 1,
        totalPages = 10,
        onPageIndexChange = {},
        readingMode = ReadingMode.DEFAULT,
        onClickReadingMode = {},
        orientation = ReaderOrientation.DEFAULT,
        onClickOrientation = {},
        cropEnabled = false,
        onClickCropBorder = {},
        onClickSettings = {},
        isExhToolsVisible = false,
        onSetExhUtilsVisibility = {},
        isAutoScroll = false,
        isAutoScrollEnabled = false,
        onToggleAutoscroll = {},
        autoScrollFrequency = "",
        onSetAutoScrollFrequency = {},
        onClickAutoScrollHelp = {},
        onClickRetryAll = {},
        onClickRetryAllHelp = {},
        onClickBoostPage = {},
        onClickBoostPageHelp = {},
        navBarType = navBar,
        currentPageText = "1",
        enabledButtons = persistentSetOf(),
        currentReadingMode = ReadingMode.DEFAULT,
        dualPageSplitEnabled = false,
        doublePages = false,
        onClickChapterList = {},
        onClickAlternateSource = null,
        onClickPageLayout = {},
        onClickShiftPage = {},
        onClickReadingTimer = {},
        snackbarHostState = host,
    )
}

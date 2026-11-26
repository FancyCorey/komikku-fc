package exh.recs

import android.graphics.Rect
import android.view.View
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FocusDialogWindowDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun configuredFontKeepsDraftActionsVisibleInTheDialogWindow() {
        val arguments = InstrumentationRegistry.getArguments()
        val expectedScale = arguments.getString("focusExpectedFontScale")?.toFloat()
        val withIme = arguments.getString("focusExerciseIme")?.toBooleanStrict() ?: false
        val labels = FocusDraftTestLabels(ApplicationProvider.getApplicationContext())
        val events = FocusDraftTestEvents()
        lateinit var dialogView: View

        compose.setContent {
            MaterialTheme {
                FocusDraftTestContent(labels, events) { picker, actions ->
                    AlertDialog(
                        onDismissRequest = {},
                        title = {
                            val view = LocalView.current
                            val resourceScale = view.resources.configuration.fontScale
                            assertEquals(resourceScale, LocalDensity.current.fontScale, 0f)
                            expectedScale?.let { assertEquals(it, resourceScale, 0f) }
                            SideEffect { dialogView = view }
                            Text(labels.title)
                        },
                        text = { picker(Modifier) },
                        confirmButton = actions,
                    )
                }
            }
        }

        val view = compose.runOnIdle { dialogView }

        fun setImeVisible(visible: Boolean) {
            compose.runOnUiThread {
                val window = (view.parent as DialogWindowProvider).window
                val controller = WindowCompat.getInsetsController(window, view)
                if (visible) {
                    controller.show(WindowInsetsCompat.Type.ime())
                } else {
                    controller.hide(WindowInsetsCompat.Type.ime())
                }
            }
        }

        fun awaitIme(visible: Boolean) {
            compose.waitUntil {
                compose.runOnUiThread {
                    ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == visible
                }
            }
        }

        fun assertFooterInWindow() {
            for (label in listOf(labels.clear, labels.save, labels.apply)) {
                val action = compose.onNode(hasText(label, substring = false) and hasAnyAncestor(isDialog()))
                action.assertIsDisplayed()
                val bounds = action.fetchSemanticsNode()
                compose.runOnUiThread {
                    val position = bounds.positionInRoot
                    val size = bounds.size
                    val origin = IntArray(2).also(view::getLocationOnScreen)
                    val frame = Rect().also(view::getWindowVisibleDisplayFrame)
                    val left = origin[0] + position.x
                    val top = origin[1] + position.y
                    assertTrue(
                        "$label extends outside the visible dialog window $frame",
                        size.width > 0 && size.height > 0 &&
                            left >= frame.left - 1 && top >= frame.top - 1 &&
                            left + size.width <= frame.right + 1 && top + size.height <= frame.bottom + 1,
                    )
                }
            }
        }

        try {
            compose.exerciseFocusDraft(
                labels,
                events,
                assertFooter = ::assertFooterInWindow,
                beforeTyping = { search ->
                    if (withIme) {
                        search.performClick().assertIsFocused()
                        setImeVisible(true)
                        awaitIme(true)
                    }
                },
                afterEmptySearch = {
                    if (withIme) {
                        awaitIme(true)
                        assertFooterInWindow()
                        setImeVisible(false)
                        awaitIme(false)
                        assertFooterInWindow()
                    }
                },
            )
        } finally {
            if (withIme) setImeVisible(false)
        }
    }
}

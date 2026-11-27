package eu.kanade.presentation.webview

import android.webkit.WebView
import com.kevinnzou.web.WebContent
import com.kevinnzou.web.WebViewNavigator
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.coroutines.EmptyCoroutineContext

class WebViewWindowLifecycleTest {
    private val scope = CoroutineScope(EmptyCoroutineContext)

    @AfterEach
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `shared renderer loss exits once and destroys both windows after their release`() {
        val root = window(ROOT)
        val popup = window(POPUP, WebContent.NavigatorOnly)
        val rootView = webView()
        val popupView = webView()
        val windows = WebViewWindows(root, WebView::destroy)
        root.mount { rootView }
        windows.push(popup)
        windows.release(root, rootView)
        popup.mount { popupView }

        var exits = 0
        windows.onRendererGone(popupView) { exits++ }
        windows.onRendererGone(rootView) { exits++ }
        assertEquals(1, exits)
        verify(exactly = 1) { rootView.destroy() }
        verify(exactly = 0) { popupView.destroy() }

        // The screen effect and AndroidView release may run in either order.
        windows.close()
        windows.release(popup, popupView)
        windows.release(root, rootView)
        windows.close()
        verify(exactly = 1) { rootView.destroy() }
        verify(exactly = 1) { popupView.destroy() }

        val reopenedRoot = window(ROOT)
        val reopened = WebViewWindows(reopenedRoot, WebView::destroy)
        val freshView = webView()
        assertSame(freshView, reopenedRoot.mount { freshView })
        reopened.updateUrl(freshView, ROOT) {}
        reopened.onRendererGone(popupView) { exits++ }
        assertTrue(reopened.isActive)
        assertEquals(1, exits)
        val opened = mutableListOf<String>()
        reopened.withVisibleUrl(opened::add)
        assertEquals(listOf(ROOT), opened)
        reopened.release(reopenedRoot, freshView)
        reopened.close()
        verify(exactly = 1) { freshView.destroy() }
    }

    @Test
    fun `closing a popup restores the visible root browser target and ignores late popup history`() {
        val root = window(ROOT)
        val popup = window(ROOT, WebContent.NavigatorOnly)
        val rootView = webView()
        val popupView = webView()
        val windows = WebViewWindows(root, WebView::destroy)
        root.mount { rootView }
        assertTrue(root.state.content is WebContent.Url)
        val visited = mutableListOf<String>()
        val opened = mutableListOf<String>()
        windows.updateUrl(rootView, ROOT, visited::add)
        windows.push(popup)
        windows.release(root, rootView)
        assertEquals(WebContent.NavigatorOnly, root.state.content)
        popup.mount { popupView }
        windows.updateUrl(popupView, POPUP, visited::add)
        windows.withVisibleUrl(opened::add)

        assertTrue(windows.pop(visited::add))
        windows.release(popup, popupView)
        assertSame(rootView, root.mount { error("Root should be reused without navigating") })
        windows.updateUrl(popupView, POPUP, visited::add)
        windows.withVisibleUrl(opened::add)
        assertEquals(listOf(ROOT, POPUP, ROOT), visited)
        assertEquals(listOf(POPUP, ROOT), opened)
        verify(exactly = 1) { popupView.destroy() }
        verify(exactly = 0) { rootView.destroy() }
        windows.close()
        windows.release(root, rootView)
        verify(exactly = 1) { rootView.destroy() }
    }

    private fun window(url: String, content: WebContent = WebContent.Url(url = url)) =
        WebViewWindow(content, WebViewNavigator(scope), url)

    private fun webView() = mockk<WebView> { every { destroy() } just Runs }

    private companion object {
        const val ROOT = "https://root.example.invalid/a"
        const val POPUP = "https://popup.example.invalid/b"
    }
}

package eu.kanade.presentation.browse

import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BrowseLoadErrorSnackbarTest {
    @Test
    fun `open site and retry require separate user actions`() = runTest {
        val host = SnackbarHostState()
        val actions = mutableListOf<String>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            host.showBrowseLoadError("error", "Open site", "Retry", { actions += "site" }, { actions += "retry" })
        }

        val snackbar = requireNotNull(host.currentSnackbarData)
        val visuals = snackbar.visuals as BrowseSiteCheckSnackbar
        assertEquals("Open site", visuals.openSiteLabel)
        assertEquals("Retry", visuals.actionLabel)
        assertTrue(actions.isEmpty())
        visuals.onOpenSite()

        assertEquals(listOf("site"), actions)
        snackbar.performAction()
        job.join()
        assertEquals(listOf("site", "retry"), actions)
    }

    @Test
    fun `retry does not require opening the site`() = runTest {
        val host = SnackbarHostState()
        val actions = mutableListOf<String>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            host.showBrowseLoadError("error", "Open site", "Retry", { actions += "site" }, { actions += "retry" })
        }

        requireNotNull(host.currentSnackbarData).performAction()
        job.join()
        assertEquals(listOf("retry"), actions)
    }

    @Test
    fun `an error without a usable site action still offers retry`() = runTest {
        val host = SnackbarHostState()
        var retried = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            host.showBrowseLoadError("error", "Open site", "Retry", onOpenSite = null, onRetry = { retried = true })
        }

        val retry = requireNotNull(host.currentSnackbarData)
        assertEquals("Retry", retry.visuals.actionLabel)
        retry.performAction()
        job.join()
        assertTrue(retried)
    }

    @Test
    fun `dismissing the site action does not open a site or retry`() = runTest {
        val host = SnackbarHostState()
        val actions = mutableListOf<String>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            host.showBrowseLoadError("error", "Open site", "Retry", { actions += "site" }, { actions += "retry" })
        }

        requireNotNull(host.currentSnackbarData).dismiss()
        job.join()
        assertTrue(actions.isEmpty())
    }
}

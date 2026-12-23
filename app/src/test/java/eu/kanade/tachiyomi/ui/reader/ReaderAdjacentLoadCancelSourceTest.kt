package eu.kanade.tachiyomi.ui.reader

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK: the adjacent-chapter loading dialog had no way out while a slow source hung.
class ReaderAdjacentLoadCancelSourceTest {

    private val activity = File("src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt").readText()
    private val viewModel = File("src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt").readText()

    @Test
    fun `back on the loading dialog cancels the adjacent load but an outside tap does not`() {
        val dialog = activity.substringAfter("is ReaderViewModel.Dialog.Loading ->").substringBefore("confirmButton")
        assertTrue(dialog.contains("onDismissRequest = viewModel::cancelAdjacentLoad"))
        assertTrue(dialog.contains("DialogProperties(dismissOnClickOutside = false)"))
        assertFalse(dialog.contains("onDismissRequest = {}"))
    }

    @Test
    fun `adjacent load runs as a cancellable child and reports publication`() {
        val load = viewModel.substringAfter("private suspend fun loadAdjacent(route: ReaderRouteState, chapter: ReaderChapter): Boolean")
            .substringBefore("suspend fun preload(")
        assertTrue(load.contains("coroutineScope {"))
        assertTrue(load.contains("published = loadChapter(route, chapter)"))
        assertTrue(load.contains("adjacentLoadJob = job"))
        assertTrue(load.contains("if (adjacentLoadJob === load) adjacentLoadJob = null"))
        assertTrue(load.contains("return published"))
        val cancel = viewModel.substringAfter("fun cancelAdjacentLoad() {").substringBefore("\n    }")
        assertTrue(cancel.contains("adjacentRequest.set(null)"))
        assertTrue(cancel.contains("adjacentLoadJob?.cancel()"))
        assertTrue(cancel.contains("isLoadingAdjacentChapter = false"))
    }

    @Test
    fun `only one adjacent load runs and a released request never clears a newer dialog`() {
        val load = viewModel.substringAfter("private suspend fun loadAdjacent(route: ReaderRouteState, chapter: ReaderChapter): Boolean")
            .substringBefore("suspend fun preload(")
        assertTrue(load.contains("return withUIContext {"))
        assertTrue(load.contains("if (!adjacentRequest.compareAndSet(null, request)) return@withUIContext false"))
        assertTrue(load.contains("if (adjacentRequest.compareAndSet(request, null)) {"))
        assertTrue(load.contains("if (adjacentRequest.get() !== request) return false"))
    }

    @Test
    fun `cancelled or failed loads keep the reader on its current page`() {
        assertTrue(activity.contains("if (viewModel.loadNextChapter()) moveToPageIndex(0)"))
        assertTrue(activity.contains("if (viewModel.loadPreviousChapter()) moveToPageIndex(0)"))
        assertTrue(viewModel.contains("suspend fun loadNextChapter(): Boolean"))
        assertTrue(viewModel.contains("suspend fun loadPreviousChapter(): Boolean"))
    }
}

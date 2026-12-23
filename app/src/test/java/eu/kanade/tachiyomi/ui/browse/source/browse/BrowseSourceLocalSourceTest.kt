package eu.kanade.tachiyomi.ui.browse.source.browse

import eu.kanade.tachiyomi.source.Source
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import java.io.File

class BrowseSourceLocalSourceTest {

    /** Stands in for Local source: a plain [Source] that is neither a stub nor a CatalogueSource. */
    private class PlainSource : Source by StubSource(id = 0L, lang = "other", name = "Local source")

    @Test
    fun `a plain source such as Local source can be browsed`() {
        assertTrue(isBrowsableSource(PlainSource()))
    }

    @Test
    fun `a source that is still loading cannot be browsed`() {
        assertFalse(isBrowsableSource(StubSource(id = 42L, lang = "en", name = "Missing")))
    }

    @Test
    fun `a live source can register well after the former polling window`() = runTest {
        val localSource = PlainSource()
        val published = MutableStateFlow<List<Source>>(listOf(StubSource(id = 0L, lang = "other", name = "Local")))
        val manager = mockk<SourceManager>()
        every { manager.get(0L) } returns null
        every { manager.sources } returns published

        val awaiting = async { manager.awaitBrowsableSource(0L) }
        advanceTimeBy(2_000L)
        runCurrent()
        assertFalse(awaiting.isCompleted)

        published.value = listOf(localSource)
        assertSame(localSource, awaiting.await())
    }

    @Test
    fun `a registered Local source is usable without waiting for extensions`() = runTest {
        val localSource = PlainSource()
        val manager = mockk<SourceManager>()
        every { manager.get(0L) } returns localSource

        assertSame(localSource, manager.awaitBrowsableSource(0L))
    }

    @Test
    fun `Browse screen never casts its source to CatalogueSource`() {
        val screen = File(
            "src/main/java/eu/kanade/tachiyomi/ui/browse/source/browse/BrowseSourceScreen.kt",
        ).readText()
        assertFalse(screen.contains("as CatalogueSource"))
    }
}

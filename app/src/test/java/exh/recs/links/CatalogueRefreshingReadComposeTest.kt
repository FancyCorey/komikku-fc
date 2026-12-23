package exh.recs.links

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// KMK v0.9.6: the open group in Manage groups was read again, from Loading, for every new list snapshot
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class CatalogueRefreshingReadComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private val reads = CopyOnWriteArrayList<CompletableDeferred<String>>()
    private val cancelled = AtomicInteger()
    private val seen = CopyOnWriteArrayList<CatalogueRead<String>>()
    private val shown get() = seen.last()

    private suspend fun gatedRead(): String {
        val gate = CompletableDeferred<String>().also(reads::add)
        try {
            return gate.await()
        } catch (e: CancellationException) {
            cancelled.incrementAndGet()
            throw e
        }
    }

    @Test
    fun newSnapshotsWhileTheGroupIsLoadingNeitherCancelItNorKeepItLoading() {
        val snapshot = mutableStateOf<Any?>(Any())
        compose.setContent {
            val read = catalogueRefreshingRead(snapshot.value, "group") { gatedRead() }
            SideEffect { seen += read }
        }
        compose.waitUntil { reads.size == 1 }

        // Snapshots arrive faster than one read: a source is installed, a primary fails over, an edit is saved,
        // and the list is read again (no snapshot while it is).
        repeat(3) { compose.runOnIdle { snapshot.value = Any() } }
        compose.runOnIdle { snapshot.value = null }
        compose.runOnIdle {
            assertEquals("a new snapshot must not start another read while one is running", 1, reads.size)
            assertEquals("a new snapshot must not cancel the running read", 0, cancelled.get())
            assertEquals(CatalogueRead.Loading, shown)
        }
        compose.runOnIdle { snapshot.value = Any() }

        compose.runOnIdle { reads[0].complete("first") }
        // The newest snapshot is read once, after the running read finished; the group stays shown meanwhile.
        compose.waitUntil { reads.size == 2 }
        compose.runOnIdle {
            assertEquals(CatalogueRead.Loaded("first"), shown)
            assertEquals(0, cancelled.get())
        }
        compose.runOnIdle { reads[1].complete("refreshed") }
        compose.waitUntil { shown == CatalogueRead.Loaded("refreshed") }
        compose.runOnIdle {
            assertEquals(2, reads.size)
            val loaded = seen.indexOfFirst { it is CatalogueRead.Loaded }
            assertTrue("once shown, the group never goes back to Loading", seen.drop(loaded).none { it == CatalogueRead.Loading })
        }
    }

    @Test
    fun anotherGroupStartsFromLoadingAndAFailedReadRetriesWithTheCurrentSnapshot() {
        val snapshot = mutableStateOf<Any?>(Any())
        val group = mutableStateOf("first")
        compose.setContent {
            val read = catalogueRefreshingRead(snapshot.value, group.value) { gatedRead() }
            SideEffect { seen += read }
        }
        compose.waitUntil { reads.size == 1 }
        compose.runOnIdle { reads[0].complete("first group") }
        compose.waitUntil { shown == CatalogueRead.Loaded("first group") }

        // Opening another group never shows the previous group's sources.
        compose.runOnIdle { group.value = "second" }
        compose.waitForIdle()
        compose.waitUntil { reads.size == 2 }
        compose.runOnIdle { assertEquals(CatalogueRead.Loading, shown) }
        compose.runOnIdle { reads[1].completeExceptionally(IllegalStateException("database closed")) }
        compose.waitUntil { shown is CatalogueRead.Failed }

        // Retry shows Loading again and reads once more.
        compose.runOnIdle { (shown as CatalogueRead.Failed).retry() }
        compose.waitForIdle()
        compose.waitUntil { reads.size == 3 }
        compose.runOnIdle { assertEquals(CatalogueRead.Loading, shown) }
        compose.runOnIdle { reads[2].completeExceptionally(IllegalStateException("database closed")) }
        compose.waitUntil { shown is CatalogueRead.Failed }

        // A later snapshot reads the failed group again by itself.
        compose.runOnIdle { snapshot.value = Any() }
        compose.waitForIdle()
        compose.waitUntil { reads.size == 4 }
        compose.runOnIdle { reads[3].complete("second group") }
        compose.waitUntil { shown == CatalogueRead.Loaded("second group") }
        compose.runOnIdle {
            assertEquals(4, reads.size)
            assertEquals(0, cancelled.get())
        }
    }
}

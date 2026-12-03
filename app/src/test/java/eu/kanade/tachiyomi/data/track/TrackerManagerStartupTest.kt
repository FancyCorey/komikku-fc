package eu.kanade.tachiyomi.data.track

import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.network.NetworkHelper
import exh.util.FakePreferenceStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.io.IOException

class TrackerManagerStartupTest {
    @Test
    fun `tracker construction defers networking and first Komga update initializes it off the caller thread`() {
        val originalScope = Injekt
        val callingThread = Thread.currentThread()
        val stopBeforeRequest = IOException("Stop before creating an HTTP request")
        var factoryThread: Thread? = null
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton(TrackPreferences(FakePreferenceStore()))
                addSingletonFactory<NetworkHelper> {
                    factoryThread = Thread.currentThread()
                    mockk { every { client } throws stopBeforeRequest }
                }
            }

            val manager = TrackerManager()
            manager.loggedInTrackers()
            assertNull(factoryThread)

            val failure = runBlocking {
                runCatching { manager.komga.update(Track.create(manager.komga.id), didReadChapter = false) }.exceptionOrNull()
            }
            assertTrue(generateSequence(failure) { it.cause }.any { it === stopBeforeRequest })
            assertNotSame(callingThread, factoryThread)
        } finally {
            Injekt = originalScope
        }
    }
}

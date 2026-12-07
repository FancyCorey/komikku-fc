package eu.kanade.tachiyomi.data.track

import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.source.online.HttpSource
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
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
                addSingleton<Json>(Json)
                val installedSource = mockk<HttpSource> {
                    every { name } returns "Komga"
                    every { baseUrl } returns "https://example.invalid"
                    every { client } answers {
                        factoryThread = Thread.currentThread()
                        throw stopBeforeRequest
                    }
                }
                addSingleton(
                    mockk<GetManga> {
                        coEvery { await(any<Long>()) } returns mockk<Manga> { every { source } returns 1L }
                    },
                )
                addSingleton(
                    mockk<SourceManager> {
                        coEvery { awaitInitialization() } returns Unit
                        every { get(1L) } returns installedSource
                    },
                )
            }

            val manager = TrackerManager()
            manager.loggedInTrackers()
            assertNull(factoryThread)

            val failure = runBlocking {
                val track = Track.create(manager.komga.id).apply { tracking_url = "https://example.invalid/api/v1/series/1" }
                runCatching { manager.komga.update(track, didReadChapter = false) }.exceptionOrNull()
            }
            assertTrue(generateSequence(failure) { it.cause }.any { it === stopBeforeRequest })
            assertNotSame(callingThread, factoryThread)
        } finally {
            Injekt = originalScope
        }
    }
}

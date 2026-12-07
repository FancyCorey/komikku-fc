package eu.kanade.tachiyomi.data.track.komga

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KomgaEndpointTest {
    @Test
    fun `a relative series reference matches only the same configured server path`() {
        val path = "/api/v1/series/42"
        val stored = "https://komga.test/b" + path

        assertTrue(stored.matchesKomgaEndpoint("https://komga.test/b/", path))
        assertFalse(stored.matchesKomgaEndpoint("https://komga.test", path))
        assertFalse(stored.matchesKomgaEndpoint("https://komga.test/a", path))
        assertFalse(stored.matchesKomgaEndpoint("https://other.test/b", path))
    }
}

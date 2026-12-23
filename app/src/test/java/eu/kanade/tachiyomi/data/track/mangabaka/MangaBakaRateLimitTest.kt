package eu.kanade.tachiyomi.data.track.mangabaka

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK: MangaBaka refuses requests for 10 seconds when an app goes over its published limits
class MangaBakaRateLimitTest {

    @Test
    fun `limits match MangaBaka's published limits`() {
        assertEquals(180, MangaBakaApi.DEFAULT_REQUESTS_PER_MINUTE)
        assertEquals(30, MangaBakaApi.SEARCH_REQUESTS_PER_MINUTE)
    }

    @Test
    fun `every request is limited and search has its own lower limit`() {
        val api = File("src/main/java/eu/kanade/tachiyomi/data/track/mangabaka/MangaBakaApi.kt").readText()
        assertTrue(".rateLimit(permits = DEFAULT_REQUESTS_PER_MINUTE, period = 1.minutes)" in api)
        assertTrue(".rateLimit(permits = SEARCH_REQUESTS_PER_MINUTE, period = 1.minutes)" in api)
        val search = api.substringAfter("suspend fun search(").substringBefore("private fun parseSearchItem")
        assertTrue("searchClient.newCall" in search)
    }
}

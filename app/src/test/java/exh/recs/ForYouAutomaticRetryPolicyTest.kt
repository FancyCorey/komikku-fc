package exh.recs

import eu.kanade.tachiyomi.network.HttpException
import exh.recs.evaluation.SourceAutoRecheckPolicy.InstalledSourceIdentity
import exh.util.FakePreferenceStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK: failed For You sources retry by themselves, up to three times per failure window
class ForYouAutomaticRetryPolicyTest {
    @Test
    fun `version specific waits survive a new model and reset on success`() {
        val store = FakePreferenceStore().getStringSet("retry", emptySet())
        val version = InstalledSourceIdentity("pkg", "sig", 1L)
        val windows = ForYouRetryWindow(store)
        val now = 1000L
        repeat(4) { windows.record(1, version, now, ForYouSourceTimeoutException(20)) }
        fun lookup(v: InstalledSourceIdentity, time: Long) =
            ForYouRetryWindow(store).snapshot(listOf(1L), mapOf(1L to v), time).active[1L]

        assertTrue(lookup(version, now)!!.held(3))
        assertEquals(null, lookup(version.copy(versionCode = 2), now))
        assertEquals(null, lookup(version, now + ForYouRetryWindow.HOUR))
        windows.record(1, version, now, null)
        assertEquals(null, lookup(version, now))
    }

    @Test
    fun `site checks and broken extensions do not start automatic retries`() {
        val windows = ForYouRetryWindow(FakePreferenceStore().getStringSet("retry", emptySet()))
        listOf(HttpException(403), HttpException(401), HttpException(503), LinkageError(), IllegalArgumentException()).forEach {
            assertTrue(windows.record(1, null, 1000L, it)!!.held(3))
        }
        assertTrue(windows.record(2, null, 1000L, HttpException(502))!!.automatic)
        assertTrue(windows.record(3, null, 1000L, HttpException(429))!!.serverWait)
    }

    @Test
    fun `a longer server wait survives reopening and expires at its deadline`() {
        val store = FakePreferenceStore().getStringSet("retry", emptySet())
        val windows = ForYouRetryWindow(store)
        windows.record(1, null, 0L, serverResponse("7200"))
        windows.record(2, null, 0L, serverResponse("Thu, 01 Jan 1970 00:00:30 GMT"))
        windows.record(3, null, 0L, HttpException(429))
        val reopened = ForYouRetryWindow(store)

        assertEquals(30_000L, reopened.snapshot(listOf(2L), emptyMap(), 29_999L).active.getValue(2L).until)
        val activeAndExpired = reopened.snapshot(listOf(1L, 2L, 3L), emptyMap(), 30_000L)
        assertEquals(setOf(1L, 3L), activeAndExpired.active.keys)
        assertEquals(setOf(2L), activeAndExpired.expired.keys)
        assertEquals(ForYouRetryWindow.HOUR, activeAndExpired.active.getValue(3L).until)
        assertTrue(reopened.snapshot(listOf(1L), emptyMap(), 7_199_999L).active.getValue(1L).serverWait)
        assertEquals(setOf(1L), reopened.snapshot(listOf(1L), emptyMap(), 7_200_000L).expired.keys)
    }

    @Test
    fun `each failed check waits longer and one that works starts over`() {
        val windows = ForYouRetryWindow(FakePreferenceStore().getStringSet("retry", emptySet()))
        var now = 1_000L
        fun fail() = windows.record(1, null, now, ForYouSourceTimeoutException(20))!!.until - now
        repeat(3) { fail() }
        val waits = List(4) { fail().also { now += it } }
        assertEquals(listOf(1L, 4L, 24L, 24L).map { it * ForYouRetryWindow.HOUR }, waits)
        windows.record(1, null, now, null)
        assertEquals(ForYouRetryWindow.HOUR, fail())
    }

    @Test
    fun `a blocked source is checked again after a day, also one an earlier version held for good`() {
        val store = FakePreferenceStore().getStringSet("retry", emptySet())
        val windows = ForYouRetryWindow(store)
        assertEquals(ForYouRetryWindow.DAY, windows.record(1, null, 0L, HttpException(403))!!.until)
        store.set(store.get().map { it.replace("|${ForYouRetryWindow.DAY}|", "|${Long.MAX_VALUE}|") }.toSet())
        val old = windows.snapshot(listOf(1L), emptyMap(), 5L)
        assertTrue(old.active.isEmpty())
        assertEquals(ForYouSourceFailurePolicy.Cause.SITE_CHECK, old.expired.getValue(1L).cause)
    }

    private fun serverResponse(retryAfter: String) = HttpException(
        okhttp3.Response.Builder()
            .request(okhttp3.Request.Builder().url("https://example.org").build())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .message("Busy")
            .code(429)
            .header("Retry-After", retryAfter)
            .build(),
    )

    @Test
    fun `each failed source gets three automatic retries and then stays failed`() {
        val used = HashMap<Long, Int>()
        repeat(ForYouAutomaticRetryPolicy.MAX_AUTOMATIC_RETRIES) {
            val retry = ForYouAutomaticRetryPolicy.sourcesToRetry(setOf(1L), used, canRetry = true)
            assertEquals(setOf(1L), retry)
            used[1L] = (used[1L] ?: 0) + 1
        }
        assertEquals(emptySet<Long>(), ForYouAutomaticRetryPolicy.sourcesToRetry(setOf(1L), used, canRetry = true))
    }

    @Test
    fun `sources keep separate counts and nothing retries offline`() {
        val used = mapOf(1L to 3, 2L to 1)
        assertEquals(setOf(2L, 3L), ForYouAutomaticRetryPolicy.sourcesToRetry(setOf(1L, 2L, 3L), used, canRetry = true))
        assertEquals(emptySet<Long>(), ForYouAutomaticRetryPolicy.sourcesToRetry(setOf(2L, 3L), used, canRetry = false))
    }

    @Test
    fun `each attempt waits longer`() {
        val waits = (1..3).map(ForYouAutomaticRetryPolicy::delayMillis)
        assertEquals(listOf(2_000L, 5_000L, 10_000L), waits)
    }

    @Test
    fun `automatic retries never count toward hiding a source and returns respect cooldowns`() {
        val model = File("src/main/java/exh/recs/BrowsePersonalRecommendationsScreenModel.kt").readText()
        assertTrue("sourceId in manualRetrySourceIds.orEmpty()" in model)
        assertTrue("manualRetrySourceIds = emptySet()" in model)
        assertTrue("retryWindows.snapshot(" in model)
        assertTrue("automaticRetryJob?.cancel()" in model)
    }
}

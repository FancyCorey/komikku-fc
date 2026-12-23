package eu.kanade.tachiyomi.data.track

import android.net.Uri
import eu.kanade.domain.track.interactor.TrackerBindNotStartedException
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.bangumi.Bangumi
import eu.kanade.tachiyomi.data.track.kitsu.Kitsu
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import eu.kanade.tachiyomi.data.track.mangaupdates.MangaUpdates
import eu.kanade.tachiyomi.data.track.mdlist.MdList
import eu.kanade.tachiyomi.data.track.shikimori.Shikimori
import eu.kanade.tachiyomi.network.NetworkHelper
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.util.concurrent.CopyOnWriteArrayList

class AdditionalAutomaticTrackerBindTest {
    private lateinit var previous: InjektScope
    private val methods = CopyOnWriteArrayList<String>()
    private val bodies = CopyOnWriteArrayList<String>()
    private var respond: (Int) -> Pair<Int, String> = { error("Unexpected request") }

    @BeforeEach
    fun setUp() {
        val user = InMemoryPreference("user", null, "12")
        val password = InMemoryPreference("password", null, "11")
        val token = InMemoryPreference("token", null, "{}")
        val preferences = spyk(TrackPreferences(InMemoryPreferenceStore())) {
            every { trackUsername(any()) } returns user
            every { trackPassword(any()) } returns password
            every { trackToken(any()) } returns token
            // Automatic binding needs a restorable session before checking the account revision.
            every { trackToken(ofType<MangaBaka>()) } returns InMemoryPreference(
                "mangabaka",
                null,
                """{"access_token":"fixture","refresh_token":"fixture","expires_at":4102444800}""",
            )
        }
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            methods += request.method
            bodies += Buffer().apply { request.body?.writeTo(this) }.readUtf8()
            val (code, body) = respond(methods.size)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("fixture").body(body.toResponseBody()).build()
        }.build()
        val network = mockk<NetworkHelper> { every { client } returns http }
        previous = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply {
            addSingleton(preferences)
            addSingleton(network)
            addSingleton(Json { explicitNulls = false })
        }
    }

    @AfterEach
    fun tearDown() {
        Injekt = previous
    }

    private fun item(service: Tracker) = Track.create(service.id).apply {
        remote_id = 42L
        title = "Test"
    }

    private fun automatic(service: Tracker, hasReadChapters: Boolean = false) =
        runBlocking(AutomaticTrackerBind(service, service.signInRevision)) {
            service.bind(item(service), hasReadChapters)
        }

    @Test
    fun bangumiPreservesPrivateEntryAndManualChoice() {
        val service = Bangumi(5L)
        respond = { 200 to """{"type":5,"private":true,"rate":6}""" }
        runBlocking(AutomaticTrackerBind(service, service.signInRevision)) {
            val bound = service.bind(item(service), true)
            assertTrue(bound.private)
            assertEquals(Bangumi.DROPPED, bound.status)
            assertEquals(listOf("GET"), methods)
            bound.last_chapter_read = 2.0
            service.update(bound)
        }
        val manual = runBlocking { service.bind(item(service), true) }
        assertFalse(manual.private)
        assertEquals(Bangumi.READING, manual.status)
        assertEquals(listOf("GET", "PATCH", "GET", "PATCH"), methods)
        assertFalse(bodies[1].contains("private"))
        assertTrue(bodies[1].contains("\"type\":5"))
        assertTrue(bodies[3].contains("\"private\":false"))
    }

    @Test
    fun mangaBakaKeepsPausedPrivateEntryWithoutReplacement() {
        respond = {
            if (it == 1) {
                200 to """{"data":{"state":"paused","is_private":true,"progress_chapter":3}}"""
            } else {
                200 to """{"data":{"id":42,"cover":{"x250":{}},"published":{},"type":"manga","status":"ongoing"}}"""
            }
        }
        val bound = automatic(MangaBaka(11L), hasReadChapters = true)
        assertTrue(bound.private)
        assertEquals(MangaBaka.PAUSED, bound.status)
        assertEquals(3.0, bound.last_chapter_read)
        assertEquals(listOf("GET", "GET"), methods)
    }

    @Test
    fun mangaUpdatesKeepsOnHoldListAndProgress() {
        respond = { if (it == 1) 200 to """{"list_id":4,"status":{"chapter":3}}""" else 404 to "" }
        val bound = automatic(MangaUpdates(7L), hasReadChapters = true)
        assertEquals(MangaUpdates.ON_HOLD_LIST, bound.status)
        assertEquals(3.0, bound.last_chapter_read)
        assertEquals(listOf("GET", "GET"), methods)
    }

    @Test
    fun mangaBakaMetadata404CannotTriggerAdd() {
        respond = {
            if (it == 1) 200 to """{"data":{"state":"reading","is_private":true}}""" else 404 to ""
        }
        val service = MangaBaka(11L)
        assertThrows(TrackerBindNotStartedException::class.java) { automatic(service) }
        assertEquals(listOf("GET", "GET"), methods)
    }

    @Test
    fun mangaUpdatesRejectsFailuresAndOnlyAddsOnList404() {
        val service = MangaUpdates(7L)
        for (failure in listOf(401 to "", 500 to "", 200 to "invalid", 200 to "{}")) {
            respond = { failure }
            assertThrows(TrackerBindNotStartedException::class.java) { automatic(service) }
        }
        assertEquals(List(4) { "GET" }, methods)
        respond = { if (it == 5) 404 to "" else 200 to "{}" }
        automatic(service)
        assertEquals(listOf("GET", "POST"), methods.takeLast(2))
    }

    @Test
    fun accountSwitchOnMissingListItemCannotAdd() {
        val service = MangaUpdates(7L)
        respond = {
            service.saveCredentials("22", "new")
            404 to ""
        }
        assertThrows(TrackerBindNotStartedException::class.java) { automatic(service) }
        assertEquals(listOf("GET"), methods)
    }

    @Test
    fun mdListStopsBeforeExtensionCalls() {
        val service = MdList(60L)
        val error = assertThrows(TrackerBindNotStartedException::class.java) { automatic(service) }
        assertTrue(error.cause?.message.orEmpty().contains("manual"))
    }

    @Test
    fun kitsuAndShikimoriKeepSavedStatusesWithReadChapters() = withFixtureUri {
        respond = {
            200 to """
                {"data":[{"id":9,"attributes":{"status":"on_hold","progress":3,"private":true}}],
                 "included":[{"id":42,"attributes":{"canonicalTitle":"Test","status":"current"}}]}
            """.trimIndent()
        }
        val kitsu = automatic(Kitsu(3L), hasReadChapters = true)
        assertEquals(Kitsu.ON_HOLD, kitsu.status)
        assertEquals(3.0, kitsu.last_chapter_read)
        assertTrue(kitsu.private)
        respond = {
            if (it == 2) {
                200 to """
                    {"id":42,"name":"Test","chapters":10,"image":{"preview":""},"score":1.0,
                    "url":"/42","status":"released","kind":"manga"}
                """.trimIndent()
            } else {
                200 to """[{"id":7,"chapters":2,"score":6,"status":"dropped"}]"""
            }
        }
        val shikimori = automatic(Shikimori(4L), hasReadChapters = true)
        assertEquals(Shikimori.DROPPED, shikimori.status)
        assertEquals(2.0, shikimori.last_chapter_read)
        assertEquals(listOf("GET", "GET", "GET"), methods)
    }

    private fun withFixtureUri(block: () -> Unit) {
        val uri = mockk<Uri>()
        val builder = mockk<Uri.Builder>()
        every { uri.buildUpon() } returns builder
        every { builder.encodedQuery(any()) } returns builder
        every { builder.appendPath(any()) } returns builder
        every { builder.appendQueryParameter(any(), any()) } returns builder
        every { builder.build() } returns uri
        every { uri.toString() } returns "https://example.invalid/42"
        mockkStatic(Uri::class) {
            every { Uri.parse(any()) } returns uri
            block()
        }
    }

    @Test
    fun incompleteKitsuLookupAndStaleShikimoriLookupCannotWrite() {
        withFixtureUri {
            val kitsu = Kitsu(3L)
            respond = {
                200 to """{"data":[{"id":9,"attributes":{"status":"current","progress":3,"private":true}}]}"""
            }
            assertThrows(TrackerBindNotStartedException::class.java) { automatic(kitsu) }
            val service = Shikimori(4L)
            respond = {
                if (it == 2) {
                    200 to """
                        {"id":42,"name":"Test","chapters":10,"image":{"preview":""},"score":1.0,
                        "url":"/42","status":"released","kind":"manga"}
                    """.trimIndent()
                } else {
                    service.saveCredentials("22", "new")
                    200 to "[]"
                }
            }
            assertThrows(TrackerBindNotStartedException::class.java) { automatic(service) }
            assertEquals(listOf("GET", "GET", "GET"), methods)
        }
    }
}

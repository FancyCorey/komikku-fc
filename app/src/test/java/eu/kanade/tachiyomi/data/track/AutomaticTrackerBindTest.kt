package eu.kanade.tachiyomi.data.track

import android.net.Uri
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.domain.track.interactor.BatchProgressScope
import eu.kanade.domain.track.interactor.SyncChapterProgressWithTrack
import eu.kanade.domain.track.interactor.TrackerBindNotStartedException
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeList
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.repository.TrackRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addFactory
import java.util.concurrent.CopyOnWriteArrayList
import tachiyomi.domain.track.model.Track as DomainTrack

class AutomaticTrackerBindTest {
    private val json = Json { explicitNulls = false }
    private val requests = CopyOnWriteArrayList<String>()
    private var malEntry = """{"num_chapters":12,"my_list_status":null}"""
    private var onLookup: () -> Unit = {}
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val body = Buffer().apply { request.body?.writeTo(this) }.readUtf8()
        requests += body
        val result = when {
            request.method == "GET" -> malEntry.also { onLookup() }
            request.method == "PUT" -> """{"status":"reading","is_rereading":false,"num_chapters_read":58,"score":0}"""
            "mediaList(" in body -> privateEntry.also { onLookup() }
            else -> """{"data":{"SaveMediaListEntry":{"id":3}}}"""
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(200).message("OK").body(result.toResponseBody()).build()
    }.build()

    init {
        val username = InMemoryPreference("user", null, "12")
        val password = InMemoryPreference("password", null, "test")
        val token = InMemoryPreference("token", null, "")
        val preferences = mockk<TrackPreferences> {
            every { trackUsername(any()) } returns username
            every { trackPassword(any()) } returns password
            every { trackToken(any()) } returns token
            every { anilistScoreType } returns InMemoryPreference("score", null, Anilist.POINT_10)
            every { setCredentials(any(), any(), any()) } answers {
                username.set(secondArg())
                password.set(thirdArg())
            }
        }
        val network = mockk<NetworkHelper> { every { client } returns this@AutomaticTrackerBindTest.client }
        Injekt.addFactory { preferences }
        Injekt.addFactory { network }
        Injekt.addFactory { json }
    }

    private fun item(service: Tracker) = Track.create(service.id).apply {
        remote_id = 42
        title = "Title"
    }

    @Test
    fun automaticBindKeepsPrivateEntryAndManualBindCanMakeItPublic() {
        val tracker = Anilist(2L)
        runBlocking {
            withContext(AutomaticTrackerBind(tracker, tracker.signInRevision)) {
                val bound = tracker.bind(item(tracker), true)
                assertTrue(bound.private)
                assertEquals(Anilist.ON_HOLD, bound.status)
                assertEquals(1, requests.size)
                bound.last_chapter_read = 2.0
                tracker.update(bound)
            }
            val manual = tracker.bind(item(tracker), true)
            assertFalse(manual.private)
            assertEquals(Anilist.READING, manual.status)
        }
        assertEquals(4, requests.size)
        fun variables(index: Int) = json.parseToJsonElement(requests[index]).jsonObject.getValue("variables").jsonObject
        assertFalse("private" in variables(1))
        assertEquals("\"PAUSED\"", variables(1).getValue("status").toString())
        assertEquals("\"CURRENT\"", variables(3).getValue("status").toString())
        assertEquals("false", variables(3).getValue("private").toString())
    }

    @Test
    fun firstAndFinalChapterProgressDoesNotCompleteOrUnpauseAnExistingPrivateEntry() {
        val tracker = Anilist(2L)
        val chapters = mockk<GetChaptersByMangaId>()
        coEvery { chapters.await(10L) } returns listOf(
            Chapter.create().copy(mangaId = 10L, read = true, chapterNumber = 1.0),
        )
        val repository = mockk<TrackRepository>()
        lateinit var saved: DomainTrack
        coEvery { repository.insertIfAbsent(any()) } answers {
            saved = firstArg<DomainTrack>().copy(id = 9L)
            true
        }
        coEvery { repository.getTracksByMangaId(10L) } answers { listOf(saved) }
        coEvery { repository.getTracksByRemoteId(2L, 42L) } answers { listOf(saved) }
        coEvery { repository.updateIfUnchanged(any(), any()) } answers {
            assertEquals(saved, firstArg<DomainTrack>())
            saved = secondArg()
            true
        }
        val sync = mockk<SyncChapterProgressWithTrack>()
        coEvery { sync.await(10L, any(), tracker) } returns null
        val writer = AddTracks(InsertTrack(repository), sync, chapters, mockk())
        val scope = BatchProgressScope(repository, 10L, 2L, 42L, setOf(10L)) { true }
        val match = item(tracker).apply {
            manga_id = 10L
            total_chapters = 1L
        }
        val result = runBlocking(scope) { writer.bind(tracker, match, 10L, setOf(10L), tracker.signInRevision) }
        assertEquals(TrackerRegistrationResult.Linked, result)
        assertEquals(1, requests.size)
        assertFalse(requests.single().contains("mutation", ignoreCase = true))
        assertEquals(0.0, saved.lastChapterRead)
        assertEquals(Anilist.ON_HOLD, saved.status)
        assertEquals(0L, saved.finishDate)
        assertTrue(saved.private)
    }

    @Test
    fun aniListChangeDuringLookupStopsUpdate() = verifyLookupChange(Anilist(2L))

    @Test
    fun malChangeDuringLookupStopsAdd() {
        withMalUri { verifyLookupChange(MyAnimeList(1L)) }
    }

    @Test
    fun malGroupStartsAtSharedChapterWithoutCompletingTheSeries() {
        malEntry = """{"num_chapters":58,"my_list_status":null}"""
        withMalUri {
            val tracker = MyAnimeList(1L)
            val binding = BatchProgressScope.GroupBinding(listOf("Title"), 58, { true }, { true })
            val scope = BatchProgressScope(mockk(), 10L, tracker.id, 42L, setOf(10L), group = binding) { true }
            runBlocking(scope + AutomaticTrackerBind(tracker, tracker.signInRevision)) {
                tracker.bind(item(tracker), false)
            }
            assertEquals(2, requests.size)
            val fields = requests.last().split("&")
            assertTrue("status=reading" in fields)
            assertTrue("num_chapters_read=58" in fields)
        }
    }

    @Test
    fun malAutomaticLinkKeepsDroppedEntryWithoutWriting() {
        malEntry = """
            {"num_chapters":12,"my_list_status":{
              "status":"dropped","is_rereading":false,"num_chapters_read":3,"score":7
            }}
        """.trimIndent()
        withMalUri {
            val tracker = MyAnimeList(1L)
            val linked = runBlocking(AutomaticTrackerBind(tracker, tracker.signInRevision)) {
                tracker.bind(item(tracker), true)
            }
            assertEquals(MyAnimeList.DROPPED, linked.status)
            assertEquals(3.0, linked.last_chapter_read)
            assertEquals(1, requests.size)
        }
    }

    private fun withMalUri(block: () -> Unit) {
        val uri = mockk<Uri>()
        val builder = mockk<Uri.Builder>()
        every { uri.buildUpon() } returns builder
        every { builder.appendPath(any()) } returns builder
        every { builder.appendQueryParameter(any(), any()) } returns builder
        every { builder.build() } returns uri
        every { uri.toString() } returns "https://example.invalid/manga/42"
        mockkStatic(Uri::class) {
            every { Uri.parse(any()) } returns uri
            block()
        }
    }

    private fun verifyLookupChange(tracker: Tracker) {
        val chapters = mockk<GetChaptersByMangaId>()
        coEvery { chapters.await(10L) } returns emptyList()
        val writer = AddTracks(mockk(), mockk(), chapters, mockk())
        onLookup = { tracker.saveCredentials("77", "changed") }
        assertThrows(TrackerBindNotStartedException::class.java) {
            runBlocking {
                writer.bind(tracker, item(tracker), 10L, setOf(10L), tracker.signInRevision)
            }
        }
        assertEquals(1, requests.size)
    }

    @Test
    fun optOutDuringLookupStopsRemoteMutation() {
        val tracker = Anilist(2L)
        val chapters = mockk<GetChaptersByMangaId>()
        coEvery { chapters.await(10L) } returns emptyList()
        val writer = AddTracks(mockk(), mockk(), chapters, mockk())
        var enabled = true
        onLookup = { enabled = false }
        val scope = BatchProgressScope(mockk(), 10L, 2L, 42L, setOf(10L), { enabled }) { true }
        assertThrows(TrackerBindNotStartedException::class.java) {
            runBlocking(scope) { writer.bind(tracker, item(tracker), 10L, setOf(10L), tracker.signInRevision) }
        }
        assertEquals(1, requests.size)
    }

    @Test
    fun accountChangeAfterRequestCreationIsCheckedAfterAuthentication() {
        val tracker = Anilist(2L)
        val queuedClient = OkHttpClient.Builder().addInterceptor { chain ->
            tracker.saveCredentials("77", "changed")
            chain.proceed(chain.request())
        }.dns(object : okhttp3.Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> = error("Stale mutation reached the network")
        }).build()
        val request = Request.Builder().url("https://example.invalid/").build()
        val call = runBlocking(AutomaticTrackerBind(tracker, tracker.signInRevision)) {
            queuedClient.newTrackerMutation(request)
        }
        val failure = assertThrows(java.io.IOException::class.java) { runBlocking { call.await().close() } }
        assertTrue(failure.isTrackerBindNotStarted(), failure.stackTraceToString())
        assertFalse(java.io.IOException("response lost").isTrackerBindNotStarted())
    }

    private val privateEntry = """
        {"data":{"Page":{"mediaList":[{
          "id":3,"status":"PAUSED","scoreRaw":0,"progress":0,"private":true,
          "startedAt":{"year":2020,"month":1,"day":1},"completedAt":{},
          "media":{"id":42,"title":{"userPreferred":"Title"},"coverImage":{"large":""},"startDate":{},"staff":{"edges":[]}}
        }]}}}
    """.trimIndent()
}

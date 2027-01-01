package eu.kanade.tachiyomi.data.track

import android.net.Uri
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.domain.track.interactor.BatchProgressScope
import eu.kanade.domain.track.interactor.SyncChapterProgressWithTrack
import eu.kanade.domain.track.interactor.TrackerBindNotStartedException
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.bangumi.dto.BGMSearchResult
import eu.kanade.tachiyomi.data.track.kitsu.dto.KitsuAlgoliaSearchResult
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import eu.kanade.tachiyomi.data.track.mangaupdates.MangaUpdatesApi
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeList
import eu.kanade.tachiyomi.data.track.shikimori.dto.SMManga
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
    private var fixture: String? = null
    private var onLookup: () -> Unit = {}
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val body = Buffer().apply { request.body?.writeTo(this) }.readUtf8()
        requests += body
        val result = fixture ?: when {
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
            every { mangabakaScoreType() } returns InMemoryPreference("mb-score", null, MangaBaka.STEP_1)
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
    fun anilistKeepsLocalizedTitlesAndReportsUnseenPages() {
        val service = Anilist(2L)
        for (more in listOf(false, true)) {
            fixture = """
                {"data":{"Page":{"pageInfo":{"hasNextPage":$more},"media":[{
                    "id":42,"title":{"userPreferred":"Main","native":"Native","romaji":"Other","english":"Third"},
                    "synonyms":["Alias",null],"coverImage":{"large":""},"startDate":{},"staff":{"edges":[]}
                }]}}}
            """.trimIndent()
            val search = AutomaticTrackerSearch { true }
            val hit = runBlocking(search) { service.search("Alias").single() }
            assertEquals("Main", hit.title)
            assertEquals(listOf("Other", "Third", "Native", "Alias"), hit.alternativeTitles)
            assertEquals(more, search.hasMoreResults)
            assertTrue("synonyms" in requests.last() && "hasNextPage" in requests.last())
        }
    }

    @Test
    fun kitsuShikimoriAndBangumiKeepAlternateNamesWithoutTreatingOtherFieldsAsTitles() {
        val kitsu = json.decodeFromString<KitsuAlgoliaSearchResult>(
            """{"nbHits":1,"hits":[{"id":4,"canonicalTitle":"Main","titles":{"en":"English","blank":null},"abbreviatedTitles":["Alias"]}]}""",
        )
        assertEquals(listOf("English", "Alias"), kitsu.hits.single().toTrack().alternativeTitles)
        val russian = json.decodeFromString<SMManga>(
            """{"id":9,"name":"Main","russian":"Alternate","image":{"preview":""},"chapters":9,"score":2,"url":"","status":"","kind":""}""",
        )
        assertEquals(listOf("Alternate"), russian.toTrack(4).alternativeTitles)
        val subject = json.decodeFromString<BGMSearchResult>(
            """
                {"total":1,"limit":10,"offset":0,"data":[{"id":10,"name_cn":"Main","name":"Other",
                "infobox":[{"key":"别名","value":[{"v":"Alias"}]},{"key":"Author","value":"Not a title"}]}]}
            """.trimIndent(),
        )
        assertEquals(listOf("Other", "Main", "Alias"), subject.data.single().toTrackSearch(5).alternativeTitles)
    }

    @Test
    fun mangaUpdatesKeepsMatchedNameAndRejectsPartialSearches() {
        val api = MangaUpdatesApi(mockk(), client)
        for (total in listOf(1, 2)) {
            fixture = """{"total_hits":$total,"results":[{"hit_title":"Other","record":{"series_id":3,"title":"Main"}}]}"""
            val search = AutomaticTrackerSearch { true }
            val hit = runBlocking(search) { api.search("Other").single() }
            assertEquals("Main", hit.title)
            assertEquals("Other", hit.hitTitle)
            assertEquals(total > 1, search.hasMoreResults)
        }
    }

    @Test
    fun mangaBakaAutomaticQueriesAreLiteralAndReportPartialResults() {
        withMalUri {
            val service = MangaBaka(TrackerManager.MANGABAKA)
            for (total in listOf(1, 2)) {
                fixture = """
                    {"pagination":{"count":$total},"data":[{
                        "id":9,"cover":{"x250":{"x1":""}},"published":{},"status":"ongoing","type":"manga",
                        "titles":[{"language":"en","traits":[],"title":"Main","is_primary":true},
                            {"language":"ja","traits":[],"title":"Other","is_primary":true}]
                    }]}
                """.trimIndent()
                val search = AutomaticTrackerSearch { true }
                val hit = runBlocking(search) { service.search("id:42").single() }
                assertEquals(9L, hit.remote_id)
                assertEquals(listOf("Main", "Other"), hit.alternativeTitles)
                assertEquals(total > 1, search.hasMoreResults)
            }
        }
    }

    @Test
    fun newGroupEntryUsesSavedProgressOnlyWhenTheTrackerCanRepresentIt() {
        val tracker = Anilist(2L)
        val binding = BatchProgressScope.GroupBinding(listOf("Title"), 58, { true }, { true })
        val scope = BatchProgressScope(mockk(), 10L, tracker.id, 42L, setOf(10L), group = binding) { true }
        runBlocking(scope + AutomaticTrackerBind(tracker, tracker.signInRevision)) {
            val newEntry = item(tracker)
            newEntry.total_chapters = 40
            assertFalse(newEntry.startNewEntry(false))
            assertEquals(0.0, newEntry.last_chapter_read)
            newEntry.total_chapters = 58
            assertTrue(newEntry.startNewEntry(false))
            assertEquals(58.0, newEntry.last_chapter_read)
        }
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
    fun aniListGroupStartsAtSavedChapterWithoutReplacingPrivacyOrCompletingTheSeries() {
        privateEntry = """{"data":{"Page":{"mediaList":[]}}}"""
        val tracker = Anilist(2L)
        val binding = BatchProgressScope.GroupBinding(listOf("Title"), 58, { true }, { true })
        val scope = BatchProgressScope(mockk(), 10L, tracker.id, 42L, setOf(10L), group = binding) { true }
        val bound = runBlocking(scope + AutomaticTrackerBind(tracker, tracker.signInRevision)) {
            tracker.bind(item(tracker).apply { total_chapters = 58L }, false)
        }
        assertEquals(2, requests.size)
        val variables = json.parseToJsonElement(requests.last()).jsonObject.getValue("variables").jsonObject
        assertEquals("58", variables.getValue("progress").toString())
        assertEquals("\"CURRENT\"", variables.getValue("status").toString())
        assertFalse("private" in variables)
        assertEquals(3L, bound.library_id)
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

    private fun aniListVariables(index: Int = requests.lastIndex) =
        json.parseToJsonElement(requests[index]).jsonObject.getValue("variables").jsonObject

    private fun saved(service: Tracker, read: Double) = item(service).apply {
        library_id = 3L
        total_chapters = 12L
        last_chapter_read = read
        status = service.getReadingStatus()
    }

    @Test
    fun readingNeverSendsDatesTheTrackerAlreadyHas() {
        val tracker = Anilist(2L)
        for (chapter in listOf(1.0, 5.0, 12.0)) {
            val track = saved(tracker, chapter).apply {
                started_reading_date = 1_000L
                finished_reading_date = 2_000L
            }
            val updated = runBlocking { tracker.update(track, didReadChapter = true) }
            assertEquals(1_000L to 2_000L, updated.started_reading_date to updated.finished_reading_date)
            assertFalse("startedAt" in aniListVariables() || "completedAt" in aniListVariables())
        }
    }

    @Test
    fun firstAndLastChapterFillOnlyDatesAniListTrulyLacks() {
        val tracker = Anilist(2L)
        fun entry(started: String, completed: String) {
            privateEntry = privateEntry
                .replace(Regex("\"startedAt\":\\{[^}]*}"), "\"startedAt\":$started")
                .replace(Regex("\"completedAt\":\\{[^}]*}"), "\"completedAt\":$completed")
        }
        entry(started = "{}", completed = "{}")
        runBlocking { tracker.update(saved(tracker, 1.0), didReadChapter = true) }
        assertTrue("startedAt" in aniListVariables() && "completedAt" !in aniListVariables())
        runBlocking { tracker.update(saved(tracker, 12.0), didReadChapter = true) }
        assertTrue("completedAt" in aniListVariables() && "startedAt" !in aniListVariables())

        // Only a year, or a year and month: it reads as blank here but must survive.
        entry(started = "{\"year\":2020}", completed = "{\"year\":2021,\"month\":5}")
        for (chapter in listOf(1.0, 12.0)) {
            val updated = runBlocking { tracker.update(saved(tracker, chapter), didReadChapter = true) }
            assertEquals(0L to 0L, updated.started_reading_date to updated.finished_reading_date)
            assertFalse("startedAt" in aniListVariables() || "completedAt" in aniListVariables())
        }
    }

    @Test
    fun malOnlySendsDatesChangedHereAndCanStillClearOne() {
        withMalUri {
            val tracker = MyAnimeList(1L)
            fixture = """{"status":"reading","is_rereading":false,"num_chapters_read":5,"score":0}"""
            runBlocking { tracker.update(saved(tracker, 5.0).apply { started_reading_date = 1_000L }) }
            assertFalse("start_date" in requests.last() || "finish_date" in requests.last())

            runBlocking { tracker.update(saved(tracker, 1.0), didReadChapter = true) }
            assertTrue(Regex("start_date=\\d{4}-\\d{2}-\\d{2}") in requests.last())

            val cleared = saved(tracker, 5.0).apply { start_date_changed = true }
            runBlocking { tracker.update(cleared) }
            assertTrue("start_date=" in requests.last().split("&"))
            assertFalse("finish_date" in requests.last())
        }
    }

    @Test
    fun mangaBakaReplacementSendsBackDatesThatAreOnlyBlankHere() {
        val tracker = MangaBaka(TrackerManager.MANGABAKA)
        fixture = """{"data":{"state":"reading","start_date":"2020-05-04T00:00:00Z","finish_date":null,"is_private":true,"progress_chapter":4,"rating":80}}"""
        runBlocking { tracker.update(saved(tracker, 5.0)) }
        assertTrue("\"start_date\":\"2020-05-04\"" in requests.last())

        runBlocking { tracker.update(saved(tracker, 5.0).apply { start_date_changed = true }) }
        assertTrue("\"start_date\":null" in requests.last())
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

    private var privateEntry = """
        {"data":{"Page":{"mediaList":[{
          "id":3,"status":"PAUSED","scoreRaw":0,"progress":0,"private":true,
          "startedAt":{"year":2020,"month":1,"day":1},"completedAt":{},
          "media":{"id":42,"title":{"userPreferred":"Title"},"coverImage":{"large":""},"startDate":{},"staff":{"edges":[]}}
        }]}}}
    """.trimIndent()
}

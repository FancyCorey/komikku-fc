package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import android.util.Log
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupMangaTaste
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.sync.SyncNotifier
import eu.kanade.tachiyomi.data.sync.optional.OptionalSync
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HttpSyncWritePreconditionTest {
    @Before
    fun mockAndroidLogging() {
        mockkStatic(Log::class)
        every { Log.println(any(), any(), any()) } returns 0
    }

    @After
    fun restoreAndroidLogging() {
        unmockkStatic(Log::class)
    }

    @Test
    fun `WebDAV setup and competing creation preserve the new backup through conflict and explicit retry`() = runTest {
        val preferences = webDavPreferences()
        val competing = Backup(
            backupManga = emptyList(),
            backupMangaTastes = listOf(BackupMangaTaste(source = 19, url = "/remote", rating = 2)),
            backupLocalTrackedWorks = listOf(BackupLocalTrackedWork(id = "server-only")),
        )
        var stored = ByteArray(0)
        var etag: String? = null
        val writes = mutableListOf<Pair<String?, String?>>()
        val methods = mutableListOf<String>()
        val service = webDav(preferences) { request ->
            methods += request.method
            when (request.method) {
                "MKCOL" -> response(request, 201)
                "GET" -> if (etag == null) {
                    // Another client creates a backup after this GET's 404 snapshot.
                    stored = encode(competing)
                    etag = "\"other-device\""
                    response(request, 404)
                } else {
                    response(request, 200, stored, etag)
                }
                "PUT" -> {
                    val create = request.header("If-None-Match")
                    val update = request.header("If-Match")
                    writes += create to update
                    if ((create == "*" && etag != null) || (update != null && update != etag)) {
                        response(request, 412)
                    } else {
                        stored = Buffer().also { checkNotNull(request.body).writeTo(it) }.readByteArray()
                        etag = "\"updated\""
                        response(request, 200, etag = etag)
                    }
                }
                else -> error("Unexpected method")
            }
        }

        assertNull(service.doSync(local, tasteProfile = false))
        assertEquals(listOf("MKCOL", "GET", "PUT"), methods)
        assertEquals(listOf<Pair<String?, String?>>("*" to null), writes)
        assertEquals("", preferences.lastSyncEtag.get())
        assertEquals(competing, decode(stored))

        assertNotNull(service.doSync(local, tasteProfile = false))
        assertEquals("*" to null, writes[0])
        assertEquals(null to "\"other-device\"", writes[1])
        assertEquals(2, writes.size)
        val rewritten = decode(stored)
        assertEquals(competing.backupMangaTastes, rewritten.backupMangaTastes)
        assertEquals(competing.backupLocalTrackedWorks, rewritten.backupLocalTrackedWorks)
        assertTrue(rewritten.backupPreferences.containsAll(checkNotNull(local.backup).backupPreferences))
        assertEquals("\"updated\"", preferences.lastSyncEtag.get())
    }

    @Test
    fun `WebDAV creates an absent backup with the wildcard precondition`() = runTest {
        val preferences = webDavPreferences()
        val service = webDav(preferences) { request ->
            when (request.method) {
                "MKCOL" -> response(request, 201)
                "GET" -> response(request, 404)
                "PUT" -> {
                    assertEquals("*", request.header("If-None-Match"))
                    assertNull(request.header("If-Match"))
                    response(request, 201, etag = "\"new\"")
                }
                else -> error("Unexpected method")
            }
        }
        assertNotNull(service.doSync(local, tasteProfile = false))
        assertEquals("\"new\"", preferences.lastSyncEtag.get())
    }

    @Test
    fun `WebDAV existing objects with missing weak or wildcard ETags receive no PUT`() = runTest {
        for (etag in listOf(null, "W/\"weak\"", "*", "unquoted")) {
            val methods = mutableListOf<String>()
            val service = webDav(webDavPreferences()) { request ->
                methods += request.method
                when (request.method) {
                    "MKCOL" -> response(request, 201)
                    "GET" -> response(request, 200, encode(checkNotNull(local.backup)), etag)
                    else -> error("Invalid revision must block PUT")
                }
            }
            assertNull(service.doSync(local, tasteProfile = false))
            assertEquals(listOf("MKCOL", "GET"), methods)
        }
    }

    @Test
    fun `SyncYomi v1 initializes a new account after two absent reads`() = runTest {
        val preferences = syncYomiPreferences()
        val requests = mutableListOf<Request>()
        val service = syncYomi(preferences) { request ->
            requests += request
            when (request.method) {
                "GET" -> response(request, 404)
                // v1 accepts the header, but its first-write handler ignores it.
                "PUT" -> response(request, 200, etag = "uuid=first")
                else -> error("Unexpected method")
            }
        }

        assertNotNull(service.doSync(local, tasteProfile = false))
        assertEquals(listOf("GET", "GET", "PUT"), requests.map { it.method })
        assertNull(requests[1].header("If-None-Match"))
        assertNull(requests[2].header("If-Match"))
        assertEquals("*", requests[2].header("If-None-Match"))
        assertEquals("uuid=first", preferences.lastSyncEtag.get())
    }

    @Test
    fun `SyncYomi v1 stops bootstrap when a peer appears on recheck and merges on retry`() = runTest {
        val preferences = syncYomiPreferences()
        preferences.lastSyncEtag.set("uuid=previous")
        val remote = Backup(
            backupManga = emptyList(),
            backupMangaTastes = listOf(BackupMangaTaste(source = 19, url = "/peer", rating = 2)),
            backupLocalTrackedWorks = listOf(BackupLocalTrackedWork(id = "peer")),
        )
        val requests = mutableListOf<Request>()
        var stored = encode(remote)
        val service = syncYomi(preferences) { request ->
            requests += request
            when (request.method) {
                "GET" -> if (requests.size == 1) response(request, 404) else response(request, 200, stored, "uuid=peer")
                "PUT" -> {
                    stored = Buffer().also { checkNotNull(request.body).writeTo(it) }.readByteArray()
                    response(request, 200, etag = "uuid=merged")
                }
                else -> error("Unexpected method")
            }
        }

        assertNull(service.doSync(local, tasteProfile = false))
        assertEquals(listOf("GET", "GET"), requests.map { it.method })
        assertEquals("uuid=previous", requests[0].header("If-None-Match"))
        assertNull(requests[1].header("If-None-Match"))
        assertEquals("uuid=previous", preferences.lastSyncEtag.get())
        assertEquals(remote, decode(stored))

        assertNotNull(service.doSync(local, tasteProfile = false))
        assertEquals(listOf("GET", "GET", "GET", "PUT"), requests.map { it.method })
        assertEquals("uuid=peer", requests.last().header("If-Match"))
        assertNull(requests.last().header("If-None-Match"))
        assertEquals(remote.backupMangaTastes, decode(stored).backupMangaTastes)
        assertEquals(remote.backupLocalTrackedWorks, decode(stored).backupLocalTrackedWorks)
    }

    @Test
    fun `SyncYomi v1 uses the exact opaque revision and stops on an existing backup 412`() = runTest {
        val preferences = syncYomiPreferences()
        val remote = Backup(
            backupManga = emptyList(),
            backupPreferences = listOf(BackupPreference("remote-only", StringPreferenceValue("server value"))),
        )
        val requests = mutableListOf<Request>()
        var rejected = false
        val service = syncYomi(preferences) { request ->
            requests += request
            when (request.method) {
                "GET" -> response(request, 200, encode(remote), "uuid=server-revision")
                "PUT" -> if (rejected) response(request, 412) else response(request, 200, etag = "uuid=updated")
                else -> error("Unexpected method")
            }
        }

        assertNotNull(service.doSync(local, tasteProfile = false))
        assertEquals("uuid=updated", preferences.lastSyncEtag.get())
        rejected = true
        assertNull(service.doSync(local, tasteProfile = false))
        assertEquals("uuid=updated", preferences.lastSyncEtag.get())
        assertEquals(listOf("GET", "PUT", "GET", "PUT"), requests.map { it.method })
        val writes = requests.filter { it.method == "PUT" }
        assertEquals(List(2) { "uuid=server-revision" }, writes.map { it.header("If-Match") })
        assertTrue(writes.all { it.header("If-None-Match") == null })
    }

    @Test
    fun `protected HTTP uploads preserve unapplied ordinary data on retry after opt out`() = runTest {
        for (useWebDav in listOf(true, false)) {
            val preferences = if (useWebDav) webDavPreferences() else syncYomiPreferences()
            val remoteOnly = BackupPreference("remote-only", StringPreferenceValue("keep"))
            var stored = Backup(backupManga = emptyList(), backupPreferences = listOf(remoteOnly))
            var revision = "\"original\""
            preferences.lastSyncEtag.set(revision)
            var writes = 0
            val handle: (Request) -> Response = { request ->
                when (request.method) {
                    "MKCOL" -> response(request, 201)
                    "GET" -> if (request.header("If-None-Match") == revision) {
                        response(request, 304, etag = revision)
                    } else {
                        response(request, 200, encode(stored), revision)
                    }
                    "PUT" -> {
                        assertEquals(revision, request.header("If-Match"))
                        assertEquals("", preferences.lastSyncEtag.get())
                        stored = decode(Buffer().also { checkNotNull(request.body).writeTo(it) }.readByteArray())
                        writes++
                        revision = "\"upload-$writes\""
                        response(request, 200, etag = revision)
                    }
                    else -> error("Unexpected method")
                }
            }
            val service = if (useWebDav) webDav(preferences, handle) else syncYomi(preferences, handle)
            val optional = mockk<OptionalSync>()
            coEvery { optional.prepare(any(), any()) } coAnswers {
                firstArg<Backup>().copy(savedForYou = "saved-page-payload")
            }
            every { optional.checkConsent() } returns Unit
            service.optional = optional

            assertNotNull(service.doSync(local, tasteProfile = false))
            assertEquals("", preferences.lastSyncEtag.get())
            // Simulate an interrupted local apply, then switch off optional sync before retrying.
            service.optional = null
            val retry = checkNotNull(service.doSync(local, tasteProfile = false))
            assertTrue(retry.restoreOrdinary)
            assertTrue(remoteOnly in retry.backup.backupPreferences)
            assertTrue(remoteOnly in stored.backupPreferences)
            assertEquals("saved-page-payload", stored.savedForYou)
            assertEquals(2, writes)
        }
    }

    @Test
    fun `304 skips ordinary merge only when the backup has no optional fields`() = runTest {
        val request = Request.Builder().url("https://sync.invalid/backup").build()
        val revision = "\"unchanged\""
        val ordinary = checkNotNull(local.backup)
        for (hasOptionalSections in listOf(false, true)) {
            val backup = if (hasOptionalSections) ordinary.copy(savedForYou = "saved-page-payload") else ordinary
            val etags = mutableListOf<String?>()
            val remote = checkNotNull(
                readHttpSyncSnapshot(
                    lastEtag = revision,
                    fetch = { etag ->
                        etags += etag
                        if (etag == null) response(request, 200, encode(backup), revision) else response(request, 304)
                    },
                    decode = ::decode,
                ),
            )
            assertEquals(listOf(revision, null), etags)
            assertEquals(hasOptionalSections, remote.mergeOrdinary)
        }
    }

    @Test
    fun `SyncYomi blocks optional bootstrap and existing optional backups without strong validators`() = runTest {
        val methods = mutableListOf<String>()
        var remote: Backup? = null
        var revision: String? = null
        val service = syncYomi(syncYomiPreferences()) { request ->
            methods += request.method
            check(request.method == "GET") { "Unsafe PUT" }
            val backup = remote
            if (backup == null) response(request, 404) else response(request, 200, encode(backup), revision)
        }
        service.optional = mockk()
        assertNull(service.doSync(local, tasteProfile = false))

        remote = checkNotNull(local.backup)
        revision = "uuid=opaque"
        assertNull(service.doSync(local, tasteProfile = false))

        service.optional = null
        remote = checkNotNull(local.backup).copy(syncedTracking = "tracking-payload")
        for (etag in listOf(null, "W/\"weak\"", "*", "uuid=opaque")) {
            revision = etag
            assertNull(service.doSync(local, tasteProfile = false))
        }
        assertEquals(List(6) { "GET" }, methods)
    }

    @Test
    fun `HTTP rechecks optional consent after preparing and before PUT`() = runTest {
        for (useWebDav in listOf(true, false)) {
            val preferences = if (useWebDav) webDavPreferences() else syncYomiPreferences()
            val methods = mutableListOf<String>()
            val handle: (Request) -> Response = { request ->
                methods += request.method
                when (request.method) {
                    "MKCOL" -> response(request, 201)
                    "GET" -> response(request, 200, encode(checkNotNull(local.backup)), "\"original\"")
                    else -> error("Revoked consent must block PUT")
                }
            }
            val service = if (useWebDav) webDav(preferences, handle) else syncYomi(preferences, handle)
            val optional = mockk<OptionalSync>()
            coEvery { optional.prepare(any(), any()) } coAnswers { firstArg<Backup>() }
            every { optional.checkConsent() } throws IllegalStateException("Consent changed")
            service.optional = optional

            assertNull(service.doSync(local, tasteProfile = false))
            assertEquals(if (useWebDav) listOf("MKCOL", "GET") else listOf("GET"), methods)
        }
    }

    private fun syncYomiPreferences() = SyncPreferences(FakePreferenceStore()).apply {
        clientHost.set("https://sync.invalid")
    }

    private fun syncYomi(preferences: SyncPreferences, handle: (Request) -> Response): SyncYomiSyncService {
        val client = fakeClient { request ->
            if (request.method == "POST") response(request, 204) else handle(request)
        }
        return SyncYomiSyncService(mockk(relaxed = true), Json, preferences, mockk(relaxed = true), ProtoBuf, client)
    }

    private val local = SyncData(
        deviceId = "test",
        backup = Backup(
            backupManga = emptyList(),
            backupPreferences = listOf(BackupPreference("ordinary", StringPreferenceValue("value"))),
        ),
    )

    private fun webDavPreferences() = SyncPreferences(FakePreferenceStore()).apply {
        webDavUrl.set("https://sync.invalid")
        webDavUsername.set("test")
        webDavPassword.set("test")
        webDavFolder.set("backup")
    }

    private fun webDav(preferences: SyncPreferences, handle: (Request) -> Response): WebDavSyncService =
        WebDavSyncService(mockk<Context>(relaxed = true), Json, preferences, mockk<SyncNotifier>(relaxed = true), ProtoBuf, fakeClient(handle))

    private fun fakeClient(handle: (Request) -> Response) = Call.Factory { request ->
        val call = mockk<Call>()
        every { call.enqueue(any()) } answers {
            firstArg<Callback>().onResponse(call, handle(request))
        }
        call
    }

    private fun encode(backup: Backup) = ProtoBuf.encodeToByteArray(Backup.serializer(), backup)

    private fun decode(bytes: ByteArray) = ProtoBuf.decodeFromByteArray(Backup.serializer(), bytes)

    private fun response(request: Request, code: Int, bytes: ByteArray = byteArrayOf(), etag: String? = null): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Fake")
            .body(bytes.toResponseBody())
            .apply { etag?.let { header("ETag", it) } }
            .build()
}

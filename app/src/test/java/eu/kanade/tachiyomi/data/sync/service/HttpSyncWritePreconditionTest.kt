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
import exh.util.FakePreferenceStore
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
                    if (create == "*" && etag != null || update != null && update != etag) {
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
        assertEquals("", preferences.lastSyncEtag().get())
        assertEquals(competing, decode(stored))

        assertNotNull(service.doSync(local, tasteProfile = false))
        assertEquals("*" to null, writes[0])
        assertEquals(null to "\"other-device\"", writes[1])
        assertEquals(2, writes.size)
        val rewritten = decode(stored)
        assertEquals(competing.backupMangaTastes, rewritten.backupMangaTastes)
        assertEquals(competing.backupLocalTrackedWorks, rewritten.backupLocalTrackedWorks)
        assertTrue(rewritten.backupPreferences.containsAll(checkNotNull(local.backup).backupPreferences))
        assertEquals("\"updated\"", preferences.lastSyncEtag().get())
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
        assertEquals("\"new\"", preferences.lastSyncEtag().get())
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
    fun `SyncYomi v1 sends no PUT for a missing backup and uses the exact opaque revision for updates`() = runTest {
        val preferences = SyncPreferences(FakePreferenceStore())
        preferences.clientHost().set("https://sync.invalid")
        val remote = Backup(
            backupManga = emptyList(),
            backupPreferences = listOf(BackupPreference("remote-only", StringPreferenceValue("server value"))),
        )
        val writes = mutableListOf<Pair<String?, String?>>()
        var existing = false
        var rejected = false
        val client = fakeClient { request ->
            when (request.method) {
                "POST" -> response(request, 204)
                "GET" -> if (existing) {
                    response(request, 200, encode(remote), "uuid=server-revision")
                } else {
                    response(request, 404)
                }
                "PUT" -> {
                    writes += request.header("If-None-Match") to request.header("If-Match")
                    if (rejected) response(request, 412) else response(request, 200, etag = "uuid=updated")
                }
                else -> error("Unexpected method")
            }
        }
        val service = SyncYomiSyncService(mockk(relaxed = true), Json, preferences, mockk(relaxed = true), ProtoBuf, client)

        assertNull(service.doSync(local, tasteProfile = false))
        assertTrue(writes.isEmpty())
        existing = true
        assertNotNull(service.doSync(local, tasteProfile = false))
        assertEquals("uuid=updated", preferences.lastSyncEtag().get())
        rejected = true
        assertNull(service.doSync(local, tasteProfile = false))
        assertEquals("uuid=updated", preferences.lastSyncEtag().get())
        assertEquals(List(2) { null to "uuid=server-revision" }, writes)
    }

    private val local = SyncData(
        deviceId = "test",
        backup = Backup(
            backupManga = emptyList(),
            backupPreferences = listOf(BackupPreference("ordinary", StringPreferenceValue("value"))),
        ),
    )

    private fun webDavPreferences() = SyncPreferences(FakePreferenceStore()).apply {
        webDavUrl().set("https://sync.invalid")
        webDavUsername().set("test")
        webDavPassword().set("test")
        webDavFolder().set("backup")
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

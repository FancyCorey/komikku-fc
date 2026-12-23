package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import com.google.api.client.http.ByteArrayContent
import com.google.api.client.http.HttpHeaders
import com.google.api.client.http.HttpResponseException
import com.google.api.client.http.LowLevelHttpRequest
import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.testing.http.MockHttpTransport
import com.google.api.client.testing.http.MockLowLevelHttpRequest
import com.google.api.client.testing.http.MockLowLevelHttpResponse
import com.google.api.services.drive.Drive
import com.google.api.services.drive.model.File
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupMangaTaste
import exh.util.FakePreferenceStore
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveConflictTest {
    private val preferences = SyncPreferences(FakePreferenceStore()).apply { tasteProfileSyncEnabled().set(true) }
    private val sync = object : SyncService(mockk<Context>(), Json, preferences) {
        override suspend fun doSync(syncData: SyncData, tasteProfile: Boolean): SyncResult? = error("Offline only")
    }
    private val empty = Backup(backupManga = emptyList())

    private fun rating(name: String) = SyncData(
        name,
        empty.copy(backupMangaTastes = listOf(BackupMangaTaste(mangaId = 1, source = 19, url = "/$name", title = name, rating = 2))),
    )

    private fun snapshot(backup: Backup, version: Int) =
        DriveSnapshot("same-file", SyncRemoteSnapshot(backup, true, "\"$version\""))

    private fun failure(code: Int) = HttpResponseException.Builder(code, "test", HttpHeaders()).build()

    @Test
    fun overlappingChangesAreMergedOnRetry() = runTest {
        var cloud = snapshot(empty, 1)
        val initial = cloud
        var writes = 0
        suspend fun write(upload: SyncData, target: DriveSnapshot?) {
            writes++
            if (target?.remote?.revision != cloud.remote.revision) throw failure(412)
            cloud = snapshot(checkNotNull(upload.backup), writes + 1)
        }
        sync.transferDriveSnapshot(rating("alpha"), true, { initial }, ::write)
        var reads = 0
        val result = sync.transferDriveSnapshot(rating("beta"), true, { if (reads++ == 0) initial else cloud }, ::write)
        assertEquals(3, writes)
        assertEquals(setOf("/alpha", "/beta"), cloud.remote.backup.backupMangaTastes.map { it.url }.toSet())
        assertEquals(cloud.remote.backup, result.backup)
    }

    @Test
    fun repeatedConflictsAreBoundedAndOtherFailuresAreNotRetried() = runTest {
        for (code in listOf(412, 403, 500)) {
            var writes = 0
            val error = runCatching {
                sync.transferDriveSnapshot(rating("alpha"), true, { snapshot(empty, writes) }) { _, _ ->
                    writes++
                    throw failure(code)
                }
            }.exceptionOrNull()
            assertEquals(code, (error as HttpResponseException).statusCode)
            assertEquals(if (code == 412) 3 else 1, writes)
        }
    }

    @Test
    fun conflictDoesNotRecreateDeletedFile() = runTest {
        var writes = 0
        val error = runCatching {
            sync.transferDriveSnapshot(rating("alpha"), true, { if (writes == 0) snapshot(empty, 1) else null }) { _, _ ->
                writes++
                throw failure(412)
            }
        }.exceptionOrNull()
        assertTrue(error is HttpResponseException)
        assertEquals(1, writes)
    }

    @Test
    fun replacedFileIsNotOverwritten() = runTest {
        var writes = 0
        val error = runCatching {
            sync.transferDriveSnapshot(rating("alpha"), true, {
                snapshot(empty, 1).copy(fileId = "file-$writes")
            }) { _, _ ->
                writes++
                throw failure(412)
            }
        }.exceptionOrNull()
        assertTrue(error is HttpResponseException)
        assertEquals(1, writes)
    }

    @Test
    fun actualDriveRequestCarriesStrongPrecondition() {
        for (invalid in listOf(null, "", "*", "W/\"1\"", "\"1\", \"2\"")) {
            assertTrue(runCatching { strongDriveRevision(invalid) }.isFailure)
        }
        val transport = object : MockHttpTransport() {
            override fun buildRequest(method: String, url: String): LowLevelHttpRequest =
                object : MockLowLevelHttpRequest(url) {
                    override fun execute(): MockLowLevelHttpResponse {
                        if (method == "GET") {
                            return MockLowLevelHttpResponse().setStatusCode(200).setContentType("application/json")
                                .addHeader("ETag", "\"1\"").setContent("{}")
                        }
                        assertTrue(url.contains("uploadType=multipart"))
                        assertEquals("\"1\"", getFirstHeaderValue("If-Match"))
                        return MockLowLevelHttpResponse().setStatusCode(412).setContentType("application/json").setContent("{}")
                    }
                }
        }
        val drive = Drive.Builder(transport, GsonFactory.getDefaultInstance(), null).setApplicationName("Test").build()
        val (_, revision) = readDriveRevision(drive, "same-file")
        val target = DriveSnapshot("same-file", SyncRemoteSnapshot(empty, true, revision))
        val failure = runCatching {
            updateDriveFile(drive, target, File(), ByteArrayContent("application/octet-stream", byteArrayOf(1)))
        }.exceptionOrNull()
        assertEquals(412, (failure as HttpResponseException).statusCode)
    }
}

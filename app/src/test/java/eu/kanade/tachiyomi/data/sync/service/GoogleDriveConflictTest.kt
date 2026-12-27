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
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupMangaTaste
import exh.util.FakePreferenceStore
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GoogleDriveConflictTest {
    @get:Rule
    val folder = TemporaryFolder()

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
    fun firstUploadRefusesTooManyDecisionsBeforeCallingDrive() = runTest {
        val row = mockk<eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceIdentityDecision>()
        val rows = List(tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy.MAX_TRANSFER_ROWS + 1) { row }
        val local = SyncData("local", empty.copy(backupCrossSourceIdentityDecisions = rows))
        var writes = 0
        val failure = runCatching {
            sync.transferDriveSnapshot(local, true, read = { null }) { _, _ -> writes++ }
        }.exceptionOrNull()
        assertEquals(0, writes)
        assertEquals(DriveIssue.SIZE, (failure as DriveFailure).issue)
    }

    @Test
    fun oversizedFirstUploadMakesZeroDriveRequests() = runTest {
        var requests = 0
        val transport = object : MockHttpTransport() {
            override fun buildRequest(method: String, url: String): LowLevelHttpRequest {
                requests++
                error("Unexpected Drive request")
            }
        }
        val drive = Drive.Builder(transport, GsonFactory.getDefaultInstance(), null).setApplicationName("Test").build()
        // Reuse a compressible payload. Protobuf framing pushes it over the raw limit.
        val payload = "x".repeat(1024 * 1024)
        val rows = List(DRIVE_SNAPSHOT_BYTES / payload.length) { BackupManga(7, "/$it", payload) }
        val local = SyncData("tablet", Backup(rows))
        val failure = runCatching {
            sync.transferDriveSnapshot(local, false, read = { null }) { upload, target ->
                pushDriveSnapshot(drive, upload, target, kotlinx.serialization.protobuf.ProtoBuf, "test.gz") { "empty" }
            }
        }.exceptionOrNull()
        assertEquals(0, requests)
        assertEquals(DriveIssue.SIZE, (failure as DriveFailure).issue)
    }

    @Test
    fun driveSnapshotLimitAppliesBeforeCompressionAndAfterDecompression() {
        checkDriveSnapshotSize(DRIVE_SNAPSHOT_BYTES)
        val failure = runCatching { checkDriveSnapshotSize(DRIVE_SNAPSHOT_BYTES + 1) }.exceptionOrNull()
        assertEquals(DriveIssue.SIZE, (failure as DriveFailure).issue)
    }

    @Test
    fun separatesUnreadableArchivesFromUnsupportedSyncData() {
        val compressed = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(compressed).use { it.write(byteArrayOf(0)) }
        fun failureOf(input: ByteArray): DriveIssue {
            val result = runCatching { decodeDriveBackup(input.inputStream(), kotlinx.serialization.protobuf.ProtoBuf) }
            return (result.exceptionOrNull() as DriveFailure).issue
        }
        assertEquals(DriveIssue.ARCHIVE, failureOf(byteArrayOf(1, 2, 3)))
        assertEquals(DriveIssue.FORMAT, failureOf(compressed.toByteArray()))
    }

    @Test
    fun reportsDriveFailuresWithoutProviderDetails() {
        for ((code, issue) in listOf(
            401 to DriveIssue.AUTHORIZATION,
            403 to DriveIssue.ACCESS,
            412 to DriveIssue.CONFLICT,
            429 to DriveIssue.BUSY,
            500 to DriveIssue.BUSY,
            400 to DriveIssue.UPLOAD,
        )) {
            val safe = driveFailure(failure(code), DriveIssue.UPLOAD)
            assertEquals(issue, safe.issue)
            assertEquals(issue.name, safe.message)
            assertTrue(safe.cause == null)
        }
        val offline = java.net.UnknownHostException("private host")
        assertEquals(DriveIssue.NETWORK, driveFailure(offline, DriveIssue.LOOKUP).issue)
        val missing = runCatching { strongDriveRevision(null) }.exceptionOrNull() as DriveFailure
        assertEquals(DriveIssue.REVISION, driveFailure(missing, DriveIssue.DOWNLOAD).issue)
        assertEquals(DriveIssue.DOWNLOAD, driveFailure(Exception("private data"), DriveIssue.DOWNLOAD).issue)
    }

    @Test
    fun conditionalRetryJournalsTheExactRemoteItOverwrites() = runTest {
        val journal = DriveJournal(folder.root)
        val local = rating("tablet")
        val initial = checkNotNull(rating("first").backup)
        val fresh = checkNotNull(rating("second").backup)
        var writes = 0
        var token = ""
        val result = sync.transferDriveSnapshot(
            local,
            true,
            read = { if (writes == 0) snapshot(initial, 1) else snapshot(fresh, 2) },
            resolve = { target ->
                val remote = target.remote
                val here = checkNotNull(local.backup)
                val plan = journal.resolve(target.fileId, here, remote.backup, remote.revision) {
                    sync.driveSections(here, remote.backup, true)
                }
                token = plan.token
                plan.candidate
            },
            onRejected = { journal.rejected(token) },
            write = { _, target ->
                assertEquals(checkNotNull(target).remote.backup, journal.remoteRecovery())
                if (writes++ == 0) throw failure(412)
            },
        )
        assertEquals(2, writes)
        assertTrue(journal.complete(token))
        assertEquals(local.backup, journal.recovery())
        assertEquals(fresh, journal.remoteRecovery())
        assertEquals(setOf("/tablet", "/second"), result.backup.backupMangaTastes.map { it.url }.toSet())
    }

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
        sync.transferDriveSnapshot(rating("alpha"), true, { initial }, write = ::write)
        var reads = 0
        val result = sync.transferDriveSnapshot(rating("beta"), true, { if (reads++ == 0) initial else cloud }, write = ::write)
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
    fun staleDownloadCannotBeMergedUnderANewerRevision() {
        val proto = kotlinx.serialization.protobuf.ProtoBuf
        val compressed = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(compressed).use {
            it.write(proto.encodeToByteArray(Backup.serializer(), checkNotNull(rating("local").backup)))
        }
        val bytes = compressed.toByteArray()
        val digest = java.security.MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals(1, decodeVerifiedDriveBackup(bytes.inputStream(), proto, digest).backupMangaTastes.size)
        val failure = runCatching { decodeVerifiedDriveBackup(bytes.inputStream(), proto, "0".repeat(32)) }.exceptionOrNull()
        assertEquals(DriveIssue.CONFLICT, (failure as DriveFailure).issue)
    }

    @Test
    fun actualDriveRequestCarriesStrongPrecondition() {
        for (invalid in listOf(null, "", "*", "W/\"1\"", "\"1\", \"2\"")) {
            assertTrue(runCatching { strongDriveRevision(invalid) }.isFailure)
        }
        var status = 412
        val transport = object : MockHttpTransport() {
            override fun buildRequest(method: String, url: String): LowLevelHttpRequest =
                object : MockLowLevelHttpRequest(url) {
                    override fun execute(): MockLowLevelHttpResponse {
                        if (method == "GET") {
                            assertTrue(url.contains("/drive/v2/files/same-file?"))
                            val json = """{"etag":"\"1\"","md5Checksum":"00000000000000000000000000000000","properties":[{"key":"deviceId","value":"local","visibility":"PRIVATE"},{"key":"deviceId","value":"other","visibility":"PUBLIC"}]}"""
                            return MockLowLevelHttpResponse().setStatusCode(200).setContentType("application/json")
                                .setContent(json)
                        }
                        assertEquals("PUT", method)
                        assertTrue(url.contains("/upload/drive/v2/files/same-file?"))
                        assertTrue(contentType.startsWith("multipart/related"))
                        assertTrue(contentAsString.contains("PRIVATE"))
                        assertTrue(contentAsString.contains("deviceId"))
                        assertTrue(url.contains("uploadType=multipart"))
                        assertEquals("\"1\"", getFirstHeaderValue("If-Match"))
                        return MockLowLevelHttpResponse().setStatusCode(status).setContentType("application/json").setContent("{}")
                    }
                }
        }
        val drive = Drive.Builder(transport, GsonFactory.getDefaultInstance(), null).setApplicationName("Test").build()
        val (properties, revision) = readDriveRevision(drive, "same-file")
        assertEquals("local", properties["deviceId"])
        val target = DriveSnapshot("same-file", SyncRemoteSnapshot(empty, true, revision))
        val metadata = File().setAppProperties(mapOf("deviceId" to "local"))
        val failure = runCatching {
            updateDriveFile(drive, target, metadata, ByteArrayContent("application/octet-stream", byteArrayOf(1)))
        }.exceptionOrNull()
        assertEquals(412, (failure as HttpResponseException).statusCode)
        status = 200
        updateDriveFile(drive, target, metadata, ByteArrayContent("application/octet-stream", byteArrayOf(1)))
    }
}

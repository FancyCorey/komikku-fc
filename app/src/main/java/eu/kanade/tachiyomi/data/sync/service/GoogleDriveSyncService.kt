package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.ByteArrayContent
import com.google.api.client.http.GenericUrl
import com.google.api.client.http.HttpResponseException
import com.google.api.client.http.MultipartContent
import com.google.api.client.http.json.JsonHttpContent
import com.google.api.services.drive.Drive
import com.google.api.services.drive.model.File
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import eu.kanade.tachiyomi.data.sync.SyncNotifier
import eu.kanade.tachiyomi.util.system.isDebugBuildType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import logcat.logcat
import okio.HashingSource
import okio.buffer
import okio.source
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class GoogleDriveSyncService(context: Context, json: Json, syncPreferences: SyncPreferences) : SyncService(
    context,
    json,
    syncPreferences,
) {
    constructor(context: Context) : this(
        context,
        Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        },
        Injekt.get<SyncPreferences>(),
    )

    enum class DeleteSyncDataStatus {
        NOT_INITIALIZED,
        NO_FILES,
        SUCCESS,
        ERROR,
    }

    private val appName = context.stringResource(MR.strings.app_name)

    private val remoteFileName = driveFileName(appName, isDebugBuildType)

    private val googleDriveService: GoogleDriveService = Injekt.get()

    private val protoBuf: ProtoBuf = Injekt.get()

    // KMK: the manager completes this only after applying the accepted state.
    internal var pendingToken: String? = null
        private set

    internal var previousCategoryNames: Set<String> = emptySet()
        private set

    override suspend fun doSync(syncData: SyncData, tasteProfile: Boolean): SyncResult? =
        syncCaptured(syncData, syncPreferences.getSyncSettings().copy(tasteProfile = tasteProfile))

    internal suspend fun syncCaptured(syncData: SyncData, options: SyncSettings): SyncResult? {
        pendingToken = null
        previousCategoryNames = emptySet()
        val tasteProfile = options.tasteProfile
        return withIOContext {
            var stage = DriveIssue.AUTHORIZATION
            try {
                val drive = googleDriveService.authorizedDrive()
                if (BuildConfig.KMK_DRIVE_READ_ONLY) {
                    stage = DriveIssue.LOOKUP
                    val found = pullSyncData(drive, SyncData(backup = Backup(backupManga = emptyList()))) != null
                    val result = if (found) R.string.kmk_drive_check_readable else R.string.kmk_drive_check_missing
                    SyncNotifier(context).showDriveCheck(context.getString(result))
                    return@withIOContext null
                }
                val journal = DriveJournal(context.noBackupFilesDir)
                check(options == syncPreferences.getSyncSettings())
                val local = SyncBackupPolicy.outgoing(checkNotNull(syncData.backup), tasteProfile)
                val account = googleDriveService.connectedAccount()
                val removalCheck = DriveRemovalGuard.beginSync(DriveRemovalGuard.owner(account, syncData.deviceId, options))
                fun scope(id: String) = driveScope(account, syncData.deviceId, id, options)
                var replay = false
                transferDriveSnapshot(
                    syncData,
                    tasteProfile,
                    read = {
                        stage = DriveIssue.LOOKUP
                        pullSyncData(drive, syncData).also { current ->
                            journal.reconcileDeletion(scope(""), current?.let { scope(it.fileId) })
                            stage = DriveIssue.MERGE
                        }
                    },
                    resolve = { target ->
                        val remote = target.remote.backup.copy(syncedTracking = null, savedForYou = null)
                        val key = scope(target.fileId)
                        val plan = journal.resolve(
                            key,
                            local,
                            remote,
                            target.remote.revision,
                            verify = { if (options.libraryEntries) removalCheck.check(key, local, remote, it) },
                        ) { base ->
                            val sections = driveSections(local, remote, tasteProfile)
                            val ordinary = DriveMerge.merge(
                                base,
                                local,
                                remote,
                                sections,
                                options,
                                priorLocal,
                                pendingBookmarks,
                                pendingMarks,
                            )
                            if (tasteProfile) DriveTasteMerge.merge(base, local, remote, ordinary) else ordinary
                        }
                        previousCategoryNames = plan.completedCategoryNames
                        pendingToken = plan.token
                        replay = plan.replay
                        plan.candidate
                    },
                    onRejected = { journal.rejected(checkNotNull(pendingToken)) },
                    write = { upload, target ->
                        check(options == syncPreferences.getSyncSettings() && options.tasteProfile == tasteProfile)
                        currentCoroutineContext().ensureActive()
                        // KMK: preserve optional sections even when only the ordinary journal is replaying.
                        val previous = target?.remote?.backup
                        val ordinary = checkNotNull(upload.backup)
                        val outgoing = optional?.prepare(ordinary, previous) ?: ordinary.copy(
                            syncedTracking = previous?.syncedTracking,
                            savedForYou = previous?.savedForYou,
                        )
                        if (replay && outgoing.syncedTracking == previous?.syncedTracking &&
                            outgoing.savedForYou == previous?.savedForYou
                        ) {
                            return@transferDriveSnapshot
                        }
                        if (target == null) {
                            // No prior shared file exists. A failed create must not leave an
                            // unbound journal entry. The next attempt always lists Drive first.
                            journal.checkCanCreate()
                        }
                        stage = DriveIssue.UPLOAD
                        val wire = upload.copy(backup = outgoing)
                        val id = pushDriveSnapshot(drive, wire, target, protoBuf, remoteFileName) {
                            context.stringResource(MR.strings.empty_backup_error)
                        }
                        if (target == null) {
                            // Persist the returned identity before the follow-up listing can fail.
                            // Completion still requires a unique file and successful local apply.
                            pendingToken = journal.prepare(scope(id), local, null, checkNotNull(upload.backup))
                            if (getAppDataFileList(drive).singleOrNull()?.id != id) throw DriveFailure(DriveIssue.MULTIPLE_FILES)
                        }
                        stage = DriveIssue.MERGE
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: GoogleDriveAuthorizationRequired) {
                throw e
            } catch (e: Exception) {
                // KMK: classify only after conditional-write retries. Never log the provider response.
                val failure = driveFailure(e, stage)
                logcat(LogPriority.ERROR, "SyncService") { "Google Drive sync failed: ${failure.issue}" }
                throw failure
            }
        }
    }

    private fun pullSyncData(drive: Drive, local: SyncData): DriveSnapshot? {
        val fileList = getAppDataFileList(drive)
        if (fileList.isEmpty()) {
            logcat(LogPriority.INFO) { "No files found in app data" }
            return null
        }

        val remoteFile = fileList.singleOrNull() ?: throw DriveFailure(DriveIssue.MULTIPLE_FILES)
        val gdriveFileId = requireNotNull(remoteFile.id)
        logcat(LogPriority.DEBUG) { "Google Drive sync file located" }

        try {
            // KMK: capture the revision before reading content. A later update must match this exact version.
            val (properties, revision, checksum) = readDriveRevision(drive, gdriveFileId)
            drive.files().get(gdriveFileId).executeMediaAsInputStream().use { inputStream ->
                val backup = decodeVerifiedDriveBackup(inputStream, protoBuf, checksum)
                // KMK: a successful upload does not imply the queued restore ran on this device.
                val sameDevice = properties["deviceId"] == local.deviceId
                val merge = needsDriveMerge(sameDevice, checkNotNull(local.backup), backup)
                return DriveSnapshot(gdriveFileId, SyncRemoteSnapshot(backup, merge, revision))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) { "Google Drive sync download failed" }
            throw driveFailure(e, DriveIssue.DOWNLOAD)
        }
    }

    private fun getAppDataFileList(drive: Drive): List<File> {
        // KMK: Drive may normalize the MIME type. Only deletion is limited to known archive types.
        val request = drive.files().list()
            .setSpaces("appDataFolder")
            .setQ("name = '$remoteFileName' and trashed = false")
            .setFields("nextPageToken,incompleteSearch,files(id,mimeType,appProperties)")
        val files = mutableListOf<File>()
        do {
            val page = request.execute()
            check(page.incompleteSearch != true) { "Search for existing Drive sync data was incomplete" }
            files.addAll(page.files.orEmpty())
            request.pageToken = page.nextPageToken
        } while (!request.pageToken.isNullOrEmpty())
        logcat { "Google Drive app-data sync file count=${files.size}" }
        return files
    }

    suspend fun deleteSyncDataFromGoogleDrive(): DeleteSyncDataStatus = googleDriveService.withConnection {
        if (BuildConfig.KMK_DRIVE_READ_ONLY) return@withConnection DeleteSyncDataStatus.ERROR
        withIOContext {
            try {
                val drive = googleDriveService.authorizedDrive()
                val appDataFileList = getAppDataFileList(drive)
                check(appDataFileList.all { it.mimeType == "application/x-gzip" || it.mimeType == "application/octet-stream" }) {
                    "Unknown Drive sync file type"
                }

                if (appDataFileList.isEmpty()) {
                    this@GoogleDriveSyncService
                        .logcat(LogPriority.DEBUG) { "No sync data file found in appData folder of Google Drive" }
                    DeleteSyncDataStatus.NO_FILES
                } else {
                    val journal = DriveJournal(context.noBackupFilesDir)
                    val account = googleDriveService.connectedAccount()
                    val device = syncPreferences.uniqueDeviceID()
                    val options = syncPreferences.getSyncSettings()
                    for (file in appDataFileList) {
                        val id = checkNotNull(file.id)
                        journal.deleteFile(driveScope(account, device, id, options)) {
                            drive.files().delete(id).execute()
                        }
                        this@GoogleDriveSyncService.logcat(
                            LogPriority.DEBUG,
                        ) { "Deleted Google Drive sync file from app-data storage" }
                    }
                    DeleteSyncDataStatus.SUCCESS
                }
            } catch (_: GoogleDriveAuthorizationRequired) {
                DeleteSyncDataStatus.NOT_INITIALIZED
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                this@GoogleDriveSyncService.logcat(LogPriority.ERROR) {
                    "Google Drive sync-file deletion failed"
                }
                DeleteSyncDataStatus.ERROR
            }
        }
    }
}

/** Debug builds sync only with each other. An older regular app refuses a file that has newer fields. */
internal fun driveFileName(appName: String, debug: Boolean) = if (debug) "${appName}_debug_sync.proto.gz" else "${appName}_sync.proto.gz"

// Preserve the pre-0.9.7 journal identity. Optional sync owns its own baseline.
internal fun SyncSettings.ordinaryIdentity() = toString().substringBefore(", trackedManga=") + ")"

internal fun driveScope(account: String, device: String, file: String, options: SyncSettings) =
    listOf(account, device, file, options.ordinaryIdentity()).joinToString("\u0000")

internal fun pushDriveSnapshot(
    drive: Drive,
    syncData: SyncData,
    target: DriveSnapshot?,
    protoBuf: ProtoBuf,
    remoteFileName: String,
    emptyError: () -> String,
): String {
    val backup = checkNotNull(syncData.backup)

    val byteArray = protoBuf.encodeToByteArray(Backup.serializer(), backup)
    checkDriveSnapshotSize(byteArray.size)
    if (byteArray.isEmpty()) {
        throw IllegalStateException(emptyError())
    }

    check(!BuildConfig.KMK_DRIVE_READ_ONLY)
    // KMK: one conditional multipart request. A rejected upload cannot strand a pipe writer.
    val compressed = ByteArrayOutputStream()
    GZIPOutputStream(compressed).use { it.write(byteArray) }
    val content = ByteArrayContent("application/octet-stream", compressed.toByteArray())
    val metadata = File().apply {
        name = remoteFileName
        mimeType = "application/octet-stream"
        appProperties = mapOf("deviceId" to syncData.deviceId)
    }
    if (target == null) {
        metadata.parents = listOf("appDataFolder")
        return checkNotNull(drive.files().create(metadata, content).setFields("id").execute().id)
    } else {
        updateDriveFile(drive, target, metadata, content)
        return target.fileId
    }
}

// KMK: compare the compressed blob with Drive's metadata before accepting a cross-version read.
internal fun decodeVerifiedDriveBackup(input: InputStream, protoBuf: ProtoBuf, checksum: String): Backup {
    val source = HashingSource.md5(input.source())
    val backup = decodeDriveBackup(source.buffer().inputStream(), protoBuf)
    if (!source.hash.hex().equals(checksum, ignoreCase = true)) throw DriveFailure(DriveIssue.CONFLICT)
    return backup
}

// KMK: reject an oversized first upload before creating a file that no client can read.
internal const val DRIVE_SNAPSHOT_BYTES = 32 * 1024 * 1024

internal fun checkDriveSnapshotSize(bytes: Int) {
    if (bytes > DRIVE_SNAPSHOT_BYTES) throw DriveFailure(DriveIssue.SIZE)
}

internal fun decodeDriveBackup(input: InputStream, protoBuf: ProtoBuf): Backup {
    val bytes = try {
        GZIPInputStream(input).use { gzip ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = gzip.read(buffer)
                if (count < 0) break
                checkDriveSnapshotSize(output.size() + count)
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    } catch (_: java.util.zip.ZipException) {
        throw DriveFailure(DriveIssue.ARCHIVE)
    } catch (_: java.io.EOFException) {
        throw DriveFailure(DriveIssue.ARCHIVE)
    }
    return try {
        SyncBackupPolicy.decodeRemote(protoBuf, bytes)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        throw DriveFailure(DriveIssue.FORMAT)
    }
}

// KMK: an unconsumed favorite is absent from the local snapshot. A genuine local removal
// has its own row and must continue through ordinary merge and conflict handling.
internal fun needsDriveMerge(sameDevice: Boolean, local: Backup, remote: Backup): Boolean {
    if (!sameDevice) return true
    val localKeys = local.backupManga.mapTo(hashSetOf()) { it.source to it.url }
    return remote.backupManga.any { it.favorite && (it.source to it.url) !in localKeys }
}

// KMK: a Drive file ID is stable across writes. Only a strong validator can protect a read/merge/write.
internal data class DriveSnapshot(val fileId: String, val remote: SyncRemoteSnapshot)

// KMK: Drive v3 omits the ETag. Read and conditionally update through the same v2 resource.
@Serializable
private data class DriveMetadata(
    val etag: String? = null,
    val md5Checksum: String? = null,
    val properties: List<DriveProperty> = emptyList(),
)

internal data class DriveRevision(val properties: Map<String, String>, val revision: String, val checksum: String)

@Serializable
private data class DriveProperty(val key: String, val value: String? = null, val visibility: String)

private val driveJson = Json { ignoreUnknownKeys = true }

private fun Drive.fileUrl(fileId: String, upload: Boolean = false): GenericUrl {
    require(fileId.matches(Regex("[A-Za-z0-9_-]+")))
    val prefix = if (upload) "upload/" else ""
    return GenericUrl("${rootUrl}${prefix}drive/v2/files/$fileId")
}

internal fun readDriveRevision(drive: Drive, fileId: String): DriveRevision {
    val url = drive.fileUrl(fileId).apply { set("fields", "etag,md5Checksum,properties(key,value,visibility)") }
    try {
        val response = drive.requestFactory.buildGetRequest(url).setThrowExceptionOnExecuteError(false).execute()
        try {
            if (!response.isSuccessStatusCode) throw GoogleJsonResponseException.from(drive.jsonFactory, response)
            val metadata = driveJson.decodeFromString<DriveMetadata>(response.parseAsString())
            val properties = metadata.properties.filter { it.visibility == "PRIVATE" && it.value != null }
                .associate { it.key to checkNotNull(it.value) }
            val checksum = metadata.md5Checksum ?: throw DriveFailure(DriveIssue.REVISION)
            return DriveRevision(properties, strongDriveRevision(metadata.etag), checksum)
        } finally {
            response.disconnect()
        }
    } catch (e: java.io.IOException) {
        throw driveFailure(e, DriveIssue.METADATA)
    } catch (_: kotlinx.serialization.SerializationException) {
        throw DriveFailure(DriveIssue.METADATA)
    }
}

internal fun strongDriveRevision(value: String?): String {
    if (
        value == null || value.length <= 2 || !value.startsWith('"') || !value.endsWith('"') ||
        value.substring(1, value.lastIndex).any { it <= ' ' || it == '"' || it == 127.toChar() }
    ) {
        throw DriveFailure(DriveIssue.REVISION)
    }
    return value
}

internal fun updateDriveFile(drive: Drive, target: DriveSnapshot, metadata: File, content: ByteArrayContent) {
    val url = drive.fileUrl(target.fileId, upload = true).apply {
        set("uploadType", "multipart")
        set("fields", "id")
    }
    val properties = metadata.appProperties.orEmpty().map { (key, value) ->
        mapOf("key" to key, "value" to value, "visibility" to "PRIVATE")
    }
    val body = MultipartContent().apply {
        mediaType.subType = "related"
        addPart(MultipartContent.Part(JsonHttpContent(drive.jsonFactory, mapOf("properties" to properties))))
        addPart(MultipartContent.Part(content))
    }
    val update = drive.requestFactory.buildPutRequest(url, body).setThrowExceptionOnExecuteError(false)
    update.headers.ifMatch = strongDriveRevision(target.remote.revision)
    val response = update.execute()
    try {
        if (!response.isSuccessStatusCode) throw GoogleJsonResponseException.from(drive.jsonFactory, response)
    } finally {
        response.disconnect()
    }
}

internal suspend fun SyncService.transferDriveSnapshot(
    local: SyncData,
    tasteProfile: Boolean,
    read: () -> DriveSnapshot?,
    resolve: ((DriveSnapshot) -> Backup)? = null,
    onRejected: () -> Unit = {},
    write: suspend (SyncData, DriveSnapshot?) -> Unit,
): SyncResult {
    var target = read()
    repeat(3) { attempt ->
        try {
            val current = target
            if (current != null && resolve != null) {
                val candidate = resolve(current)
                currentCoroutineContext().ensureActive()
                try {
                    write(local.copy(backup = candidate), current)
                } catch (failure: HttpResponseException) {
                    if (failure.statusCode == 412) onRejected()
                    throw failure
                }
                return SyncResult(candidate, true)
            }
            return transfer(local, tasteProfile, target?.remote) { upload, _ ->
                // First-file creation has no merge step to enforce the restore limit.
                val decisions = checkNotNull(upload.backup).backupCrossSourceIdentityDecisions
                if (decisions.size > CrossSourceIdentityDecisionPolicy.MAX_TRANSFER_ROWS) {
                    throw DriveFailure(DriveIssue.SIZE)
                }
                write(upload, target)
            }
        } catch (failure: HttpResponseException) {
            if (failure.statusCode != 412 || target == null || attempt == 2) throw failure
            // Never recreate a removed file or replay the stale bytes after a conflict.
            val fresh = read() ?: throw failure
            if (fresh.fileId != target?.fileId) throw failure
            // Even a same-device snapshot may have changed since the unsuccessful write.
            target = fresh.copy(remote = fresh.remote.copy(mergeOrdinary = true))
        }
    }
    error("Drive version conflict")
}

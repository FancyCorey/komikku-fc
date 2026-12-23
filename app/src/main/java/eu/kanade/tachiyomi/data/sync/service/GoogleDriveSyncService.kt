package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import com.google.api.client.http.ByteArrayContent
import com.google.api.client.http.HttpResponseException
import com.google.api.services.drive.Drive
import com.google.api.services.drive.model.File
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import logcat.logcat
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.ByteArrayOutputStream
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

    private val remoteFileName = "${appName}_sync.proto.gz"

    private val googleDriveService: GoogleDriveService = Injekt.get()

    private val protoBuf: ProtoBuf = Injekt.get()

    override suspend fun doSync(syncData: SyncData, tasteProfile: Boolean): SyncResult? {
        return withIOContext {
            val drive = googleDriveService.authorizedDrive()
            try {
                transferDriveSnapshot(
                    syncData,
                    tasteProfile,
                    read = { pullSyncData(drive, syncData) },
                    write = { upload, target -> pushSyncData(drive, upload, target) },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The worker can retry without logging Drive file metadata or provider responses.
                logcat(LogPriority.ERROR, "SyncService") { "Google Drive sync failed" }
                error("Google Drive sync failed")
            }
        }
    }

    private fun pullSyncData(drive: Drive, local: SyncData): DriveSnapshot? {
        val fileList = getAppDataFileList(drive)
        if (fileList.isEmpty()) {
            logcat(LogPriority.INFO) { "No files found in app data" }
            return null
        }

        val remoteFile = fileList.singleOrNull() ?: error("Multiple Google Drive sync files")
        val gdriveFileId = requireNotNull(remoteFile.id)
        logcat(LogPriority.DEBUG) { "Google Drive sync file located" }

        try {
            // KMK: capture the revision before reading content. A later update must match this exact version.
            val (properties, revision) = readDriveRevision(drive, gdriveFileId)
            drive.files().get(gdriveFileId).executeMediaAsInputStream().use { inputStream ->
                GZIPInputStream(inputStream).use { gzipInputStream ->
                    val byteArray = gzipInputStream.readBytes()
                    val backup = SyncBackupPolicy.decodeRemote(protoBuf, byteArray)
                    // KMK: a successful upload does not imply the queued restore ran on this device.
                    val sameDevice = properties?.get("deviceId") == local.deviceId
                    val merge = needsDriveMerge(sameDevice, checkNotNull(local.backup), backup)
                    return DriveSnapshot(gdriveFileId, SyncRemoteSnapshot(backup, merge, revision))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.ERROR) { "Google Drive sync download failed" }
            throw Exception("Failed to download Google Drive sync data")
        }
    }

    private suspend fun pushSyncData(drive: Drive, syncData: SyncData, target: DriveSnapshot?) {
        val backup = syncData.backup ?: return

        val byteArray = protoBuf.encodeToByteArray(Backup.serializer(), backup)
        if (byteArray.isEmpty()) {
            throw IllegalStateException(context.stringResource(MR.strings.empty_backup_error))
        }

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
            drive.files().create(metadata, content).setFields("id").execute()
        } else {
            updateDriveFile(drive, target, metadata, content)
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
                    for (file in appDataFileList) {
                        drive.files().delete(file.id).execute()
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

// KMK: an unconsumed favorite is absent from the local snapshot. A genuine local removal
// has its own row and must continue through ordinary merge and conflict handling.
internal fun needsDriveMerge(sameDevice: Boolean, local: Backup, remote: Backup): Boolean {
    if (!sameDevice) return true
    val localKeys = local.backupManga.mapTo(hashSetOf()) { it.source to it.url }
    return remote.backupManga.any { it.favorite && (it.source to it.url) !in localKeys }
}

// KMK: a Drive file ID is stable across writes. Only a strong validator can protect a read/merge/write.
internal data class DriveSnapshot(val fileId: String, val remote: SyncRemoteSnapshot)

internal fun readDriveRevision(drive: Drive, fileId: String): Pair<Map<String, String>?, String> {
    val metadata = drive.files().get(fileId)
    val properties = metadata.execute().appProperties
    return properties to strongDriveRevision(metadata.lastResponseHeaders?.eTag)
}

internal fun strongDriveRevision(value: String?): String {
    check(
        value != null && value.length > 2 && value.startsWith('"') && value.endsWith('"') &&
            value.substring(1, value.lastIndex).none { it <= ' ' || it == '"' || it == 127.toChar() },
    ) { "Missing Drive revision" }
    return value
}

internal fun updateDriveFile(drive: Drive, target: DriveSnapshot, metadata: File, content: ByteArrayContent) {
    val update = drive.files().update(target.fileId, metadata, content)
    update.mediaHttpUploader.isDirectUploadEnabled = true
    update.requestHeaders.ifMatch = strongDriveRevision(target.remote.revision)
    update.execute()
}

internal suspend fun SyncService.transferDriveSnapshot(
    local: SyncData,
    tasteProfile: Boolean,
    read: () -> DriveSnapshot?,
    write: suspend (SyncData, DriveSnapshot?) -> Unit,
): SyncResult {
    var target = read()
    repeat(3) { attempt ->
        try {
            return transfer(local, tasteProfile, target?.remote) { upload, _ -> write(upload, target) }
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

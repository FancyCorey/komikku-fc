package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import com.google.api.client.http.InputStreamContent
import com.google.api.services.drive.Drive
import com.google.api.services.drive.model.File
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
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
import java.io.PipedInputStream
import java.io.PipedOutputStream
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
                transfer(syncData, tasteProfile, pullSyncData(drive, syncData)) { upload, fileId ->
                    pushSyncData(drive, upload, fileId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The worker can retry without logging Drive file metadata or provider responses.
                logcat(LogPriority.ERROR, "SyncService") { "Google Drive sync failed" }
                error("Google Drive sync failed")
            }
        }
    }

    private fun pullSyncData(drive: Drive, local: SyncData): SyncRemoteSnapshot? {
        val fileList = getAppDataFileList(drive)
        if (fileList.isEmpty()) {
            logcat(LogPriority.INFO) { "No files found in app data" }
            return null
        }

        val remoteFile = fileList.singleOrNull() ?: error("Multiple Google Drive sync files")
        val gdriveFileId = requireNotNull(remoteFile.id)
        logcat(LogPriority.DEBUG) { "Google Drive sync file located" }

        try {
            drive.files().get(gdriveFileId).executeMediaAsInputStream().use { inputStream ->
                GZIPInputStream(inputStream).use { gzipInputStream ->
                    val byteArray = gzipInputStream.readBytes()
                    val backup = SyncBackupPolicy.decodeRemote(protoBuf, byteArray)
                    // KMK: a successful upload does not imply the queued restore ran on this device.
                    val sameDevice = remoteFile.appProperties?.get("deviceId") == local.deviceId
                    val merge = needsDriveMerge(sameDevice, checkNotNull(local.backup), backup)
                    return SyncRemoteSnapshot(backup, mergeOrdinary = merge, revision = gdriveFileId)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.ERROR) { "Google Drive sync download failed" }
            throw Exception("Failed to download Google Drive sync data")
        }
    }

    private suspend fun pushSyncData(drive: Drive, syncData: SyncData, fileId: String?) {
        val backup = syncData.backup ?: return

        val byteArray = protoBuf.encodeToByteArray(Backup.serializer(), backup)
        if (byteArray.isEmpty()) {
            throw IllegalStateException(context.stringResource(MR.strings.empty_backup_error))
        }

        PipedOutputStream().use { pos ->
            PipedInputStream(pos).use { pis ->
                withIOContext {
                    launch {
                        GZIPOutputStream(pos).use { gzipOutputStream ->
                            gzipOutputStream.write(byteArray)
                        }
                    }

                    val mediaContent = InputStreamContent("application/octet-stream", pis)

                    if (fileId != null) {
                        val fileMetadata = File().apply {
                            name = remoteFileName
                            mimeType = "application/octet-stream"
                            appProperties = mapOf("deviceId" to syncData.deviceId)
                        }
                        drive.files().update(fileId, fileMetadata, mediaContent).execute()
                        logcat(LogPriority.DEBUG) {
                            "Updated existing Google Drive sync file"
                        }
                    } else {
                        val fileMetadata = File().apply {
                            name = remoteFileName
                            mimeType = "application/octet-stream"
                            parents = listOf("appDataFolder")
                            appProperties = mapOf("deviceId" to syncData.deviceId)
                        }
                        drive.files().create(fileMetadata, mediaContent)
                            .setFields("id")
                            .execute()
                        logcat(LogPriority.DEBUG) {
                            "Created new Google Drive sync file"
                        }
                    }
                }
            }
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

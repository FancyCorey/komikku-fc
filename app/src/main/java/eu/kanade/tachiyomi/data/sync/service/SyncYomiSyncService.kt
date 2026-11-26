package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import eu.kanade.tachiyomi.data.sync.SyncNotifier
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.PUT
import eu.kanade.tachiyomi.network.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import logcat.logcat
import okhttp3.Call
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.apache.http.HttpStatus
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class SyncYomiSyncService(
    context: Context,
    json: Json,
    syncPreferences: SyncPreferences,
    private val notifier: SyncNotifier,

    private val protoBuf: ProtoBuf = Injekt.get(),
    private val client: Call.Factory = defaultClient,
) : SyncService(context, json, syncPreferences) {

    // KMK -->
    companion object {
        private val defaultClient by lazy { OkHttpClient() }
    }
    // KMK <--

    private class SyncYomiException(message: String?) : Exception(message)

    @Serializable
    private data class SyncEvent(
        val event: SyncEventStatus,
        @SerialName("device_name")
        val deviceName: String? = null,
        val message: String? = null,
    )

    @Serializable
    private enum class SyncEventStatus {
        SYNC_STARTED,
        SYNC_SUCCESS,
        SYNC_FAILED,
        SYNC_ERROR,
        SYNC_CANCELLED,
    }

    override suspend fun doSync(syncData: SyncData, tasteProfile: Boolean): SyncResult? {
        reportSyncEvent(SyncEventStatus.SYNC_STARTED)

        try {
            val remote = pullSyncData()
            if (remote == null) {
                // SyncYomi v1 only enforces If-Match against an existing ETag on PUT.
                notifier.showSyncError("SyncYomi needs an existing backup before this device can sync safely.")
                reportSyncEvent(SyncEventStatus.SYNC_FAILED)
                return null
            }
            val result = transfer(syncData, tasteProfile, remote) { upload, etag ->
                if (!pushSyncData(upload, checkNotNull(etag))) throw SyncYomiException("Failed to push sync data")
            }
            reportSyncEvent(SyncEventStatus.SYNC_SUCCESS)
            return result
        } catch (e: Exception) {
            if (e is CancellationException) {
                reportSyncEvent(SyncEventStatus.SYNC_CANCELLED, "cancelled")
                throw e
            }
            logcat(LogPriority.ERROR) { "SyncYomi sync failed" }
            if (e is SyncYomiException) {
                notifier.showSyncError(e.message)
                reportSyncEvent(SyncEventStatus.SYNC_FAILED)
            } else {
                notifier.showSyncError(context.getString(eu.kanade.tachiyomi.R.string.sync_error))
                reportSyncEvent(SyncEventStatus.SYNC_ERROR, null)
            }
            return null
        }
    }

    private suspend fun pullSyncData(): SyncRemoteSnapshot? {
        val host = syncPreferences.clientHost().get()
        val apiKey = syncPreferences.clientAPIKey().get()
        return readHttpSyncSnapshot(
            lastEtag = syncPreferences.lastSyncEtag().get(),
            fetch = { etag ->
                val headers = Headers.Builder().add("X-API-Token", apiKey)
                etag?.let { headers.add("If-None-Match", it) }
                client.newCall(GET("$host/api/sync/content", headers.build())).await()
            },
            decode = { SyncBackupPolicy.decodeRemote(protoBuf, it) },
        )?.also { if (it.revision.isNullOrBlank()) throw SyncYomiException("Missing ETag") }
    }

    /**
     * Return true if update success
     */
    private suspend fun pushSyncData(syncData: SyncData, eTag: String): Boolean {
        val backup = syncData.backup ?: return true

        val host = syncPreferences.clientHost().get()
        val apiKey = syncPreferences.clientAPIKey().get()
        val uploadUrl = "$host/api/sync/content"

        val headersBuilder = Headers.Builder().add("X-API-Token", apiKey)
        headersBuilder.add("If-Match", eTag)
        val headers = headersBuilder.build()

        val byteArray = protoBuf.encodeToByteArray(Backup.serializer(), backup)
        if (byteArray.isEmpty()) {
            throw IllegalStateException(context.stringResource(MR.strings.empty_backup_error))
        }
        val body = byteArray.toRequestBody("application/octet-stream".toMediaType())

        val uploadRequest = PUT(
            url = uploadUrl,
            headers = headers,
            body = body,
        )

        client.newCall(uploadRequest).await()
            // KMK -->
            .use { response ->
                // KMK <--
                if (response.isSuccessful) {
                    val newETag = response.headers["ETag"]
                        .takeIf { it?.isNotEmpty() == true } ?: throw SyncYomiException("Missing ETag")
                    syncPreferences.lastSyncEtag().set(newETag)
                    logcat(LogPriority.DEBUG) { "SyncYomi sync completed" }
                    return true
                } else if (response.code == HttpStatus.SC_PRECONDITION_FAILED) {
                    // other clients updated remote data, will try next time
                    logcat(LogPriority.DEBUG) { "SyncYomi sync failed with 412" }
                    throw SyncYomiException("The SyncYomi backup changed. Sync again to read the current backup.")
                } else {
                    response.body.string()
                    notifier.showSyncError(context.getString(eu.kanade.tachiyomi.R.string.sync_error))
                    logcat(LogPriority.ERROR) { "SyncYomi upload failed: HTTP ${response.code}" }
                    return false
                }
            }
    }

    private suspend fun reportSyncEvent(event: SyncEventStatus, message: String? = null) {
        withContext(NonCancellable) {
            try {
                val host = syncPreferences.clientHost().get()
                val apiKey = syncPreferences.clientAPIKey().get()
                val url = "$host/api/sync/event"

                val headersBuilder = Headers.Builder().add("X-API-Token", apiKey)
                val headers = headersBuilder.build()

                val bodyObj = SyncEvent(
                    event = event,
                    deviceName = android.os.Build.MODEL,
                    message = message,
                )

                val jsonBody = json.encodeToString(SyncEvent.serializer(), bodyObj)
                val requestBody = jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType())

                val request = POST(
                    url = url,
                    headers = headers,
                    body = requestBody,
                )

                client.newCall(request).await().close()
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "SyncYomi event reporting failed" }
            }
        }
    }
}

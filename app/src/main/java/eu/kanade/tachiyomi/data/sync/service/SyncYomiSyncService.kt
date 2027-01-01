package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import eu.kanade.tachiyomi.data.sync.SyncNotifier
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.PUT
import eu.kanade.tachiyomi.network.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
            val contentUrl = "${syncPreferences.clientHost.get()}/api/sync/content"
            val auth = Headers.Builder().add("X-API-Token", syncPreferences.clientAPIKey.get()).build()
            val remote = pullSyncData(contentUrl, auth)
            if (remote == null && optional != null) {
                throw SyncYomiException("SyncYomi cannot safely create a backup with optional sync enabled.")
            }
            if ((optional != null || remote?.backup?.hasOptionalSyncSections() == true) &&
                remote?.revision?.let(strongHttpSyncEtag::matches) != true
            ) {
                throw SyncYomiException("SyncYomi did not provide a strong ETag for optional sync.")
            }
            val result = transfer(syncData, tasteProfile, remote) { upload, etag ->
                if (!pushSyncData(upload, etag, contentUrl, auth, tasteProfile)) {
                    throw SyncYomiException(context.getString(R.string.sync_error))
                }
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
                notifier.showSyncError(context.getString(R.string.sync_error))
                reportSyncEvent(SyncEventStatus.SYNC_ERROR, null)
            }
            return null
        }
    }

    private suspend fun pullSyncData(contentUrl: String, auth: Headers): SyncRemoteSnapshot? =
        readHttpSyncSnapshot(
            lastEtag = if (optional != null) "" else syncPreferences.lastSyncEtag.get(),
            fetch = { etag ->
                val headers = auth.newBuilder()
                etag?.let { headers.add("If-None-Match", it) }
                client.newCall(GET(contentUrl, headers.build())).await()
            },
            decode = { SyncBackupPolicy.decodeRemote(protoBuf, it) },
        )?.also { if (it.revision.isNullOrBlank()) throw SyncYomiException("Missing ETag") }

    /**
     * Return true if update success
     */
    private suspend fun pushSyncData(
        syncData: SyncData,
        eTag: String?,
        contentUrl: String,
        auth: Headers,
        tasteProfile: Boolean,
    ): Boolean {
        val backup = checkNotNull(syncData.backup)
        val requiresRestoreReplay = optional != null || backup.hasOptionalSyncSections()
        val headers = auth.newBuilder().apply {
            if (eTag == null) {
                add("If-None-Match", "*")
            } else {
                add("If-Match", eTag)
            }
        }.build()

        val byteArray = protoBuf.encodeToByteArray(Backup.serializer(), backup)
        if (byteArray.isEmpty()) {
            throw IllegalStateException(context.stringResource(MR.strings.empty_backup_error))
        }
        val body = byteArray.toRequestBody("application/octet-stream".toMediaType())

        val uploadRequest = PUT(contentUrl, headers, body)

        if (eTag == null) {
            // SyncYomi v1 ignores If-None-Match on PUT. This GET narrows the first-upload race.
            client.newCall(GET(contentUrl, auth)).await().use { response ->
                when {
                    response.code == HttpStatus.SC_NOT_FOUND -> Unit
                    response.isSuccessful -> throw SyncYomiException(context.getString(R.string.sync_remote_backup_changed))
                    else -> throw SyncYomiException(context.getString(R.string.sync_error))
                }
            }
        }
        check(!tasteProfile || syncPreferences.tasteProfileSyncEnabled().get()) { "Taste profile sync was turned off" }
        // Keep the next read eligible for ordinary restore even if this PUT succeeds and apply fails.
        if (requiresRestoreReplay) check(syncPreferences.lastSyncEtag.commit(""))
        currentCoroutineContext().ensureActive()
        optional?.checkConsent()
        client.newCall(uploadRequest).await()
            // KMK -->
            .use { response ->
                // KMK <--
                if (response.isSuccessful) {
                    if (!requiresRestoreReplay) {
                        val newETag = response.headers["ETag"]
                            .takeIf { it?.isNotEmpty() == true } ?: throw SyncYomiException("Missing ETag")
                        syncPreferences.lastSyncEtag.set(newETag)
                    }
                    logcat(LogPriority.DEBUG) { "SyncYomi sync completed" }
                    return true
                } else if (response.code == HttpStatus.SC_PRECONDITION_FAILED) {
                    // other clients updated remote data, will try next time
                    logcat(LogPriority.DEBUG) { "SyncYomi sync failed with 412" }
                    throw SyncYomiException(context.getString(R.string.sync_remote_backup_changed))
                } else {
                    response.body.string()
                    notifier.showSyncError(context.getString(R.string.sync_error))
                    logcat(LogPriority.ERROR) { "SyncYomi upload failed: HTTP ${response.code}" }
                    return false
                }
            }
    }

    private suspend fun reportSyncEvent(event: SyncEventStatus, message: String? = null) {
        withContext(NonCancellable) {
            try {
                val host = syncPreferences.clientHost.get()
                val apiKey = syncPreferences.clientAPIKey.get()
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

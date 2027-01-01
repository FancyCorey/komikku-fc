package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import eu.kanade.tachiyomi.data.sync.SyncNotifier
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.PUT
import eu.kanade.tachiyomi.network.await
import exh.log.xLogE
import exh.log.xLogI
import exh.log.xLogW
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.apache.http.HttpStatus
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

class WebDavSyncService(
    context: Context,
    json: Json,
    syncPreferences: SyncPreferences,
    private val notifier: SyncNotifier,
    private val protoBuf: ProtoBuf = Injekt.get(),
    private val client: Call.Factory = defaultClient(),
) : SyncService(context, json, syncPreferences) {

    private class WebDavException(message: String?) : Exception(message)

    private val url: String = syncPreferences.webDavUrl.get().trim()
    private val folder: String = syncPreferences.webDavFolder.get().trim('/')
    private val username: String = syncPreferences.webDavUsername.get().trim()
    private val password: String = syncPreferences.webDavPassword.get()
    private val credentials: String = Credentials.basic(username, password)

    private fun buildWebDavFileUrl(fileName: String = "backup.proto"): String {
        val cleanBase = url.trimEnd('/')
        return if (folder.isNotEmpty()) "$cleanBase/$folder/$fileName" else "$cleanBase/$fileName"
    }

    private companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
            .build()
    }

    private fun validateSettings(): Boolean {
        if (url.isEmpty() || !url.startsWith("http")) {
            notifier.showSyncError("Invalid WebDAV URL. Please check your settings.")
            return false
        }
        if (username.isBlank() || password.isBlank()) {
            notifier.showSyncError("Username or password cannot be empty.")
            return false
        }
        return true
    }

    private suspend fun ensureFolderExists() {
        if (folder.isEmpty()) return
        if (!validateSettings()) return
        val baseUrl = url.trimEnd('/')
        val folderParts = folder.split('/').filter { it.isNotEmpty() }
        if (folderParts.isEmpty()) return

        var currentPath = baseUrl
        for (part in folderParts) {
            currentPath = "$currentPath/$part"
            if (!createSingleFolder(currentPath)) {
                throw WebDavException("Failed to create WebDAV folder")
            }
        }
    }

    private suspend fun createSingleFolder(folderUrl: String): Boolean {
        val request = Request.Builder()
            .url(folderUrl)
            .method("MKCOL", null)
            .header("Authorization", credentials)
            .header("Content-Length", "0")
            .build()

        val response = client.newCall(request).await()
        val success = response.isSuccessful || response.code == 405 || response.code == 409
        response.close()
        return success
    }

    override suspend fun doSync(syncData: SyncData, tasteProfile: Boolean): SyncResult? {
        if (!validateSettings()) return null
        try {
            ensureFolderExists()
            val remote = pullSyncData()
            val etag = if (remote == null) {
                null
            } else {
                remote.revision?.takeIf { strongHttpSyncEtag.matches(it) }
                    ?: throw WebDavException("WebDAV did not provide a strong ETag for the existing backup.")
            }
            return transfer(syncData, tasteProfile, remote) { upload, _ ->
                pushSyncData(upload, etag)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: WebDavException) {
            xLogE("WebDAV sync request failed")
            notifier.showSyncError(e.message ?: context.getString(eu.kanade.tachiyomi.R.string.sync_error))
            return null
        } catch (e: Exception) {
            xLogE("WebDAV sync failed")
            notifier.showSyncError(context.getString(eu.kanade.tachiyomi.R.string.sync_error))
            return null
        }
    }

    private suspend fun pullSyncData(): SyncRemoteSnapshot? =
        readHttpSyncSnapshot(
            lastEtag = if (optional != null) "" else syncPreferences.lastSyncEtag.get(),
            fetch = { etag ->
                val headers = Headers.Builder().add("Authorization", credentials)
                etag?.let { headers.add("If-None-Match", it) }
                client.newCall(GET(buildWebDavFileUrl(), headers.build())).await()
            },
            decode = { SyncBackupPolicy.decodeRemote(protoBuf, it) },
        )

    private suspend fun pushSyncData(syncData: SyncData, etag: String?) {
        val backup = checkNotNull(syncData.backup)
        val requiresRestoreReplay = optional != null || backup.hasOptionalSyncSections()
        val bytes = protoBuf.encodeToByteArray(Backup.serializer(), backup)
        if (bytes.isEmpty()) throw IllegalStateException(context.stringResource(MR.strings.empty_backup_error))
        val body = bytes.toRequestBody("application/octet-stream".toMediaType())
        val headers = Headers.Builder().add("Authorization", credentials)
        if (etag == null) {
            headers.add("If-None-Match", "*")
        } else {
            headers.add("If-Match", etag)
        }
        val request = PUT(buildWebDavFileUrl(), headers.build(), body)
        // The caller can still fail before applying the ordinary data after this PUT.
        if (requiresRestoreReplay) check(syncPreferences.lastSyncEtag.commit(""))
        currentCoroutineContext().ensureActive()
        optional?.checkConsent()
        client.newCall(request).await().use { response ->
            when {
                response.isSuccessful -> {
                    if (!requiresRestoreReplay) syncPreferences.lastSyncEtag.set(response.header("ETag").orEmpty())
                    xLogI("WebDAV sync completed")
                }
                response.code == HttpStatus.SC_PRECONDITION_FAILED -> {
                    xLogW("WebDAV sync file changed before upload")
                    throw WebDavException("The WebDAV backup changed. Sync again to read the current backup.")
                }
                else -> throw WebDavException("Failed to upload WebDAV sync data (HTTP ${response.code})")
            }
        }
    }
}

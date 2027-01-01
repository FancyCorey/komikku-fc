package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.tachiyomi.data.backup.models.Backup
import okhttp3.Response
import org.apache.http.HttpStatus
import java.io.IOException

internal val strongHttpSyncEtag = Regex("\"[!#-~\u0080-\u00ff]*\"")

internal fun Backup.hasOptionalSyncSections(): Boolean = syncedTracking != null || savedForYou != null

/** A 304 confirms the file exists. Read its body before choosing a replacement. */
internal suspend fun readHttpSyncSnapshot(
    lastEtag: String,
    fetch: suspend (etag: String?) -> Response,
    decode: (ByteArray) -> Backup,
): SyncRemoteSnapshot? {
    fun Response.snapshot(mergeOrdinary: Boolean): SyncRemoteSnapshot {
        if (!isSuccessful) throw IOException("Could not read existing sync data (HTTP $code)")
        val backup = decode(body.bytes())
        return SyncRemoteSnapshot(backup, mergeOrdinary || backup.hasOptionalSyncSections(), header("ETag"))
    }

    fetch(lastEtag.takeIf { it.isNotEmpty() }).use { response ->
        when (response.code) {
            HttpStatus.SC_NOT_FOUND -> return null
            HttpStatus.SC_NOT_MODIFIED -> Unit
            else -> return response.snapshot(mergeOrdinary = true)
        }
    }
    return fetch(null).use { it.snapshot(mergeOrdinary = it.header("ETag") != lastEtag) }
}

package eu.kanade.tachiyomi.data.sync.service

import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.HttpResponseException
import eu.kanade.tachiyomi.R
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

// KMK: only fixed, localized messages may cross the sync worker boundary.
internal enum class DriveIssue(val messageRes: Int) {
    AUTHORIZATION(R.string.kmk_drive_sync_authorization),
    LOOKUP(R.string.kmk_drive_sync_lookup),
    MULTIPLE_FILES(R.string.kmk_drive_sync_multiple_files),
    REVISION(R.string.kmk_drive_sync_revision),
    DOWNLOAD(R.string.kmk_drive_sync_download),
    ARCHIVE(R.string.kmk_drive_sync_archive),
    FORMAT(R.string.kmk_drive_sync_format),
    METADATA(R.string.kmk_drive_sync_metadata),
    MERGE(R.string.kmk_drive_sync_merge),
    UPLOAD(R.string.kmk_drive_sync_upload),
    CONFLICT(R.string.kmk_drive_sync_conflict),
    NETWORK(R.string.kmk_drive_sync_network),
    ACCESS(R.string.kmk_drive_sync_access),
    BUSY(R.string.kmk_drive_sync_busy),
    REMOVALS(R.string.kmk_drive_sync_removals),
    APPLY(R.string.kmk_drive_sync_apply),
    SIZE(R.string.kmk_drive_size),
    NOTES(R.string.kmk_drive_notes),
    TRACKER(R.string.kmk_drive_tracker),
    STORAGE(R.string.kmk_drive_sync_storage),
}

internal class DriveFailure(val issue: DriveIssue) : Exception(issue.name)

internal fun driveFailure(error: Exception, fallback: DriveIssue): DriveFailure {
    if (error is DriveFailure) return error
    val reason = (error as? GoogleJsonResponseException)?.details?.errors?.firstOrNull()?.reason
    val status = (error as? HttpResponseException)?.statusCode
    val issue = when {
        error is SocketException || error is SocketTimeoutException || error is UnknownHostException -> DriveIssue.NETWORK
        reason == "storageQuotaExceeded" -> DriveIssue.STORAGE
        reason == "userRateLimitExceeded" || reason == "rateLimitExceeded" -> DriveIssue.BUSY
        status == 401 -> DriveIssue.AUTHORIZATION
        status == 403 -> DriveIssue.ACCESS
        status == 412 -> DriveIssue.CONFLICT
        status == 429 || status in 500..599 -> DriveIssue.BUSY
        else -> fallback
    }
    return DriveFailure(issue)
}

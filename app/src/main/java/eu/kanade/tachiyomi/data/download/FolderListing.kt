package eu.kanade.tachiyomi.data.download

import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.hippo.unifile.UniFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext

private class ListingInProgress : IllegalStateException("Download folder is still loading")

// KMK: retry only the busy folder, outside any open cursor. Never publish a partial index.
internal suspend fun <T> awaitFolderListing(read: suspend () -> T): T {
    var retries = 0
    while (true) {
        coroutineContext.ensureActive()
        try {
            return read()
        } catch (loading: ListingInProgress) {
            if (retries == 3) throw loading
            delay(150L shl retries)
            retries++
        }
    }
}

internal class ListedFile(val name: String, val type: String?) {
    val isDirectory get() = type == Document.MIME_TYPE_DIR
    val isFile get() = !isDirectory && !type.isNullOrEmpty()
}

/**
 * KMK: the names and kinds of everything in this folder, asked for at once. [UniFile] asks Android about each file on its own,
 * which takes many times longer. Null when this can't be a complete answer; then the files have to be asked one by one.
 */
internal fun UniFile.listAtOnce(context: Context, requireComplete: Boolean = false): List<ListedFile>? {
    val result: List<ListedFile>? = try {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getDocumentId(uri))
        val columns = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        context.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
            val extras = cursor.extras ?: Bundle.EMPTY
            if (extras.containsKey(DocumentsContract.EXTRA_ERROR)) return@use null
            if (extras.getBoolean(DocumentsContract.EXTRA_LOADING)) {
                if (requireComplete) throw ListingInProgress()
                return@use null
            }
            buildList {
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0)
                    val type = cursor.getString(1)
                    if (requireComplete && (name.isNullOrBlank() || type.isNullOrBlank())) return@use null
                    add(ListedFile(name ?: continue, type))
                }
            }
        }
    } catch (e: ListingInProgress) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    // KMK: a failed or partial provider result must not replace the index with a partial fallback.
    check(!requireComplete || result != null) { "Incomplete download folder listing" }
    return result
}

/** KMK: the finished chapters in this folder of a manga, named as in the download index. */
internal suspend fun UniFile.listChapterNames(context: Context, requireComplete: Boolean = false): MutableSet<String> {
    coroutineContext.ensureActive()
    val listed = listAtOnce(context, requireComplete)
    if (listed != null) {
        return listed.mapNotNullTo(mutableSetOf()) { file -> chapterIndexName(file.name, { file.isDirectory }, { file.isFile }) }
    }
    val files = listFiles() ?: if (requireComplete) error("Unavailable folder") else return mutableSetOf()
    return files.mapNotNullTo(mutableSetOf()) { file -> file.name?.let(file::chapterIndexName) }
}

/** KMK: the folders directly in this one. */
internal fun UniFile.listFolders(context: Context, requireComplete: Boolean = false): List<UniFile> {
    val files = (listFiles() ?: if (requireComplete) error("Unavailable folder") else return emptyList()).filter { !it.name.isNullOrBlank() }
    // Some storage apps allow the same name twice. Those are asked one by one.
    val listing = if (files.isEmpty() && !requireComplete) null else listAtOnce(context, requireComplete)
    val kinds = listing.orEmpty().groupBy { it.name }
    if (requireComplete && listing != null) {
        check(files.size == listing.size && files.groupingBy { it.name }.eachCount() == kinds.mapValues { it.value.size })
    }
    return files.filter { file -> kinds[file.name]?.singleOrNull()?.isDirectory ?: file.isDirectory }
}

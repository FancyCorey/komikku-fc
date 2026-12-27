package eu.kanade.tachiyomi.data.download

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.hippo.unifile.UniFile
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.isLocal

/** KMK: how much space the downloads of each manga take. */
class DownloadSizes(
    private val context: Context,
    private val provider: DownloadProvider,
    private val downloadManager: DownloadManager,
    private val sourceManager: SourceManager,
) {
    /** Bytes used by this manga, or 0 without downloads. Local manga aren't downloads, so they never count. */
    fun sizeOf(manga: Manga): Long {
        val source = sourceManager.getOrStub(manga.source)
        if (source.isLocal() || downloadManager.getDownloadCount(manga) == 0) return 0
        return provider.findMangaDirs(manga, source).distinctBy { it.uri }.sumOf { it.totalSize() }
    }

    private fun UniFile.totalSize(): Long {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return sizeByFile()
        return try {
            folderSize(uri, DocumentsContract.getDocumentId(uri))
        } catch (_: IllegalArgumentException) {
            sizeByFile()
        }
    }

    private fun UniFile.sizeByFile(): Long =
        if (isDirectory) listFiles().orEmpty().sumOf { it.sizeByFile() } else length().coerceAtLeast(0)

    /** Asks for a whole folder at once. Asking for each file on its own takes many times longer. */
    private fun folderSize(tree: Uri, documentId: String): Long {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
        val folders = mutableListOf<String>()
        var size = 0L
        context.contentResolver.query(children, COLUMNS, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == Document.MIME_TYPE_DIR) {
                    folders += cursor.getString(0)
                } else if (!cursor.isNull(2)) {
                    size += cursor.getLong(2)
                }
            }
        }
        return size + folders.sumOf { folderSize(tree, it) }
    }

    private companion object {
        val COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
    }
}

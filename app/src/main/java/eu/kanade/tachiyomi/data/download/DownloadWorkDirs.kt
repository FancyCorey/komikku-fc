package eu.kanade.tachiyomi.data.download

import android.content.Context
import com.hippo.unifile.UniFile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

// KMK v0.9.0 -->
/**
 * The app's own folders where a chapter's pages are written while it downloads, one per chapter id. They live in the app's
 * private storage, so checking which pages are already there costs nothing, and an interrupted download resumes from them.
 */
internal object DownloadWorkDirs {
    private const val ROOT = "download_work"

    fun root(context: Context): File = File(context.filesDir, ROOT)

    fun forChapter(context: Context, chapterId: Long): UniFile? {
        val dir = File(root(context), chapterId.toString())
        if (!dir.isDirectory && !dir.mkdirs()) return null
        return UniFile.fromFile(dir)
    }

    fun delete(context: Context, chapterId: Long) {
        File(root(context), chapterId.toString()).deleteRecursively()
    }

    // A cancelled worker can still be closing a stream when its replacement starts.
    private val locks = Array(64) { Mutex() }

    suspend fun <T> withChapter(id: Long, action: suspend () -> T): T =
        locks[Math.floorMod(id, locks.size.toLong()).toInt()].withLock { action() }

    fun chapterIds(context: Context): List<Long> = root(context).list().orEmpty().mapNotNull(String::toLongOrNull)

    suspend fun discardIfRemoved(context: Context, id: Long, isQueued: () -> Boolean) {
        withChapter(id) {
            if (!isQueued()) delete(context, id)
        }
    }
}
// KMK <--

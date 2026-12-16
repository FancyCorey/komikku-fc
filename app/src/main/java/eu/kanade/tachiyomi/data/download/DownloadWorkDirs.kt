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
    // The original is deleted last. After a process kill it is the only reliable copy.
    // Clean the page before deciding whether to split it again, even if splitting is now off.
    private val splitLock = Mutex()
    private val partName = Regex("""([0-9]+)__([0-9]{3,})[.]jpg""")

    suspend fun <T> withImageDecoder(work: () -> T): T = splitLock.withLock { work() }

    fun savedPage(dir: UniFile, prefix: String): UniFile? {
        val files = checkNotNull(dir.listFiles())
        val original = files.filter {
            it.isFile && it.name.orEmpty().startsWith("$prefix.") && !it.name.orEmpty().endsWith(".tmp")
        }
        check(original.size <= 1) { "Multiple page originals" }
        val parts = files.mapNotNull { file ->
            val match = partName.matchEntire(file.name.orEmpty()) ?: return@mapNotNull null
            if (!file.isFile || match.groupValues[1] != prefix) return@mapNotNull null
            match.groupValues[2].toInt() to file
        }.sortedBy { it.first }
        if (parts.isEmpty()) return original.singleOrNull()
        if (original.isEmpty() && parts.withIndex().all { (index, part) -> part.first == index + 1 && part.second.length() > 0 }) {
            return parts.first().second
        }
        for ((_, part) in parts) check(part.delete()) { "Cannot remove unfinished page pieces" }
        return original.singleOrNull()
    }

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

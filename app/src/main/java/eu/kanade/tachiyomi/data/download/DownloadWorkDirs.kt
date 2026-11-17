package eu.kanade.tachiyomi.data.download

import android.content.Context
import com.hippo.unifile.UniFile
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

    /** Removes the working folders of chapters not in [chapterIds]. */
    fun keepOnly(context: Context, chapterIds: Set<Long>) {
        root(context).listFiles()?.forEach { dir ->
            if (dir.name.toLongOrNull() !in chapterIds) dir.deleteRecursively()
        }
    }
}
// KMK <--

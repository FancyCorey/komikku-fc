package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.rethrowIfFatal
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.domain.chapter.model.Chapter

/** Deletes known chapter directories and returns only chapters whose directory was removed. */
internal fun deleteChapterDirectories(chapterDirs: List<Pair<Chapter, UniFile>>): List<Chapter> =
    chapterDirs.filter { (_, directory) -> directory.tryDeleteDownload() }.map { (chapter) -> chapter }

internal fun UniFile.tryDeleteDownload(): Boolean = try {
    delete()
} catch (error: Exception) {
    rethrowIfFatal(error)
    false
}

// KMK -->
/** A folder's own ComicInfo goes last, so a folder only partly deleted can still be told apart. */
internal fun UniFile.tryDeleteDownloadProofLast(): Boolean = try {
    // Every other file is tried; if one stays, so does the folder with its ComicInfo.
    // A listing that failed isn't an empty folder.
    val rest = if (isDirectory) {
        (listFiles() ?: return false).filterNot { it.name.equals(COMIC_INFO_FILE, ignoreCase = true) }
    } else {
        emptyList()
    }
    rest.map { it.delete() }.all { it } && delete()
} catch (error: Exception) {
    rethrowIfFatal(error)
    false
}
// KMK <--

/** Only older temporary paths that can be tied to an exact known chapter are disposable. */
internal fun isKnownTemporaryDownload(name: String?, knownChapterNames: Set<String>): Boolean =
    name != null && name.endsWith(Downloader.TMP_DIR_SUFFIX) &&
        name.removeSuffix(Downloader.TMP_DIR_SUFFIX) in knownChapterNames

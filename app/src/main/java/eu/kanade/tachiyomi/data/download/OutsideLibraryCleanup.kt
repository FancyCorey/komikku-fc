package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.util.lang.Hash
import eu.kanade.tachiyomi.util.storage.DiskUtil.NOMEDIA_FILE
import kotlinx.coroutines.CancellationException
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.history.model.History
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.UUID

internal fun latestCompletedDownloadCandidate(chapters: List<Chapter>, history: List<History>): Chapter? {
    val completed = chapters.filter { it.read }.associateBy { it.id }
    val visits = history.filter { (it.readAt?.time ?: 0L) > 0L && it.chapterId in completed }
    val latest = visits.maxOfOrNull { requireNotNull(it.readAt) } ?: return null
    val chapterId = visits.asSequence().filter { it.readAt == latest }.map { it.chapterId }.distinct().singleOrNull()
    return completed[chapterId]
}

// Include protected chapters in collision detection, even when they cannot be deleted.
internal fun unambiguousDownloadNames(
    chapters: List<Chapter>,
    eligible: Set<Long>,
    provider: DownloadProvider,
    ignoreCase: Boolean = false,
): Map<String, Chapter> {
    val owners = mutableMapOf<String, Chapter>()
    val ambiguous = hashSetOf<String>()
    for (chapter in chapters) {
        for (candidate in provider.getValidChapterDirNames(chapter.name, chapter.scanlator, chapter.url)) {
            val name = if (ignoreCase) candidate.lowercase() else candidate
            val previous = owners.put(name, chapter)
            if (previous != null && previous.id != chapter.id) ambiguous.add(name)
        }
    }
    return owners.filter { (name, chapter) -> name !in ambiguous && chapter.id in eligible }
}

private val pageName = Regex(
    """[0-9]+(__[0-9]+)?[.](jpg|jpeg|png|webp|gif|avif|jxl|heic|heif|bmp)""",
    RegexOption.IGNORE_CASE,
)

private data class FileStamp(val key: Any, val modified: FileTime, val size: Long)

// A path or content digest alone cannot identify a replacement made during a slow read.
private fun localFileKey(file: File, attrs: BasicFileAttributes): Any? {
    attrs.fileKey()?.let { return it }
    val stat = android.system.Os.lstat(file.path)
    if (stat.st_ino == 0L || android.system.OsConstants.S_ISLNK(stat.st_mode)) return null
    return stat.st_dev to stat.st_ino
}

/** What a cleanup would delete. Only the files in [found] may then be deleted. */
internal data class OutsideLibraryDownloads(val downloads: Int, val titles: Int, val incomplete: Boolean, val found: Set<String>)

/** With [countOnly] the same checks run, but nothing is deleted. With [only], every other file is kept. */
internal class CleanupCounts(
    private val countOnly: Boolean = false,
    private val only: Set<String>? = null,
    private val isolateDirectories: Boolean = false,
    private val identity: (File, BasicFileAttributes) -> Any? = ::localFileKey,
) {
    private fun File.stamp(directory: Boolean = false): FileStamp? {
        val attrs = Files.readAttributes(toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (if (directory) !attrs.isDirectory else !attrs.isRegularFile) return null
        val modified = attrs.lastModifiedTime().takeIf { it.toMillis() > 0 } ?: return null
        val key = identity(this, attrs) ?: return null
        return FileStamp(key, modified, attrs.size())
    }

    private data class ChapterFiles(val directory: FileStamp, val children: Map<File, FileStamp>)

    private fun File.chapterFiles(): ChapterFiles? {
        val identity = stamp(directory = true) ?: return null
        val contents = listFiles() ?: return null
        if (contents.none { pageName.matches(it.name) }) return null
        val children = mutableMapOf<File, FileStamp>()
        for (child in contents) {
            if (child.name != COMIC_INFO_FILE && child.name != NOMEDIA_FILE && !pageName.matches(child.name)) return null
            children[child] = child.stamp() ?: return null
        }
        return ChapterFiles(identity, children)
    }

    private fun UniFile.documentStamp(): FileStamp? {
        val id = uri.takeIf { it.scheme == "content" && !it.authority.isNullOrBlank() } ?: return null
        val modified = lastModified().takeIf { it > 0 } ?: return null
        val size = length().takeIf { it > 0 } ?: return null
        return FileStamp(id, FileTime.fromMillis(modified), size)
    }

    // Bind confirmation to the counted file versions, including every page in a directory.
    private fun UniFile.confirmed(stamp: FileStamp, pages: Map<File, FileStamp> = emptyMap()): Boolean {
        if (!countOnly && only == null) return true
        val token = Hash.sha256(
            buildString {
                append(uri).append('\u0000').append(stamp)
                for ((file, version) in pages.toSortedMap()) {
                    append('\u0000').append(file.name).append('\u0000').append(version)
                }
            },
        )
        if (!countOnly) return token in only.orEmpty()
        if (!found.add(token)) return false
        bytes += if (pages.isEmpty()) stamp.size else pages.values.sumOf { it.size }
        return true
    }

    private suspend fun UniFile.deleteVerifiedDownload(
        parent: UniFile,
        name: String,
        outsideLibrary: suspend () -> Boolean,
        eligible: suspend () -> Boolean,
    ): Boolean? {
        if (name.endsWith(Downloader.TMP_DIR_SUFFIX)) return null
        if (isFile) {
            if (!name.endsWith(".cbz")) return null
            if (uri.scheme == "file") {
                val archive = File(uri.path ?: return null)
                val before = archive.stamp() ?: return null
                if (!eligible() || archive.stamp() != before) return null
                if (!outsideLibrary() || archive.stamp() != before) return null
                if (!confirmed(before)) return null
                return countOnly || archive.delete()
            }
            // A provider may cache attributes on the originally listed object. Resolve the current document.
            val before = documentStamp() ?: return null
            if (!eligible()) return null
            val current = parent.findFile(name) ?: return null
            if (!current.isFile || current.name != name || current.documentStamp() != before) return null
            if (!outsideLibrary()) return null
            if (!confirmed(before)) return null
            return countOnly || current.delete()
        }
        if (!isDirectory) return null
        // Document providers have no empty-directory-only delete. Keep the entire chapter in that case.
        if (uri.scheme != "file") {
            if (!isolateDirectories) return false
            if (!eligible() || !outsideLibrary()) return null
            skippedDocumentFolders = true
            return false
        }
        val directory = File(uri.path ?: return null)
        val before = directory.chapterFiles() ?: return null
        if (!eligible() || directory.chapterFiles() != before) return null
        if (!outsideLibrary()) return null
        if (!confirmed(before.directory, before.children)) return null
        if (countOnly) return true
        if (isolateDirectories) return directory.deleteIsolated(before)
        // File.delete refuses nonempty directories, including when a new child arrives during removal.
        for ((child, stamp) in before.children) {
            if (child.stamp() != stamp || !child.delete()) return false
        }
        if (directory.stamp(directory = true)?.key != before.directory.key) return false
        return directory.delete()
    }

    private fun File.deleteIsolated(before: ChapterFiles): Boolean {
        if (chapterFiles() != before) return false
        // Never remove pages from a directory still published under its completed chapter name.
        val isolated = File(parentFile, ".kmk-cleanup-${UUID.randomUUID()}${Downloader.TMP_DIR_SUFFIX}")
        Files.move(toPath(), isolated.toPath(), StandardCopyOption.ATOMIC_MOVE)
        var removed = false
        try {
            removed = isolated.deleteVerifiedContents(before)
            return removed
        } finally {
            if (!removed) retainedDirectory = true
        }
    }

    private fun File.deleteVerifiedContents(before: ChapterFiles): Boolean {
        val moved = chapterFiles() ?: return false
        if (moved.directory.key != before.directory.key ||
            moved.children.mapKeys { it.key.name } != before.children.mapKeys { it.key.name }
        ) {
            return false
        }
        // Keep the metadata until the pages are gone. A new or replaced file stays in the isolated folder.
        for ((child, stamp) in moved.children.entries.sortedBy { it.key.name == COMIC_INFO_FILE }) {
            if (child.stamp() != stamp || !child.delete()) return false
        }
        return stamp(directory = true)?.key == before.directory.key && delete()
    }

    var titles = 0
    var downloads = 0
    var incomplete = false
    var bytes = 0L
        private set
    var skippedDocumentFolders = false
        private set
    var retainedDirectory = false
        private set
    val found = mutableSetOf<String>()

    suspend fun deleteKnownDownloads(
        folder: UniFile,
        names: Set<String>,
        stillEligible: suspend (String, UniFile) -> Boolean,
    ) = deleteKnownDownloads(folder, names, outsideLibrary = { true }, stillEligible = stillEligible)

    suspend fun deleteKnownDownloads(
        folder: UniFile,
        names: Set<String>,
        outsideLibrary: suspend () -> Boolean,
        stillEligible: suspend (String, UniFile) -> Boolean,
    ) = deleteKnownDownloads(
        folder,
        names,
        outsideLibrary,
        withCandidate = { _, delete -> delete() },
        stillEligible = stillEligible,
    )

    suspend fun deleteKnownDownloads(
        folder: UniFile,
        names: Set<String>,
        outsideLibrary: suspend () -> Boolean,
        withCandidate: suspend (String, suspend () -> Boolean?) -> Boolean?,
        stillEligible: suspend (String, UniFile) -> Boolean,
    ) {
        val removed = mutableListOf<String>()
        val children = checkNotNull(folder.listFiles()).groupBy { it.name }
        for ((name, matches) in children) {
            if (name == null || name !in names) continue
            val file = matches.singleOrNull() ?: continue
            try {
                val deleted = withCandidate(name) {
                    file.deleteVerifiedDownload(folder, name, outsideLibrary) { stillEligible(name, file) }
                } ?: continue
                when {
                    !deleted -> incomplete = true
                    countOnly -> downloads++
                    else -> removed.add(name)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                incomplete = true
                continue
            }
        }
        if (removed.isEmpty()) return
        // Some providers acknowledge deletion before the entry actually disappears.
        val remaining = checkNotNull(folder.listFiles()).mapTo(hashSetOf()) { checkNotNull(it.name) }
        for (name in removed) {
            if (name in remaining) incomplete = true else downloads++
        }
    }
}

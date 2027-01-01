package eu.kanade.tachiyomi.data.download

import android.net.Uri
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.ensureActive
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import kotlin.coroutines.coroutineContext

/** Exact chapter files and versions shown in the Download Space confirmation. */
internal data class DownloadSpaceDeletion(
    val manga: Manga,
    val bytes: Long,
    val files: Set<String>,
    val skippedDocumentFolders: Boolean = false,
)

/** Shares the verified-file deletion used by outside-library cleanup, scoped to one title. */
internal suspend fun scanDownloadSpace(
    provider: DownloadProvider,
    manga: Manga,
    source: Source,
    chapters: List<Chapter>,
    counts: CleanupCounts,
    stillEligible: suspend (Chapter) -> Boolean,
    withChapter: suspend (Chapter, suspend () -> Boolean?) -> Boolean?,
) {
    val ownership = checkNotNull(provider.chapterStatusLookup())
    val names = unambiguousDownloadNames(chapters, chapters.mapTo(hashSetOf()) { it.id }, provider, ignoreCase = true)
    if (names.isEmpty()) return
    val coroutine = coroutineContext
    val uniqueUrls by lazy { provider.uniqueDownloadSpaceChapterUrls(source, chapters) }
    val matches = provider.findMangaDirs(manga, source).distinctBy { it.uri }.flatMap { folder ->
        coroutine.ensureActive()
        if (!ownership.ownsCleanupFolder(folder, manga) || !folder.hasUniquePathFrom(ownership.rootUri)) {
            return@flatMap emptySequence()
        }
        checkNotNull(folder.listFiles()).asSequence().mapNotNull { file ->
            val name = file.name ?: return@mapNotNull null
            val chapter = names[name.lowercase()] ?: return@mapNotNull null
            ChapterFile(folder, name, file.uri, chapter)
        }
    }.groupBy { it.chapter.id }
    // A chapter can match a folder and an archive, or multiple old names. Keep all such copies.
    val byFolder = matches.values.mapNotNull { it.singleOrNull() }.groupBy { it.folder.uri }
    for (entries in byFolder.values) {
        val folder = entries.first().folder
        val byName = entries.associateBy { it.name }
        counts.deleteKnownDownloads(
            folder,
            byName.keys,
            outsideLibrary = { true },
            withCandidate = { name, delete ->
                coroutine.ensureActive()
                withChapter(byName.getValue(name).chapter, delete)
            },
        ) { name, file ->
            val match = byName.getValue(name)
            if (file.uri != match.uri || !ownership.ownsCleanupFolder(folder, manga) ||
                !folder.hasUniquePathFrom(ownership.rootUri)
            ) {
                return@deleteKnownDownloads false
            }
            val recognized = provider.matchesCleanupChapter(file, folder, source, match.chapter, manga.title) ||
                uniqueUrls[match.chapter.id]?.let { provider.matchesDownloadSpaceChapterUrl(file, folder, it) } == true
            recognized && stillEligible(match.chapter) &&
                folder.hasUniquePathFrom(ownership.rootUri) &&
                ownership.ownsCleanupFolder(folder, manga)
        }
    }
}

private data class ChapterFile(val folder: UniFile, val name: String, val uri: Uri, val chapter: Chapter)

/** A provider's findFile can pick just one of several siblings with the same display name. */
private fun UniFile.hasUniquePathFrom(rootUri: Uri): Boolean {
    val sourceFolder = parentFile ?: return false
    val root = sourceFolder.parentFile ?: return false
    if (root.uri != rootUri) return false
    if (listOf(root, sourceFolder, this).any { it.uri.scheme == "file" && !it.isRealDirectory() }) return false
    return root.hasUniqueChild(sourceFolder) && sourceFolder.hasUniqueChild(this)
}

private fun UniFile.isRealDirectory(): Boolean {
    val path = uri.path ?: return false
    return Files.isDirectory(File(path).toPath(), LinkOption.NOFOLLOW_LINKS)
}

private fun UniFile.hasUniqueChild(child: UniFile): Boolean {
    val name = child.name ?: return false
    val matching = listFiles()?.filter { it.name.equals(name, ignoreCase = true) } ?: return false
    return matching.singleOrNull()?.uri == child.uri
}

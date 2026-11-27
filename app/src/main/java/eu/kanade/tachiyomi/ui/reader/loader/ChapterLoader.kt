package eu.kanade.tachiyomi.ui.reader.loader

import android.content.Context
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.all.MergedSource
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.core.archive.archiveReader
import mihon.core.archive.epubReader
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MergedMangaReference
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import tachiyomi.source.local.LocalSource
import tachiyomi.source.local.io.Format

/**
 * Loader used to retrieve the [PageLoader] for a given chapter.
 */
class ChapterLoader(
    private val context: Context,
    private val downloadManager: DownloadManager,
    private val downloadProvider: DownloadProvider,
    private val manga: Manga,
    private val source: Source,
    // SY -->
    private val sourceManager: SourceManager,
    private val readerPrefs: ReaderPreferences,
    private val mergedReferences: List<MergedMangaReference>,
    private val mergedManga: Map<Long, Manga>?,
    // SY <--
    private val loadDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val pageLoaderFactory: ((ReaderChapter) -> PageLoader)? = null,
    private val emptyPageExceptionFactory: (() -> Throwable)? = null,
    private val onArchiveDegraded: (ArchiveReaderDegradation) -> Unit = {},
    private val ocrPageLoader: ((ReaderChapter) -> PageLoader?)? = null,
) {

    /**
     * Assigns the chapter's page loader and loads the its pages. Returns immediately if the chapter
     * is already loaded.
     */
    suspend fun loadChapter(chapter: ReaderChapter /* SY --> */, page: Int? = null/* SY <-- */) {
        if (chapterIsReady(chapter)) {
            return
        }

        chapter.state = ReaderChapter.State.Loading
        withContext(loadDispatcher) {
            logcat { "Loading pages for ${chapter.chapter.name}" }
            var loader: PageLoader? = null
            try {
                val createdLoader = ocrPageLoader?.invoke(chapter)
                    ?: pageLoaderFactory?.invoke(chapter)
                    ?: getPageLoader(chapter)
                loader = createdLoader
                chapter.pageLoader = createdLoader

                val pages = createdLoader.getPages()
                    .onEach { it.chapter = chapter }

                if (pages.isEmpty()) {
                    throw emptyPageExceptionFactory?.invoke()
                        ?: Exception(context.stringResource(MR.strings.page_list_empty_error))
                }

                // If the chapter is partially read, set the starting page to the last the user read
                // otherwise use the requested page.
                if (!chapter.chapter.read /* --> EH */ ||
                    readerPrefs
                        .preserveReadingPosition()
                        .get() ||
                    page != null // <-- EH
                ) {
                    chapter.requestedPage = /* SY --> */ page ?: /* SY <-- */ chapter.chapter.last_page_read
                }

                chapter.state = ReaderChapter.State.Loaded(pages)
            } catch (e: CancellationException) {
                // KMK: cancellation must not be recorded as a load error, even transiently --
                // just propagate it.
                if (recycleFailedPageLoader(chapter, loader)) {
                    chapter.state = ReaderChapter.State.Wait
                }
                throw e
            } catch (e: Throwable) {
                if (recycleFailedPageLoader(chapter, loader)) {
                    chapter.state = ReaderChapter.State.Error(e)
                }
                throw e
            }
        }
    }

    private fun recycleFailedPageLoader(chapter: ReaderChapter, failedLoader: PageLoader?): Boolean {
        if (failedLoader == null) {
            return chapter.pageLoader == null && chapter.state is ReaderChapter.State.Loading
        }
        val ownsChapter = chapter.pageLoader === failedLoader
        failedLoader.recycle()
        if (ownsChapter) {
            chapter.pageLoader = null
        }
        return ownsChapter
    }

    /**
     * Checks [chapter] to be loaded based on present pages and loader in addition to state.
     */
    private fun chapterIsReady(chapter: ReaderChapter): Boolean {
        return chapter.state is ReaderChapter.State.Loaded && chapter.pageLoader != null
    }

    /**
     * Returns the page loader to use for this [chapter].
     */
    private suspend fun legacyDownloadAvailable(name: String, scanlator: String?, url: String, manga: Manga, source: Source): Boolean =
        downloadProvider.hasSharedDownloadFolders(source) &&
            downloadProvider.findOwnedChapterDir(name, scanlator, url, manga, source) != null

    private suspend fun getPageLoader(chapter: ReaderChapter): PageLoader {
        val dbChapter = chapter.chapter
        val isDownloaded = downloadManager.isChapterDownloaded(
            chapterName = dbChapter.name,
            chapterScanlator = dbChapter.scanlator,
            chapterUrl = dbChapter.url,
            // SY -->
            mangaTitle = manga.ogTitle,
            // SY <--
            sourceId = manga.source,
            mangaId = manga.id,
            skipCache = true,
        ) || legacyDownloadAvailable(dbChapter.name, dbChapter.scanlator, dbChapter.url, manga, source)
        return when {
            // SY -->
            source is MergedSource -> {
                val mangaReference = mergedReferences.firstOrNull {
                    it.mangaId == chapter.chapter.manga_id
                } ?: error("Merge reference null")
                val source = sourceManager.get(mangaReference.mangaSourceId)
                    ?: error("Source ${mangaReference.mangaSourceId} was null")
                val manga = mergedManga?.get(chapter.chapter.manga_id) ?: error("Manga for merged chapter was null")
                val isMergedMangaDownloaded = downloadManager.isChapterDownloaded(
                    chapterName = chapter.chapter.name,
                    chapterScanlator = chapter.chapter.scanlator,
                    chapterUrl = chapter.chapter.url,
                    mangaTitle = manga.ogTitle,
                    sourceId = manga.source,
                    mangaId = manga.id,
                    skipCache = true,
                ) || legacyDownloadAvailable(dbChapter.name, dbChapter.scanlator, dbChapter.url, manga, source)
                when {
                    isMergedMangaDownloaded -> DownloadPageLoader(
                        chapter = chapter,
                        manga = manga,
                        source = source,
                        downloadManager = downloadManager,
                        downloadProvider = downloadProvider,
                        onArchiveDegraded = onArchiveDegraded,
                    )
                    source is HttpSource -> HttpPageLoader(chapter, source)
                    source is LocalSource -> source.getFormat(chapter.chapter).let { format ->
                        when (format) {
                            is Format.Directory -> DirectoryPageLoader(format.file)
                            is Format.Archive -> ArchivePageLoader(format.file.archiveReader(context), onArchiveDegraded)
                            is Format.Epub -> EpubPageLoader(format.file.epubReader(context))
                        }
                    }
                    else -> error(context.stringResource(MR.strings.loader_not_implemented_error))
                }
            }
            // SY <--
            isDownloaded -> DownloadPageLoader(
                chapter,
                manga,
                source,
                downloadManager,
                downloadProvider,
                onArchiveDegraded,
            )
            source is LocalSource -> source.getFormat(chapter.chapter).let { format ->
                when (format) {
                    is Format.Directory -> DirectoryPageLoader(format.file)
                    is Format.Archive -> ArchivePageLoader(format.file.archiveReader(context), onArchiveDegraded)
                    is Format.Epub -> EpubPageLoader(format.file.epubReader(context))
                }
            }
            source is HttpSource -> HttpPageLoader(chapter, source)
            source is StubSource -> error(context.stringResource(MR.strings.source_not_installed, source.toString()))
            else -> error(context.stringResource(MR.strings.loader_not_implemented_error))
        }
    }
}

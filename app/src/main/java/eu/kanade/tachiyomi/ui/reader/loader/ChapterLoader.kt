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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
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
     *
     * KMK: a [background] load (a preload) never takes a chapter from a load already in progress, so it
     * can't supersede the reader's own navigation. Callers check the chapter is Loaded before using it.
     */
    suspend fun loadChapter(
        chapter: ReaderChapter /* SY --> */,
        page: Int? = null, /* SY <-- */
        // KMK -->
        background: Boolean = false,
        // KMK <--
    ) {
        if (chapterIsReady(chapter)) {
            return
        }

        // KMK -->
        // A preload and a toolbar load can fetch the same chapter at once, on different threads. The
        // latest load to start owns the chapter: only it may attach its loader, publish pages or record
        // an error. An older load recycles its own loader and leaves the chapter alone.
        val attempt = Any()
        while (true) {
            val removal = synchronized(chapter) {
                // Checked again under the lock: a load may have finished since the check above.
                if (chapterIsReady(chapter)) return
                // Checked under the lock, so a preload that saw the chapter waiting can't claim it once the
                // reader's own load has started.
                if (background && chapter.state == ReaderChapter.State.Loading) return
                // The chapter's download is being removed: open it once that's done, from the source then.
                chapter.downloadRemoval?.takeUnless { it.isCompleted } ?: run {
                    chapter.loadAttempt = attempt
                    chapter.state = ReaderChapter.State.Loading
                    null
                }
            } ?: break
            removal.await()
        }
        // KMK <--
        try {
            withContext(loadDispatcher) {
                logcat { "Loading pages for ${chapter.chapter.name}" }
                var loader: PageLoader? = null
                try {
                    val createdLoader = ocrPageLoader?.invoke(chapter)
                        ?: pageLoaderFactory?.invoke(chapter)
                        ?: getPageLoader(chapter)
                    loader = createdLoader
                    // KMK -->
                    // A loader can take a while to create without checking for cancellation. If Back cancelled
                    // the load meanwhile, the catch below recycles the loader and leaves the chapter waiting.
                    ensureActive()
                    if (!adopt(chapter, attempt, createdLoader)) {
                        chapter.recycleOnce(createdLoader)
                        return@withContext
                    }
                    // KMK <--

                    val pages = createdLoader.getPages()
                        .onEach { it.chapter = chapter }
                    // KMK: a loader that ignored cancellation may still return; neither its pages nor an empty
                    // list counts once Back cancelled the load.
                    ensureActive()

                    if (pages.isEmpty()) {
                        throw emptyPageExceptionFactory?.invoke()
                            ?: eu.kanade.tachiyomi.ui.reader.ReaderInitialChapterLoadFailurePolicy.EmptyChapterPages(
                                context.stringResource(MR.strings.page_list_empty_error),
                            )
                    }

                    // If the chapter is partially read, set the starting page to the last the user read
                    // otherwise use the requested page.
                    val requestedPage = if (!chapter.chapter.read /* --> EH */ ||
                        readerPrefs
                            .preserveReadingPosition
                            .get() ||
                        page != null // <-- EH
                    ) {
                        /* SY --> */ page ?: /* SY <-- */ chapter.chapter.last_page_read
                    } else {
                        null
                    }

                    // KMK -->
                    val published = synchronized(chapter) {
                        // Pages from a loader that ignored cancellation are not published; the catch below
                        // leaves the chapter waiting.
                        ensureActive()
                        // Releasing the chapter clears its attempt, so a released chapter is never published.
                        if (chapter.loadAttempt !== attempt || chapter.pageLoader !== createdLoader) return@synchronized false
                        chapter.loadAttempt = null
                        requestedPage?.let { chapter.requestedPage = it }
                        chapter.state = ReaderChapter.State.Loaded(pages)
                        true
                    }
                    if (!published) chapter.recycleOnce(createdLoader)
                    // KMK <--
                } catch (e: CancellationException) {
                    // KMK: cancellation must not be recorded as a load error, even transiently --
                    // just propagate it.
                    settleFailedLoad(chapter, attempt, loader, ReaderChapter.State.Wait)
                    throw e
                } catch (e: Throwable) {
                    // KMK: a loader that ignored cancellation may fail afterwards; a cancelled load only waits.
                    val failure = if (isActive) ReaderChapter.State.Error(e) else ReaderChapter.State.Wait
                    settleFailedLoad(chapter, attempt, loader, failure)
                    throw e
                }
            }
        } catch (e: CancellationException) {
            // KMK: cancelled before the block started on the load dispatcher, so no inner catch ran.
            // A no-op when the inner catch already settled this attempt.
            settleFailedLoad(chapter, attempt, null, ReaderChapter.State.Wait)
            throw e
        }
    }

    // KMK -->
    private fun adopt(chapter: ReaderChapter, attempt: Any, loader: PageLoader): Boolean = synchronized(chapter) {
        if (chapter.loadAttempt !== attempt) return@synchronized false
        chapter.pageLoader = loader
        true
    }

    /** Recycle a failed load's own loader; only the latest load changes the chapter's state. */
    private fun settleFailedLoad(
        chapter: ReaderChapter,
        attempt: Any,
        failedLoader: PageLoader?,
        state: ReaderChapter.State,
    ) {
        failedLoader?.let(chapter::recycleOnce)
        synchronized(chapter) {
            if (chapter.loadAttempt !== attempt) return
            chapter.loadAttempt = null
            // An older load still fetching recycles its own loader when it finishes.
            chapter.pageLoader = null
            chapter.state = state
        }
    }
    // KMK <--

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
            // KMK: distinguish an unavailable extension from a network failure without logging its name.
            source is StubSource -> throw eu.kanade.tachiyomi.ui.reader.ReaderInitialChapterLoadFailurePolicy.SourceMissing(
                context.stringResource(tachiyomi.i18n.kmk.KMR.strings.linked_version_list_missing),
            )
            else -> error(context.stringResource(MR.strings.loader_not_implemented_error))
        }
    }
}

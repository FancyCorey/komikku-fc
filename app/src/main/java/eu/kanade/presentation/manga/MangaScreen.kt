package eu.kanade.presentation.manga

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FabPosition
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastMap
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.browse.RelatedMangaTitle
import eu.kanade.presentation.components.relativeDateText
import eu.kanade.presentation.manga.components.ChapterDownloadAction
import eu.kanade.presentation.manga.components.ChapterHeader
import eu.kanade.presentation.manga.components.ExpandableMangaDescription
import eu.kanade.presentation.manga.components.MangaActionRow
import eu.kanade.presentation.manga.components.MangaBottomActionMenu
import eu.kanade.presentation.manga.components.MangaChapterListItem
import eu.kanade.presentation.manga.components.MangaInfoBox
import eu.kanade.presentation.manga.components.MangaInfoButtons
import eu.kanade.presentation.manga.components.MangaToolbar
import eu.kanade.presentation.manga.components.MissingChapterCountListItem
import eu.kanade.presentation.manga.components.OutlinedButtonWithArrow
import eu.kanade.presentation.manga.components.PagePreviewItems
import eu.kanade.presentation.manga.components.PagePreviews
import eu.kanade.presentation.manga.components.RelatedMangasRow
import eu.kanade.presentation.manga.components.SearchMetadataChips
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.getNameForMangaInfo
import eu.kanade.tachiyomi.source.isIncognitoModeEnabled
import eu.kanade.tachiyomi.source.online.MetadataSource
import eu.kanade.tachiyomi.source.online.all.EHentai
import eu.kanade.tachiyomi.source.online.all.Lanraragi
import eu.kanade.tachiyomi.source.online.all.MangaDex
import eu.kanade.tachiyomi.source.online.all.NHentai
import eu.kanade.tachiyomi.source.online.all.Pururin
import eu.kanade.tachiyomi.source.online.english.EightMuses
import eu.kanade.tachiyomi.ui.manga.ChapterList
import eu.kanade.tachiyomi.ui.manga.MangaScreenModel
import eu.kanade.tachiyomi.ui.manga.MergedMangaData
import eu.kanade.tachiyomi.ui.manga.PagePreviewState
import eu.kanade.tachiyomi.util.chapter.LastReadChapterTargetPolicy
import eu.kanade.tachiyomi.util.system.copyToClipboard
import exh.metadata.MetadataUtil
import exh.source.MERGED_SOURCE_ID
import exh.source.getMainSource
import exh.source.isEhBasedManga
import exh.ui.metadata.adapters.EHentaiDescription
import exh.ui.metadata.adapters.EightMusesDescription
import exh.ui.metadata.adapters.LanraragiDescription
import exh.ui.metadata.adapters.MangaDexDescription
import exh.ui.metadata.adapters.NHentaiDescription
import exh.ui.metadata.adapters.PururinDescription
import exh.util.EvaluationModeFormatter
import exh.util.EvaluationModeMangaDescriptionPolicy
import exh.util.rememberEvaluationModeEnabled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.service.missingChaptersCount
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.source.model.StubSource
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.TwoPanelBox
import tachiyomi.presentation.core.components.VerticalFastScroller
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import tachiyomi.presentation.core.util.shouldExpandFAB
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.roundToInt

internal suspend fun LazyListState.positionLastReadChapter(
    chapterId: Long,
    chapterKey: Any,
    currentIndexOfChapter: (Long) -> Int?,
    chapterCount: () -> Int,
    afterDirectScroll: suspend () -> Unit = {},
): Boolean {
    // The displayed list can be resorted, filtered, or refreshed while a direct jump is waiting
    // for its measured frame. Re-resolve the stable chapter ID and verify the LazyColumn key before
    // centering, with one bounded retry for a list/layout update.
    // Let pending list changes reach layout before deriving the chapter section's absolute index.
    withFrameNanos { }
    for (attempt in 0..1) {
        val chapterIndex = currentIndexOfChapter(chapterId) ?: return false
        val currentChapterCount = chapterCount()
        val initialLayoutInfo = layoutInfo
        val absoluteIndex = LastReadChapterTargetPolicy.toLazyListIndex(
            totalItemsCount = initialLayoutInfo.totalItemsCount,
            chapterCount = currentChapterCount,
            indexInList = chapterIndex,
        )
        if (absoluteIndex == null) {
            if (attempt == 0) {
                withFrameNanos { }
                continue
            }
            return false
        }

        // Jump directly near the final position instead of briefly presenting the target at the
        // top of the list before the measured centering correction.
        val viewportCenter = (initialLayoutInfo.viewportStartOffset + initialLayoutInfo.viewportEndOffset) / 2f
        val initialScrollOffset = if (
            LastReadChapterTargetPolicy.shouldCenter(chapterIndex, currentChapterCount) &&
            initialLayoutInfo.viewportEndOffset > initialLayoutInfo.viewportStartOffset
        ) {
            -viewportCenter.roundToInt()
        } else {
            0
        }
        scrollToItem(absoluteIndex, initialScrollOffset)
        afterDirectScroll()
        // Give a concurrent displayed-list update one layout pass to land before validating the
        // stable chapter ID and LazyColumn key. The target is already within half a row of center.
        withFrameNanos { }

        val refreshedIndex = currentIndexOfChapter(chapterId) ?: return false
        val refreshedChapterCount = chapterCount()
        val refreshedAbsoluteIndex = LastReadChapterTargetPolicy.toLazyListIndex(
            totalItemsCount = layoutInfo.totalItemsCount,
            chapterCount = refreshedChapterCount,
            indexInList = refreshedIndex,
        )
        if (refreshedAbsoluteIndex == null) {
            if (attempt == 0) {
                withFrameNanos { }
                continue
            }
            return false
        }

        val currentLayoutInfo = layoutInfo
        val target = currentLayoutInfo.visibleItemsInfo.firstOrNull { it.index == refreshedAbsoluteIndex }
        val isCurrentTargetVisible =
            chapterIndex == refreshedIndex &&
                currentChapterCount == refreshedChapterCount &&
                absoluteIndex == refreshedAbsoluteIndex &&
                target?.key == chapterKey
        if (!isCurrentTargetVisible) {
            if (attempt == 0) {
                // Yield only when the list changed or the direct jump has not produced its target
                // layout yet. The valid path centers before a frame can expose the top-aligned
                // intermediate position.
                withFrameNanos { }
                continue
            }
            return false
        }

        if (!LastReadChapterTargetPolicy.shouldCenter(refreshedIndex, refreshedChapterCount)) return true
        val positionedTarget = target ?: return false
        val delta = LastReadChapterTargetPolicy.centeringScrollDelta(
            viewportStartOffset = currentLayoutInfo.viewportStartOffset.toFloat(),
            viewportEndOffset = currentLayoutInfo.viewportEndOffset.toFloat(),
            targetOffset = positionedTarget.offset.toFloat(),
            targetSize = positionedTarget.size.toFloat(),
        ) ?: return false
        // Apply the measured correction immediately; animation visibly reverses a long-list jump.
        scrollBy(delta)
        return true
    }
    return false
}

/** Owns the in-flight jump so another press supersedes it and composition disposal cancels it. */
internal class LastReadChapterJumpController(
    private val scope: kotlinx.coroutines.CoroutineScope,
) {
    private var job: Job? = null

    fun jump(
        chapterId: Long,
        state: LazyListState,
        currentIndexOfChapter: (Long) -> Int?,
        chapterCount: () -> Int,
        onUnavailable: suspend () -> Unit,
        afterDirectScroll: suspend () -> Unit = {},
    ): Job {
        job?.cancel()
        return scope.launch {
            try {
                val positioned = state.positionLastReadChapter(
                    chapterId = chapterId,
                    chapterKey = "chapter-$chapterId",
                    currentIndexOfChapter = currentIndexOfChapter,
                    chapterCount = chapterCount,
                    afterDirectScroll = afterDirectScroll,
                )
                if (!positioned) onUnavailable()
            } catch (e: CancellationException) {
                throw e
            }
        }.also { job = it }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}

@Composable
internal fun rememberLastReadChapterJumpController(): LastReadChapterJumpController {
    val scope = rememberCoroutineScope()
    val controller = remember(scope) { LastReadChapterJumpController(scope) }
    DisposableEffect(controller) {
        onDispose { controller.cancel() }
    }
    return controller
}

@Composable
fun MangaScreen(
    state: MangaScreenModel.State.Success,
    snackbarHostState: SnackbarHostState,
    nextUpdate: Instant?,
    isTabletUi: Boolean,
    chapterSwipeStartAction: LibraryPreferences.ChapterSwipeAction,
    chapterSwipeEndAction: LibraryPreferences.ChapterSwipeAction,
    navigateUp: () -> Unit,
    onChapterClicked: (Chapter) -> Unit,
    onDownloadChapter: ((List<ChapterList.Item>, ChapterDownloadAction) -> Unit)?,
    onAddToLibraryClicked: () -> Unit,
    onWebViewClicked: (() -> Unit)?,
    onCopyLinkClicked: (() -> Unit)?,
    onTrackingClicked: () -> Unit,

    // For tags menu
    onTagSearch: (String) -> Unit,

    onFilterButtonClicked: () -> Unit,
    onRefresh: () -> Unit,
    onContinueReading: () -> Unit,
    onSearch: (query: String, global: Boolean) -> Unit,

    // For cover dialog
    onCoverClicked: () -> Unit,

    // For top action menu
    onShareClicked: (() -> Unit)?,
    onDownloadActionClicked: ((DownloadAction) -> Unit)?,
    onEditCategoryClicked: (() -> Unit)?,
    onEditFetchIntervalClicked: (() -> Unit)?,
    onMigrateClicked: (() -> Unit)?,
    onEditNotesClicked: () -> Unit,
    // SY -->
    onMetadataViewerClicked: () -> Unit,
    onEditInfoClicked: () -> Unit,
    onRecommendClicked: () -> Unit,
    onMergedSettingsClicked: () -> Unit,
    onMergeClicked: () -> Unit,
    onMergeWithAnotherClicked: () -> Unit,
    onOpenPagePreview: (Int) -> Unit,
    onMorePreviewsClicked: () -> Unit,
    previewsRowCount: Int,
    // SY <--

    // For bottom action menu
    onMultiBookmarkClicked: (List<Chapter>, bookmarked: Boolean) -> Unit,
    onMultiMarkAsReadClicked: (List<Chapter>, markAsRead: Boolean) -> Unit,
    onMarkPreviousAsReadClicked: (Chapter) -> Unit,
    onSetChapterLinePreferenceClicked: (Chapter) -> Unit,
    onResetChapterLinePreferenceClicked: () -> Unit,
    onMultiDeleteClicked: (List<Chapter>) -> Unit,
    onMultiHideClicked: (List<Chapter>) -> Unit,

    // For chapter swipe
    onChapterSwipe: (ChapterList.Item, LibraryPreferences.ChapterSwipeAction) -> Unit,

    // Chapter selection
    onChapterSelected: (ChapterList.Item, Boolean, Boolean) -> Unit,
    onAllChapterSelected: (Boolean) -> Unit,
    onInvertSelection: () -> Unit,
    onSelectChaptersByRead: (Boolean) -> Unit,

    // KMK -->
    getMangaState: @Composable (Manga) -> State<Manga>,
    onClickSourceSettingsClicked: (() -> Unit)?,
    onClearManga: () -> Unit,
    onOpenMangaFolder: (() -> Unit)?,
    onRelatedMangasScreenClick: () -> Unit,
    onRelatedStoriesClick: () -> Unit,
    onBookmarkedPagesClick: (() -> Unit)?,
    onReadAgainClick: (() -> Unit)?,
    onRelatedMangaClick: (Manga) -> Unit,
    onRelatedMangaLongClick: (Manga) -> Unit,
    librarySearch: (query: String) -> Unit,
    onSourceClick: () -> Unit,
    onCoverLoaded: (MangaCover) -> Unit,
    coverRatio: MutableFloatState,
    onPaletteScreenClick: () -> Unit,
    hazeState: HazeState,
    onTasteClicked: ((tachiyomi.domain.taste.model.MangaRating?) -> Unit)? = null,
    onGroupOtherVersionsClicked: (() -> Unit)? = null,
    lastReadChapterTarget: LastReadChapterTargetPolicy.Target? = null,
    currentIndexOfChapter: (Long) -> Int? = { null },
    // KMK <--
    isTasteActionInProgress: Boolean = false,
    // KMK --> v0.7.8: find best version
    onFindBestVersionClicked: (() -> Unit)? = null,
    // KMK <--
    // KMK <--
) {
    val context = LocalContext.current
    val onCopyTagToClipboard: (tag: String) -> Unit = {
        if (it.isNotEmpty()) {
            context.copyToClipboard(it, it)
        }
    }

    if (!isTabletUi) {
        MangaScreenSmallImpl(
            state = state,
            snackbarHostState = snackbarHostState,
            nextUpdate = nextUpdate,
            chapterSwipeStartAction = chapterSwipeStartAction,
            chapterSwipeEndAction = chapterSwipeEndAction,
            navigateUp = navigateUp,
            onChapterClicked = onChapterClicked,
            onDownloadChapter = onDownloadChapter,
            onAddToLibraryClicked = onAddToLibraryClicked,
            onWebViewClicked = onWebViewClicked,
            onCopyLinkClicked = onCopyLinkClicked,
            onTrackingClicked = onTrackingClicked,
            onTagSearch = onTagSearch,
            onCopyTagToClipboard = onCopyTagToClipboard,
            onFilterClicked = onFilterButtonClicked,
            onRefresh = onRefresh,
            onContinueReading = onContinueReading,
            onSearch = onSearch,
            onCoverClicked = onCoverClicked,
            onShareClicked = onShareClicked,
            onDownloadActionClicked = onDownloadActionClicked,
            onEditCategoryClicked = onEditCategoryClicked,
            onEditIntervalClicked = onEditFetchIntervalClicked,
            onMigrateClicked = onMigrateClicked,
            onEditNotesClicked = onEditNotesClicked,
            // SY -->
            onMetadataViewerClicked = onMetadataViewerClicked,
            onEditInfoClicked = onEditInfoClicked,
            onRecommendClicked = onRecommendClicked,
            onMergedSettingsClicked = onMergedSettingsClicked,
            onMergeClicked = onMergeClicked,
            onMergeWithAnotherClicked = onMergeWithAnotherClicked,
            onOpenPagePreview = onOpenPagePreview,
            onMorePreviewsClicked = onMorePreviewsClicked,
            previewsRowCount = previewsRowCount,
            // SY <--
            onMultiBookmarkClicked = onMultiBookmarkClicked,
            onMultiMarkAsReadClicked = onMultiMarkAsReadClicked,
            onMarkPreviousAsReadClicked = onMarkPreviousAsReadClicked,
            onSetChapterLinePreferenceClicked = onSetChapterLinePreferenceClicked,
            onResetChapterLinePreferenceClicked = onResetChapterLinePreferenceClicked,
            onMultiDeleteClicked = onMultiDeleteClicked,
            onMultiHideClicked = onMultiHideClicked,
            onChapterSwipe = onChapterSwipe,
            onChapterSelected = onChapterSelected,
            onAllChapterSelected = onAllChapterSelected,
            onInvertSelection = onInvertSelection,
            onSelectChaptersByRead = onSelectChaptersByRead,
            // KMK -->
            getMangaState = getMangaState,
            onClickSourceSettingsClicked = onClickSourceSettingsClicked,
            onClearManga = onClearManga,
            onOpenMangaFolder = onOpenMangaFolder,
            onRelatedMangasScreenClick = onRelatedMangasScreenClick,
            onRelatedStoriesClick = onRelatedStoriesClick,
            onBookmarkedPagesClick = onBookmarkedPagesClick,
            onReadAgainClick = onReadAgainClick,
            onRelatedMangaClick = onRelatedMangaClick,
            onRelatedMangaLongClick = onRelatedMangaLongClick,
            librarySearch = librarySearch,
            onSourceClick = onSourceClick,
            onCoverLoaded = onCoverLoaded,
            coverRatio = coverRatio,
            onPaletteScreenClick = onPaletteScreenClick,
            hazeState = hazeState,
            onTasteClicked = onTasteClicked,
            onGroupOtherVersionsClicked = onGroupOtherVersionsClicked,
            lastReadChapterTarget = lastReadChapterTarget,
            currentIndexOfChapter = currentIndexOfChapter,
            // KMK <--
            isTasteActionInProgress = isTasteActionInProgress,
            // KMK --> v0.7.8
            onFindBestVersionClicked = onFindBestVersionClicked,
            // KMK <--
            // KMK <--
        )
    } else {
        MangaScreenLargeImpl(
            state = state,
            snackbarHostState = snackbarHostState,
            chapterSwipeStartAction = chapterSwipeStartAction,
            chapterSwipeEndAction = chapterSwipeEndAction,
            nextUpdate = nextUpdate,
            navigateUp = navigateUp,
            onChapterClicked = onChapterClicked,
            onDownloadChapter = onDownloadChapter,
            onAddToLibraryClicked = onAddToLibraryClicked,
            onWebViewClicked = onWebViewClicked,
            onCopyLinkClicked = onCopyLinkClicked,
            onTrackingClicked = onTrackingClicked,
            onTagSearch = onTagSearch,
            onCopyTagToClipboard = onCopyTagToClipboard,
            onFilterButtonClicked = onFilterButtonClicked,
            onRefresh = onRefresh,
            onContinueReading = onContinueReading,
            onSearch = onSearch,
            onCoverClicked = onCoverClicked,
            onShareClicked = onShareClicked,
            onDownloadActionClicked = onDownloadActionClicked,
            onEditCategoryClicked = onEditCategoryClicked,
            onEditIntervalClicked = onEditFetchIntervalClicked,
            onMigrateClicked = onMigrateClicked,
            onEditNotesClicked = onEditNotesClicked,
            // SY -->
            onMetadataViewerClicked = onMetadataViewerClicked,
            onEditInfoClicked = onEditInfoClicked,
            onRecommendClicked = onRecommendClicked,
            onMergedSettingsClicked = onMergedSettingsClicked,
            onMergeClicked = onMergeClicked,
            onMergeWithAnotherClicked = onMergeWithAnotherClicked,
            onOpenPagePreview = onOpenPagePreview,
            onMorePreviewsClicked = onMorePreviewsClicked,
            previewsRowCount = previewsRowCount,
            // SY <--
            onMultiBookmarkClicked = onMultiBookmarkClicked,
            onMultiMarkAsReadClicked = onMultiMarkAsReadClicked,
            onMarkPreviousAsReadClicked = onMarkPreviousAsReadClicked,
            onSetChapterLinePreferenceClicked = onSetChapterLinePreferenceClicked,
            onResetChapterLinePreferenceClicked = onResetChapterLinePreferenceClicked,
            onMultiDeleteClicked = onMultiDeleteClicked,
            onMultiHideClicked = onMultiHideClicked,
            onChapterSwipe = onChapterSwipe,
            onChapterSelected = onChapterSelected,
            onAllChapterSelected = onAllChapterSelected,
            onInvertSelection = onInvertSelection,
            onSelectChaptersByRead = onSelectChaptersByRead,
            // KMK -->
            getMangaState = getMangaState,
            onClickSourceSettingsClicked = onClickSourceSettingsClicked,
            onClearManga = onClearManga,
            onOpenMangaFolder = onOpenMangaFolder,
            onRelatedMangasScreenClick = onRelatedMangasScreenClick,
            onRelatedStoriesClick = onRelatedStoriesClick,
            onBookmarkedPagesClick = onBookmarkedPagesClick,
            onReadAgainClick = onReadAgainClick,
            onRelatedMangaClick = onRelatedMangaClick,
            onRelatedMangaLongClick = onRelatedMangaLongClick,
            librarySearch = librarySearch,
            onSourceClick = onSourceClick,
            onCoverLoaded = onCoverLoaded,
            coverRatio = coverRatio,
            onPaletteScreenClick = onPaletteScreenClick,
            hazeState = hazeState,
            onTasteClicked = onTasteClicked,
            onGroupOtherVersionsClicked = onGroupOtherVersionsClicked,
            lastReadChapterTarget = lastReadChapterTarget,
            currentIndexOfChapter = currentIndexOfChapter,
            // KMK <--
            isTasteActionInProgress = isTasteActionInProgress,
            // KMK --> v0.7.8
            onFindBestVersionClicked = onFindBestVersionClicked,
            // KMK <--
            // KMK <--
        )
    }
}

@Composable
private fun MangaScreenSmallImpl(
    state: MangaScreenModel.State.Success,
    snackbarHostState: SnackbarHostState,
    nextUpdate: Instant?,
    chapterSwipeStartAction: LibraryPreferences.ChapterSwipeAction,
    chapterSwipeEndAction: LibraryPreferences.ChapterSwipeAction,
    navigateUp: () -> Unit,
    onChapterClicked: (Chapter) -> Unit,
    onDownloadChapter: ((List<ChapterList.Item>, ChapterDownloadAction) -> Unit)?,
    onAddToLibraryClicked: () -> Unit,
    onWebViewClicked: (() -> Unit)?,
    onCopyLinkClicked: (() -> Unit)?,
    onTrackingClicked: () -> Unit,

    // For tags menu
    onTagSearch: (String) -> Unit,
    onCopyTagToClipboard: (tag: String) -> Unit,

    onFilterClicked: () -> Unit,
    onRefresh: () -> Unit,
    onContinueReading: () -> Unit,
    onSearch: (query: String, global: Boolean) -> Unit,

    // For cover dialog
    onCoverClicked: () -> Unit,

    // For top action menu
    onShareClicked: (() -> Unit)?,
    onDownloadActionClicked: ((DownloadAction) -> Unit)?,
    onEditCategoryClicked: (() -> Unit)?,
    onEditIntervalClicked: (() -> Unit)?,
    onMigrateClicked: (() -> Unit)?,
    onEditNotesClicked: () -> Unit,
    // SY -->
    onMetadataViewerClicked: () -> Unit,
    onEditInfoClicked: () -> Unit,
    onRecommendClicked: () -> Unit,
    onMergedSettingsClicked: () -> Unit,
    onMergeClicked: () -> Unit,
    onMergeWithAnotherClicked: () -> Unit,
    onOpenPagePreview: (Int) -> Unit,
    onMorePreviewsClicked: () -> Unit,
    previewsRowCount: Int,
    // SY <--

    // For bottom action menu
    onMultiBookmarkClicked: (List<Chapter>, bookmarked: Boolean) -> Unit,
    onMultiMarkAsReadClicked: (List<Chapter>, markAsRead: Boolean) -> Unit,
    onMarkPreviousAsReadClicked: (Chapter) -> Unit,
    onSetChapterLinePreferenceClicked: (Chapter) -> Unit,
    onResetChapterLinePreferenceClicked: () -> Unit,
    onMultiDeleteClicked: (List<Chapter>) -> Unit,
    onMultiHideClicked: (List<Chapter>) -> Unit,

    // For chapter swipe
    onChapterSwipe: (ChapterList.Item, LibraryPreferences.ChapterSwipeAction) -> Unit,

    // Chapter selection
    onChapterSelected: (ChapterList.Item, Boolean, Boolean) -> Unit,
    onAllChapterSelected: (Boolean) -> Unit,
    onInvertSelection: () -> Unit,
    onSelectChaptersByRead: (Boolean) -> Unit,

    // KMK -->
    getMangaState: @Composable ((Manga) -> State<Manga>),
    onClickSourceSettingsClicked: (() -> Unit)?,
    onClearManga: () -> Unit,
    onOpenMangaFolder: (() -> Unit)?,
    onRelatedMangasScreenClick: () -> Unit,
    onRelatedStoriesClick: () -> Unit,
    onBookmarkedPagesClick: (() -> Unit)?,
    onReadAgainClick: (() -> Unit)?,
    onRelatedMangaClick: (Manga) -> Unit,
    onRelatedMangaLongClick: (Manga) -> Unit,
    librarySearch: (query: String) -> Unit,
    onSourceClick: () -> Unit,
    onCoverLoaded: (MangaCover) -> Unit,
    coverRatio: MutableFloatState,
    onPaletteScreenClick: () -> Unit,
    hazeState: HazeState,
    onTasteClicked: ((tachiyomi.domain.taste.model.MangaRating?) -> Unit)? = null,
    onGroupOtherVersionsClicked: (() -> Unit)? = null,
    lastReadChapterTarget: LastReadChapterTargetPolicy.Target? = null,
    currentIndexOfChapter: (Long) -> Int? = { null },
    // KMK <--
    isTasteActionInProgress: Boolean = false,
    // KMK --> v0.7.8
    onFindBestVersionClicked: (() -> Unit)? = null,
    // KMK <--
    // KMK <--
) {
    val chapterListState = rememberLazyListState()

    val chapterPresentation = state.chapterPresentation
    val chapters = chapterPresentation.processedChapters
    val listItem = chapterPresentation.chapterListItems
    val isAnySelected = state.isAnySelected
    // KMK: share the selection across toolbar, actions and rows instead of rescanning per row.
    val selectedChapters = remember(chapters, isAnySelected) {
        if (isAnySelected) chapters.filter { it.selected } else emptyList()
    }
    val latestChapterCount = rememberUpdatedState(listItem.size)
    val latestChapterIndexLookup = rememberUpdatedState(currentIndexOfChapter)
    val jumpController = rememberLastReadChapterJumpController()
    val jumpUnavailableMessage = stringResource(KMR.strings.jump_to_last_read_unavailable)
    val onClickJumpToLastRead = lastReadChapterTarget?.let { target ->
        {
            jumpController.jump(
                chapterId = target.chapterId,
                state = chapterListState,
                currentIndexOfChapter = { chapterId -> latestChapterIndexLookup.value(chapterId) },
                chapterCount = { latestChapterCount.value },
                onUnavailable = { snackbarHostState.showSnackbar(jumpUnavailableMessage) },
            )
            Unit
        }
    }
    // KMK <--
    // SY -->
    val metadataDescription = metadataDescription(state.source)
    val evaluationModeEnabled = rememberEvaluationModeEnabled()
    val (displaySourceName, displayDescription) = rememberMangaSourceText(
        state.source,
        state.mergedData?.sources,
        state.manga.description,
        evaluationModeEnabled,
    )
    var maxWidth by remember {
        mutableStateOf(Dp.Hairline)
    }
    // SY <--
    // KMK -->
    val uiPreferences = Injekt.get<UiPreferences>()
    val relatedMangasEnabled by Injekt.get<SourcePreferences>().relatedMangas.collectAsState()
    val expandRelatedMangas by uiPreferences.expandRelatedMangas.collectAsState()
    val showRelatedMangasInOverflow by uiPreferences.relatedMangasInOverflow.collectAsState()

    var layoutSize by remember { mutableStateOf(IntSize.Zero) }
    var fabSize by remember { mutableStateOf(IntSize.Zero) }
    var positionOnScreen by remember { mutableStateOf(Offset.Zero) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    val fabPosition by uiPreferences.readButtonPosition.collectAsState()
    val readButtonPosition = uiPreferences.readButtonPosition
    // KMK <--

    BackHandler(enabled = isAnySelected) {
        onAllChapterSelected(false)
    }

    Scaffold(
        topBar = {
            val isFirstItemVisible by remember {
                derivedStateOf { chapterListState.firstVisibleItemIndex == 0 }
            }
            val isFirstItemScrolled by remember {
                derivedStateOf { chapterListState.firstVisibleItemScrollOffset > 0 }
            }
            val titleAlpha by animateFloatAsState(
                if (!isFirstItemVisible) 1f else 0f,
                label = "Top Bar Title",
            )
            val backgroundAlpha by animateFloatAsState(
                if (!isFirstItemVisible || isFirstItemScrolled) 1f else 0f,
                label = "Top Bar Background",
            )
            MangaToolbar(
                title = state.manga.title,
                hasFilters = state.filterActive,
                navigateUp = navigateUp,
                onClickFilter = onFilterClicked,
                onClickShare = onShareClicked,
                onClickDownload = onDownloadActionClicked,
                // KMK v0.9.0
                showDownloadFromOneScanlator = state.hasSeveralScanlatorBranches,
                onClickJumpToLastRead = onClickJumpToLastRead,
                // KMK <--
                onClickEditCategory = onEditCategoryClicked,
                onClickRefresh = onRefresh,
                onClickMigrate = onMigrateClicked,
                onClickEditNotes = onEditNotesClicked,
                // SY -->
                onClickEditInfo = onEditInfoClicked.takeIf { state.manga.favorite },
                // KMK -->
                onClickSourceSettings = onClickSourceSettingsClicked,
                onClearManga = onClearManga,
                onOpenMangaFolder = onOpenMangaFolder,
                onClickBookmarkedPages = onBookmarkedPagesClick,
                onClickReadAgain = onReadAgainClick,
                onClickRelatedMangas = onRelatedMangasScreenClick.takeIf {
                    showSourceSuggestionsInOverflow(
                        enabled = relatedMangasEnabled,
                        autoExpand = expandRelatedMangas,
                        inOverflow = showRelatedMangasInOverflow,
                        hasSource = state.source !is StubSource && state.manga.source != MERGED_SOURCE_ID,
                    )
                },
                // KMK <--
                onClickRecommend = onRecommendClicked.takeIf { state.showRecommendationsInOverflow },
                onClickMergedSettings = onMergedSettingsClicked.takeIf { state.manga.source == MERGED_SOURCE_ID },
                onClickMerge = onMergeClicked.takeIf { state.showMergeInOverflow },
                // SY <--
                actionModeCounter = selectedChapters.size,
                onCancelActionMode = { onAllChapterSelected(false) },
                onSelectAll = { onAllChapterSelected(true) },
                onInvertSelection = { onInvertSelection() },
                onSelectChaptersByRead = onSelectChaptersByRead,
                titleAlphaProvider = { titleAlpha },
                backgroundAlphaProvider = { backgroundAlpha },
                // KMK -->
                onPaletteScreenClick = onPaletteScreenClick,
                // KMK <--
            )
        },
        bottomBar = {
            SharedMangaBottomActionMenu(
                selected = selectedChapters,
                onMultiBookmarkClicked = onMultiBookmarkClicked,
                onMultiMarkAsReadClicked = onMultiMarkAsReadClicked,
                onMarkPreviousAsReadClicked = onMarkPreviousAsReadClicked,
                onSetChapterLinePreferenceClicked = onSetChapterLinePreferenceClicked.takeIf {
                    state.manga.source != MERGED_SOURCE_ID && selectedChapters.size == 1
                },
                onResetChapterLinePreferenceClicked = onResetChapterLinePreferenceClicked.takeIf {
                    state.manga.source != MERGED_SOURCE_ID && state.chapterLinePreference != null
                },
                onDownloadChapter = onDownloadChapter,
                onMultiDeleteClicked = onMultiDeleteClicked,
                onMultiHideClicked = onMultiHideClicked,
                fillFraction = 1f,
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            val isFABVisible = remember(chapters, isAnySelected) {
                chapters.fastAny { !it.chapter.read } && !isAnySelected
            }
            SmallExtendedFloatingActionButton(
                text = {
                    val isReading = remember(state.chapters) {
                        state.chapters.fastAny { it.chapter.read }
                    }
                    Text(
                        text = stringResource(if (isReading) MR.strings.action_resume else MR.strings.action_start),
                    )
                },
                icon = { Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = null) },
                onClick = onContinueReading,
                expanded = chapterListState.shouldExpandFAB(),
                modifier = Modifier.animateFloatingActionButton(
                    visible = isFABVisible,
                    alignment = Alignment.BottomEnd,
                )
                    // KMK -->
                    .offset { IntOffset(offsetX.roundToInt(), 0) }
                    .onGloballyPositioned { coordinates ->
                        fabSize = coordinates.size
                        positionOnScreen = coordinates.positionOnScreen()
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (positionOnScreen.x + fabSize.width / 2 >= layoutSize.width / 2) {
                                    readButtonPosition.set(FabPosition.End.toString())
                                } else {
                                    readButtonPosition.set(FabPosition.Start.toString())
                                }
                                offsetX = 0f
                            },
                        ) { change, dragAmount ->
                            change.consume()
                            val newOffsetX = offsetX + dragAmount
                            if (!newOffsetX.isNaN()) {
                                offsetX = newOffsetX
                            }
                        }
                    },
                containerColor = MaterialTheme.colorScheme.primary,
                // KMK <--
            )
        },
        // KMK -->
        floatingActionButtonPosition = if (fabPosition == FabPosition.End.toString()) {
            FabPosition.End
        } else {
            FabPosition.Start
        },
        modifier = Modifier
            .onGloballyPositioned { coordinates ->
                layoutSize = coordinates.size
            }
            .hazeSource(state = hazeState),
        // KMK <--
    ) { contentPadding ->
        val topPadding = contentPadding.calculateTopPadding()

        PullRefresh(
            refreshing = state.isRefreshingData,
            onRefresh = onRefresh,
            enabled = !isAnySelected,
            indicatorPadding = PaddingValues(top = topPadding),
        ) {
            val layoutDirection = LocalLayoutDirection.current
            VerticalFastScroller(
                listState = chapterListState,
                topContentPadding = topPadding,
                endContentPadding = contentPadding.calculateEndPadding(layoutDirection),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxHeight(),
                    state = chapterListState,
                    contentPadding = PaddingValues(
                        start = contentPadding.calculateStartPadding(layoutDirection),
                        end = contentPadding.calculateEndPadding(layoutDirection),
                        bottom = contentPadding.calculateBottomPadding(),
                    ),
                ) {
                    item(
                        key = MangaScreenItem.INFO_BOX,
                        contentType = MangaScreenItem.INFO_BOX,
                    ) {
                        MangaInfoBox(
                            isTabletUi = false,
                            appBarPadding = topPadding,
                            manga = state.manga,
                            sourceName = displaySourceName,
                            isStubSource = state.source is StubSource,
                            // KMK -->
                            isSourceIncognito = remember(state.source) { state.source.isIncognitoModeEnabled() },
                            // KMK <--
                            onCoverClick = onCoverClicked,
                            doSearch = onSearch,
                            // KMK -->
                            librarySearch = librarySearch,
                            onSourceClick = onSourceClick,
                            onCoverLoaded = onCoverLoaded,
                            coverRatio = coverRatio,
                            // KMK <--
                        )
                    }

                    item(
                        key = MangaScreenItem.ACTION_ROW,
                        contentType = MangaScreenItem.ACTION_ROW,
                    ) {
                        MangaActionRow(
                            favorite = state.manga.favorite,
                            trackingCount = state.trackingCount,
                            nextUpdate = nextUpdate,
                            isUserIntervalMode = state.manga.fetchInterval < 0,
                            onAddToLibraryClicked = onAddToLibraryClicked,
                            onWebViewClicked = onWebViewClicked,
                            onCopyLinkClicked = onCopyLinkClicked,
                            onTrackingClicked = onTrackingClicked,
                            onEditIntervalClicked = onEditIntervalClicked,
                            onEditCategory = onEditCategoryClicked,
                            // SY -->
                            onMergeClicked = onMergeClicked.takeUnless { state.showMergeInOverflow },
                            // SY <--
                            // KMK -->
                            status = state.manga.status,
                            interval = state.manga.fetchInterval,
                            mangaTaste = state.mangaTaste,
                            onTasteClicked = onTasteClicked,
                            onGroupOtherVersionsClicked = onGroupOtherVersionsClicked,
                            isTasteActionInProgress = isTasteActionInProgress,
                            // KMK --> v0.7.8
                            onFindBestVersionClicked = onFindBestVersionClicked,
                            // KMK <--
                            // KMK <--
                        )
                    }

                    // SY -->
                    if (metadataDescription != null) {
                        item(
                            key = MangaScreenItem.METADATA_INFO,
                            contentType = MangaScreenItem.METADATA_INFO,
                        ) {
                            metadataDescription(
                                state,
                                onMetadataViewerClicked,
                            ) {
                                onSearch(it, false)
                            }
                        }
                    }
                    // SY <--

                    item(
                        key = MangaScreenItem.DESCRIPTION_WITH_TAG,
                        contentType = MangaScreenItem.DESCRIPTION_WITH_TAG,
                    ) {
                        ExpandableMangaDescription(
                            defaultExpandState = state.isFromSource && !state.manga.favorite,
                            description = displayDescription,
                            tagsProvider = { state.manga.genre },
                            notes = state.manga.notes,
                            onTagSearch = onTagSearch,
                            onCopyTagToClipboard = onCopyTagToClipboard,
                            onEditNotes = onEditNotesClicked,
                            // SY -->
                            doSearch = onSearch,
                            searchMetadataChips = remember(state.meta, state.source.id, state.manga.genre) {
                                SearchMetadataChips(state.meta, state.source.id, state.manga.genre)
                            },
                            // SY <--
                        )
                    }

                    // KMK -->
                    if (state.relatedStories.isNotEmpty()) {
                        item(
                            key = MangaScreenItem.RELATED_STORIES,
                            contentType = MangaScreenItem.RELATED_STORIES,
                        ) {
                            OutlinedButtonWithArrow(
                                text = stringResource(KMR.strings.related_stories_title),
                                onClick = onRelatedStoriesClick,
                            )
                        }
                    }
                    if (state.source !is StubSource &&
                        relatedMangasEnabled &&
                        state.manga.source != MERGED_SOURCE_ID
                    ) {
                        if (expandRelatedMangas) {
                            if (state.relatedMangasSorted?.isNotEmpty() != false) {
                                item { HorizontalDivider() }
                                item(
                                    key = MangaScreenItem.RELATED_MANGAS,
                                    contentType = MangaScreenItem.RELATED_MANGAS,
                                ) {
                                    Column {
                                        RelatedMangaTitle(
                                            title = stringResource(KMR.strings.pref_source_related_mangas),
                                            subtitle = null,
                                            onClick = onRelatedMangasScreenClick,
                                            onLongClick = null,
                                            modifier = Modifier
                                                .padding(horizontal = MaterialTheme.padding.medium),
                                        )
                                        RelatedMangasRow(
                                            relatedMangas = state.relatedMangasSorted,
                                            getMangaState = getMangaState,
                                            onMangaClick = onRelatedMangaClick,
                                            onMangaLongClick = onRelatedMangaLongClick,
                                        )
                                    }
                                }
                                item { HorizontalDivider() }
                            }
                        } else if (!showRelatedMangasInOverflow) {
                            item(
                                key = MangaScreenItem.RELATED_MANGAS,
                                contentType = MangaScreenItem.RELATED_MANGAS,
                            ) {
                                OutlinedButtonWithArrow(
                                    text = stringResource(KMR.strings.pref_source_related_mangas), // KMK: respect the localized label.
                                    onClick = onRelatedMangasScreenClick,
                                )
                            }
                        }
                    }
                    // KMK <--

                    // SY -->
                    if (!state.showRecommendationsInOverflow || state.showMergeWithAnother) {
                        item(
                            key = MangaScreenItem.INFO_BUTTONS,
                            contentType = MangaScreenItem.INFO_BUTTONS,
                        ) {
                            MangaInfoButtons(
                                showRecommendsButton = !state.showRecommendationsInOverflow,
                                showMergeWithAnotherButton = state.showMergeWithAnother,
                                onRecommendClicked = onRecommendClicked,
                                onMergeWithAnotherClicked = onMergeWithAnotherClicked,
                            )
                        }
                    }

                    if (state.pagePreviewsState !is PagePreviewState.Unused && previewsRowCount > 0) {
                        PagePreviewItems(
                            pagePreviewState = state.pagePreviewsState,
                            onOpenPage = onOpenPagePreview,
                            onMorePreviewsClicked = onMorePreviewsClicked,
                            maxWidth = maxWidth,
                            setMaxWidth = { maxWidth = it },
                            rowCount = previewsRowCount,
                        )
                    }
                    // SY <--

                    item(
                        key = MangaScreenItem.CHAPTER_HEADER,
                        contentType = MangaScreenItem.CHAPTER_HEADER,
                    ) {
                        val missingChapterCount = remember(chapters, state.hiddenChapters) {
                            chapters.map { it.chapter.chapterNumber }
                                .missingChaptersCount(state.hiddenChapters.map { it.chapterNumber })
                        }
                        ChapterHeader(
                            enabled = !isAnySelected,
                            chapterCount = chapters.size,
                            missingChapterCount = missingChapterCount,
                            onClick = onFilterClicked,
                        )
                    }

                    sharedChapterItems(
                        manga = state.manga,
                        mergedData = state.mergedData,
                        chapters = listItem,
                        evaluationModeEnabled = evaluationModeEnabled,
                        isAnyChapterSelected = selectedChapters.isNotEmpty(),
                        chapterSwipeStartAction = chapterSwipeStartAction,
                        chapterSwipeEndAction = chapterSwipeEndAction,
                        // SY -->
                        alwaysShowReadingProgress = state.alwaysShowReadingProgress,
                        // SY <--
                        onChapterClicked = onChapterClicked,
                        onDownloadChapter = onDownloadChapter,
                        onChapterSelected = onChapterSelected,
                        onChapterSwipe = onChapterSwipe,
                    )
                }
            }
        }
    }
}

@Composable
private fun MangaScreenLargeImpl(
    state: MangaScreenModel.State.Success,
    snackbarHostState: SnackbarHostState,
    nextUpdate: Instant?,
    chapterSwipeStartAction: LibraryPreferences.ChapterSwipeAction,
    chapterSwipeEndAction: LibraryPreferences.ChapterSwipeAction,
    navigateUp: () -> Unit,
    onChapterClicked: (Chapter) -> Unit,
    onDownloadChapter: ((List<ChapterList.Item>, ChapterDownloadAction) -> Unit)?,
    onAddToLibraryClicked: () -> Unit,
    onWebViewClicked: (() -> Unit)?,
    onCopyLinkClicked: (() -> Unit)?,
    onTrackingClicked: () -> Unit,

    // For tags menu
    onTagSearch: (String) -> Unit,
    onCopyTagToClipboard: (tag: String) -> Unit,

    onFilterButtonClicked: () -> Unit,
    onRefresh: () -> Unit,
    onContinueReading: () -> Unit,
    onSearch: (query: String, global: Boolean) -> Unit,

    // For cover dialog
    onCoverClicked: () -> Unit,

    // For top action menu
    onShareClicked: (() -> Unit)?,
    onDownloadActionClicked: ((DownloadAction) -> Unit)?,
    onEditCategoryClicked: (() -> Unit)?,
    onEditIntervalClicked: (() -> Unit)?,
    onMigrateClicked: (() -> Unit)?,
    onEditNotesClicked: () -> Unit,
    // SY -->
    onMetadataViewerClicked: () -> Unit,
    onEditInfoClicked: () -> Unit,
    onRecommendClicked: () -> Unit,
    onMergedSettingsClicked: () -> Unit,
    onMergeClicked: () -> Unit,
    onMergeWithAnotherClicked: () -> Unit,
    onOpenPagePreview: (Int) -> Unit,
    onMorePreviewsClicked: () -> Unit,
    previewsRowCount: Int,
    // SY <--

    // For bottom action menu
    onMultiBookmarkClicked: (List<Chapter>, bookmarked: Boolean) -> Unit,
    onMultiMarkAsReadClicked: (List<Chapter>, markAsRead: Boolean) -> Unit,
    onMarkPreviousAsReadClicked: (Chapter) -> Unit,
    onSetChapterLinePreferenceClicked: (Chapter) -> Unit,
    onResetChapterLinePreferenceClicked: () -> Unit,
    onMultiDeleteClicked: (List<Chapter>) -> Unit,
    onMultiHideClicked: (List<Chapter>) -> Unit,

    // For swipe actions
    onChapterSwipe: (ChapterList.Item, LibraryPreferences.ChapterSwipeAction) -> Unit,

    // Chapter selection
    onChapterSelected: (ChapterList.Item, Boolean, Boolean) -> Unit,
    onAllChapterSelected: (Boolean) -> Unit,
    onInvertSelection: () -> Unit,
    onSelectChaptersByRead: (Boolean) -> Unit,

    // KMK -->
    getMangaState: @Composable ((Manga) -> State<Manga>),
    onClickSourceSettingsClicked: (() -> Unit)?,
    onClearManga: () -> Unit,
    onOpenMangaFolder: (() -> Unit)?,
    onRelatedMangasScreenClick: () -> Unit,
    onRelatedStoriesClick: () -> Unit,
    onBookmarkedPagesClick: (() -> Unit)?,
    onReadAgainClick: (() -> Unit)?,
    onRelatedMangaClick: (Manga) -> Unit,
    onRelatedMangaLongClick: (Manga) -> Unit,
    librarySearch: (query: String) -> Unit,
    onSourceClick: () -> Unit,
    onCoverLoaded: (MangaCover) -> Unit,
    coverRatio: MutableFloatState,
    onPaletteScreenClick: () -> Unit,
    hazeState: HazeState,
    onTasteClicked: ((tachiyomi.domain.taste.model.MangaRating?) -> Unit)? = null,
    onGroupOtherVersionsClicked: (() -> Unit)? = null,
    lastReadChapterTarget: LastReadChapterTargetPolicy.Target? = null,
    currentIndexOfChapter: (Long) -> Int? = { null },
    // KMK <--
    isTasteActionInProgress: Boolean = false,
    // KMK --> v0.7.8
    onFindBestVersionClicked: (() -> Unit)? = null,
    // KMK <--
    // KMK <--
) {
    val layoutDirection = LocalLayoutDirection.current
    val density = LocalDensity.current

    val chapterPresentation = state.chapterPresentation
    val chapters = chapterPresentation.processedChapters
    val listItem = chapterPresentation.chapterListItems
    val isAnySelected = state.isAnySelected
    // KMK: share the selection across toolbar, actions and rows instead of rescanning per row.
    val selectedChapters = remember(chapters, isAnySelected) {
        if (isAnySelected) chapters.filter { it.selected } else emptyList()
    }
    val latestChapterCount = rememberUpdatedState(listItem.size)
    val latestChapterIndexLookup = rememberUpdatedState(currentIndexOfChapter)

    // SY -->
    val metadataDescription = metadataDescription(state.source)
    val evaluationModeEnabled = rememberEvaluationModeEnabled()
    val (displaySourceName, displayDescription) = rememberMangaSourceText(
        state.source,
        state.mergedData?.sources,
        state.manga.description,
        evaluationModeEnabled,
    )
    // SY <--
    // KMK -->
    val uiPreferences = Injekt.get<UiPreferences>()
    val relatedMangasEnabled by Injekt.get<SourcePreferences>().relatedMangas.collectAsState()
    val expandRelatedMangas by uiPreferences.expandRelatedMangas.collectAsState()
    val showRelatedMangasInOverflow by uiPreferences.relatedMangasInOverflow.collectAsState()

    var layoutSize by remember { mutableStateOf(IntSize.Zero) }
    var fabSize by remember { mutableStateOf(IntSize.Zero) }
    var positionOnScreen by remember { mutableStateOf(Offset.Zero) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    val fabPosition by uiPreferences.readButtonPosition.collectAsState()
    val readButtonPosition = uiPreferences.readButtonPosition
    // KMK <--

    val insetPadding = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal).asPaddingValues()
    var topBarHeight by remember { mutableIntStateOf(0) }

    val chapterListState = rememberLazyListState()

    val jumpController = rememberLastReadChapterJumpController()
    val jumpUnavailableMessage = stringResource(KMR.strings.jump_to_last_read_unavailable)
    val onClickJumpToLastRead = lastReadChapterTarget?.let { target ->
        {
            jumpController.jump(
                chapterId = target.chapterId,
                state = chapterListState,
                currentIndexOfChapter = { chapterId -> latestChapterIndexLookup.value(chapterId) },
                chapterCount = { latestChapterCount.value },
                onUnavailable = { snackbarHostState.showSnackbar(jumpUnavailableMessage) },
            )
            Unit
        }
    }
    // KMK <--

    BackHandler(enabled = isAnySelected) {
        onAllChapterSelected(false)
    }

    Scaffold(
        topBar = {
            MangaToolbar(
                modifier = Modifier.onSizeChanged { topBarHeight = it.height },
                title = state.manga.title,
                hasFilters = state.filterActive,
                navigateUp = navigateUp,
                onClickFilter = onFilterButtonClicked,
                onClickShare = onShareClicked,
                onClickDownload = onDownloadActionClicked,
                // KMK v0.9.0
                showDownloadFromOneScanlator = state.hasSeveralScanlatorBranches,
                onClickJumpToLastRead = onClickJumpToLastRead,
                // KMK <--
                onClickEditCategory = onEditCategoryClicked,
                onClickRefresh = onRefresh,
                onClickMigrate = onMigrateClicked,
                onClickEditNotes = onEditNotesClicked,
                onCancelActionMode = { onAllChapterSelected(false) },
                // SY -->
                onClickEditInfo = onEditInfoClicked.takeIf { state.manga.favorite },
                // KMK -->
                onClickSourceSettings = onClickSourceSettingsClicked,
                onClearManga = onClearManga,
                onOpenMangaFolder = onOpenMangaFolder,
                onClickBookmarkedPages = onBookmarkedPagesClick,
                onClickReadAgain = onReadAgainClick,
                onClickRelatedMangas = onRelatedMangasScreenClick.takeIf {
                    showSourceSuggestionsInOverflow(
                        enabled = relatedMangasEnabled,
                        autoExpand = expandRelatedMangas,
                        inOverflow = showRelatedMangasInOverflow,
                        hasSource = state.source !is StubSource && state.manga.source != MERGED_SOURCE_ID,
                    )
                },
                // KMK <--
                onClickRecommend = onRecommendClicked.takeIf { state.showRecommendationsInOverflow },
                onClickMergedSettings = onMergedSettingsClicked.takeIf { state.manga.source == MERGED_SOURCE_ID },
                onClickMerge = onMergeClicked.takeIf { state.showMergeInOverflow },
                // SY <--
                actionModeCounter = selectedChapters.size,
                onSelectAll = { onAllChapterSelected(true) },
                onInvertSelection = { onInvertSelection() },
                onSelectChaptersByRead = onSelectChaptersByRead,
                titleAlphaProvider = { 1f },
                backgroundAlphaProvider = { 1f },
                // KMK -->
                onPaletteScreenClick = onPaletteScreenClick,
                // KMK <--
            )
        },
        bottomBar = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.BottomEnd,
            ) {
                SharedMangaBottomActionMenu(
                    selected = selectedChapters,
                    onMultiBookmarkClicked = onMultiBookmarkClicked,
                    onMultiMarkAsReadClicked = onMultiMarkAsReadClicked,
                    onMarkPreviousAsReadClicked = onMarkPreviousAsReadClicked,
                    onSetChapterLinePreferenceClicked = onSetChapterLinePreferenceClicked.takeIf {
                        state.manga.source != MERGED_SOURCE_ID && selectedChapters.size == 1
                    },
                    onResetChapterLinePreferenceClicked = onResetChapterLinePreferenceClicked.takeIf {
                        state.manga.source != MERGED_SOURCE_ID && state.chapterLinePreference != null
                    },
                    onDownloadChapter = onDownloadChapter,
                    onMultiDeleteClicked = onMultiDeleteClicked,
                    onMultiHideClicked = onMultiHideClicked,
                    fillFraction = 0.5f,
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            val isFABVisible = remember(chapters, isAnySelected) {
                chapters.fastAny { !it.chapter.read } && !isAnySelected
            }
            SmallExtendedFloatingActionButton(
                text = {
                    val isReading = remember(state.chapters) {
                        state.chapters.fastAny { it.chapter.read }
                    }
                    Text(
                        text = stringResource(
                            if (isReading) MR.strings.action_resume else MR.strings.action_start,
                        ),
                    )
                },
                icon = { Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = null) },
                onClick = onContinueReading,
                expanded = chapterListState.shouldExpandFAB(),
                modifier = Modifier.animateFloatingActionButton(
                    visible = isFABVisible,
                    alignment = Alignment.BottomEnd,
                )
                    // KMK -->
                    .offset { IntOffset(offsetX.roundToInt(), 0) }
                    .onGloballyPositioned { coordinates ->
                        fabSize = coordinates.size
                        positionOnScreen = coordinates.positionOnScreen()
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (positionOnScreen.x + fabSize.width / 2 >= layoutSize.width / 2) {
                                    readButtonPosition.set(FabPosition.End.toString())
                                } else {
                                    readButtonPosition.set(FabPosition.Start.toString())
                                }
                                offsetX = 0f
                            },
                        ) { change, dragAmount ->
                            change.consume()
                            val newOffsetX = offsetX + dragAmount
                            if (!newOffsetX.isNaN()) {
                                offsetX = newOffsetX
                            }
                        }
                    },
                containerColor = MaterialTheme.colorScheme.primary,
                // KMK <--
            )
        },
        // KMK -->
        floatingActionButtonPosition = if (fabPosition == FabPosition.End.toString()) {
            FabPosition.End
        } else {
            FabPosition.Start
        },
        modifier = Modifier
            .onGloballyPositioned { coordinates ->
                layoutSize = coordinates.size
            }
            .hazeSource(state = hazeState),
        // KMK <--
    ) { contentPadding ->
        PullRefresh(
            refreshing = state.isRefreshingData,
            onRefresh = onRefresh,
            enabled = !isAnySelected,
            indicatorPadding = PaddingValues(
                start = insetPadding.calculateStartPadding(layoutDirection),
                top = with(density) { topBarHeight.toDp() },
                end = insetPadding.calculateEndPadding(layoutDirection),
            ),
        ) {
            TwoPanelBox(
                modifier = Modifier.padding(
                    start = contentPadding.calculateStartPadding(layoutDirection),
                    end = contentPadding.calculateEndPadding(layoutDirection),
                ),
                startContent = {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = contentPadding.calculateBottomPadding()),
                    ) {
                        MangaInfoBox(
                            isTabletUi = true,
                            appBarPadding = contentPadding.calculateTopPadding(),
                            manga = state.manga,
                            sourceName = displaySourceName,
                            isStubSource = state.source is StubSource,
                            // KMK -->
                            isSourceIncognito = remember(state.source) { state.source.isIncognitoModeEnabled() },
                            // KMK <--
                            onCoverClick = onCoverClicked,
                            doSearch = onSearch,
                            // KMK -->
                            librarySearch = librarySearch,
                            onSourceClick = onSourceClick,
                            onCoverLoaded = onCoverLoaded,
                            coverRatio = coverRatio,
                            // KMK <--
                        )
                        MangaActionRow(
                            favorite = state.manga.favorite,
                            trackingCount = state.trackingCount,
                            nextUpdate = nextUpdate,
                            isUserIntervalMode = state.manga.fetchInterval < 0,
                            onAddToLibraryClicked = onAddToLibraryClicked,
                            onWebViewClicked = onWebViewClicked,
                            onCopyLinkClicked = onCopyLinkClicked,
                            onTrackingClicked = onTrackingClicked,
                            onEditIntervalClicked = onEditIntervalClicked,
                            onEditCategory = onEditCategoryClicked,
                            // SY -->
                            onMergeClicked = onMergeClicked.takeUnless { state.showMergeInOverflow },
                            // SY <--
                            // KMK -->
                            status = state.manga.status,
                            interval = state.manga.fetchInterval,
                            mangaTaste = state.mangaTaste,
                            onTasteClicked = onTasteClicked,
                            onGroupOtherVersionsClicked = onGroupOtherVersionsClicked,
                            isTasteActionInProgress = isTasteActionInProgress,
                            // KMK --> v0.7.8
                            onFindBestVersionClicked = onFindBestVersionClicked,
                            // KMK <--
                            // KMK <--
                        )
                        // SY -->
                        metadataDescription?.invoke(
                            state,
                            onMetadataViewerClicked,
                        ) {
                            onSearch(it, false)
                        }
                        // SY <--
                        ExpandableMangaDescription(
                            defaultExpandState = true,
                            description = displayDescription,
                            tagsProvider = { state.manga.genre },
                            notes = state.manga.notes,
                            onTagSearch = onTagSearch,
                            onCopyTagToClipboard = onCopyTagToClipboard,
                            onEditNotes = onEditNotesClicked,
                            // SY -->
                            doSearch = onSearch,
                            searchMetadataChips = remember(state.meta, state.source.id, state.manga.genre) {
                                SearchMetadataChips(state.meta, state.source.id, state.manga.genre)
                            },
                            // SY <--
                        )
                        // SY -->
                        if (!state.showRecommendationsInOverflow || state.showMergeWithAnother) {
                            MangaInfoButtons(
                                showRecommendsButton = !state.showRecommendationsInOverflow,
                                showMergeWithAnotherButton = state.showMergeWithAnother,
                                onRecommendClicked = onRecommendClicked,
                                onMergeWithAnotherClicked = onMergeWithAnotherClicked,
                            )
                        }
                        if (state.pagePreviewsState !is PagePreviewState.Unused && previewsRowCount > 0) {
                            PagePreviews(
                                pagePreviewState = state.pagePreviewsState,
                                onOpenPage = onOpenPagePreview,
                                onMorePreviewsClicked = onMorePreviewsClicked,
                                rowCount = previewsRowCount,
                            )
                        }
                        // SY <--
                    }
                },
                endContent = {
                    VerticalFastScroller(
                        listState = chapterListState,
                        topContentPadding = contentPadding.calculateTopPadding(),
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxHeight(),
                            state = chapterListState,
                            contentPadding = PaddingValues(
                                top = contentPadding.calculateTopPadding(),
                                bottom = contentPadding.calculateBottomPadding(),
                            ),
                        ) {
                            // KMK -->
                            if (state.relatedStories.isNotEmpty()) {
                                item(
                                    key = MangaScreenItem.RELATED_STORIES,
                                    contentType = MangaScreenItem.RELATED_STORIES,
                                ) {
                                    OutlinedButtonWithArrow(
                                        text = stringResource(KMR.strings.related_stories_title),
                                        onClick = onRelatedStoriesClick,
                                    )
                                }
                            }
                            if (state.source !is StubSource &&
                                relatedMangasEnabled &&
                                state.manga.source != MERGED_SOURCE_ID
                            ) {
                                if (expandRelatedMangas) {
                                    if (state.relatedMangasSorted?.isNotEmpty() != false) {
                                        item(
                                            key = MangaScreenItem.RELATED_MANGAS,
                                            contentType = MangaScreenItem.RELATED_MANGAS,
                                        ) {
                                            Column {
                                                RelatedMangaTitle(
                                                    title = stringResource(KMR.strings.pref_source_related_mangas), // KMK: respect the localized label.
                                                    subtitle = null,
                                                    onClick = onRelatedMangasScreenClick,
                                                    onLongClick = null,
                                                    modifier = Modifier
                                                        .padding(horizontal = MaterialTheme.padding.medium),
                                                )
                                                RelatedMangasRow(
                                                    relatedMangas = state.relatedMangasSorted,
                                                    getMangaState = getMangaState,
                                                    onMangaClick = onRelatedMangaClick,
                                                    onMangaLongClick = onRelatedMangaLongClick,
                                                )
                                            }
                                        }
                                        item { HorizontalDivider() }
                                    }
                                } else if (!showRelatedMangasInOverflow) {
                                    item(
                                        key = MangaScreenItem.RELATED_MANGAS,
                                        contentType = MangaScreenItem.RELATED_MANGAS,
                                    ) {
                                        OutlinedButtonWithArrow(
                                            text = stringResource(KMR.strings.pref_source_related_mangas),
                                            onClick = onRelatedMangasScreenClick,
                                        )
                                    }
                                }
                            }
                            // KMK <--

                            item(
                                key = MangaScreenItem.CHAPTER_HEADER,
                                contentType = MangaScreenItem.CHAPTER_HEADER,
                            ) {
                                val missingChapterCount = remember(chapters, state.hiddenChapters) {
                                    chapters.map { it.chapter.chapterNumber }
                                        .missingChaptersCount(state.hiddenChapters.map { it.chapterNumber })
                                }
                                ChapterHeader(
                                    enabled = !isAnySelected,
                                    chapterCount = chapters.size,
                                    missingChapterCount = missingChapterCount,
                                    onClick = onFilterButtonClicked,
                                )
                            }

                            sharedChapterItems(
                                manga = state.manga,
                                mergedData = state.mergedData,
                                chapters = listItem,
                                evaluationModeEnabled = evaluationModeEnabled,
                                isAnyChapterSelected = selectedChapters.isNotEmpty(),
                                chapterSwipeStartAction = chapterSwipeStartAction,
                                chapterSwipeEndAction = chapterSwipeEndAction,
                                // SY -->
                                alwaysShowReadingProgress = state.alwaysShowReadingProgress,
                                // SY <--
                                onChapterClicked = onChapterClicked,
                                onDownloadChapter = onDownloadChapter,
                                onChapterSelected = onChapterSelected,
                                onChapterSwipe = onChapterSwipe,
                            )
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun SharedMangaBottomActionMenu(
    selected: List<ChapterList.Item>,
    onMultiBookmarkClicked: (List<Chapter>, bookmarked: Boolean) -> Unit,
    onMultiMarkAsReadClicked: (List<Chapter>, markAsRead: Boolean) -> Unit,
    onMarkPreviousAsReadClicked: (Chapter) -> Unit,
    onSetChapterLinePreferenceClicked: ((Chapter) -> Unit)?,
    onResetChapterLinePreferenceClicked: (() -> Unit)?,
    onDownloadChapter: ((List<ChapterList.Item>, ChapterDownloadAction) -> Unit)?,
    onMultiDeleteClicked: (List<Chapter>) -> Unit,
    onMultiHideClicked: (List<Chapter>) -> Unit,
    fillFraction: Float,
    modifier: Modifier = Modifier,
) {
    MangaBottomActionMenu(
        visible = selected.isNotEmpty(),
        modifier = modifier.fillMaxWidth(fillFraction),
        onBookmarkClicked = {
            onMultiBookmarkClicked.invoke(selected.fastMap { it.chapter }, true)
        }.takeIf { selected.fastAny { !it.chapter.bookmark } },
        onRemoveBookmarkClicked = {
            onMultiBookmarkClicked.invoke(selected.fastMap { it.chapter }, false)
        }.takeIf { selected.fastAll { it.chapter.bookmark } },
        onMarkAsReadClicked = {
            onMultiMarkAsReadClicked(selected.fastMap { it.chapter }, true)
        }.takeIf { selected.fastAny { !it.chapter.read } },
        onMarkAsUnreadClicked = {
            onMultiMarkAsReadClicked(selected.fastMap { it.chapter }, false)
        }.takeIf { selected.fastAny { it.chapter.read || it.chapter.lastPageRead > 0L } },
        onMarkPreviousAsReadClicked = {
            onMarkPreviousAsReadClicked(selected[0].chapter)
        }.takeIf { selected.size == 1 },
        onSetChapterLinePreferenceClicked = if (selected.size == 1 && onSetChapterLinePreferenceClicked != null) {
            { onSetChapterLinePreferenceClicked.invoke(selected[0].chapter) }
        } else {
            null
        },
        onResetChapterLinePreferenceClicked = onResetChapterLinePreferenceClicked,
        onDownloadClicked = {
            onDownloadChapter!!(selected.toList(), ChapterDownloadAction.START)
        }.takeIf {
            onDownloadChapter != null && selected.fastAny { it.downloadState != Download.State.DOWNLOADED }
        },
        onDeleteClicked = {
            onMultiDeleteClicked(selected.fastMap { it.chapter })
        }.takeIf {
            selected.fastAny { it.downloadState == Download.State.DOWNLOADED }
        },
        onHideClicked = { onMultiHideClicked(selected.fastMap { it.chapter }) },
    )
}

private fun LazyListScope.sharedChapterItems(
    manga: Manga,
    mergedData: MergedMangaData?,
    chapters: List<ChapterList>,
    evaluationModeEnabled: Boolean,
    isAnyChapterSelected: Boolean,
    chapterSwipeStartAction: LibraryPreferences.ChapterSwipeAction,
    chapterSwipeEndAction: LibraryPreferences.ChapterSwipeAction,
    // SY -->
    alwaysShowReadingProgress: Boolean,
    // SY <--
    onChapterClicked: (Chapter) -> Unit,
    onDownloadChapter: ((List<ChapterList.Item>, ChapterDownloadAction) -> Unit)?,
    onChapterSelected: (ChapterList.Item, Boolean, Boolean) -> Unit,
    onChapterSwipe: (ChapterList.Item, LibraryPreferences.ChapterSwipeAction) -> Unit,
) {
    items(
        items = chapters,
        key = { item ->
            when (item) {
                // KMK: using hashcode to prevent edge-cases where the missing count might duplicate,
                // especially on merged manga
                is ChapterList.MissingCount -> "missing-count-${item.hashCode()}"
                is ChapterList.Item -> "chapter-${item.id}"
            }
        },
        contentType = { MangaScreenItem.CHAPTER },
    ) { item ->
        val haptic = LocalHapticFeedback.current

        when (item) {
            is ChapterList.MissingCount -> {
                MissingChapterCountListItem(count = item.count)
            }
            is ChapterList.Item -> {
                MangaChapterListItem(
                    title = if (manga.displayMode == Manga.CHAPTER_DISPLAY_NUMBER) {
                        stringResource(
                            MR.strings.display_mode_chapter,
                            formatChapterNumber(item.chapter.chapterNumber),
                        )
                    } else {
                        item.chapter.name
                    },
                    date = item.chapter.dateUpload
                        .takeIf { it > 0L }
                        ?.let {
                            // SY -->
                            if (manga.isEhBasedManga()) {
                                MetadataUtil.EX_DATE_FORMAT
                                    .format(ZonedDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()))
                            } else {
                                relativeDateText(item.chapter.dateUpload)
                            }
                            // SY <--
                        },
                    readProgress = item.chapter.lastPageRead
                        .takeIf {
                            /* SY --> */(!item.chapter.read || alwaysShowReadingProgress)/* SY <-- */ && it > 0L
                        }
                        ?.let {
                            stringResource(
                                MR.strings.chapter_progress,
                                it + 1,
                            )
                        },
                    scanlator = item.chapter.scanlator.takeIf {
                        !it.isNullOrBlank() /* SY --> */ && item.showScanlator /* SY <-- */
                    },
                    // SY -->
                    sourceName = if (evaluationModeEnabled) {
                        EvaluationModeFormatter.sourceLabel(
                            mergedData?.manga?.get(item.chapter.mangaId)?.source ?: manga.source,
                        )
                    } else {
                        item.sourceName
                    },
                    // SY <--
                    read = item.chapter.read,
                    bookmark = item.chapter.bookmark,
                    selected = item.selected,
                    downloadIndicatorEnabled =
                    !isAnyChapterSelected && !(mergedData?.manga?.get(item.chapter.mangaId) ?: manga).isLocal(),
                    downloadStateProvider = { item.downloadState },
                    downloadProgressProvider = { item.downloadProgress },
                    chapterSwipeStartAction = chapterSwipeStartAction,
                    chapterSwipeEndAction = chapterSwipeEndAction,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onChapterSelected(item, !item.selected, true)
                    },
                    onClick = {
                        onChapterItemClick(
                            chapterItem = item,
                            isAnyChapterSelected = isAnyChapterSelected,
                            onToggleSelection = { onChapterSelected(item, !item.selected, false) },
                            onChapterClicked = onChapterClicked,
                        )
                    },
                    onDownloadClick = if (onDownloadChapter != null) {
                        { onDownloadChapter(listOf(item), it) }
                    } else {
                        null
                    },
                    onChapterSwipe = {
                        onChapterSwipe(item, it)
                    },
                )
            }
        }
    }
}

private fun onChapterItemClick(
    chapterItem: ChapterList.Item,
    isAnyChapterSelected: Boolean,
    onToggleSelection: (Boolean) -> Unit,
    onChapterClicked: (Chapter) -> Unit,
) {
    when {
        chapterItem.selected -> onToggleSelection(false)
        isAnyChapterSelected -> onToggleSelection(true)
        else -> onChapterClicked(chapterItem.chapter)
    }
}

// SY -->
typealias MetadataDescriptionComposable = @Composable (
    state: MangaScreenModel.State.Success,
    openMetadataViewer: () -> Unit,
    search: (String) -> Unit,
) -> Unit

// A cached manga can first render with a stub and then a registered source with the same ID.
@Composable
internal fun rememberMangaSourceText(
    source: Source,
    mergedSources: List<Source>?,
    description: String?,
    evaluationModeEnabled: Boolean,
): Pair<String, String?> {
    val label = remember(evaluationModeEnabled, source, mergedSources) {
        if (evaluationModeEnabled) {
            EvaluationModeFormatter.sourceLabel(source.id)
        } else {
            source.getNameForMangaInfo(mergedSources)
        }
    }
    return remember(description, evaluationModeEnabled, label, source, mergedSources) {
        if (evaluationModeEnabled && (source.name.isBlank() || mergedSources.orEmpty().any { it.name.isBlank() })) {
            return@remember label to null
        }
        label to EvaluationModeMangaDescriptionPolicy.displayDescription(
            description = description,
            evaluationModeEnabled = evaluationModeEnabled,
            sourceLabel = label,
            rawSourceNames = buildList {
                add(source.name)
                addAll(mergedSources.orEmpty().map { it.name })
            },
        )
    }
}

@Composable
fun metadataDescription(source: Source): MetadataDescriptionComposable? {
    val metadataSource = remember(source) { source.getMainSource<MetadataSource<*, *>>() }
    return remember(metadataSource) {
        when (metadataSource) {
            is EHentai -> { state, openMetadataViewer, search ->
                EHentaiDescription(state, openMetadataViewer, search)
            }
            is MangaDex -> { state, openMetadataViewer, _ ->
                MangaDexDescription(state, openMetadataViewer)
            }
            is NHentai -> { state, openMetadataViewer, _ ->
                NHentaiDescription(state, openMetadataViewer)
            }
            is EightMuses -> { state, openMetadataViewer, _ ->
                EightMusesDescription(state, openMetadataViewer)
            }
            is Pururin -> { state, openMetadataViewer, _ ->
                PururinDescription(state, openMetadataViewer)
            }
            is Lanraragi -> { state, openMetadataViewer, _ ->
                LanraragiDescription(state, openMetadataViewer)
            }
            else -> null
        }
    }
}
// SY <--

internal fun showSourceSuggestionsInOverflow(
    enabled: Boolean,
    autoExpand: Boolean,
    inOverflow: Boolean,
    hasSource: Boolean,
): Boolean = enabled && !autoExpand && inOverflow && hasSource

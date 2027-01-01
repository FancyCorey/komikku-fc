package exh.recs.bestversion

// KMK --> v0.7.8
import android.icu.text.ListFormatter
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.KmkEmptyStateArtwork
import eu.kanade.presentation.components.KmkEmptyStateIllustration
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.coil.previewTraceId
import eu.kanade.tachiyomi.data.coil.safeTypeChain
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import exh.debug.DebugToggles
import exh.recs.RecommendationErrorKind
import exh.recs.bestversion.fixture.BestVersionPairedFixtureRuntime
import exh.recs.links.ManageGroupThumbnail
import exh.recs.matching.MangaIdentityKey
import exh.recs.matching.SameMangaCandidateResult
import exh.recs.recommendationErrorMessageRes
import exh.recs.settings.RecommendationDiagnosticsSettingsScreen
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.domain.migration.models.MigrationFlag
import mihon.domain.source.interactor.UpdateMangaFromRemote
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChapterByUrlAndMangaId
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.selectedBackground
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.ui.res.stringResource as androidStringResource

// KMK v0.8.25: hands the chosen version back to the reader that opened this screen, like the in-app search does
private fun finishWithSelection(context: android.content.Context, mangaId: Long, chapterUrl: String? = null, page: Int? = null) {
    val activity = context as? android.app.Activity ?: return
    activity.setResult(
        android.app.Activity.RESULT_OK,
        android.content.Intent()
            .putExtra(eu.kanade.tachiyomi.ui.main.MainActivity.EXTRA_ALTERNATE_SOURCE_MANGA_ID, mangaId)
            .putExtra(eu.kanade.tachiyomi.ui.main.MainActivity.EXTRA_ALTERNATE_SOURCE_CHAPTER_URL, chapterUrl)
            .apply {
                page?.let { putExtra(eu.kanade.tachiyomi.ui.main.MainActivity.EXTRA_ALTERNATE_SOURCE_PAGE, it) }
            },
    )
    activity.finish()
}

// KMK --> v0.8.20-fix5: Best Version state carries a closed typed error reason. Rendering is
// exhaustive and resource-backed, so a new failure cannot accidentally become verbatim UI text.
@Composable
private fun bestVersionErrorText(reason: BestVersionErrorReason): String {
    if (reason == BestVersionErrorReason.Interrupted) {
        return androidStringResource(R.string.kmk_best_version_interrupted)
    }
    return stringResource(
        when (reason) {
            BestVersionErrorReason.Interrupted -> error("Handled above")
            BestVersionErrorReason.GroupConflict -> KMR.strings.rec_match_group_conflict
            BestVersionErrorReason.GroupReviewRequired -> KMR.strings.best_version_group_review_required
            BestVersionErrorReason.OriginMissing -> KMR.strings.best_version_error_origin_missing
            BestVersionErrorReason.SourceUnavailable -> KMR.strings.best_version_error_source_unavailable
            // KMK v0.8.21-fix2: reuses the shared recommendationErrorMessageRes() mapping instead of
            // duplicating it -- this local copy previously had to be updated by hand every time
            // RecommendationErrorKind gained a case (it was missed for RateLimit/Authentication until
            // this pass), which is exactly the kind of drift a single shared mapping avoids.
            is BestVersionErrorReason.Recommendation -> recommendationErrorMessageRes(reason.kind)
        },
    )
}
// KMK <--

// KMK --> v0.7.9
// KMK v0.8.16-fix1: carries sourceId so the fullscreen dialog can build a source-aware PagePreview
// instead of loading the raw imageUrl string directly.
private data class FullscreenPreviewPage(
    val imageUrl: String,
    val pageIndex: Int,
    val mangaTitle: String,
    val sourceId: Long,
)
// KMK <--

class BestVersionCompareScreen(
    internal val originMangaId: Long,
    internal val fixtureOperationId: String? = null,
    // KMK v0.8.25: opened from the reader to pick the version to read from. Each version then offers Read from this version
    // (the pick goes back to the reader) instead of Select as best, so nothing is migrated from a reading session, and
    // Back returns to the reader.
    internal val returnSelection: Boolean = false,
    internal val existingSearchHits: List<Long> = emptyList(),
    internal val requestedChapterNumber: Double? = null,
    internal val requestedOriginChapterId: Long? = null,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = androidx.compose.ui.platform.LocalContext.current
        val readerScope = rememberCoroutineScope()
        val getChapterByUrlAndMangaId = remember { Injekt.get<GetChapterByUrlAndMangaId>() }
        val updateMangaFromRemote = remember { Injekt.get<UpdateMangaFromRemote>() }
        val fixtureRouteResolver = remember(fixtureOperationId) {
            fixtureOperationId?.let { BestVersionPairedFixtureRuntime().routeResolver }
        }
        val useSavedGroups = fixtureOperationId == null
        val screenModel = rememberScreenModel {
            BestVersionCompareScreenModel(
                originMangaId = originMangaId,
                fixtureOperationId = fixtureOperationId,
                fixtureRouteResolver = fixtureRouteResolver,
                restoreMigration = !returnSelection && existingSearchHits.isEmpty(),
                existingSearchHits = existingSearchHits,
                openComparisonDirectly = useSavedGroups,
                useSavedGroups = useSavedGroups,
                requestedChapterNumber = requestedChapterNumber,
                requestedOriginChapterId = requestedOriginChapterId,
            )
        }
        val state by screenModel.state.collectAsState()
        val chapterUnavailableText = stringResource(KMR.strings.best_version_reader_chapter_unavailable)
        val sourceManager = remember { Injekt.get<SourceManager>() }
        val sourcePriority = remember {
            val order = Injekt.get<eu.kanade.domain.source.service.SourcePreferences>().recommendationSourceOrder().get()
            exh.recs.RecommendationSourceOrdering.parse(order).withIndex().associate { it.value to it.index }
        }
        var reviewingMatches by rememberSaveable { mutableStateOf(false) }
        var trialMangaId by rememberSaveable { mutableStateOf<Long?>(null) }
        var launchingChapter by remember { mutableStateOf(false) }
        var addingSources by rememberSaveable { mutableStateOf(false) }

        if (state.needsGroupSetup || addingSources) {
            val back: () -> Unit = {
                when {
                    addingSources -> addingSources = false
                    returnSelection -> (context as? android.app.Activity)?.finish()
                    else -> navigator.pop()
                }
            }
            androidx.activity.compose.BackHandler(onBack = back)
            exh.recs.matching.CrossExtensionMatchScreen.fromMode(
                state.originManga?.id ?: originMangaId,
                exh.recs.matching.CrossExtensionMatchMode.LocalTracking(state.localTrackingStatus),
            ).MatchContent(
                onBack = back,
                onComplete = {
                    addingSources = false
                    screenModel.reloadSavedGroup()
                },
                forComparison = true,
                initialSearchHits = existingSearchHits.takeUnless { addingSources }.orEmpty(),
                modelTag = if (addingSources) "comparison_add_sources" else "comparison_create_group",
                modelOwner = this,
            )
            return
        }

        fun playChapter(target: BestVersionTrialTarget, preview: Boolean, page: Int? = null) {
            if (launchingChapter) return
            launchingChapter = true
            readerScope.launch {
                try {
                    val localChapter = getChapterByUrlAndMangaId.await(target.chapter.url, target.manga.id)
                        ?: updateMangaFromRemote(manga = target.manga, fetchChapters = true)
                            .getOrNull()?.newChapters?.firstOrNull { it.url == target.chapter.url }
                        ?: getChapterByUrlAndMangaId.await(target.chapter.url, target.manga.id)
                    if (localChapter == null) {
                        Toast.makeText(context, chapterUnavailableText, Toast.LENGTH_SHORT).show()
                    } else if (!preview && returnSelection) {
                        finishWithSelection(context, target.manga.id, target.chapter.url, page)
                    } else {
                        val intent = ReaderActivity.newIntent(context, target.manga.id, localChapter.id, page, preview)
                        if (!preview) {
                            intent.putExtra(ReaderActivity.EXTRA_COMPARISON_ORIGIN, state.originManga?.id ?: originMangaId)
                        }
                        context.startActivity(intent)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Toast.makeText(context, chapterUnavailableText, Toast.LENGTH_SHORT).show()
                } finally {
                    launchingChapter = false
                }
            }
        }

        val trialTargets = remember(state.compareCandidates, state.candidateChapters, state.candidateChapterLists, state.originChapters) {
            val otherEditions = mutableListOf<BestVersionTrialTarget>()
            val selected = state.compareCandidates.mapNotNull { manga ->
                val key = MangaIdentityKey(manga.source, manga.url)
                val available = state.candidateChapters[key] as? CandidateChapterState.Available ?: return@mapNotNull null
                val chapters = if (key == state.originKey && state.originChapters.isNotEmpty()) {
                    state.originChapters.map { it.toSChapter() }
                } else {
                    state.candidateChapterLists[key].orEmpty()
                }
                if (!canReadComparedChapter(available, chapters, manga.title)) return@mapNotNull null
                if (available.matchDisclosure == ChapterMatchDisclosure.Manual) {
                    sameChapterEditions(chapters, manga.title, available.chapter).forEach {
                        otherEditions.add(BestVersionTrialTarget(manga, it))
                    }
                }
                BestVersionTrialTarget(manga, available.chapter)
            }
            selected + otherEditions
        }
        trialTargets.firstOrNull { it.manga.id == trialMangaId }?.let { primary ->
            BestVersionReaderComparison(
                primary = primary,
                alternatives = trialTargets.filter { it.selector != primary.selector },
                sourceLabel = screenModel::sourceName,
                onDismiss = { trialMangaId = null },
                onFullPreview = { target, page -> playChapter(target, preview = true, page = page) },
                onRead = { target, page -> playChapter(target, preview = false, page = page) },
                onMigrate = if (!returnSelection && (existingSearchHits.isEmpty() || state.originManga?.favorite == true)) {
                    { target -> screenModel.selectBestVersion(target.key) }
                } else {
                    null
                },
                originKey = state.originKey,
            )
        }
        // KMK v0.8.25: opened from the reader, the top-bar arrow and system Back both return to the reader
        val finishToReader = { (context as? android.app.Activity)?.finish() }
        androidx.activity.compose.BackHandler(enabled = returnSelection) { finishToReader() }
        androidx.activity.compose.BackHandler(enabled = reviewingMatches) { reviewingMatches = false }
        // KMK --> v0.7.9: local UI state for fullscreen page preview — does not affect model state
        // KMK --> v0.7.33: stored as 3 primitives so rememberSaveable survives rotation
        var fullscreenPageUrl by rememberSaveable { mutableStateOf<String?>(null) }
        var fullscreenPageIndex by rememberSaveable { mutableStateOf(-1) }
        var fullscreenPageTitle by rememberSaveable { mutableStateOf("") }
        // KMK v0.8.16-fix1: source id, so the fullscreen dialog can build a source-aware PagePreview.
        var fullscreenPageSourceId by rememberSaveable { mutableStateOf(0L) }
        val fullscreenPage: FullscreenPreviewPage? = fullscreenPageUrl?.let {
            FullscreenPreviewPage(it, fullscreenPageIndex, fullscreenPageTitle, fullscreenPageSourceId)
        }
        // KMK <--
        // KMK v0.8.16: full-screen, read-only candidate comparison preview -- stored as two
        // primitives (MangaIdentityKey isn't Parcelable/Serializable) so rememberSaveable survives
        // rotation without holding a non-Parcelable Manga/key object directly.
        var fullscreenCandidateSource by rememberSaveable { mutableStateOf<Long?>(null) }
        var fullscreenCandidateUrl by rememberSaveable { mutableStateOf<String?>(null) }
        val fullscreenCandidateKey: MangaIdentityKey? = fullscreenCandidateSource?.let { src ->
            fullscreenCandidateUrl?.let { url -> MangaIdentityKey(src, url) }
        }
        // KMK <--

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.best_version_screen_title),
                    navigateUp = {
                        when {
                            reviewingMatches -> reviewingMatches = false
                            returnSelection -> finishToReader()
                            else -> navigator.pop()
                        }
                    },
                    actions = {
                        AppBarActions(
                            persistentListOf(
                                AppBar.Action(
                                    title = stringResource(KMR.strings.best_version_settings_action),
                                    icon = Icons.Outlined.Settings,
                                    onClick = {
                                        navigator.push(
                                            RecommendationDiagnosticsSettingsScreen(
                                                anchor = "same_manga_results_per_source",
                                            ),
                                        )
                                    },
                                ),
                            ),
                        )
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            ) {
                when (val step = state.step) {
                    BestVersionStep.LoadingOrigin -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(8.dp))
                                Text(stringResource(KMR.strings.best_version_loading_origin))
                            }
                        }
                    }

                    BestVersionStep.SearchingCandidates -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(MaterialTheme.padding.medium),
                        ) {
                            Text(
                                text = stringResource(KMR.strings.best_version_searching),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { if (state.searchTotal > 0) state.searchProgress.toFloat() / state.searchTotal else 0f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    BestVersionStep.ConfirmCandidates -> {
                        ConfirmCandidatesContent(
                            state = state,
                            sourceName = screenModel::sourceName,
                            onToggle = screenModel::toggleSelection,
                            onConfirm = screenModel::confirmCandidates,
                        )
                    }

                    BestVersionStep.LoadingChapters -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(8.dp))
                                Text(stringResource(KMR.strings.best_version_loading_chapters))
                            }
                        }
                    }

                    BestVersionStep.SelectChapter -> {
                        if (reviewingMatches) {
                            ConfirmCandidatesContent(
                                state = state,
                                sourceName = screenModel::sourceName,
                                onToggle = screenModel::toggleSelection,
                                onConfirm = {
                                    reviewingMatches = false
                                    screenModel.confirmCandidates()
                                },
                            )
                        } else {
                            SelectChapterContent(
                                state = state,
                                sourceName = screenModel::sourceName,
                                sourcePriority = sourcePriority,
                                languageLabel = { id ->
                                    sourceManager.get(id)?.lang?.takeIf { it.isNotBlank() && it != "all" }
                                        ?.let { eu.kanade.tachiyomi.util.system.LocaleHelper.getLocalizedDisplayName(it) }
                                },
                                onStartPreview = screenModel::startPreview.takeIf { fixtureOperationId != null },
                                onPreview = { manga -> trialMangaId = manga.id },
                                onRead = { manga, chapter -> playChapter(BestVersionTrialTarget(manga, chapter), preview = false) },
                                onMigrate = screenModel::selectBestVersion.takeUnless {
                                    returnSelection || (existingSearchHits.isNotEmpty() && state.originManga?.favorite != true)
                                },
                                onReviewMatches = {
                                    if (useSavedGroups) addingSources = true else reviewingMatches = true
                                },
                                usesSavedGroup = useSavedGroups,
                                onChooseComparisonChapter = screenModel::chooseComparisonChapter,
                                onSelectManualChapter = screenModel::selectManualChapter,
                                onRetryFailedChapterLoads = screenModel::retryFailedChapterLoads,
                            )
                        }
                    }

                    BestVersionStep.LoadingPreview -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(8.dp))
                                Text(stringResource(KMR.strings.best_version_loading_preview))
                            }
                        }
                    }

                    BestVersionStep.ComparePreview -> {
                        ComparePreviewContent(
                            state = state,
                            sourceName = screenModel::sourceName,
                            originReaderChapter = state.comparisonChapter(state.originKey),
                            onSelectBest = screenModel::selectBestVersion,
                            onReadFromHere = if (returnSelection) {
                                { manga, chapter -> finishWithSelection(context, manga.id, chapter?.url) }
                            } else {
                                null
                            },
                            // KMK --> v0.7.9
                            onOpenPagePreview = { p ->
                                fullscreenPageUrl = p.imageUrl
                                fullscreenPageIndex = p.pageIndex
                                fullscreenPageTitle = p.mangaTitle
                                fullscreenPageSourceId = p.sourceId
                            },
                            // KMK <--
                            // Opening asks
                            // the screen model to fetch the candidate's full, unsampled page list
                            // (see BestVersionCompareScreenModel.openFullscreenCandidate) instead of
                            // reusing the bounded BestVersionPageSampler thumbnail strip.
                            onOpenFullscreenCandidate = { key ->
                                fullscreenCandidateSource = key.source
                                fullscreenCandidateUrl = key.url
                                screenModel.openFullscreenCandidate(key)
                            },
                            onOpenReader = openReader@{ manga, chapter ->
                                if (returnSelection) {
                                    val key = MangaIdentityKey(manga.source, manga.url)
                                    if (state.comparisonChapter(key)?.url != chapter.url) return@openReader
                                    fullscreenCandidateSource = key.source
                                    fullscreenCandidateUrl = key.url
                                    screenModel.openFullscreenCandidate(key)
                                } else {
                                    // KMK: one reader per tap, like playChapter; a failed lookup shows the same message
                                    if (launchingChapter) return@openReader
                                    launchingChapter = true
                                    readerScope.launch {
                                        try {
                                            val localChapter = getChapterByUrlAndMangaId.await(chapter.url, manga.id)
                                                ?: updateMangaFromRemote(manga = manga, fetchChapters = true)
                                                    .getOrNull()
                                                    ?.let { getChapterByUrlAndMangaId.await(chapter.url, manga.id) }
                                            if (localChapter != null) {
                                                context.startActivity(ReaderActivity.newIntent(context, manga.id, localChapter.id, preview = true))
                                            } else {
                                                Toast.makeText(
                                                    context,
                                                    chapterUnavailableText,
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            Toast.makeText(context, chapterUnavailableText, Toast.LENGTH_SHORT).show()
                                        } finally {
                                            launchingChapter = false
                                        }
                                    }
                                }
                            },
                            // One candidate Retry action retries the current failed candidate set.
                            onRetryCandidate = screenModel::retryCandidate,
                        )
                    }

                    BestVersionStep.PreparingMigration -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    if (state.copiedVersion) {
                                        androidStringResource(R.string.kmk_best_version_copying)
                                    } else {
                                        stringResource(KMR.strings.best_version_preparing_migration)
                                    },
                                )
                                Text(
                                    text = androidStringResource(R.string.kmk_best_version_can_leave),
                                    modifier = Modifier.padding(MaterialTheme.padding.medium),
                                )
                            }
                        }
                    }

                    BestVersionStep.Done -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = when {
                                        state.keptCurrentVersion -> stringResource(KMR.strings.best_version_kept_current_complete)
                                        state.copiedVersion -> androidStringResource(R.string.kmk_best_version_copy_complete)
                                        else -> stringResource(KMR.strings.best_version_migration_complete)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        screenModel.acknowledgeMigration()
                                        // KMK v0.8.16: Done should open the manga the user migrated/
                                        // copied to, not bounce back to the origin -- falls back to
                                        // pop() if the target id could not be resolved.
                                        when (
                                            val destination = BestVersionMigrationCompletionPolicy.resolve(
                                                state.completedTargetMangaId,
                                            )
                                        ) {
                                            is BestVersionMigrationCompletionPolicy.Destination.TargetManga ->
                                                navigator.replace(
                                                    eu.kanade.tachiyomi.ui.manga.MangaScreen(
                                                        destination.mangaId,
                                                        true,
                                                    ),
                                                )
                                            BestVersionMigrationCompletionPolicy.Destination.Fallback ->
                                                navigator.pop()
                                        }
                                    },
                                ) {
                                    Text(stringResource(KMR.strings.best_version_done_action))
                                }
                            }
                        }
                    }

                    is BestVersionStep.Error -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(MaterialTheme.padding.medium),
                            ) {
                                Text(
                                    text = bestVersionErrorText(step.reason),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                Spacer(Modifier.height(8.dp))
                                if (state.migrationFailure?.linkSaved == true) {
                                    Text(androidStringResource(R.string.kmk_best_version_link_saved))
                                }
                                if (state.migrationFailure?.mayHavePartialChanges == true) {
                                    Text(androidStringResource(R.string.kmk_best_version_partial))
                                }
                                Button(onClick = {
                                    screenModel.acknowledgeMigration()
                                    if (returnSelection) finishToReader() else navigator.pop()
                                }) {
                                    Text(stringResource(KMR.strings.best_version_error_back_action))
                                }
                            }
                        }
                    }
                }

                val confirmation = state.activeMigrationConfirmation
                if (state.selectedBestKey != null && confirmation == null && state.allowsMigrationConfirmation) {
                    LaunchedEffect(state.migrationConfirmation) {
                        screenModel.dismissStaleMigrationConfirmation(state.migrationConfirmation)
                    }
                }
                if (confirmation != null && state.allowsMigrationConfirmation) {
                    val hideSourceName = rememberEvaluationModeEnabled()
                    MigrationConfirmDialog(
                        confirmation = confirmation,
                        sourceLabel = BestVersionSourceLabelPolicy.resolve(hideSourceName, confirmation.target.source) {
                            screenModel.sourceName(confirmation.target.source)
                        },
                        onDismiss = screenModel::dismissMigrationDialog,
                        onMigrate = {
                            trialMangaId = null
                            screenModel.confirmMigration(replace = true, confirmation = confirmation)
                        },
                        onCopy = {
                            trialMangaId = null
                            screenModel.confirmMigration(replace = false, confirmation = confirmation)
                        },
                    )
                }
            }
        }

        // KMK --> v0.7.9: fullscreen page preview overlay
        fullscreenPage?.let { page ->
            FullscreenPagePreviewDialog(
                page = page,
                onDismiss = { fullscreenPageUrl = null },
            )
        }
        // KMK <--
        // Fullscreen, read-only candidate
        // comparison preview -- now backed by the screen model's own FullscreenPreviewState (the
        // full, unsampled page list) instead of reusing candidatePreviews' bounded
        // BestVersionPageSampler thumbnail strip.
        fullscreenCandidateKey?.let { key ->
            // KMK v0.8.18: includes origin -- fullscreen compare must also work from the origin row.
            val candidateManga = state.compareCandidates.find { it.source == key.source && it.url == key.url }
            val fullscreenState = state.fullscreenPreview
            if (candidateManga != null && fullscreenState != null) {
                FullscreenCandidatePreviewDialog(
                    mangaTitle = candidateManga.title,
                    sourceName = screenModel.sourceName(candidateManga.source),
                    previewState = fullscreenState,
                    onRequestPage = screenModel::requestFullscreenPageImage,
                    onRetryPage = screenModel::retryFullscreenPageImage,
                    onReportImageLoadFailure = screenModel::reportFullscreenPageImageLoadFailed,
                    fullscreenOpenGeneration = state.fullscreenOpenGeneration,
                    pageGenerations = state.fullscreenPageGenerations,
                    onRetryCandidate = screenModel::retryFullscreenCandidate,
                    onDismiss = {
                        fullscreenCandidateSource = null
                        fullscreenCandidateUrl = null
                        screenModel.closeFullscreenCandidate()
                    },
                )
            } else {
                LaunchedEffect(key) {
                    fullscreenCandidateSource = null
                    fullscreenCandidateUrl = null
                    screenModel.closeFullscreenCandidate()
                }
            }
        }
        // KMK <--
    }
}

@Composable
private fun ConfirmCandidatesContent(
    state: BestVersionCompareScreenModel.State,
    sourceName: (Long) -> String,
    onToggle: (MangaIdentityKey) -> Unit,
    onConfirm: () -> Unit,
) {
    val allCandidates: List<Manga> = state.candidates.values
        .filterIsInstance<SameMangaCandidateResult.Success>()
        .flatMap { it.results }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = stringResource(KMR.strings.best_version_confirm_candidates_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
        )
        Text(
            text = stringResource(KMR.strings.best_version_confirm_candidates_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
        )
        if (state.searchProgress < state.searchTotal) {
            Text(
                text = stringResource(KMR.strings.best_version_searching),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(
                    horizontal = MaterialTheme.padding.medium,
                    vertical = MaterialTheme.padding.small,
                ),
            )
            LinearProgressIndicator(
                progress = {
                    if (state.searchTotal > 0) {
                        state.searchProgress.toFloat() / state.searchTotal
                    } else {
                        0f
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MaterialTheme.padding.medium),
            )
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            // KMK v0.8.18: origin/current manga always shown first as the fixed comparison
            // baseline -- always included, never toggled off (see
            // BestVersionCompareScreenModel.State.compareCandidates and toggleSelection()'s origin
            // guard).
            state.originManga?.let { origin ->
                item(key = "origin_${origin.source}|${origin.url}") {
                    CandidateRow(
                        manga = origin,
                        sourceName = androidStringResource(R.string.kmk_best_version_current_included),
                        selected = true,
                        onClick = null,
                    )
                }
            }
            if (allCandidates.isEmpty() && state.searchProgress == state.searchTotal) {
                // Candidate search has completed before this step is shown, so an empty list is a
                // genuine unavailable result rather than a loading placeholder.
                item(key = "no_candidates") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(MaterialTheme.padding.medium),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        KmkEmptyStateIllustration(
                            artwork = KmkEmptyStateArtwork.FIND_BEST_VERSION_UNAVAILABLE,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(72.dp),
                        )
                        Text(
                            text = stringResource(KMR.strings.best_version_no_candidates),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = MaterialTheme.padding.small),
                        )
                    }
                }
            } else if (allCandidates.isEmpty()) {
                item(key = "candidates_pending") {
                    Text(
                        text = stringResource(KMR.strings.best_version_searching),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                    )
                }
            } else {
                items(allCandidates, key = { "${it.source}|${it.url}" }) { manga ->
                    val key = MangaIdentityKey(manga.source, manga.url)
                    val selected = key in state.selectedKeys
                    CandidateRow(
                        manga = manga,
                        sourceName = sourceName(manga.source),
                        selected = selected,
                        onClick = { onToggle(key) },
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(MaterialTheme.padding.medium),
        ) {
            // KMK v0.8.18: the origin is always part of the comparison set once loaded, so the
            // confirm action stays enabled even with zero real candidates selected/found -- the user
            // can still proceed straight to confirming they're already on the best version.
            Button(
                onClick = onConfirm,
                enabled = state.canConfirmCandidates,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        if (allCandidates.isEmpty()) {
                            KMR.strings.best_version_keep_current_action
                        } else {
                            KMR.strings.best_version_confirm_action
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun CandidateRow(
    manga: Manga,
    sourceName: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
) {
    val selection = if (onClick == null) {
        Modifier
    } else {
        Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
    }
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.extraSmall)
            .then(selection),
    ) {
        Row(
            modifier = Modifier
                .selectedBackground(selected)
                .padding(MaterialTheme.padding.small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            BestVersionEditionCover(manga)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = manga.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (onClick == null) sourceName else stringResource(KMR.strings.best_version_candidate_source, sourceName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // A visible tick, so it is clear which matches will be compared; the row itself is the toggle.
            if (onClick != null) {
                Checkbox(checked = selected, onCheckedChange = null)
            }
        }
    }
}

@Composable
internal fun BestVersionEditionCover(manga: Manga?) {
    ManageGroupThumbnail(
        masked = rememberEvaluationModeEnabled() || DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR.enabled,
        modifier = Modifier.size(width = 36.dp, height = 52.dp),
    ) { manga?.asMangaCover() }
}

internal fun sameChapterEditions(chapters: List<SChapter>, title: String, selected: SChapter): List<SChapter> {
    val number = BestVersionChapterMatcher.normalizeChapter(selected, title).chapter_number
    if (!number.isFinite() || number < 0f) return emptyList()
    return chapters.distinctBy { it.url }.filter {
        it.url != selected.url && kotlin.math.abs(BestVersionChapterMatcher.normalizeChapter(it, title).chapter_number - number) <= 0.01f
    }
}

internal fun chapterChoices(chapters: List<SChapter>, title: String): List<Pair<SChapter, Float>> =
    chapters.distinctBy { it.url }
        .map { it to BestVersionChapterMatcher.normalizeChapter(it, title).chapter_number }
        .sortedByDescending { it.second }

internal fun chapterChoiceIndex(
    choices: List<Pair<SChapter, Float>>,
    selectedUrl: String?,
    target: Double?,
): Int {
    val selected = choices.indexOfFirst { it.first.url == selectedUrl }
    if (selected >= 0 || target == null) return selected.coerceAtLeast(0)
    return choices.indices.minByOrNull { kotlin.math.abs(choices[it].second - target) } ?: 0
}

internal fun canReadComparedChapter(
    available: CandidateChapterState.Available,
    chapters: List<SChapter>,
    mangaTitle: String,
): Boolean =
    when (available.matchDisclosure) {
        ChapterMatchDisclosure.Manual -> true
        is ChapterMatchDisclosure.Nearest -> false
        ChapterMatchDisclosure.Exact -> {
            val number = BestVersionChapterMatcher.normalizeChapter(available.chapter, mangaTitle).chapter_number
            chapters.count {
                val candidate = BestVersionChapterMatcher.normalizeChapter(it, mangaTitle)
                kotlin.math.abs(candidate.chapter_number - number) <= 0.01f
            } <= 1
        }
    }

@Composable
internal fun SelectChapterContent(
    state: BestVersionCompareScreenModel.State,
    sourceName: (Long) -> String,
    languageLabel: (Long) -> String?,
    sourcePriority: Map<Long, Int> = emptyMap(),
    onStartPreview: (() -> Unit)?,
    onPreview: (Manga) -> Unit,
    onRead: (Manga, SChapter) -> Unit,
    onMigrate: ((MangaIdentityKey) -> Unit)?,
    onReviewMatches: () -> Unit,
    onChooseComparisonChapter: (SChapter) -> Unit,
    onSelectManualChapter: (MangaIdentityKey, SChapter) -> Unit,
    onRetryFailedChapterLoads: () -> Unit,
    usesSavedGroup: Boolean = false,
) {
    var manualPickerKey by remember { mutableStateOf<MangaIdentityKey?>(null) }
    val origin = state.originManga
    val chapter = state.selectedChapterNumber
    val compareTitle = if (chapter == null) {
        androidStringResource(R.string.kmk_compare_choose_chapter)
    } else {
        stringResource(KMR.strings.best_version_candidate_chapter, formatChapterNumber(chapter))
    }
    val comparisonChapters = state.originChapters.map { it.toSChapter() }
        .ifEmpty { state.candidateChapterLists[state.originKey].orEmpty() }
    val comparisonRows = remember(state.compareCandidates, state.candidateChapters, sourcePriority) {
        state.compareCandidates.sortedWith(
            compareBy<Manga> { MangaIdentityKey(it.source, it.url) != state.originKey }
                .thenBy { manga ->
                    val entry = state.candidateChapters[MangaIdentityKey(manga.source, manga.url)]
                    entry !is CandidateChapterState.Available || entry.matchDisclosure is ChapterMatchDisclosure.Nearest
                }
                .thenBy { manga ->
                    state.candidateChapters[MangaIdentityKey(manga.source, manga.url)] ==
                        CandidateChapterState.ChapterError(BestVersionErrorReason.SourceUnavailable)
                }
                .thenBy { sourcePriority[it.source] ?: Int.MAX_VALUE },
        )
    }

    LazyColumn(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
        item(key = "comparison-controls") {
            Column(Modifier.padding(horizontal = MaterialTheme.padding.medium)) {
                origin?.let { Text(it.title, style = MaterialTheme.typography.titleMedium) }
                if (comparisonChapters.isNotEmpty()) {
                    TextButton(onClick = { manualPickerKey = state.originKey }) { Text(compareTitle) }
                } else {
                    Text(
                        text = compareTitle,
                        modifier = Modifier.padding(vertical = MaterialTheme.padding.small),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(comparisonRows, key = { "${it.source}|${it.url}" }) { manga ->
            val key = MangaIdentityKey(manga.source, manga.url)
            val isOrigin = key == state.originKey
            val chapterState = state.candidateChapters[key]
            val candidateChapters = if (isOrigin) comparisonChapters else state.candidateChapterLists[key].orEmpty()
            Card(
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.extraSmall),
            ) {
                Column(
                    modifier = Modifier.padding(MaterialTheme.padding.medium),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BestVersionEditionCover(manga)
                        Column(Modifier.weight(1f)) {
                            Text(sourceName(manga.source), style = MaterialTheme.typography.titleSmall)
                            if (!isOrigin && manga.title != origin?.title) {
                                Text(manga.title, style = MaterialTheme.typography.bodySmall)
                            }
                            if (isOrigin) {
                                Text(stringResource(KMR.strings.best_version_current_version_label), color = MaterialTheme.colorScheme.primary)
                            }
                            if (key == state.groupMainKey) {
                                Text(androidStringResource(R.string.kmk_compare_main_version), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    when (chapterState) {
                        is CandidateChapterState.Available -> {
                            val canRead = canReadComparedChapter(chapterState, candidateChapters, manga.title)
                            val multiple = !canRead && chapterState.matchDisclosure == ChapterMatchDisclosure.Exact
                            val label = when (val disclosure = chapterState.matchDisclosure) {
                                ChapterMatchDisclosure.Exact -> chapterState.chapter.name
                                is ChapterMatchDisclosure.Nearest -> stringResource(
                                    KMR.strings.best_version_chapter_match_nearest,
                                    formatChapterNumber(disclosure.originChapterNumber),
                                    formatChapterNumber(disclosure.candidateChapterNumber),
                                )
                                ChapterMatchDisclosure.Manual -> stringResource(
                                    KMR.strings.best_version_chapter_match_manual,
                                    chapterState.chapter.name,
                                )
                            }
                            Text(
                                listOfNotNull(
                                    if (multiple) compareTitle else label,
                                    languageLabel(manga.source),
                                    chapterState.chapter.scanlator.takeUnless { multiple },
                                )
                                    .filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                            ) {
                                if (canRead) {
                                    TextButton(onClick = { onPreview(manga) }) {
                                        Text(androidStringResource(R.string.kmk_compare_chapter))
                                    }
                                    Button(onClick = { onRead(manga, chapterState.chapter) }) {
                                        Text(androidStringResource(R.string.kmk_compare_read_named, chapterState.chapter.name))
                                    }
                                }
                                if ((!isOrigin || multiple) && candidateChapters.isNotEmpty()) {
                                    TextButton(onClick = { manualPickerKey = key }) {
                                        Text(
                                            androidStringResource(
                                                when {
                                                    multiple -> R.string.kmk_compare_pick_version
                                                    canRead -> R.string.kmk_compare_change_chapter
                                                    else -> R.string.kmk_compare_choose_chapter
                                                },
                                            ),
                                        )
                                    }
                                }
                                if (!isOrigin && onMigrate != null && canRead) {
                                    TextButton(onClick = { onMigrate(key) }) {
                                        Text(androidStringResource(R.string.kmk_compare_copy_or_migrate))
                                    }
                                }
                            }
                        }
                        CandidateChapterState.Unavailable -> Text(
                            stringResource(KMR.strings.best_version_chapter_unavailable),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Asking again cannot help without the extension, so there is no Retry here.
                        CandidateChapterState.ChapterError(BestVersionErrorReason.SourceUnavailable) -> Text(
                            stringResource(KMR.strings.linked_version_list_missing),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        is CandidateChapterState.ChapterError -> {
                            Text(bestVersionErrorText(chapterState.reason), color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = onRetryFailedChapterLoads) { Text(stringResource(KMR.strings.best_version_retry)) }
                        }
                        CandidateChapterState.Loading, null -> CircularProgressIndicator(Modifier.size(16.dp))
                    }
                }
            }
        }
        items(state.unresolvedGroupMembers, key = { "${it.source}|${it.url}" }) { member ->
            Card(
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.extraSmall),
            ) {
                Row(
                    modifier = Modifier.padding(MaterialTheme.padding.medium),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BestVersionEditionCover(manga = null)
                    Column(Modifier.weight(1f)) {
                        Text(member.title, style = MaterialTheme.typography.titleSmall)
                        Text(sourceName(member.source), style = MaterialTheme.typography.bodySmall)
                        Text(androidStringResource(R.string.kmk_compare_manga_unavailable), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item(key = "review-comparison-matches") {
            TextButton(onClick = onReviewMatches) {
                Text(androidStringResource(if (usesSavedGroup) R.string.kmk_compare_add_source else R.string.kmk_compare_review_matches))
            }
            if (onStartPreview != null) {
                Button(onClick = onStartPreview) { Text(stringResource(KMR.strings.best_version_start_preview_action)) }
            }
        }
    }
    manualPickerKey?.let { key ->
        val manga = state.compareCandidates.firstOrNull { MangaIdentityKey(it.source, it.url) == key }
        val chapters = if (key == state.originKey) comparisonChapters else state.candidateChapterLists[key].orEmpty()
        if (manga != null && chapters.isNotEmpty()) {
            val current = state.candidateChapters[key] as? CandidateChapterState.Available
            ManualChapterPickerDialog(
                selectedUrl = current?.takeIf { canReadComparedChapter(it, chapters, manga.title) }?.chapter?.url,
                target = state.selectedChapterNumber,
                mangaTitle = manga.title,
                chapters = chapters,
                onSelect = { chapter ->
                    if (key == state.originKey) onChooseComparisonChapter(chapter) else onSelectManualChapter(key, chapter)
                    manualPickerKey = null
                },
                onDismiss = { manualPickerKey = null },
            )
        }
    }
}

// KMK R2-AUG-05: trims a trailing ".0" for a whole chapter number (e.g. "145" not "145.0") while
// keeping fractional chapter numbers (e.g. "12.5") intact -- purely a display concern.
private fun formatChapterNumber(number: Double): String {
    return if (number == number.toLong().toDouble()) number.toLong().toString() else number.toString()
}

// KMK R2-AUG-05-ACTUAL-BEST-VERSION-FAILURE-PATH: bounded manual chapter picker -- lists only the
// selected candidate's own already-fetched chapters (never fetches or displays another candidate's
// or source's chapter list), so a user stuck with a disclosed Nearest (non-exact) auto-match can pick
// a different chapter from that same candidate instead.
@Composable
private fun ManualChapterPickerDialog(
    selectedUrl: String?,
    target: Double?,
    mangaTitle: String,
    chapters: List<eu.kanade.tachiyomi.source.model.SChapter>,
    onSelect: (eu.kanade.tachiyomi.source.model.SChapter) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            Column(modifier = Modifier.padding(MaterialTheme.padding.medium)) {
                Text(
                    text = stringResource(KMR.strings.best_version_choose_chapter_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = mangaTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                val choices = remember(chapters, mangaTitle) { chapterChoices(chapters, mangaTitle) }
                val counts = remember(choices) { choices.groupingBy { it.second }.eachCount() }
                val positions = remember(choices) {
                    val seen = mutableMapOf<Float, Int>()
                    IntArray(choices.size) { index ->
                        val number = choices[index].second
                        val position = (seen[number] ?: 0) + 1
                        seen[number] = position
                        position
                    }
                }
                val start = remember(choices, selectedUrl, target) { chapterChoiceIndex(choices, selectedUrl, target) }
                val listState = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = start)
                LazyColumn(modifier = Modifier.weight(1f, fill = false), state = listState) {
                    itemsIndexed(choices, key = { _, choice -> choice.first.url }) { index, (chapter, number) ->
                        val total = counts.getValue(number)
                        val version = if (total > 1) {
                            val position = positions[index]
                            androidStringResource(R.string.kmk_compare_edition_number, position, total)
                        } else {
                            null
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth()
                                .clickable { onSelect(chapter) }
                                .heightIn(min = 48.dp)
                                .padding(vertical = MaterialTheme.padding.small),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(chapter.name, style = MaterialTheme.typography.bodyMedium)
                            val detail = listOfNotNull(
                                chapter.scanlator,
                                version,
                                if (chapter.url == selectedUrl) androidStringResource(R.string.kmk_compare_selected) else null,
                            ).filter(String::isNotBlank).joinToString(" · ")
                            if (detail.isNotEmpty()) {
                                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel))
                }
            }
        }
    }
}

@Composable
private fun ComparePreviewContent(
    state: BestVersionCompareScreenModel.State,
    sourceName: (Long) -> String,
    originReaderChapter: SChapter?,
    onSelectBest: (MangaIdentityKey) -> Unit,
    onOpenPagePreview: (FullscreenPreviewPage) -> Unit, // KMK --> v0.7.9 // KMK <--
    onOpenFullscreenCandidate: (MangaIdentityKey) -> Unit, // KMK v0.8.16
    onOpenReader: (Manga, SChapter) -> Unit,
    onRetryCandidate: (MangaIdentityKey) -> Unit, // KMK v0.8.17-fix1
    // KMK v0.8.25: non-null when opened from the reader: pick this version to read from instead of selecting a best version
    onReadFromHere: ((Manga, SChapter?) -> Unit)? = null,
) {
    // Thumbnail decoding happens after the source preview state is Loaded. Keep this small,
    // presentation-only retry ledger separate from the source/model state so a failed image can be
    // retried without refetching candidates or disturbing thumbnails that already succeeded.
    val failedPreviewPages = remember { mutableStateMapOf<MangaIdentityKey, Set<Int>>() }
    val resolvedPreviewPages = remember { mutableStateMapOf<MangaIdentityKey, Set<Int>>() }
    val loadingPreviewPages = remember { mutableStateMapOf<MangaIdentityKey, Set<Int>>() }
    val previewRetryGenerations = remember { mutableStateMapOf<Pair<MangaIdentityKey, Int>, Int>() }
    // A source can report its page references as prepared while the image fetcher remains pending
    // indefinitely. Keep that state honest: after a bounded wait, expose the same retry action as
    // a terminal visual state instead of leaving a large blank preview area with no explanation.
    val timedOutPreviewKeys = remember { mutableStateMapOf<MangaIdentityKey, Boolean>() }
    fun retryFailedPreviewPages() {
        BestVersionRetryScopePolicy.thumbnailPageKeys(failedPreviewPages.toMap()).forEach { retryKey ->
            previewRetryGenerations[retryKey] = (previewRetryGenerations[retryKey] ?: 0) + 1
        }
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        // KMK v0.8.25: say what picking does when opened from the reader
        if (onReadFromHere != null) {
            item(key = "reader_pick_hint") {
                Text(
                    text = stringResource(KMR.strings.best_version_pick_for_reader_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
                )
            }
        }
        // KMK v0.8.18: origin/current manga included as the comparison baseline -- see
        // BestVersionCompareScreenModel.State.compareCandidates.
        items(state.compareCandidates, key = { "${it.source}|${it.url}" }) { manga ->
            val key = MangaIdentityKey(manga.source, manga.url)
            val isOrigin = key == state.originKey
            val previewState = state.candidatePreviews[key]
            // KMK --> v0.7.33: per-thumbnail ContentScale.Fit toggle state (keyed per candidate)
            val fitModes = remember { mutableStateMapOf<Int, Boolean>() }
            // KMK <--
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.extraSmall),
            ) {
                Column(modifier = Modifier.padding(MaterialTheme.padding.small)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BestVersionEditionCover(manga)
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = manga.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            // KMK v0.8.16: show which extension this candidate belongs to
                            // KMK v0.8.18: origin gets a distinct "Current version" label.
                            Text(
                                text = if (isOrigin) {
                                    stringResource(KMR.strings.best_version_current_version_label)
                                } else {
                                    stringResource(KMR.strings.best_version_candidate_source, sourceName(manga.source))
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isOrigin) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    when (previewState) {
                        // KMK v0.8.18: a chapter that was already unavailable before preview even
                        // started -- never sent to page-list fetching, never a spinner, never an
                        // error (nothing failed; nothing was attempted). No Retry action either --
                        // see retryCandidate()'s matching guard.
                        CandidatePreviewState.Skipped -> {
                            Text(
                                text = stringResource(KMR.strings.best_version_preview_skipped_unavailable),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        is CandidatePreviewState.Loaded -> {
                            val loaded = previewState.pages.size
                            val total = state.sampleSize
                            val failedPages = failedPreviewPages[key].orEmpty()
                            LaunchedEffect(key, previewState.pages, loadingPreviewPages[key]) {
                                timedOutPreviewKeys[key] = false
                                delay(5_000)
                                timedOutPreviewKeys[key] = BestVersionPreviewTimeoutPolicy.shouldShowWarning(
                                    timedOut = true,
                                    pendingPageCount = loadingPreviewPages[key].orEmpty().size,
                                    failedPageCount = failedPreviewPages[key].orEmpty().size,
                                    sourceFailedPageCount = previewState.failedPageIndexes.size,
                                )
                            }
                            FlowRow(
                                itemVerticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                            ) {
                                // This count describes sampled page references, not successful image decodes.
                                // Calling them "pages loaded" would be misleading when source-specific image
                                // requests later fail and the row contains broken placeholders. It therefore
                                // remains "preview pages prepared for
                                // display", not a claim about image-decode success -- each thumbnail
                                // below now shows its own loading/error state via SubcomposeAsyncImage.
                                Text(
                                    text = pluralStringResource(KMR.plurals.best_version_pages_loaded, count = total, loaded, total),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                // KMK v0.8.16: open a full-screen, read-only comparison view for
                                // this candidate instead of only single-thumbnail zoom.
                                if (previewState.pages.isNotEmpty()) {
                                    TextButton(onClick = { onOpenFullscreenCandidate(key) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Fullscreen,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(KMR.strings.best_version_open_fullscreen_compare),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val previewTileWidth = ((maxWidth - 8.dp) / 3).coerceAtMost(126.dp)
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    items(previewState.pages, key = { it.index }) { page ->
                                        val retryGeneration = previewRetryGenerations[key to page.index] ?: 0
                                        // KMK --> v0.7.33: per-thumbnail Fit/Crop toggle
                                        val fitMode = fitModes.getOrDefault(page.index, false)
                                        Box(
                                            modifier = Modifier
                                                .height(180.dp)
                                                .width(previewTileWidth),
                                        ) {
                                            // KMK <--
                                            // KMK v0.8.16-fix1: source-aware page preview loading --
                                            // SubcomposeAsyncImage(model = page.preview) routes through
                                            // PagePreviewFetcher (source-runtime boundary, page-preview
                                            // cache, source headers), not a raw URL string. Explicit
                                            // loading/error content replaces the previous silent
                                            // broken-image placeholder.
                                            androidx.compose.runtime.key(retryGeneration) {
                                                SubcomposeAsyncImage(
                                                    model = page.preview,
                                                    contentDescription = stringResource(
                                                        KMR.strings.best_version_preview_page_content_description,
                                                        page.index + 1,
                                                        manga.title,
                                                    ),
                                                    onLoading = {
                                                        loadingPreviewPages[key] = loadingPreviewPages[key].orEmpty() + page.index
                                                    },
                                                    onSuccess = {
                                                        val resolved = resolvedPreviewPages[key].orEmpty() + page.index
                                                        val failed = failedPreviewPages[key].orEmpty() - page.index
                                                        val loading = loadingPreviewPages[key].orEmpty() - page.index
                                                        resolvedPreviewPages[key] = resolved
                                                        failedPreviewPages[key] = failed
                                                        loadingPreviewPages[key] = loading
                                                        timedOutPreviewKeys[key] = BestVersionPreviewTimeoutPolicy.shouldShowWarning(
                                                            timedOut = timedOutPreviewKeys[key] == true,
                                                            pendingPageCount = loading.size,
                                                            failedPageCount = failed.size,
                                                            sourceFailedPageCount = previewState.failedPageIndexes.size,
                                                        )
                                                    },
                                                    onError = { error ->
                                                        val resolved = resolvedPreviewPages[key].orEmpty() - page.index
                                                        val failed = failedPreviewPages[key].orEmpty() + page.index
                                                        val loading = loadingPreviewPages[key].orEmpty() - page.index
                                                        resolvedPreviewPages[key] = resolved
                                                        failedPreviewPages[key] = failed
                                                        loadingPreviewPages[key] = loading
                                                        timedOutPreviewKeys[key] = BestVersionPreviewTimeoutPolicy.shouldShowWarning(
                                                            timedOut = timedOutPreviewKeys[key] == true,
                                                            pendingPageCount = loading.size,
                                                            failedPageCount = failed.size,
                                                            sourceFailedPageCount = previewState.failedPageIndexes.size,
                                                        )
                                                        logcat(LogPriority.WARN, tag = "BestVersionPreview") {
                                                            "Image pipeline failed trace=${page.preview.previewTraceId()} " +
                                                                "page=${page.index + 1} errorTypes=${error.result.throwable.safeTypeChain()}"
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .clip(MaterialTheme.shapes.small)
                                                        // KMK --> v0.7.9: tap to open fullscreen preview
                                                        .clickable {
                                                            onOpenPagePreview(
                                                                FullscreenPreviewPage(
                                                                    imageUrl = page.preview.imageUrl,
                                                                    pageIndex = page.index,
                                                                    mangaTitle = manga.title,
                                                                    sourceId = page.preview.source,
                                                                ),
                                                            )
                                                        },
                                                    // KMK <--
                                                    loading = {
                                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                                        }
                                                    },
                                                    error = {
                                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                            Text(
                                                                text = stringResource(KMR.strings.best_version_preview_page_failed),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                                modifier = Modifier.padding(4.dp),
                                                            )
                                                        }
                                                    },
                                                    success = {
                                                        Box(Modifier.fillMaxSize()) {
                                                            this@SubcomposeAsyncImage.SubcomposeAsyncImageContent()
                                                        }
                                                    },
                                                    // KMK --> v0.7.33: toggle between Crop and Fit
                                                    contentScale = if (fitMode) ContentScale.Fit else ContentScale.Crop,
                                                    // KMK <--
                                                )
                                            }
                                            // KMK --> v0.7.33: Fit/Crop icon toggle overlay
                                            IconButton(
                                                onClick = { fitModes[page.index] = !fitMode },
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.AspectRatio,
                                                    contentDescription = stringResource(
                                                        if (fitMode) {
                                                            KMR.strings.best_version_preview_crop_page
                                                        } else {
                                                            KMR.strings.best_version_preview_fit_page
                                                        },
                                                    ),
                                                    tint = Color.White.copy(alpha = 0.85f),
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                            // KMK <--
                                            // KMK --> v0.7.33
                                        }
                                        // KMK <--
                                    }
                                }
                            }
                            if (
                                BestVersionPreviewTimeoutPolicy.shouldShowWarning(
                                    timedOut = timedOutPreviewKeys[key] == true,
                                    pendingPageCount = loadingPreviewPages[key].orEmpty().size,
                                    failedPageCount = failedPages.size,
                                    sourceFailedPageCount = previewState.failedPageIndexes.size,
                                )
                            ) {
                                FlowRow(
                                    itemVerticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                                ) {
                                    Text(
                                        text = stringResource(KMR.strings.best_version_preview_page_failed),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    TextButton(onClick = { onRetryCandidate(key) }) {
                                        Text(androidStringResource(R.string.kmk_best_version_retry_failed_previews))
                                    }
                                }
                            }
                            val failedSourcePages = previewState.failedPageIndexes
                            if (failedPages.isNotEmpty() || failedSourcePages.isNotEmpty()) {
                                if (failedSourcePages.isNotEmpty()) {
                                    Text(
                                        text = stringResource(KMR.strings.best_version_preview_page_failed),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        if (failedSourcePages.isNotEmpty()) {
                                            onRetryCandidate(key)
                                        } else {
                                            retryFailedPreviewPages()
                                        }
                                    },
                                    modifier = Modifier.align(Alignment.End),
                                ) {
                                    Text(stringResource(KMR.strings.best_version_retry))
                                }
                            }
                        }
                        is CandidatePreviewState.PreviewError -> {
                            // KMK v0.8.17-fix1: candidate-level retry -- restarts only this
                            // candidate's preview load, not the whole comparison workflow, and
                            // preserves every other candidate's already-loaded state and any
                            // selected-best choice.
                            FlowRow(
                                itemVerticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                            ) {
                                Text(
                                    text = bestVersionErrorText(previewState.reason),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                TextButton(onClick = { onRetryCandidate(key) }) {
                                    Text(androidStringResource(R.string.kmk_best_version_retry_failed_previews))
                                }
                            }
                        }
                        CandidatePreviewState.Loading, null -> {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    }
                    val readerChapter = if (isOrigin) {
                        originReaderChapter
                    } else {
                        (state.candidateChapters[key] as? CandidateChapterState.Available)?.chapter
                    }
                    OutlinedButton(
                        onClick = { readerChapter?.let { onOpenReader(manga, it) } },
                        enabled = readerChapter != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(KMR.strings.best_version_open_reader_action))
                    }
                    Spacer(Modifier.height(8.dp))
                    if (onReadFromHere != null) {
                        // KMK v0.8.25: opened from the reader: only another version can be read from; nothing is migrated
                        if (!isOrigin) {
                            Button(
                                onClick = { onReadFromHere(manga, readerChapter) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(KMR.strings.best_version_read_from_here_action))
                            }
                        }
                    } else {
                        // KMK v0.8.18: selecting origin reads as "Keep current version" -- it routes to
                        // BestVersionCompareScreenModel.keepCurrentVersion() (safe finalize, no
                        // migrate/copy dialog), never the normal migrate/copy confirmation flow.
                        OutlinedButton(
                            onClick = { onSelectBest(key) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(
                                    if (isOrigin) KMR.strings.best_version_keep_current else KMR.strings.best_version_select_as_best,
                                ),
                            )
                        }
                    }
                }
            }
        }
        item(key = "bottom_spacer") {
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }
}

@Composable
internal fun MigrationConfirmDialog(
    confirmation: BestVersionMigrationConfirmation,
    sourceLabel: String?,
    onDismiss: () -> Unit,
    onMigrate: () -> Unit,
    onCopy: () -> Unit,
) {
    val target = confirmation.target
    var replace by rememberSaveable(target.id, target.source, target.url) { mutableStateOf<Boolean?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(androidStringResource(R.string.kmk_best_version_change_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BestVersionEditionCover(target)
                    Column(Modifier.weight(1f)) {
                        Text(target.title, style = MaterialTheme.typography.titleSmall)
                        val subtitle = listOfNotNull(
                            sourceLabel,
                            androidStringResource(R.string.kmk_best_version_already_in_library)
                                .takeIf { confirmation.alreadyInLibrary },
                        )
                        subtitle.forEach {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Column(Modifier.selectableGroup()) {
                    // Keep each explanation in its action row so selecting an action never reveals off-screen text.
                    for (isMigration in listOf(false, true)) {
                        val flags = confirmation.flagsFor(replace = isMigration)
                        val explanation = buildList {
                            if (isMigration) {
                                add(androidStringResource(R.string.kmk_best_version_migrate_summary))
                                if (MigrationFlag.REMOVE_DOWNLOAD in flags) {
                                    add(androidStringResource(R.string.kmk_best_version_migrate_deletes_downloads))
                                }
                            } else {
                                add(androidStringResource(R.string.kmk_best_version_copy_summary))
                            }
                        }.joinToString(" ")
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .selectable(replace == isMigration, role = Role.RadioButton, onClick = { replace = isMigration })
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RadioButton(selected = replace == isMigration, onClick = null)
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (isMigration) KMR.strings.best_version_migrate_action else KMR.strings.best_version_copy_action,
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = explanation,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
                // Copy and Migrate transfer the same data, so what moves and the lack of Undo are said once.
                val labels = confirmation.targetChanges.mapNotNull { flag ->
                    val label = when (flag) {
                        MigrationFlag.CHAPTER -> R.string.kmk_best_version_impact_chapters
                        MigrationFlag.CATEGORY -> R.string.kmk_best_version_impact_categories
                        MigrationFlag.TRACK -> R.string.kmk_best_version_impact_tracking
                        MigrationFlag.CUSTOM_COVER -> R.string.kmk_best_version_impact_cover
                        MigrationFlag.NOTES -> R.string.kmk_best_version_impact_notes
                        MigrationFlag.EXTRA -> R.string.kmk_best_version_impact_settings
                        MigrationFlag.REMOVE_DOWNLOAD -> null
                    }
                    label?.let { androidStringResource(it) }
                }
                val locale = LocalConfiguration.current.locales[0]
                Text(
                    text = if (labels.isEmpty()) {
                        androidStringResource(R.string.kmk_best_version_cannot_undo)
                    } else {
                        androidStringResource(
                            R.string.kmk_best_version_brings_over,
                            ListFormatter.getInstance(locale).format(labels),
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = replace != null,
                onClick = {
                    when (replace) {
                        true -> onMigrate()
                        false -> onCopy()
                        null -> Unit
                    }
                },
            ) {
                Text(
                    when (replace) {
                        true -> androidStringResource(R.string.kmk_best_version_confirm_migrate)
                        false -> androidStringResource(R.string.kmk_best_version_confirm_copy)
                        null -> androidStringResource(R.string.kmk_best_version_confirm_operation)
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel)) }
        },
    )
}

// KMK --> v0.7.9: fullscreen zoomable page preview
@Composable
private fun FullscreenPagePreviewDialog(
    page: FullscreenPreviewPage,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            // KMK v0.8.16-fix1: source-aware -- see the thumbnail row's matching comment above.
            SubcomposeAsyncImage(
                model = eu.kanade.domain.manga.model.PagePreview(page.pageIndex, page.imageUrl, page.sourceId),
                contentDescription = stringResource(
                    KMR.strings.best_version_preview_page_content_description,
                    page.pageIndex + 1,
                    page.mangaTitle,
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            offset = if (scale > 1f) offset + pan else Offset.Zero
                        }
                    }
                    // KMK --> v0.7.33: tap to close when not zoomed in
                    .pointerInput("tap") {
                        detectTapGestures {
                            if (scale <= 1f) onDismiss()
                        }
                    }
                    // KMK <--
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                loading = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White)
                    }
                },
                error = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(KMR.strings.best_version_preview_page_failed),
                            color = Color.White,
                        )
                    }
                },
                success = { SubcomposeAsyncImageContent() },
                contentScale = ContentScale.Fit,
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(KMR.strings.best_version_close_preview),
                    tint = Color.White,
                )
            }
        }
    }
}
// KMK <--

// A reader-quality, read-only chapter preview displays one page at a time in paged mode.
// Swipe navigation uses
// HorizontalPager, pinch zoom per page, reader-consistent Fit content scale), or a continuous vertical
// scroll in webtoon mode, honoring the user's own actual default reading-mode preference exactly like
// the real reader would, via BestVersionReaderPreviewPolicy (still only reading that preference's
// *value*, never the reader's Composables/lifecycle/navigation/preloading -- see that object's doc
// comment for the exact boundary). Operates on [previewState]'s FULL, unsampled page list (see
// FullscreenPreviewState's doc comment for why this is no longer BestVersionPageSampler's bounded
// thumbnail sample) -- each page's image is requested lazily via [onRequestPage] only once the pager
// actually shows (or is about to show) that page, never eagerly for the whole chapter. Each page has
// its own loading/retry/error state sourced from the screen model's own per-page resolution (backed by
// a real SourceRuntime.run(..., ImageUrl) call on request/retry, not a Compose-only generation bump --
// see BestVersionCompareScreenModel.resolveFullscreenPageImage). Structurally read-only: this dialog
// only ever renders state the screen model fetched via SourceRuntime.run(..., PageList/ImageUrl); it
// has no reference to DownloadManager, UpdateChapter, any tracker, the Alternate Source Reading
// Bridge, or Chapter Line Continuity, and triggers no navigation beyond paging within this already-
// fetched chapter (never a chapter transition).
@Composable
private fun FullscreenCandidatePreviewDialog(
    mangaTitle: String,
    sourceName: String,
    previewState: FullscreenPreviewState,
    onRequestPage: (Int) -> Unit,
    onRetryPage: (Int) -> Unit,
    onReportImageLoadFailure: (MangaIdentityKey, Int, Int, Int) -> Unit,
    fullscreenOpenGeneration: Int,
    pageGenerations: Map<Int, Int>,
    onRetryCandidate: () -> Unit,
    onDismiss: () -> Unit,
) {
    // KMK v0.8.18 / R2-AUG-05: reader-informed display -- reads only the user's own reading-mode/
    // side-padding preference values (no reader lifecycle, no navigation, no reader Composables). See
    // BestVersionReaderPreviewPolicy's doc comment for exactly what is and isn't reused.
    val readerPreferences = remember { Injekt.get<ReaderPreferences>() }
    val readerDisplay = remember {
        BestVersionReaderPreviewPolicy.resolve(
            defaultReadingModeValue = readerPreferences.defaultReadingMode.get(),
            webtoonSidePaddingPercent = readerPreferences.webtoonSidePadding.get(),
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            when (previewState) {
                FullscreenPreviewState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White)
                    }
                }
                is FullscreenPreviewState.Error -> {
                    // Show an actionable terminal reason instead
                    // of an indefinite spinner or a silently empty dialog when the full page-list
                    // fetch itself fails (the confirmed "traces why previews can fail for sources
                    // whose manga/chapters remain readable elsewhere" requirement -- the real cause is
                    // now surfaced here via the same typed classification every other Best Version
                    // failure uses, not swallowed).
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = bestVersionErrorText(previewState.reason),
                            color = Color.White,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(horizontal = MaterialTheme.padding.medium),
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onRetryCandidate) {
                            Text(stringResource(KMR.strings.best_version_retry))
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
                is FullscreenPreviewState.Loaded -> {
                    val pages = previewState.pages
                    if (pages.isEmpty()) {
                        // KMK R2-AUG-05: explicit empty state -- matches the real reader's convention
                        // of never silently rendering nothing. The screen model already treats an
                        // empty fetched page list as FullscreenPreviewState.Error, so this branch is a
                        // defensive fallback, not the primary empty path.
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = stringResource(KMR.strings.best_version_preview_skipped_unavailable),
                                color = Color.White,
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            )
                            Spacer(Modifier.weight(1f))
                        }
                    } else if (readerDisplay.webtoonStyle) {
                        // KMK R2-AUG-05: webtoon-style users get the reader-consistent continuous
                        // vertical scroll behavior instead of a page-by-page pager -- this IS the
                        // reader-honored behavior for that reading mode, not a fallback/simplification.
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(pages, key = { index, _ -> index }) { index, _ ->
                                // KMK: LazyColumn only composes items near the visible viewport, so
                                // this naturally stays lazy across a long chapter -- no eager
                                // whole-chapter resolution.
                                LaunchedEffect(index) { onRequestPage(index) }
                                PreviewPageContent(
                                    pageIndex = index,
                                    mangaTitle = mangaTitle,
                                    imageState = previewState.pageImages[index],
                                    onRetry = { onRetryPage(index) },
                                    onImageLoadFailed = {
                                        pageGenerations[index]?.let { generation ->
                                            onReportImageLoadFailure(
                                                previewState.key,
                                                index,
                                                fullscreenOpenGeneration,
                                                generation,
                                            )
                                        }
                                    },
                                    // Fullscreen inspection must keep the same pinch/pan affordance
                                    // in continuous/webtoon mode as in the paged reader-shaped mode.
                                    zoomable = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 120.dp)
                                        .padding(
                                            horizontal = readerDisplay.sidePaddingDp(
                                                androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat(),
                                            ).dp,
                                        )
                                        .padding(bottom = 2.dp),
                                    contentScale = ContentScale.Fit,
                                )
                            }
                        }
                    } else {
                        // KMK R2-AUG-05: one page at a time, swipe navigation, pinch zoom -- the
                        // paged-mode reader-quality preview.
                        val pagerState = rememberPagerState(pageCount = { pages.size })
                        // Request the current page's image
                        // lazily as the pager reaches it, plus a single page ahead for smoother
                        // swiping -- a small, bounded, read-only analogue of the real reader's
                        // next-page preloading intent, never the reader's actual preload queue/worker
                        // infrastructure.
                        LaunchedEffect(pagerState.currentPage, pages.size) {
                            onRequestPage(pagerState.currentPage)
                            val next = pagerState.currentPage + 1
                            if (next < pages.size) onRequestPage(next)
                        }
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                        ) { pageIndex ->
                            PreviewPageContent(
                                pageIndex = pageIndex,
                                mangaTitle = mangaTitle,
                                imageState = previewState.pageImages[pageIndex],
                                onRetry = { onRetryPage(pageIndex) },
                                onImageLoadFailed = {
                                    pageGenerations[pageIndex]?.let { generation ->
                                        onReportImageLoadFailure(
                                            previewState.key,
                                            pageIndex,
                                            fullscreenOpenGeneration,
                                            generation,
                                        )
                                    }
                                },
                                zoomable = true,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                            )
                        }
                        Text(
                            text = stringResource(
                                KMR.strings.best_version_preview_page_indicator,
                                pagerState.currentPage + 1,
                                pages.size,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .padding(bottom = 24.dp),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(MaterialTheme.padding.medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = mangaTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(KMR.strings.best_version_candidate_source, sourceName),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.75f),
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(KMR.strings.best_version_close_preview),
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

// Shared per-page content for the candidate
// preview pager -- explicit loading/retry/error states sourced from the screen model's own
// [PreviewPageImageState] (a real SourceRuntime.run(..., ImageUrl) result, not a Compose-only
// generation counter), plus optional pinch zoom for paged mode. A null [imageState] (page not
// requested yet) renders the same loading spinner as an explicit Loading state. Once resolved, the
// image itself still routes through Coil's SubcomposeAsyncImage/PagePreviewFetcher for the actual
// network fetch, disk cache, and source-header handling -- Coil's own error/retry affordance is wired
// to the same [onRetry] callback, so a transient image-byte failure and a URL-resolution failure both
// recover through one genuine re-resolution path.
@Composable
private fun PreviewPageContent(
    pageIndex: Int,
    mangaTitle: String,
    imageState: PreviewPageImageState?,
    onRetry: () -> Unit,
    onImageLoadFailed: (() -> Unit)? = null,
    zoomable: Boolean,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    var scale by remember(pageIndex) { mutableFloatStateOf(1f) }
    var offset by remember(pageIndex) { mutableStateOf(Offset.Zero) }
    val zoomModifier = if (zoomable) {
        Modifier.pointerInput(pageIndex) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 5f)
                offset = if (scale > 1f) offset + pan else Offset.Zero
            }
        }.graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y
        }
    } else {
        Modifier
    }
    when (imageState) {
        null, PreviewPageImageState.Loading -> {
            Box(modifier.then(zoomModifier), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }
        is PreviewPageImageState.Failed -> {
            Box(modifier.then(zoomModifier), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = bestVersionErrorText(imageState.reason),
                        color = Color.White,
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onRetry) {
                        Text(stringResource(KMR.strings.best_version_retry))
                    }
                }
            }
        }
        is PreviewPageImageState.ImageLoadFailed -> {
            Box(modifier.then(zoomModifier), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(KMR.strings.best_version_preview_page_failed),
                        color = Color.White,
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onRetry) {
                        Text(stringResource(KMR.strings.best_version_retry))
                    }
                }
            }
        }
        is PreviewPageImageState.Resolved -> {
            SubcomposeAsyncImage(
                model = imageState.preview.preview,
                contentDescription = stringResource(
                    KMR.strings.best_version_preview_page_content_description,
                    pageIndex + 1,
                    mangaTitle,
                ),
                modifier = modifier.then(zoomModifier),
                loading = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White)
                    }
                },
                error = {
                    LaunchedEffect(imageState) {
                        onImageLoadFailed?.invoke()
                    }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(KMR.strings.best_version_preview_page_failed),
                                color = Color.White,
                            )
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = {
                                // The error effect will usually have recorded this already; record
                                // synchronously too so an immediate tap cannot race past retry scope.
                                onImageLoadFailed?.invoke()
                                onRetry()
                            }) {
                                Text(stringResource(KMR.strings.best_version_retry))
                            }
                        }
                    }
                },
                success = { SubcomposeAsyncImageContent() },
                contentScale = contentScale,
            )
        }
    }
}
// KMK <--

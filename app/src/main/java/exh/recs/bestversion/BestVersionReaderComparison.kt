package exh.recs.bestversion

import androidx.compose.foundation.gestures.TransformableState
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import eu.kanade.domain.manga.model.readingMode
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.loader.PageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.util.system.DeviceUtil
import exh.recs.matching.MangaIdentityKey
import exh.util.defaultReaderType
import exh.util.mangaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import tachiyomi.domain.chapter.interactor.GetChapterByUrlAndMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import tachiyomi.presentation.core.i18n.stringResource as sharedStringResource

internal data class BestVersionTrialTarget(val manga: Manga, val chapter: SChapter) {
    val key = MangaIdentityKey(manga.source, manga.url)
    val selector = "${manga.id}:${chapter.url}"
}

@Composable
internal fun BestVersionReaderComparison(
    primary: BestVersionTrialTarget,
    alternatives: List<BestVersionTrialTarget>,
    sourceLabel: (Long) -> String,
    onDismiss: () -> Unit,
    onFullPreview: (BestVersionTrialTarget, Int) -> Unit,
    onRead: (BestVersionTrialTarget, Int) -> Unit,
    onMigrate: ((BestVersionTrialTarget) -> Unit)?,
    originKey: MangaIdentityKey?,
) {
    var partnerKey by rememberSaveable(primary.selector) { mutableStateOf<String?>(null) }
    var showingPartner by rememberSaveable(primary.selector) { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    val partner = alternatives.firstOrNull { it.selector == partnerKey } ?: alternatives.firstOrNull()
    val positions = remember(primary.selector) { mutableStateMapOf<String, Int>() }
    val context = LocalContext.current
    val allowSplit = remember(context) { !DeviceUtil.isLowRamDevice(context.applicationContext) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface {
            BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
                val split = allowSplit && maxWidth >= 720.dp && partner != null
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BestVersionComparisonHeader(
                        alternativeCount = alternatives.size,
                        split = split,
                        showingPartner = showingPartner,
                        onDismiss = onDismiss,
                        onChooseVersion = { picker = true },
                        onNextVersion = {
                            if (split || showingPartner) {
                                val current = alternatives.indexOfFirst { it.selector == partner?.selector }
                                partnerKey = alternatives[(current + 1) % alternatives.size].selector
                            }
                            showingPartner = true
                        },
                    )
                    if (!split && partner != null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !showingPartner,
                                onClick = { showingPartner = false },
                                label = { Text(sourceLabel(primary.manga.source)) },
                            )
                            FilterChip(
                                selected = showingPartner,
                                onClick = { showingPartner = true },
                                label = { Text(sourceLabel(partner.manga.source)) },
                            )
                        }
                    }
                    val visible = if (split) {
                        listOf(primary, requireNotNull(partner))
                    } else {
                        listOf(partner?.takeIf { showingPartner } ?: primary)
                    }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        visible.forEach { target ->
                            key(target.selector) {
                                BestVersionTrialPane(
                                    target = target,
                                    label = sourceLabel(target.manga.source),
                                    savedPage = positions[target.selector] ?: 0,
                                    onPageChange = { positions[target.selector] = it },
                                    onFullPreview = { index -> onFullPreview(target, index) },
                                    onRead = { page -> onRead(target, page) },
                                    onMigrate = onMigrate?.takeIf { target.key != originKey }?.let { migrate ->
                                        { migrate(target) }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (picker) {
        AlertDialog(
            onDismissRequest = { picker = false },
            title = { Text(stringResource(R.string.kmk_compare_choose_version)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    itemsIndexed(alternatives, key = { _, item -> item.selector }) { _, item ->
                        TextButton(
                            onClick = {
                                partnerKey = item.selector
                                showingPartner = true
                                picker = false
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BestVersionEditionCover(item.manga)
                                Column(Modifier.weight(1f)) {
                                    Text(sourceLabel(item.manga.source))
                                    Text(item.chapter.name, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { picker = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

@Composable
internal fun BestVersionComparisonHeader(
    alternativeCount: Int,
    split: Boolean,
    showingPartner: Boolean,
    onDismiss: () -> Unit,
    onChooseVersion: () -> Unit,
    onNextVersion: () -> Unit,
) {
    // KMK: outlined buttons with icons, so the three actions read as buttons and not as plain words
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(onClick = onDismiss) {
            Icon(
                Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = null,
                modifier = Modifier.padding(end = 8.dp),
            )
            Text(stringResource(R.string.kmk_compare_close))
        }
        if (alternativeCount > 0) {
            OutlinedButton(onClick = onChooseVersion) {
                Icon(
                    Icons.AutoMirrored.Outlined.List,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(stringResource(R.string.kmk_compare_choose_version))
            }
            if (alternativeCount > 1 || (!split && !showingPartner)) {
                FilledTonalButton(onClick = onNextVersion) {
                    Text(stringResource(R.string.kmk_compare_next_version))
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BestVersionTrialPane(
    target: BestVersionTrialTarget,
    label: String,
    savedPage: Int,
    onPageChange: (Int) -> Unit,
    onFullPreview: (Int) -> Unit,
    onRead: (Int) -> Unit,
    onMigrate: (() -> Unit)?,
    modifier: Modifier,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var pageDialog by remember { mutableStateOf(false) }
    var pageInput by remember { mutableStateOf("") }
    var destination by remember { mutableIntStateOf(-1) }
    val context = LocalContext.current.applicationContext
    val preferences = remember { Injekt.get<ReaderPreferences>() }
    val sourceManager = remember { Injekt.get<SourceManager>() }
    val display = remember(target.manga) {
        val manga = target.manga
        val readingMode = ReadingMode.fromPreference(manga.readingMode.toInt())
        val mode = when {
            readingMode != ReadingMode.DEFAULT -> readingMode.flagValue
            preferences.useAutoWebtoon.get() -> manga.defaultReaderType(
                manga.mangaType(sourceName = sourceManager.get(manga.source)?.name),
            ) ?: preferences.defaultReadingMode.get()
            else -> preferences.defaultReadingMode.get()
        }
        BestVersionReaderPreviewPolicy.resolve(mode, preferences.webtoonSidePadding.get())
    }
    val loaded by produceState<Result<ReaderChapter>?>(null, target.selector, attempt) {
        value = null
        var ownedChapter: ReaderChapter? = null
        try {
            val source = sourceManager.getOrStub(target.manga.source)
            val chapter = Injekt.get<GetChapterByUrlAndMangaId>().await(target.chapter.url, target.manga.id)
                ?: Chapter.create().copy(
                    mangaId = target.manga.id,
                    url = target.chapter.url,
                    name = target.chapter.name,
                    chapterNumber = target.chapter.chapter_number.toDouble(),
                    scanlator = target.chapter.scanlator,
                    dateUpload = target.chapter.date_upload,
                )
            val readerChapter = ReaderChapter(chapter).also {
                it.ref()
                ownedChapter = it
            }
            ChapterLoader(
                context = context,
                downloadManager = Injekt.get(),
                downloadProvider = Injekt.get(),
                manga = target.manga,
                source = source,
                sourceManager = sourceManager,
                readerPrefs = preferences,
                mergedReferences = emptyList(),
                mergedManga = null,
            ).loadChapter(readerChapter, savedPage)
            value = Result.success(readerChapter)
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            value = Result.failure(e)
        } finally {
            ownedChapter?.unref()
        }
    }
    val chapter = loaded?.getOrNull()
    val pages = chapter?.pages.orEmpty()
    val loader = chapter?.pageLoader
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(
            listOf(target.chapter.name, target.chapter.scanlator).filterNotNull().filter(String::isNotBlank).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val frame = Modifier.fillMaxSize().padding(horizontal = display.sidePaddingDp(maxWidth.value).dp)
            when {
                loaded == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                pages.isEmpty() || loader == null -> TextButton(
                    onClick = { attempt++ },
                    modifier = Modifier.align(Alignment.Center),
                ) { Text(stringResource(R.string.kmk_compare_retry_chapter)) }
                display.webtoonStyle -> {
                    val state = rememberLazyListState(initialFirstVisibleItemIndex = savedPage.coerceIn(pages.indices))
                    LaunchedEffect(state.firstVisibleItemIndex) { onPageChange(state.firstVisibleItemIndex) }
                    LaunchedEffect(destination) {
                        if (destination in pages.indices) state.scrollToItem(destination)
                        destination = -1
                    }
                    LazyColumn(frame, state) {
                        itemsIndexed(pages) { index, page ->
                            BestVersionTrialPage(loader, index, page, Modifier.fillMaxWidth().heightIn(min = 160.dp))
                        }
                    }
                }
                else -> {
                    val pager = rememberPagerState(initialPage = savedPage.coerceIn(pages.indices), pageCount = { pages.size })
                    LaunchedEffect(pager.currentPage) { onPageChange(pager.currentPage) }
                    LaunchedEffect(destination) {
                        if (destination in pages.indices) pager.scrollToPage(destination)
                        destination = -1
                    }
                    HorizontalPager(pager, frame) { index ->
                        BestVersionTrialPage(loader, index, pages[index], Modifier.fillMaxSize())
                    }
                }
            }
        }
        if (pages.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { destination = savedPage - 1 }, enabled = savedPage > 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, sharedStringResource(MR.strings.spen_previous_page))
                }
                TextButton(onClick = {
                    pageInput = (savedPage + 1).toString()
                    pageDialog = true
                }) {
                    Text(stringResource(R.string.kmk_compare_page_count, savedPage + 1, pages.size))
                }
                IconButton(onClick = { destination = savedPage + 1 }, enabled = savedPage < pages.lastIndex) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, sharedStringResource(MR.strings.spen_next_page))
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { onFullPreview(savedPage) }) { Text(stringResource(R.string.kmk_compare_full_preview)) }
            Button(onClick = { onRead(savedPage) }) { Text(stringResource(R.string.kmk_compare_read_named, target.chapter.name)) }
            if (onMigrate != null && pages.isNotEmpty()) {
                TextButton(onClick = onMigrate) { Text(stringResource(R.string.kmk_compare_copy_or_migrate)) }
            }
        }
    }
    if (pageDialog) {
        val pageNumber = pageInput.toIntOrNull()
        AlertDialog(
            onDismissRequest = { pageDialog = false },
            title = { Text(stringResource(R.string.kmk_compare_go_to_page)) },
            text = {
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { pageInput = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.kmk_compare_page_count, savedPage + 1, pages.size)) },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = pageNumber != null && pageNumber in 1..pages.size,
                    onClick = {
                        destination = requireNotNull(pageNumber) - 1
                        pageDialog = false
                    },
                ) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pageDialog = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun BestVersionTrialPage(
    loader: PageLoader,
    index: Int,
    page: ReaderPage,
    modifier: Modifier,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { _, zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        offset = if (scale > 1f) offset + pan else Offset.Zero
    }
    val context = LocalContext.current
    val status by page.statusFlow.collectAsState()
    LaunchedEffect(loader, page) { loader.loadPage(page) }
    Box(modifier, contentAlignment = Alignment.Center) {
        when (status) {
            is Page.State.Error -> TextButton(onClick = { loader.retryPage(page) }) {
                Text(stringResource(R.string.kmk_compare_retry_page, index + 1))
            }
            Page.State.Ready -> {
                val request = remember(page, status, attempt) {
                    ImageRequest.Builder(context)
                        .data(BestVersionReaderImage(page, attempt))
                        .allowHardware(false)
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .build()
                }
                SubcomposeAsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.kmk_compare_page_image, index + 1),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth()
                        .bestVersionPageZoom(transform) { scale > 1f }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                    loading = { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() } },
                    error = {
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.kmk_compare_retry_page, index + 1)) }
                    },
                    success = { SubcomposeAsyncImageContent() },
                )
                if (scale > 1f) {
                    TextButton(
                        onClick = {
                            scale = 1f
                            offset = Offset.Zero
                        },
                        modifier = Modifier.align(Alignment.BottomEnd),
                    ) { Text(stringResource(R.string.kmk_compare_fit_page)) }
                }
            }
            else -> CircularProgressIndicator()
        }
    }
}

/** Pinch zoom on a preview page. Until the page is zoomed, a one-finger drag scrolls the list or turns the page. */
internal fun Modifier.bestVersionPageZoom(state: TransformableState, zoomed: () -> Boolean): Modifier =
    transformable(state = state, canPan = { zoomed() }, lockRotationOnZoomPan = true)

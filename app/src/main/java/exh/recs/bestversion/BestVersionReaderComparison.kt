package exh.recs.bestversion

import androidx.compose.foundation.gestures.TransformableState
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Dimension
import coil3.size.Precision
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
    val chapterLabel = listOfNotNull(chapter.name, chapter.scanlator).filter(String::isNotBlank).joinToString(" · ")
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
    fun versionLabel(target: BestVersionTrialTarget): String =
        listOfNotNull(sourceLabel(target.manga.source), target.chapter.scanlator?.takeIf(String::isNotBlank)).joinToString(" · ")

    var partnerKey by rememberSaveable(primary.selector) { mutableStateOf<String?>(null) }
    var showingPartner by rememberSaveable(primary.selector) { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    val partner = alternatives.firstOrNull { it.selector == partnerKey } ?: alternatives.firstOrNull()
    // Each version keeps its page, zoom and sideways position while the reader switches between them.
    val strips = remember(primary.selector) { mutableMapOf<String, BestVersionStripState>() }
    val context = LocalContext.current
    val allowSplit = remember(context) { !DeviceUtil.isLowRamDevice(context.applicationContext) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface {
            BoxWithConstraints(Modifier.fillMaxSize().padding(vertical = 12.dp)) {
                val layout = bestVersionComparisonLayout(maxWidth - 24.dp, maxHeight, allowSplit && partner != null)
                val split = layout == BestVersionComparisonLayout.Split
                val compact = layout == BestVersionComparisonLayout.Compact
                val selected = partner?.takeIf { showingPartner } ?: primary
                val visible = if (split) listOf(primary, requireNotNull(partner)) else listOf(selected)
                Column(
                    modifier = Modifier.padding(horizontal = if (compact) 0.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
                ) {
                    if (compact) {
                        BestVersionCompactComparisonHeader(
                            source = sourceLabel(selected.manga.source),
                            chapter = selected.chapterLabel,
                            switchSource = partner?.let { versionLabel(if (showingPartner) primary else it) },
                            onDismiss = onDismiss,
                            onSwitchVersion = { showingPartner = !showingPartner },
                            onChooseVersion = if (alternatives.size > 1) {
                                { picker = true }
                            } else {
                                null
                            },
                        )
                    } else {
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
                                    label = { Text(versionLabel(primary)) },
                                )
                                FilterChip(
                                    selected = showingPartner,
                                    onClick = { showingPartner = true },
                                    label = { Text(versionLabel(partner)) },
                                )
                            }
                        }
                    }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        visible.forEach { target ->
                            key(target.selector) {
                                BestVersionTrialPane(
                                    target = target,
                                    label = sourceLabel(target.manga.source),
                                    compact = compact,
                                    strip = strips.getOrPut(target.selector) { BestVersionStripState() },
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
                                    Text(item.chapterLabel, style = MaterialTheme.typography.bodySmall)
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

internal enum class BestVersionComparisonLayout {
    Compact,
    Single,
    Split,
}

internal fun bestVersionComparisonLayout(width: Dp, height: Dp, canSplit: Boolean): BestVersionComparisonLayout =
    when {
        height < 480.dp || width < 600.dp -> BestVersionComparisonLayout.Compact
        canSplit && width >= 720.dp -> BestVersionComparisonLayout.Split
        else -> BestVersionComparisonLayout.Single
    }

@Composable
internal fun BestVersionCompactComparisonHeader(
    source: String,
    chapter: String,
    switchSource: String?,
    onDismiss: () -> Unit,
    onSwitchVersion: () -> Unit,
    onChooseVersion: (() -> Unit)?,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onDismiss) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.kmk_compare_close))
        }
        Column(Modifier.weight(1f)) {
            Text(source, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(chapter, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (switchSource != null) {
            IconButton(onClick = onSwitchVersion) {
                Icon(Icons.Outlined.SwapHoriz, stringResource(R.string.kmk_compare_switch_version, switchSource))
            }
        }
        if (onChooseVersion != null) {
            IconButton(onClick = onChooseVersion) {
                Icon(Icons.AutoMirrored.Outlined.List, stringResource(R.string.kmk_compare_choose_version))
            }
        }
    }
}

@Composable
internal fun BestVersionCompactComparisonActions(
    onFullPreview: () -> Unit,
    onRead: () -> Unit,
    onMigrate: (() -> Unit)?,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val buttonPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onFullPreview, modifier = Modifier.weight(1f), contentPadding = buttonPadding) {
            Text(stringResource(R.string.kmk_compare_full_preview))
        }
        Button(onClick = onRead, modifier = Modifier.weight(1f), contentPadding = buttonPadding) {
            Text(stringResource(R.string.kmk_compare_read))
        }
        if (onMigrate != null) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, sharedStringResource(MR.strings.label_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.kmk_compare_copy_or_migrate)) },
                        onClick = {
                            menuOpen = false
                            onMigrate()
                        },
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
    compact: Boolean,
    strip: BestVersionStripState,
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
    val savedPage = if (display.webtoonStyle) strip.page else strip.pagedPosition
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
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp)) {
        if (!compact) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(target.chapterLabel, style = MaterialTheme.typography.bodySmall)
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            when {
                loaded == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                pages.isEmpty() || loader == null -> TextButton(
                    onClick = { attempt++ },
                    modifier = Modifier.align(Alignment.Center),
                ) { Text(stringResource(R.string.kmk_compare_retry_chapter)) }
                display.webtoonStyle -> {
                    LaunchedEffect(compact, display) {
                        strip.sidePadding = if (compact) 0f else display.sidePaddingPercent / 100f
                    }
                    LaunchedEffect(destination) {
                        if (destination in pages.indices) strip.jumpTo(destination)
                        destination = -1
                    }
                    BestVersionComparisonStrip(strip, pages.size) { index, width ->
                        BestVersionStripPage(loader, index, pages[index], strip, width)
                    }
                }
                else -> {
                    val pager = rememberPagerState(initialPage = savedPage.coerceIn(pages.indices), pageCount = { pages.size })
                    LaunchedEffect(pager.currentPage) { strip.pagedPosition = pager.currentPage }
                    LaunchedEffect(destination) {
                        if (destination in pages.indices) pager.scrollToPage(destination)
                        destination = -1
                    }
                    HorizontalPager(pager, Modifier.fillMaxSize()) { index ->
                        if (compact) {
                            // Let tall pages use the phone's width. Vertical drags reveal the rest of the page.
                            BestVersionCompactPage {
                                BestVersionTrialPage(loader, index, pages[index], strip, Modifier.fillMaxWidth().heightIn(min = 160.dp))
                            }
                        } else {
                            BestVersionTrialPage(loader, index, pages[index], strip, Modifier.fillMaxSize(), fitWidth = false)
                        }
                    }
                }
            }
            // One button for the chapter, at its normal size over the pages.
            if (strip.zoomed) {
                FilledTonalButton(onClick = strip::fit, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                    Text(stringResource(R.string.kmk_compare_fit_page))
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
        val migrate = onMigrate?.takeIf { pages.isNotEmpty() }
        if (compact) {
            BestVersionCompactComparisonActions(
                onFullPreview = { onFullPreview(savedPage) },
                onRead = { onRead(savedPage) },
                onMigrate = migrate,
            )
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { onFullPreview(savedPage) }) { Text(stringResource(R.string.kmk_compare_full_preview)) }
                Button(onClick = { onRead(savedPage) }) { Text(stringResource(R.string.kmk_compare_read_named, target.chapter.name)) }
                if (migrate != null) {
                    TextButton(onClick = migrate) { Text(stringResource(R.string.kmk_compare_copy_or_migrate)) }
                }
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
internal fun BestVersionCompactPage(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { content() }
}

@Composable
private fun BestVersionTrialPage(
    loader: PageLoader,
    index: Int,
    page: ReaderPage,
    strip: BestVersionStripState,
    modifier: Modifier,
    fitWidth: Boolean = true,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var size by remember(page) { mutableStateOf(IntSize.Zero) }
    val transform = rememberTransformableState { centroid, factor, pan, _ ->
        strip.pagedZoom = strip.pagedZoom.within(size).transform(size, centroid, factor, pan)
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
                    contentScale = if (fitWidth) ContentScale.FillWidth else ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth()
                        .onSizeChanged { size = it }
                        .clipToBounds()
                        .bestVersionPageZoom(transform) { strip.pagedZoom.within(size).canPan(size, it) }
                        .graphicsLayer {
                            val zoom = strip.pagedZoom.within(size)
                            scaleX = zoom.scale
                            scaleY = zoom.scale
                            translationX = zoom.offset.x
                            translationY = zoom.offset.y
                        },
                    loading = { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() } },
                    error = {
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.kmk_compare_retry_page, index + 1)) }
                    },
                    success = { SubcomposeAsyncImageContent() },
                )
            }
            else -> CircularProgressIndicator()
        }
    }
}

/** One page of the continuous strip. The spinner and Retry keep their size and stay in the pane while it is zoomed. */
@Composable
private fun BestVersionStripPage(loader: PageLoader, index: Int, page: ReaderPage, strip: BestVersionStripState, width: Int) {
    var attempt by remember(page) { mutableIntStateOf(0) }
    val context = LocalContext.current
    val status by page.statusFlow.collectAsState()
    LaunchedEffect(loader, page) { loader.loadPage(page) }
    when (status) {
        is Page.State.Error -> TextButton(onClick = { loader.retryPage(page) }) {
            Text(stringResource(R.string.kmk_compare_retry_page, index + 1))
        }
        Page.State.Ready -> if (width > 0) {
            val request = remember(page, status, attempt, width) {
                ImageRequest.Builder(context)
                    .data(BestVersionReaderImage(page, attempt))
                    // Decoded for the pane, whatever the zoom was when the page came back on screen.
                    .size(Dimension(width), Dimension.Undefined)
                    .precision(Precision.INEXACT)
                    .allowHardware(false)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .build()
            }
            var shown by remember(request) { mutableStateOf<Boolean?>(null) }
            AsyncImage(
                model = request,
                contentDescription = stringResource(R.string.kmk_compare_page_image, index + 1),
                contentScale = ContentScale.FillBounds,
                onSuccess = {
                    val image = it.result.image
                    strip.onPageMeasured(index, image.height.toFloat() / image.width, width)
                    shown = true
                },
                onError = { shown = false },
                modifier = Modifier.stripImage(strip, index),
            )
            when (shown) {
                null -> CircularProgressIndicator()
                false -> TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.kmk_compare_retry_page, index + 1)) }
                true -> Unit
            }
        }
        else -> CircularProgressIndicator()
    }
}

/** Pinch zoom on a preview page. Until the page is zoomed, a one-finger drag scrolls the list or turns the page. */
internal fun Modifier.bestVersionPageZoom(state: TransformableState, canPan: (Offset) -> Boolean): Modifier =
    transformable(state = state, canPan = canPan, lockRotationOnZoomPan = true)

/** Keep the point under the fingers stationary and hand vertical drags at the edge back to the list. */
internal data class ComparisonZoom(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    fun transform(size: IntSize, centroid: Offset, factor: Float, pan: Offset): ComparisonZoom {
        if (size.width == 0 || size.height == 0) return this
        val next = (scale * factor).coerceIn(1f, 5f)
        if (next == 1f) return ComparisonZoom()
        val center = Offset(size.width / 2f, size.height / 2f)
        val anchor = if (centroid != Offset.Unspecified) centroid - center else Offset.Zero
        val moved = anchor + (offset - anchor) * (next / scale) + pan
        val limit = center * (next - 1f)
        return ComparisonZoom(
            next,
            Offset(moved.x.coerceIn(-limit.x, limit.x), moved.y.coerceIn(-limit.y, limit.y)),
        )
    }

    /** The same zoom on a page of another size, kept inside that page. */
    fun within(size: IntSize): ComparisonZoom {
        val limitX = size.width / 2f * (scale - 1f)
        val limitY = size.height / 2f * (scale - 1f)
        return copy(offset = Offset(offset.x.coerceIn(-limitX, limitX), offset.y.coerceIn(-limitY, limitY)))
    }

    fun canPan(size: IntSize, delta: Offset): Boolean {
        if (scale <= 1f) return false
        if (kotlin.math.abs(delta.x) > kotlin.math.abs(delta.y)) return true
        val limit = size.height / 2f * (scale - 1f)
        return if (delta.y > 0) offset.y < limit else offset.y > -limit
    }
}

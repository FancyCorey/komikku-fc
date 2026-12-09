package exh.recs.bestversion

import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.ImageRequest
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import exh.recs.matching.MangaIdentityKey
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException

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
    onRead: (BestVersionTrialTarget) -> Unit,
) {
    var partnerKey by rememberSaveable(primary.selector) { mutableStateOf<String?>(null) }
    var showingPartner by rememberSaveable(primary.selector) { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    val partner = alternatives.firstOrNull { it.selector == partnerKey }
    val pages = remember(primary.selector) { mutableStateMapOf<String, Result<List<Page>>>() }
    val positions = remember(primary.selector) { mutableStateMapOf<String, Int>() }
    val preferences = remember { Injekt.get<ReaderPreferences>() }
    val display = remember {
        BestVersionReaderPreviewPolicy.resolve(
            preferences.defaultReadingMode.get(),
            preferences.webtoonSidePadding.get(),
        )
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface {
            BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
                val split = maxWidth >= 720.dp && partner != null
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.kmk_compare_close)) }
                        if (alternatives.isNotEmpty()) {
                            TextButton(onClick = { picker = true }) {
                                Text(
                                    stringResource(
                                        if (partner == null) R.string.kmk_compare_with else R.string.kmk_compare_change,
                                    ),
                                )
                            }
                        }
                    }
                    if (!split && partner != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                    pageList = pages[target.selector],
                                    onPages = { pages[target.selector] = it },
                                    onPageChange = { positions[target.selector] = it },
                                    display = display,
                                    onFullPreview = { index -> onFullPreview(target, index) },
                                    onRead = { onRead(target) },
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
            title = { Text(stringResource(R.string.kmk_compare_with)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    itemsIndexed(alternatives, key = { _, item -> item.selector }) { _, item ->
                        TextButton(
                            onClick = {
                                if (partnerKey != item.selector) {
                                    partnerKey?.let { previous ->
                                        pages.remove(previous)
                                        positions.remove(previous)
                                    }
                                }
                                partnerKey = item.selector
                                showingPartner = true
                                picker = false
                            },
                        ) {
                            Column {
                                Text(sourceLabel(item.manga.source))
                                Text(item.chapter.name, style = MaterialTheme.typography.bodySmall)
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
private fun BestVersionTrialPane(
    target: BestVersionTrialTarget,
    label: String,
    savedPage: Int,
    pageList: Result<List<Page>>?,
    onPages: (Result<List<Page>>) -> Unit,
    onPageChange: (Int) -> Unit,
    display: BestVersionReaderPreviewPolicy.Display,
    onFullPreview: (Int) -> Unit,
    onRead: () -> Unit,
    modifier: Modifier,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var pageDialog by remember { mutableStateOf(false) }
    var pageInput by remember { mutableStateOf("") }
    var destination by remember { mutableIntStateOf(-1) }
    val source = remember(target.key) { Injekt.get<SourceManager>().get(target.manga.source) as? HttpSource }
    LaunchedEffect(target.selector, attempt) {
        if (pageList == null || attempt > 0) {
            onPages(
                if (source == null) {
                    Result.failure(IOException("Source unavailable"))
                } else {
                    withTimeoutOrNull(15000) {
                        SourceRuntime.run(source, SourceRuntimeOperation.PageList) { getPageList(target.chapter) }
                    } ?: Result.failure(IOException("Chapter page list timed out"))
                },
            )
        }
    }
    val pages = pageList?.getOrNull().orEmpty()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(
            listOf(target.chapter.name, target.chapter.scanlator).filterNotNull().filter(String::isNotBlank).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val frame = Modifier.fillMaxSize().padding(horizontal = display.sidePaddingDp(maxWidth.value).dp)
            when {
                pageList == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                pages.isEmpty() -> TextButton(
                    onClick = { attempt++ },
                    modifier = Modifier.align(Alignment.Center),
                ) { Text(stringResource(R.string.kmk_compare_retry_chapter)) }
                source != null && display.webtoonStyle -> {
                    val state = rememberLazyListState(initialFirstVisibleItemIndex = savedPage.coerceIn(pages.indices))
                    LaunchedEffect(state.firstVisibleItemIndex) { onPageChange(state.firstVisibleItemIndex) }
                    LaunchedEffect(destination) {
                        if (destination in pages.indices) state.scrollToItem(destination)
                        destination = -1
                    }
                    LazyColumn(frame, state) {
                        itemsIndexed(pages) { index, page ->
                            BestVersionTrialPage(source, target.chapter, index, page, Modifier.fillMaxWidth().heightIn(min = 160.dp))
                        }
                    }
                }
                source != null -> {
                    val pager = rememberPagerState(initialPage = savedPage.coerceIn(pages.indices), pageCount = { pages.size })
                    LaunchedEffect(pager.currentPage) { onPageChange(pager.currentPage) }
                    LaunchedEffect(destination) {
                        if (destination in pages.indices) pager.scrollToPage(destination)
                        destination = -1
                    }
                    HorizontalPager(pager, frame) { index ->
                        BestVersionTrialPage(source, target.chapter, index, pages[index], Modifier.fillMaxSize())
                    }
                }
            }
        }
        if (pages.isNotEmpty()) {
            Text(stringResource(R.string.kmk_compare_page_count, savedPage + 1, pages.size))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (pages.isNotEmpty()) {
                TextButton(onClick = {
                    pageInput = (savedPage + 1).toString()
                    pageDialog = true
                }) {
                    Text(stringResource(R.string.kmk_compare_go_to_page))
                }
            }
            TextButton(onClick = { onFullPreview(savedPage) }) { Text(stringResource(R.string.kmk_compare_full_preview)) }
            Button(onClick = onRead) { Text(stringResource(R.string.kmk_compare_read_named, target.chapter.name)) }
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
    source: HttpSource,
    chapter: SChapter,
    index: Int,
    page: Page,
    modifier: Modifier,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val context = LocalContext.current
    val url by produceState<Result<BestVersionReaderImage>?>(null, page, attempt) {
        value = null
        value = withTimeoutOrNull(15000) {
            SourceRuntime.run(source, SourceRuntimeOperation.ImageUrl) {
                val current = if (attempt == 0) {
                    page
                } else {
                    (this as HttpSource).getPageList(chapter).getOrNull(index) ?: throw IOException("Page unavailable")
                }
                val address = current.imageUrl?.takeIf(String::isNotBlank) ?: (this as HttpSource).getImageUrl(current)
                BestVersionReaderImage(source.id, current.index, current.url, address)
            }
        } ?: Result.failure(IOException("Page image timed out"))
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = url?.getOrNull()
        when {
            url == null -> CircularProgressIndicator()
            image == null -> TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.kmk_compare_retry_page, index + 1)) }
            else -> {
                val request = remember(image, attempt) {
                    ImageRequest.Builder(context)
                        .data(image)
                        .memoryCacheKey("best-version:${image.sourceId}:${image.imageUrl}:${image.index}:$attempt")
                        .build()
                }
                SubcomposeAsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.kmk_compare_page_image, index + 1),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth()
                        .pointerInput(index) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                offset = if (scale > 1f) offset + pan else Offset.Zero
                            }
                        }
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
        }
    }
}

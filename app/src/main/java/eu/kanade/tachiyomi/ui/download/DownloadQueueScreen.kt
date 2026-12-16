package eu.kanade.tachiyomi.ui.download

import android.view.LayoutInflater
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.DropdownMenu
import eu.kanade.presentation.components.NestedMenuItem
import eu.kanade.presentation.theme.colorscheme.AndroidViewColorScheme
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.databinding.DownloadListBinding
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.Pill
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import kotlin.math.roundToInt
import androidx.compose.ui.res.pluralStringResource as androidPluralStringResource
import androidx.compose.ui.res.stringResource as androidStringResource

object DownloadQueueScreen : Screen() {
    @Suppress("unused")
    private fun readResolve(): Any = DownloadQueueScreen

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val sheet = LocalDownloadQueueSheetActions.current
        val closeQueue: () -> Unit = sheet?.close ?: { navigator.pop() }
        val screenModel = rememberScreenModel { DownloadQueueScreenModel() }
        SideEffect {
            screenModel.onOpenManga = sheet?.openManga ?: { navigator.push(MangaScreen(it)) }
        }
        DisposableEffect(screenModel) {
            onDispose { screenModel.onOpenManga = null }
        }
        var queueRestoring by remember { mutableStateOf(true) }
        LaunchedEffect(screenModel) {
            screenModel.awaitQueueRestore()
            queueRestoring = false
        }
        val pendingCancellation by screenModel.pendingCancellation.collectAsState()
        pendingCancellation?.let { downloads ->
            AlertDialog(
                onDismissRequest = screenModel::dismissCancellation,
                title = { Text(androidStringResource(R.string.kmk_download_cancel_title)) },
                text = {
                    val count = downloads.size
                    Text(androidPluralStringResource(R.plurals.kmk_download_cancel_confirm, count, count))
                },
                confirmButton = {
                    TextButton(onClick = screenModel::confirmCancellation) {
                        Text(androidStringResource(R.string.kmk_download_cancel_confirm_action))
                    }
                },
                dismissButton = {
                    TextButton(onClick = screenModel::dismissCancellation) {
                        Text(androidStringResource(R.string.kmk_download_keep))
                    }
                },
            )
        }
        var showCleanup by rememberSaveable { mutableStateOf(false) }
        if (showCleanup) {
            DownloadCleanupDialog(
                onDismiss = { showCleanup = false },
                onDeleteRead = {
                    showCleanup = false
                    screenModel.startReadChapterCleanup()
                },
                onDeleteOutsideLibrary = {
                    showCleanup = false
                    screenModel.startOutsideLibraryCleanup()
                },
            )
        }
        val downloadList by screenModel.state.collectAsState()
        val downloadCount by remember {
            derivedStateOf { downloadList.sumOf { it.subItems.size } }
        }

        val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
        var fabExpanded by remember { mutableStateOf(true) }
        val nestedScrollConnection = remember {
            // All this lines just for fab state :/
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    fabExpanded = available.y >= 0
                    return scrollBehavior.nestedScrollConnection.onPreScroll(available, source)
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    return scrollBehavior.nestedScrollConnection.onPostScroll(consumed, available, source)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    return scrollBehavior.nestedScrollConnection.onPreFling(available)
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    return scrollBehavior.nestedScrollConnection.onPostFling(consumed, available)
                }
            }
        }

        Scaffold(
            topBar = {
                Column {
                    AppBar(
                        titleContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val largeText = LocalDensity.current.fontScale > 1.3f
                                Text(
                                    text = if (largeText) {
                                        androidStringResource(R.string.kmk_queue_short)
                                    } else {
                                        stringResource(MR.strings.label_download_queue)
                                    },
                                    style = if (largeText) MaterialTheme.typography.titleMedium else androidx.compose.material3.LocalTextStyle.current,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f, false),
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (downloadCount > 0) {
                                    val pillAlpha = if (isSystemInDarkTheme()) 0.12f else 0.08f
                                    Pill(
                                        text = "$downloadCount",
                                        modifier = Modifier.padding(start = 4.dp),
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = pillAlpha),
                                        fontSize = 14.sp,
                                    )
                                }
                            }
                        },
                        navigateUp = closeQueue,
                        actions = {
                            if (downloadList.isNotEmpty()) {
                                var sortExpanded by remember { mutableStateOf(false) }
                                val onDismissRequest = { sortExpanded = false }
                                DropdownMenu(
                                    expanded = sortExpanded,
                                    onDismissRequest = onDismissRequest,
                                ) {
                                    NestedMenuItem(
                                        text = { Text(text = stringResource(MR.strings.action_order_by_upload_date)) },
                                        children = { closeMenu ->
                                            DropdownMenuItem(
                                                text = { Text(text = stringResource(MR.strings.action_newest)) },
                                                onClick = {
                                                    screenModel.reorderQueue(
                                                        { it.download.chapter.dateUpload },
                                                        true,
                                                    )
                                                    closeMenu()
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(text = stringResource(MR.strings.action_oldest)) },
                                                onClick = {
                                                    screenModel.reorderQueue(
                                                        { it.download.chapter.dateUpload },
                                                        false,
                                                    )
                                                    closeMenu()
                                                },
                                            )
                                        },
                                    )
                                    NestedMenuItem(
                                        text = { Text(text = stringResource(MR.strings.action_order_by_chapter_number)) },
                                        children = { closeMenu ->
                                            DropdownMenuItem(
                                                text = { Text(text = stringResource(MR.strings.action_asc)) },
                                                onClick = {
                                                    screenModel.reorderQueue(
                                                        { it.download.chapter.chapterNumber },
                                                        false,
                                                    )
                                                    closeMenu()
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(text = stringResource(MR.strings.action_desc)) },
                                                onClick = {
                                                    screenModel.reorderQueue(
                                                        { it.download.chapter.chapterNumber },
                                                        true,
                                                    )
                                                    closeMenu()
                                                },
                                            )
                                        },
                                    )
                                }

                                AppBarActions(
                                    persistentListOf(
                                        AppBar.Action(
                                            title = stringResource(MR.strings.action_sort),
                                            icon = Icons.AutoMirrored.Outlined.Sort,
                                            onClick = { sortExpanded = true },
                                        ),
                                        AppBar.OverflowAction(
                                            title = stringResource(MR.strings.action_cancel_all),
                                            onClick = screenModel::confirmClearQueue,
                                        ),
                                    ),
                                )
                            }
                        },
                        scrollBehavior = scrollBehavior,
                    )
                    TextButton(
                        onClick = { showCleanup = true },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Text(androidStringResource(R.string.kmk_download_cleanup_open))
                    }
                }
            },
            floatingActionButton = {
                val isRunning by screenModel.isDownloaderRunning.collectAsState()
                SmallExtendedFloatingActionButton(
                    text = {
                        val id = if (isRunning) {
                            MR.strings.action_pause
                        } else {
                            MR.strings.action_resume
                        }
                        Text(text = stringResource(id))
                    },
                    icon = {
                        val icon = if (isRunning) {
                            Icons.Outlined.Pause
                        } else {
                            Icons.Filled.PlayArrow
                        }
                        Icon(imageVector = icon, contentDescription = null)
                    },
                    onClick = {
                        if (isRunning) {
                            screenModel.pauseDownloads()
                        } else {
                            screenModel.startDownloads()
                        }
                    },
                    expanded = fabExpanded,
                    modifier = Modifier.animateFloatingActionButton(
                        visible = downloadList.isNotEmpty(),
                        alignment = Alignment.BottomEnd,
                    ),
                )
            },
        ) { contentPadding ->
            if (queueRestoring && downloadList.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(contentPadding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                return@Scaffold
            }
            if (downloadList.isEmpty()) {
                EmptyScreen(
                    message = androidStringResource(R.string.kmk_download_queue_empty),
                    modifier = Modifier.padding(contentPadding),
                )
                return@Scaffold
            }

            val density = LocalDensity.current
            val layoutDirection = LocalLayoutDirection.current
            val left = with(density) { contentPadding.calculateLeftPadding(layoutDirection).toPx().roundToInt() }
            val top = with(density) { contentPadding.calculateTopPadding().toPx().roundToInt() }
            val right = with(density) { contentPadding.calculateRightPadding(layoutDirection).toPx().roundToInt() }
            val bottom = with(density) { contentPadding.calculateBottomPadding().toPx().roundToInt() }

            // KMK -->
            val colorScheme = AndroidViewColorScheme(MaterialTheme.colorScheme)
            // KMK <--

            Box(modifier = Modifier.nestedScroll(nestedScrollConnection)) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = { context ->
                        val binding = DownloadListBinding.inflate(LayoutInflater.from(context))
                        screenModel.controllerBinding = binding
                        screenModel.adapter = DownloadAdapter(
                            screenModel.listener,
                            colorScheme,
                        )
                        binding.root.adapter = screenModel.adapter
                        screenModel.adapter?.apply {
                            isHandleDragEnabled = true
                            isSwipeEnabled = true
                            itemTouchHelperCallback.setSwipeFlags(
                                androidx.recyclerview.widget.ItemTouchHelper.LEFT or androidx.recyclerview.widget.ItemTouchHelper.RIGHT,
                            )
                        }
                        binding.root.layoutManager = LinearLayoutManager(context)
                        ViewCompat.setNestedScrollingEnabled(binding.root, true)
                        binding.root
                    },
                    onRelease = { view ->
                        if (screenModel.controllerBinding?.root === view) screenModel.releaseView()
                        view.adapter = null
                    },
                    update = { view ->
                        view
                            .updatePadding(
                                left = left,
                                top = top,
                                right = right,
                                bottom = bottom,
                            )

                        screenModel.adapter?.updateDataSet(downloadList)
                    },
                )
                ObserveDownloadQueue(screenModel)
            }
        }
    }
}

/** Collect only while the nonempty queue and its Android view are on screen. */
@Composable
internal fun ObserveDownloadQueue(screenModel: DownloadQueueScreenModel) {
    LaunchedEffect(screenModel) {
        launch { screenModel.getDownloadStatusFlow().collect(screenModel::onStatusChange) }
        launch { screenModel.getDownloadProgressFlow().collect(screenModel::onUpdateDownloadedPages) }
    }
}

@Composable
internal fun DownloadCleanupDialog(
    onDismiss: () -> Unit,
    onDeleteRead: () -> Unit,
    onDeleteOutsideLibrary: () -> Unit,
) {
    var readOnly by rememberSaveable { mutableStateOf<Boolean?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(androidStringResource(R.string.kmk_download_cleanup_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                listOf(
                    true to R.string.kmk_download_cleanup_read,
                    false to R.string.kmk_download_cleanup_outside,
                ).forEach { (read, label) ->
                    ListItem(
                        colors = androidx.compose.material3.ListItemDefaults.colors(
                            containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        ),
                        leadingContent = { RadioButton(selected = readOnly == read, onClick = null) },
                        modifier = Modifier.selectable(
                            selected = readOnly == read,
                            role = Role.RadioButton,
                            onClick = { readOnly = read },
                        ),
                    ) { Text(androidStringResource(label)) }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_cancel)) }
        },
        confirmButton = {
            TextButton(
                enabled = readOnly != null,
                onClick = {
                    when (readOnly) {
                        true -> onDeleteRead()
                        false -> onDeleteOutsideLibrary()
                        null -> Unit
                    }
                },
            ) { Text(stringResource(MR.strings.action_delete)) }
        },
    )
}

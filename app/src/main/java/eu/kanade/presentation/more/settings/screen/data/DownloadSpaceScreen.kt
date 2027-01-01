package eu.kanade.presentation.more.settings.screen.data

import android.content.Context
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.ClearDataConfirmationDialog
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadSizes
import eu.kanade.tachiyomi.data.download.DownloadSpaceDeletion
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.manga.interactor.GetAllManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.ScrollbarLazyColumn
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.util.plus
import tachiyomi.presentation.core.util.secondaryItemAlpha
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import tachiyomi.core.common.i18n.stringResource as contextStringResource

/** KMK: downloads by manga, largest first, to find what to clear when the device is full. */
class DownloadSpaceScreen : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            val app = context.applicationContext
            DownloadSpaceScreenModel(app, DownloadSizes(app, Injekt.get(), Injekt.get(), Injekt.get()))
        }
        val state by screenModel.state.collectAsState()
        DownloadSpaceContent(
            state = state,
            navigateUp = navigator::pop,
            onOpen = { navigator.push(MangaScreen(it.id)) },
            onCheckDelete = screenModel::checkDelete,
            onCancelDelete = screenModel::cancelDelete,
            onConfirmDelete = screenModel::delete,
        )
    }
}

@Composable
internal fun DownloadSpaceContent(
    state: DownloadSpaceScreenModel.State,
    navigateUp: () -> Unit,
    onOpen: (Manga) -> Unit,
    onCheckDelete: (Manga) -> Unit,
    onCancelDelete: () -> Unit = {},
    onConfirmDelete: (DownloadSpaceDeletion) -> Unit = {},
) {
    val context = LocalContext.current
    val hideSourceNames = rememberEvaluationModeEnabled()
    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)

    state.deletion?.let { plan ->
        val openManga = {
            onCancelDelete()
            onOpen(plan.manga)
        }
        if (plan.files.isEmpty() && plan.skippedDocumentFolders) {
            AlertDialog(
                onDismissRequest = onCancelDelete,
                title = { Text(stringResource(KMR.strings.outside_cleanup_nothing)) },
                text = { Text(stringResource(KMR.strings.download_space_document_folders_kept)) },
                dismissButton = { TextButton(onClick = onCancelDelete) { Text(stringResource(MR.strings.action_cancel)) } },
                confirmButton = { TextButton(onClick = openManga) { Text(stringResource(KMR.strings.group_open_manga)) } },
            )
        } else {
            ClearDataConfirmationDialog(
                title = stringResource(KMR.strings.download_space_delete_title),
                message = stringResource(KMR.strings.download_space_delete_message, plan.manga.title, size(plan.bytes)),
                confirmLabel = stringResource(MR.strings.action_delete),
                onDismissRequest = onCancelDelete,
                onClear = { onConfirmDelete(plan) },
                scopeOption = {
                    Text(stringResource(KMR.strings.outside_cleanup_permanent))
                    if (plan.skippedDocumentFolders) {
                        Text(stringResource(KMR.strings.download_space_document_folders_kept))
                        TextButton(onClick = openManga) { Text(stringResource(KMR.strings.group_open_manga)) }
                    }
                },
            )
        }
    }

    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(KMR.strings.download_space_title),
                subtitle = size(state.items.sumOf { it.bytes }).takeIf { state.items.isNotEmpty() },
                navigateUp = navigateUp,
                scrollBehavior = it,
            )
        },
    ) { contentPadding ->
        if (state.progress == null && state.items.isEmpty()) {
            EmptyScreen(MR.strings.information_no_downloads, modifier = Modifier.padding(contentPadding))
            return@Scaffold
        }
        ScrollbarLazyColumn(contentPadding = contentPadding + PaddingValues(vertical = MaterialTheme.padding.small)) {
            if (state.progress != null) {
                item(key = "progress") {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth().padding(MaterialTheme.padding.medium),
                    )
                }
            }
            items(state.items, key = { it.manga.id }) { item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .animateItem()
                        .clickable { onOpen(item.manga) }
                        .padding(start = MaterialTheme.padding.medium, end = MaterialTheme.padding.small),
                ) {
                    Column(modifier = Modifier.weight(1f).padding(vertical = MaterialTheme.padding.small)) {
                        Text(
                            text = item.manga.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        val source = if (hideSourceNames) EvaluationModeFormatter.sourceLabel(item.manga.source) else item.sourceName
                        Text(
                            text = "${size(item.bytes)} · $source",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.secondaryItemAlpha(),
                        )
                    }
                    IconButton(
                        enabled = !state.checkingDeletion,
                        onClick = { onCheckDelete(item.manga) },
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = stringResource(MR.strings.action_delete))
                    }
                }
            }
        }
    }
}

internal class DownloadSpaceScreenModel(
    private val context: Context,
    private val sizes: DownloadSizes,
    private val getAllManga: GetAllManga = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
) : StateScreenModel<DownloadSpaceScreenModel.State>(State()) {

    init {
        screenModelScope.launchIO {
            downloadManager.awaitDownloadsListed()
            val all = getAllManga.await().filter { downloadManager.getDownloadCount(it) > 0 }
            val items = mutableListOf<Item>()
            all.forEachIndexed { index, manga ->
                ensureActive()
                val bytes = sizes.sizeOf(manga)
                if (bytes > 0) items += Item(manga, sourceManager.getOrStub(manga.source).name, bytes)
                // Sorting at the end keeps rows from jumping around while someone reads them
                mutableState.update { it.copy(progress = (index + 1f) / all.size) }
            }
            mutableState.value = State(progress = null, items = items.sortedByDescending { it.bytes }.toImmutableList())
        }
    }

    fun checkDelete(manga: Manga) {
        if (state.value.checkingDeletion) return
        mutableState.update { it.copy(checkingDeletion = true) }
        val started = downloadManager.startCleanup({ downloadManager.prepareDownloadSpaceDeletion(manga) }) { result ->
            val plan = result.getOrNull()?.takeIf { it.files.isNotEmpty() || it.skippedDocumentFolders }
            mutableState.update { it.copy(checkingDeletion = false, deletion = plan) }
            if (plan == null) {
                val message = if (result.isFailure) {
                    context.contextStringResource(KMR.strings.outside_cleanup_failed)
                } else {
                    context.getString(R.string.kmk_cleanup_result, 0, 0)
                }
                showMessage(message)
            }
        }
        if (!started) {
            mutableState.update { it.copy(checkingDeletion = false) }
            showMessage(context.getString(R.string.kmk_download_cleanup_in_progress))
        }
    }

    fun cancelDelete() = mutableState.update { it.copy(deletion = null) }

    fun delete(plan: DownloadSpaceDeletion) {
        val started = downloadManager.startCleanup({ downloadManager.deleteDownloadSpaceDownloads(plan) }) { result ->
            val message = result.fold(
                onSuccess = { counts ->
                    val text = if (counts.incomplete) R.string.kmk_cleanup_partial else R.string.kmk_cleanup_result
                    val summary = context.getString(text, counts.downloads, counts.titles)
                    if (counts.retainedDirectory) {
                        "$summary\n${context.contextStringResource(KMR.strings.download_space_partial_folder_kept)}"
                    } else {
                        summary
                    }
                },
                onFailure = { context.getString(R.string.kmk_download_cleanup_failed) },
            )
            showMessage(message)
            screenModelScope.launchIO {
                val left = try {
                    downloadManager.awaitDownloadsListed()
                    sizes.sizeOf(plan.manga)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return@launchIO
                }
                mutableState.update { state ->
                    val items = state.items.mapNotNull {
                        if (it.manga.id != plan.manga.id) it else it.copy(bytes = left).takeIf { left > 0 }
                    }
                    state.copy(items = items.sortedByDescending { it.bytes }.toImmutableList())
                }
            }
        }
        if (!started) showMessage(context.getString(R.string.kmk_download_cleanup_in_progress))
    }

    private fun showMessage(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    data class Item(val manga: Manga, val sourceName: String, val bytes: Long)

    /** @param progress from 0 to 1, or null when every size is known. */
    data class State(
        val progress: Float? = 0f,
        val items: ImmutableList<Item> = persistentListOf(),
        val checkingDeletion: Boolean = false,
        val deletion: DownloadSpaceDeletion? = null,
    )
}

package exh.recs

// KMK -->
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.components.MangaItem
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.SafArtifactCleanupDialog
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.util.export.SafArtifactOutcome
import eu.kanade.tachiyomi.util.export.SafExportCoordinator
import eu.kanade.tachiyomi.util.system.toast
import exh.recs.share.RecommendationBundleExporter
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class TopPicksScreen(
    private val mangaIds: ArrayList<Long>,
    private val isPartial: Boolean = false,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val screenModel = rememberScreenModel { TopPicksScreenModel(mangaIds) }
        val rawState by screenModel.state.collectAsState()
        val (exclusionRead, retryExclusions) = rememberForYouCandidateExclusions()
        val exclusions = exclusionRead.keys
        val state = remember(rawState, exclusions) {
            rawState.copy(
                mangas = exclusions?.let { keys ->
                    rawState.mangas.filterNot { MangaTasteKey(it.source, it.url) in keys }
                }.orEmpty(),
                isLoading = rawState.isLoading || exclusions == null,
            )
        }

        // KMK --> v0.7.5: export Top Picks as JSON bundle
        // input snapshotted at the moment the
        // export is requested (before the picker even opens), not re-read from live state after the
        // picker returns -- the manga list backing the export cannot change out from under a bundle
        // that may already be mid-write. The SAF document lifecycle (register-before-write, retain on
        // empty/failed/cancelled, exact-Uri-only cleanup) is owned by SafExportCoordinator.
        // the
        // coordinator now lives on TopPicksScreenModel (screenModelScope-owned), not `remember`ed in
        // this Composable, so navigation/recomposition of this screen alone cannot destroy a retained
        // cleanup offer for as long as the screen stays on the back stack.
        // The operation is reserved
        // at the export-click, before the picker launches -- see the export action's onClick below.
        var pendingOperationId by rememberSaveable { mutableStateOf<String?>(null) }
        val cleanupOffer by screenModel.exportCoordinator.cleanupOffer.collectAsState()
        val exportLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            val operationId = pendingOperationId
            pendingOperationId = null
            if (operationId == null || !screenModel.exportCoordinator.ownsReservation(operationId)) {
                if (uri != null) context.toast(eu.kanade.tachiyomi.R.string.kmk_export_picker_expired)
                return@rememberLauncherForActivityResult
            }
            val snapshot = screenModel.mangasToExport
            screenModel.mangasToExport = null
            if (uri == null) {
                screenModel.exportCoordinator.cancelReservation(operationId)
                return@rememberLauncherForActivityResult
            }
            if (!screenModel.exportTopPicks(context, operationId, uri, snapshot)) {
                context.toast(eu.kanade.tachiyomi.R.string.kmk_export_picker_expired)
            }
        }
        // KMK <--

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.rec_top_picks_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                    // KMK --> v0.7.5: export action
                    actions = {
                        AppBarActions(
                            persistentListOf(
                                AppBar.Action(
                                    title = stringResource(KMR.strings.rec_bundle_export_top_picks),
                                    icon = Icons.Outlined.Share,
                                    onClick = {
                                        if (state.mangas.isNotEmpty()) {
                                            val operationId = screenModel.exportCoordinator.beginOperation()
                                            if (operationId == null) {
                                                scope.launch { withUIContext { context.toast(KMR.strings.saf_export_operation_pending) } }
                                            } else {
                                                screenModel.mangasToExport = state.mangas
                                                pendingOperationId = operationId
                                                val launched = screenModel.exportCoordinator.launchPicker(
                                                    operationId = operationId,
                                                    clearPending = {
                                                        pendingOperationId = null
                                                        screenModel.mangasToExport = null
                                                    },
                                                ) { exportLauncher.launch("kmk_top_picks.json") }
                                                if (!launched) {
                                                    context.toast(eu.kanade.tachiyomi.R.string.kmk_export_picker_launch_failed)
                                                }
                                            }
                                        } else {
                                            scope.launch { withUIContext { context.toast(KMR.strings.rec_bundle_export_empty) } }
                                        }
                                    },
                                ),
                            ),
                        )
                    },
                    // KMK <--
                )
            },
        ) { contentPadding ->
            when {
                exclusions == null -> ForYouExclusionStatus(exclusionRead, retryExclusions, Modifier.padding(contentPadding))
                state.isLoading -> Box(
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
                state.mangas.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(KMR.strings.rec_top_picks_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(96.dp + MaterialTheme.padding.small),
                    contentPadding = contentPadding,
                    // KMK
                    cacheWindow = CoverGridCacheWindow,
                ) {
                    if (isPartial) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                text = stringResource(KMR.strings.rec_top_picks_partial),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = MaterialTheme.padding.medium,
                                        vertical = MaterialTheme.padding.small,
                                    ),
                            )
                        }
                    }
                    items(state.mangas, key = { it.id }) { manga ->
                        MangaItem(
                            title = manga.title,
                            cover = manga.asMangaCover(),
                            isFavorite = manga.favorite,
                            onClick = { navigator.push(MangaScreen(manga.id, true)) },
                            onLongClick = { navigator.push(MangaScreen(manga.id, true)) },
                        )
                    }
                }
            }
        }

        // Exact-Uri-only Remove/Keep
        // cleanup, offered for every outcome (not only success) -- see SafExportCoordinator.
        cleanupOffer?.let { offer ->
            SafArtifactCleanupDialog(
                context = context,
                offer = offer,
                successTitleRes = KMR.strings.extension_export_cleanup_title,
                successBodyRes = KMR.strings.generic_export_cleanup_success_body,
                incompleteTitleRes = KMR.strings.extension_export_cleanup_incomplete_title,
                incompleteBodyRes = KMR.strings.extension_export_cleanup_incomplete_body,
                removeRes = KMR.strings.extension_export_cleanup_remove,
                keepRes = KMR.strings.extension_export_cleanup_keep,
                removedRes = KMR.strings.extension_export_cleanup_removed,
                removeFailedRes = KMR.strings.extension_export_cleanup_failed,
                onRemoved = { screenModel.exportCoordinator.clear(offer.operationId) },
                onKept = { screenModel.exportCoordinator.clear(offer.operationId) },
                onDismissed = { screenModel.exportCoordinator.clear(offer.operationId) },
            )
        }
    }
}

private class TopPicksScreenModel(
    mangaIds: List<Long>,
    private val getManga: GetManga = Injekt.get(),
) : StateScreenModel<TopPicksScreenModel.State>(State()) {

    // screenModelScope-owned, not Composable-`remember`-owned.
    internal var mangasToExport: List<Manga>? = null
    val exportCoordinator = SafExportCoordinator()

    init {
        screenModelScope.launch {
            val mangas = mangaIds.mapNotNull { getManga.await(it) }
            mutableState.value = State(mangas = mangas, isLoading = false)
        }
    }

    fun exportTopPicks(context: android.content.Context, operationId: String, uri: android.net.Uri, mangas: List<Manga>?): Boolean {
        if (!exportCoordinator.registerUri(operationId, uri)) return false
        screenModelScope.launch {
            val outcome = exportCoordinator.performWrite(operationId) {
                if (mangas.isNullOrEmpty()) {
                    SafArtifactOutcome.PARTIAL_OR_EMPTY
                } else {
                    val exporter = RecommendationBundleExporter()
                    val bundle = exporter.buildTopPicksFromMangaBundle(mangas, KmkRecsReleaseNotes.VERSION_NAME)
                    exporter.writeToUri(context, uri, bundle).fold(
                        onSuccess = { SafArtifactOutcome.SUCCESS },
                        onFailure = { SafArtifactOutcome.FAILED },
                    )
                }
            }
            withUIContext {
                when (outcome) {
                    SafArtifactOutcome.SUCCESS -> context.toast(KMR.strings.rec_bundle_export_success)
                    SafArtifactOutcome.FAILED -> context.toast(KMR.strings.rec_bundle_export_failure)
                    SafArtifactOutcome.PARTIAL_OR_EMPTY -> context.toast(KMR.strings.rec_bundle_export_empty)
                    SafArtifactOutcome.CANCELLED -> Unit
                    SafArtifactOutcome.IN_PROGRESS -> Unit
                    SafArtifactOutcome.UNRESOLVED -> Unit
                }
            }
        }
        return true
    }

    @Immutable
    data class State(
        val mangas: List<Manga> = emptyList(),
        val isLoading: Boolean = true,
    )
}
// KMK <--

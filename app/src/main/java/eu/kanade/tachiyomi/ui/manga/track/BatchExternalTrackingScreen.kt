package eu.kanade.tachiyomi.ui.manga.track

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.RefreshSavedTrackerLink
import eu.kanade.domain.track.interactor.ReuseConfirmedGroupTrackerLink
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.repository.TrackRepository
import tachiyomi.presentation.core.components.material.padding
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->
internal data class BatchExternalTrackingScreen(
    private val mangaId: Long,
    private val mangaTitle: String,
    private val sourceId: Long,
    private val selectedTrackerId: Long? = null,
) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val refreshLink = remember { RefreshSavedTrackerLink(Injekt.get<TrackRepository>()) }
        val reuseGroupLink = remember {
            ReuseConfirmedGroupTrackerLink(Injekt.get(), Injekt.get(), Injekt.get(), Injekt.get<SourcePreferences>())
        }
        val itemsFlow = remember(mangaId, sourceId, selectedTrackerId) {
            val manager = Injekt.get<TrackerManager>()
            val sourceManager = Injekt.get<SourceManager>()
            Injekt.get<GetTracks>().subscribe(mangaId).combine(manager.loggedInTrackersFlow()) { tracks, _ ->
                tracks.toLocalTrackItems(mangaId, sourceId, manager, sourceManager)
                    .filter { selectedTrackerId == null || it.tracker.id == selectedTrackerId }
            }
        }
        val items by itemsFlow.collectAsState(initial = null)
        val manga by produceState<Manga?>(null, mangaId) { value = Injekt.get<GetManga>().await(mangaId) }
        var activeService by remember { mutableStateOf<Long?>(null) }
        var results by remember { mutableStateOf(emptyMap<Pair<Long, Long>, RefreshSavedTrackerLink.Result>()) }
        var accountConfirmation by remember { mutableStateOf<Pair<TrackItem, Long>?>(null) }
        var checkedSingleTracker by rememberSaveable { mutableStateOf(false) }
        var linkedTrackerId by remember { mutableStateOf<Long?>(null) }

        fun sync(item: TrackItem, approvedSignIn: Long? = null) {
            val track = item.track ?: return
            val tracker = item.tracker
            val signIn = tracker.signInRevision
            activeService = tracker.id
            scope.launch {
                try {
                    val result = withTimeoutOrNull(10_000) { refreshLink.await(track, tracker, approvedSignIn) }
                        ?: RefreshSavedTrackerLink.Result.FAILED
                    if (result == RefreshSavedTrackerLink.Result.CONFIRM_ACCOUNT) {
                        accountConfirmation = item to signIn
                    } else {
                        results = results + ((track.id to track.remoteId) to result)
                    }
                } finally {
                    activeService = null
                }
            }
        }

        LaunchedEffect(items) {
            val available = items ?: return@LaunchedEffect
            if (selectedTrackerId != null || checkedSingleTracker) return@LaunchedEffect
            checkedSingleTracker = true
            val only = available.singleOrNull() ?: return@LaunchedEffect
            val saved = only.track
            if (saved != null) {
                if (only.tracker.refreshConfirmsLibraryId && (saved.libraryId ?: 0) > 0) sync(only)
            } else {
                val tracker = only.tracker
                activeService = tracker.id
                scope.launch {
                    try {
                        val linked = withTimeoutOrNull(10_000) { reuseGroupLink.await(mangaId, tracker) }
                        if (linked == true) linkedTrackerId = tracker.id
                    } finally {
                        activeService = null
                    }
                }
            }
        }

        accountConfirmation?.let { (item, signIn) ->
            AlertDialog(
                onDismissRequest = { accountConfirmation = null },
                title = { Text(stringResource(R.string.kmk_bulk_external_confirm_account)) },
                text = { Text(stringResource(R.string.kmk_bulk_external_confirm_account_message, item.track?.title.orEmpty(), item.tracker.name)) },
                confirmButton = {
                    TextButton(onClick = {
                        accountConfirmation = null
                        sync(item, approvedSignIn = signIn)
                    }) {
                        Text(stringResource(R.string.kmk_bulk_external_sync))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { accountConfirmation = null }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Text(stringResource(R.string.kmk_bulk_external_tracking), style = MaterialTheme.typography.titleLarge)
            Row(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MangaCover.Book(data = manga?.asMangaCover(), modifier = Modifier.width(40.dp))
                Text(mangaTitle, style = MaterialTheme.typography.bodyMedium)
            }
            val available = items
            when {
                available == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                available.isEmpty() -> Text(stringResource(R.string.kmk_bulk_external_tracking_empty))
                else -> available.forEach { item ->
                    val tracker = item.tracker
                    val track = item.track
                    val binding = track?.let { it.id to it.remoteId }
                    val result = results[binding]
                    val canSync = track != null && result != RefreshSavedTrackerLink.Result.MISSING
                    val action = when {
                        tracker.id == activeService -> R.string.kmk_bulk_external_syncing
                        canSync -> R.string.kmk_bulk_external_sync
                        tracker is EnhancedTracker -> R.string.kmk_bulk_external_manage
                        else -> R.string.kmk_bulk_external_find_match
                    }
                    val status = when (result) {
                        RefreshSavedTrackerLink.Result.SYNCED -> R.string.kmk_bulk_external_synced
                        RefreshSavedTrackerLink.Result.FAILED -> R.string.kmk_bulk_external_sync_failed
                        RefreshSavedTrackerLink.Result.MISSING -> R.string.kmk_bulk_external_link_missing
                        RefreshSavedTrackerLink.Result.CONFIRM_ACCOUNT -> null
                        null -> R.string.kmk_bulk_external_linked.takeIf { track != null && linkedTrackerId == tracker.id }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tracker.name, style = MaterialTheme.typography.titleMedium)
                            track?.title?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            status?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                        }
                        TextButton(
                            enabled = activeService == null,
                            onClick = {
                                if (canSync) {
                                    sync(item)
                                } else if (tracker is EnhancedTracker) {
                                    navigator.push(TrackInfoDialogHomeScreen(mangaId, mangaTitle, sourceId, refreshOnOpen = false))
                                } else {
                                    navigator.push(TrackerSearchScreen(mangaId, track?.title ?: mangaTitle, track?.remoteUrl, tracker.id))
                                }
                            },
                        ) {
                            Text(stringResource(action))
                        }
                    }
                }
            }
        }
    }
}
// KMK <--

package exh.recs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.ClearDataConfirmationDialog
import eu.kanade.presentation.more.settings.screen.SettingsDataScreen
import eu.kanade.presentation.more.settings.screen.data.SyncSettingsSelector
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.sync.optional.SavedPage
import eu.kanade.tachiyomi.data.sync.optional.SavedPages
import eu.kanade.tachiyomi.data.sync.optional.SavedPick
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.setting.showSettingsPage
import eu.kanade.tachiyomi.util.system.toast
import exh.util.EvaluationModeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.DateFormat
import java.util.Date

internal class SavedPagesScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val preferences = remember { Injekt.get<SyncPreferences>() }
        val option = remember(preferences) { preferences.savedPagesSyncEnabled() }
        val optedIn by option.changes().collectAsState(option.get())
        val incognitoSetting = remember { Injekt.get<BasePreferences>().incognitoMode }
        val incognito by incognitoSetting.changes().collectAsState(incognitoSetting.get())
        val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
        val access = remember { SavedPageAccess() }
        val connection by remember(access) { access.connectionChanges() }.collectAsState(access.connection())
        val (configured, accountScope) = connection
        val enabled = optedIn && configured && accountScope != null
        val shelfRevision by SavedPages.changed.collectAsState()
        val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
        var refresh by remember { mutableStateOf(0) }
        var viewing by remember(accountScope) { mutableStateOf<String?>(null) }
        var confirming by remember(accountScope, shelfRevision, enabled, incognito, resumed) { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        var pages by remember(accountScope, shelfRevision, refresh, enabled, incognito, resumed) {
            mutableStateOf<List<SavedPage>?>(null)
        }
        var error by remember(accountScope, shelfRevision, refresh, enabled, incognito, resumed) { mutableStateOf(false) }

        LaunchedEffect(accountScope, shelfRevision, refresh, enabled, incognito, resumed) {
            if (enabled && !incognito && resumed) {
                error = !savedPageAction {
                    val current = SavedPages.list()
                    check(SavedPages.scope() == accountScope)
                    pages = current
                    if (current.none { it.id == viewing }) viewing = null
                }
            }
        }

        val page = pages?.firstOrNull { it.id == viewing }
        val restrictions = if (page != null && enabled && !incognito && resumed) {
            val changes by remember(access, refresh) { access.restrictionChanges() }.collectAsState(initial = null)
            changes
        } else {
            null
        }
        var preview by remember(accountScope, shelfRevision, page, restrictions) {
            mutableStateOf<List<SavedPageAccess.Preview?>?>(null)
        }
        var previewError by remember(accountScope, shelfRevision, page, restrictions) { mutableStateOf(false) }
        LaunchedEffect(accountScope, shelfRevision, page, restrictions) {
            if (page != null && restrictions != null) {
                previewError = restrictions.isEmpty() || !savedPageAction {
                    val current = access.preview(page.picks)
                    check(SavedPages.scope() == accountScope && access.enabled() && !access.incognito())
                    preview = current
                }
            }
        }

        BackHandler(enabled = page != null) { viewing = null }

        val removing = confirming
        if (removing != null && accountScope != null && enabled && !incognito && resumed) {
            ClearDataConfirmationDialog(
                title = stringResource(KMR.strings.saved_pages_remove_title),
                message = stringResource(KMR.strings.saved_pages_remove_message),
                confirmLabel = stringResource(MR.strings.action_remove),
                onDismissRequest = { confirming = null },
                onClear = {
                    busy = true
                    scope.launch {
                        try {
                            val removed = savedPageAction {
                                check(access.enabled() && !access.incognito())
                                SavedPages.remove(removing, accountScope)
                            }
                            if (removed) {
                                if (viewing == removing) viewing = null
                                refresh++
                            } else {
                                context.toast(KMR.strings.saved_pages_error)
                            }
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.saved_pages_title),
                    navigateUp = { if (page != null) viewing = null else navigator.pop() },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { padding ->
            when {
                incognito -> SavedPagesMessage(stringResource(KMR.strings.saved_pages_incognito), Modifier.padding(padding))
                !enabled -> SavedPagesMessage(stringResource(KMR.strings.saved_pages_disabled), Modifier.padding(padding)) {
                    if (!configured) {
                        val syncService = stringResource(SYMR.strings.pref_sync_service)
                        TextButton(onClick = { navigator.showSettingsPage(SettingsDataScreen, syncService) }) {
                            Text(stringResource(KMR.strings.saved_pages_setup_sync))
                        }
                    } else {
                        TextButton(onClick = { navigator.push(SyncSettingsSelector()) }) {
                            Text(stringResource(SYMR.strings.pref_choose_what_to_sync))
                        }
                    }
                }
                error || previewError -> SavedPagesMessage(stringResource(KMR.strings.saved_pages_error), Modifier.padding(padding)) {
                    TextButton(onClick = { refresh++ }) { Text(stringResource(MR.strings.action_retry)) }
                }
                pages == null || (page != null && preview == null) -> Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
                pages.orEmpty().isEmpty() -> SavedPagesMessage(
                    stringResource(KMR.strings.saved_pages_empty),
                    Modifier.padding(padding),
                )
                page == null -> LazyColumn(contentPadding = padding) {
                    items(pages.orEmpty(), key = { it.id }) { entry ->
                        ListItem(
                            headlineContent = { Text(savedPageDate(entry.savedAt)) },
                            modifier = Modifier.clickable { viewing = entry.id },
                        )
                    }
                }
                else -> LazyColumn(contentPadding = padding) {
                    item {
                        ListItem(
                            headlineContent = { Text(savedPageDate(page.savedAt)) },
                            trailingContent = {
                                TextButton(enabled = !busy, onClick = { confirming = page.id }) {
                                    Text(stringResource(MR.strings.action_remove))
                                }
                            },
                        )
                    }
                    items(preview.orEmpty()) { entry ->
                        if (entry == null) {
                            ListItem(headlineContent = { Text(stringResource(KMR.strings.saved_pages_unavailable)) })
                        } else {
                            val section = if (entry.pick.row == SAVED_PAGE_TOP_PICKS) {
                                "${stringResource(KMR.strings.rec_top_picks_title)} • ${entry.sourceLabel}"
                            } else {
                                entry.sourceLabel
                            }
                            ListItem(
                                headlineContent = { Text(entry.pick.title) },
                                supportingContent = { Text(section) },
                                leadingContent = if (entry.cover != null) {
                                    {
                                        AsyncImage(
                                            model = entry.cover,
                                            contentDescription = null,
                                            modifier = Modifier.size(36.dp, 52.dp),
                                            contentScale = ContentScale.Crop,
                                        )
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier.clickable(enabled = !busy) {
                                    busy = true
                                    scope.launch {
                                        try {
                                            var id: Long? = null
                                            val opened = savedPageAction {
                                                val expectedScope = checkNotNull(accountScope)
                                                check(SavedPages.scope() == expectedScope)
                                                if (SavedPages.list().any { it.id == page.id && entry.pick in it.picks }) {
                                                    id = access.open(entry.pick, expectedScope)
                                                }
                                            }
                                            val mangaId = id
                                            if (opened && mangaId != null && SavedPages.scope() == accountScope) {
                                                navigator.push(MangaScreen(mangaId, true))
                                            } else {
                                                context.toast(KMR.strings.saved_pages_unavailable)
                                                refresh++
                                            }
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SavedPageSaveDialog(
    picks: List<SavedPick>,
    evaluationMode: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(KMR.strings.saved_pages_save)) },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { Text(stringResource(KMR.strings.saved_pages_save_message)) }
                item {
                    Text(
                        text = stringResource(KMR.strings.saved_pages_capture_count, picks.size),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(picks) { pick ->
                    Column {
                        Text(pick.title)
                        Text(
                            text = if (evaluationMode) EvaluationModeFormatter.sourceLabel(pick.source) else pick.sourceName,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(MR.strings.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_cancel)) }
        },
    )
}

@Composable
private fun SavedPagesMessage(text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            action()
        }
    }
}

private fun savedPageDate(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    .format(Date(time))

internal suspend fun savedPageAction(action: suspend () -> Unit): Boolean = try {
    action()
    true
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    false
}

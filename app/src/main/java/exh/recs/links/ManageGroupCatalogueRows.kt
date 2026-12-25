package exh.recs.links

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.stringResource
import eu.kanade.tachiyomi.R
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource as resource

// KMK v0.9.0 -->
/** "Love · Reading · Chapter 45": what every source in the group shares. Empty when the group has neither. */
@Composable
internal fun groupSharedState(preview: CataloguePreview): String = listOfNotNull(
    when (preview.rating) {
        tachiyomi.domain.taste.model.MangaRating.LOVE.value -> resource(KMR.strings.rated_manga_rating_love)
        tachiyomi.domain.taste.model.MangaRating.LIKE.value -> resource(KMR.strings.rated_manga_rating_like)
        tachiyomi.domain.taste.model.MangaRating.DISLIKE.value -> resource(KMR.strings.rated_manga_rating_dislike)
        tachiyomi.domain.taste.model.MangaRating.NOT_INTERESTED.value -> resource(KMR.strings.rated_manga_rating_not_interested)
        else -> null
    },
    preview.status?.let { resource(eu.kanade.domain.track.model.LocalTrackingActionPolicy.statusLabel(it)) },
    preview.chapter?.takeIf { it > 0.0 }?.let {
        resource(MR.strings.display_mode_chapter, eu.kanade.presentation.util.formatChapterNumber(it))
    },
).joinToString(" · ")

/** The Manga groups row: "4 sources · Love · Reading · Chapter 45". */
@Composable
internal fun groupRowSummary(preview: CataloguePreview): String = listOf(
    pluralStringResource(KMR.plurals.link_group_management_source_count, preview.count, preview.count),
    groupSharedState(preview),
).filter { it.isNotEmpty() }.joinToString(" · ")
// KMK <--

internal sealed interface CatalogueRead<out T> {
    data object Loading : CatalogueRead<Nothing>
    data class Loaded<T>(val value: T) : CatalogueRead<T>
    data class Failed(val retry: () -> Unit) : CatalogueRead<Nothing>
}

@Composable
internal fun <T> catalogueRead(key: Any?, subject: Any?, read: suspend () -> T): CatalogueRead<T> {
    var attempt by remember(key, subject) { mutableStateOf(0) }
    var result by remember(key, subject, attempt) { mutableStateOf<CatalogueRead<T>>(CatalogueRead.Loading) }
    LaunchedEffect(key, subject, attempt) {
        result = try {
            CatalogueRead.Loaded(read())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CatalogueRead.Failed { attempt++ }
        }
    }
    return result
}

// KMK v0.9.6 -->
/**
 * Reads [subject] again for every new [version], without starting over. A read already running finishes, the
 * newest version that arrived meanwhile is read next, and the last value stays shown until then. A null [version]
 * (the list is being read again) keeps the current value.
 *
 * The open group's sources used to be read with [catalogueRead] keyed on the list snapshot. Each new snapshot (an
 * installed source, a primary failover, an edit, coming back to the screen) cancelled the read and showed Loading,
 * and snapshots arriving faster than one read left the group loading.
 */
@Composable
internal fun <T> catalogueRefreshingRead(version: Any?, subject: Any?, read: suspend () -> T): CatalogueRead<T> {
    var attempt by remember(subject) { mutableStateOf(0) }
    var result by remember(subject) { mutableStateOf<CatalogueRead<T>>(CatalogueRead.Loading) }
    val currentVersion by rememberUpdatedState(version)
    val currentRead by rememberUpdatedState(read)
    LaunchedEffect(subject, attempt) {
        snapshotFlow { currentVersion }.filterNotNull().conflate().collect {
            result = try {
                CatalogueRead.Loaded(currentRead())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                CatalogueRead.Failed {
                    result = CatalogueRead.Loading
                    attempt++
                }
            }
        }
    }
    return result
}
// KMK <--

@Composable
internal fun CatalogueReadNotice(result: CatalogueRead<*>) {
    when (result) {
        CatalogueRead.Loading -> CircularProgressIndicator()
        is CatalogueRead.Failed -> Row {
            Text(resource(KMR.strings.link_group_management_error))
            TextButton(onClick = result.retry) { Text(resource(MR.strings.action_retry)) }
        }
        is CatalogueRead.Loaded -> Unit
    }
}

internal class CatalogueWindow(
    initial: CatalogueDirectory?,
    private val scope: CoroutineScope,
    private val load: suspend (CatalogueName?) -> CatalogueDirectory,
) {
    private val seenIds = initial?.groups.orEmpty().mapTo(mutableSetOf()) { it.groupId }
    var groups by mutableStateOf(initial?.groups.orEmpty().toPersistentList())
        private set
    var hasMore by mutableStateOf(initial?.hasMore ?: true)
        private set
    var status by mutableStateOf<CatalogueRead<Unit>>(if (initial == null) CatalogueRead.Loading else CatalogueRead.Loaded(Unit))
        private set
    var after by mutableStateOf(initial?.groups?.lastOrNull())
        private set
    private var job: Job? = null

    fun next() {
        if (!hasMore || job?.isActive == true) return
        status = CatalogueRead.Loading
        job = scope.launch {
            try {
                val page = load(after)
                after = page.groups.lastOrNull()
                groups = groups.addAll(page.groups.filter { seenIds.add(it.groupId) })
                hasMore = page.hasMore
                status = CatalogueRead.Loaded(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = CatalogueRead.Failed(::next)
            }
        }
    }

    /** Reads the rest of the list. False when a read failed; the list then offers Retry. */
    suspend fun loadAll(): Boolean {
        while (hasMore) {
            next()
            job?.join()
            if (status is CatalogueRead.Failed) return false
        }
        return true
    }

    fun cancel() {
        job?.cancel()
    }
}

@Composable
internal fun rememberCatalogueWindow(
    model: LinkGroupManagementScreenModel,
    directory: CatalogueDirectory,
    term: String = "",
    exclude: String? = null,
    order: TrackedGroupOrder? = null,
): CatalogueWindow {
    val scope = rememberCoroutineScope()
    val initial = directory.takeIf { it.initialListing && term.isEmpty() && exclude == null && order == null }
    val window = remember(directory, term, exclude, order) {
        CatalogueWindow(initial, scope) { after ->
            if (order == null) model.window(directory, term, after, exclude = exclude) else model.orderedWindow(directory, order, after)
        }
    }
    DisposableEffect(window) {
        if (initial == null) window.next()
        onDispose(window::cancel)
    }
    return window
}

@Composable
internal fun CatalogueNextPage(window: CatalogueWindow) {
    LaunchedEffect(window, window.after) {
        if (window.status !is CatalogueRead.Failed) window.next()
    }
    CatalogueReadNotice(window.status)
}

@Composable
internal fun catalogueCaption(group: CatalogueName): ManagedGroupCaption {
    val masked = rememberEvaluationModeEnabled()
    return remember(group, masked) { group.caption(masked) }
}

@Composable
internal fun catalogueCue(group: CatalogueName, preview: CataloguePreview): String {
    val masked = rememberEvaluationModeEnabled()
    val primary = if (masked) group.primary.copy(sourceName = EvaluationModeFormatter.sourceLabel(group.primary.key.source)) else group.primary
    return managedEditionLabel(primary, if (masked) preview.maskedOrdinal else preview.ordinal, group.title)
}

@Composable
internal fun catalogueSubtitle(group: CatalogueName, preview: CataloguePreview): String {
    val count = pluralStringResource(KMR.plurals.link_group_management_source_count, preview.count, preview.count)
    return stringResource(R.string.kmk_manage_count_and_primary, count, catalogueCue(group, preview))
}

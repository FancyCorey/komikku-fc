package exh.recs.links

import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.util.lang.Hash
import exh.recs.matching.CrossExtensionMatchMode
import exh.recs.matching.CrossExtensionMatchScreen
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.recs.matching.GroupTrackingMembershipCoordinator
import exh.util.GroupUndoResult
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.manga.interactor.GetCustomMangaInfo
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale

// Ordinary ASCII whitespace only. Punctuation, diacritics and other characters remain significant.
private val ordinaryWhitespace = Regex("[ \\t\\n\\r\\f]+")
internal fun exactGroupTitleKey(title: String): String =
    ordinaryWhitespace.replace(title, " ").trim(' ').lowercase(Locale.ROOT)

internal fun uniqueExactGroup(title: String, groupTitles: List<Pair<String, String>>): Pair<String, String>? {
    val key = exactGroupTitleKey(title)
    if (key.isEmpty()) return null
    return groupTitles.asSequence()
        .filter { (_, groupTitle) -> exactGroupTitleKey(groupTitle) == key }
        .distinctBy { (groupId, _) -> groupId }
        .singleOrNull()
}

private fun autoJoinKey(source: Long, url: String) = Hash.sha256("$source:$url")

/** Read and write these local choices under the membership coordinator. */
internal fun SourcePreferences.suppressAutomaticExactNameJoin(keys: Collection<Pair<Long, String>>) {
    val preference = automaticExactNameGroupJoinExclusions()
    val current = preference.get()
    val updated = current + keys.map { (source, url) -> autoJoinKey(source, url) }
    if (updated != current) preference.set(updated)
}

internal class AutomaticExactNameGroupJoin(
    private val preferences: SourcePreferences = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val links: GetCrossSourceMangaLinks = Injekt.get(),
    private val tracker: LocalTrackerRepository = Injekt.get(),
    private val join: GroupJoinAction = GroupJoinAction(),
    private val identity: Lazy<CrossSourceIdentityAuthorizationResolver> = lazy { CrossSourceIdentityAuthorizationResolver() },
    private val groupTitles: suspend () -> List<Pair<String, String>> = {
        val customTitles = Injekt.get<GetCustomMangaInfo>()
        Injekt.get<DatabaseHandler>().await {
            manga_cross_source_group_primaryQueries.getLocalGroupTitles { groupId, mangaId, originalTitle ->
                groupId to (customTitles.get(mangaId)?.title ?: originalTitle)
            }.executeAsList()
        }
    },
) {
    sealed interface OpenResult

    /** [title] is the name of the group the manga joined; [groupId] lets a notice open that group. */
    data class Joined(val title: String, val entryId: String, val groupId: String? = null) : OpenResult

    data class PossibleVersion(val groupId: String, val title: String) : OpenResult

    private data class Match(val groupId: String, val title: String, val saved: GroupJoinResult.Saved?)

    suspend fun onMangaOpened(mangaId: Long): OpenResult? {
        if (!preferences.automaticExactNameGroupJoinEnabled().get()) return null
        return join(mangaId, requireDetails = true)
    }

    /** Fast filter for discovery. Recheck the current title, membership and identity at the write boundary. */
    suspend fun onCandidatesFound(candidates: List<Manga>): List<Joined> {
        if (candidates.isEmpty() || !preferences.automaticExactNameGroupJoinEnabled().get()) return emptyList()
        val titles = groupTitles()
        if (titles.isEmpty()) return emptyList()
        val exclusions = preferences.automaticExactNameGroupJoinExclusions().get()
        return candidates.asSequence()
            .filter { it.id > 0 && it.source > 0L && it.url.isNotBlank() }
            .distinctBy { it.source to it.url }
            .filter { autoJoinKey(it.source, it.url) !in exclusions && uniqueExactGroup(it.title, titles) != null }
            .toList()
            .mapNotNull { join(it.id, requireDetails = false) as? Joined }
    }

    private suspend fun join(mangaId: Long, requireDetails: Boolean): OpenResult? {
        val (groupId, title, saved) = GroupTrackingMembershipCoordinator.withMembershipLock {
            if (!preferences.automaticExactNameGroupJoinEnabled().get()) return@withMembershipLock null
            val manga = getManga.await(mangaId) ?: return@withMembershipLock null
            if ((requireDetails && !manga.initialized) || manga.source <= 0L || manga.url.isBlank()) return@withMembershipLock null
            if (autoJoinKey(manga.source, manga.url) in preferences.automaticExactNameGroupJoinExclusions().get()) return@withMembershipLock null
            if (links.awaitBySourceUrl(manga.source, manga.url) != null) return@withMembershipLock null
            val (groupId, groupTitle) = uniqueExactGroup(manga.title, groupTitles()) ?: return@withMembershipLock null
            val members = links.awaitByGroupId(groupId)
            if (members.size < 2 || members.any { it.source <= 0L || it.source == manga.source || it.url.isBlank() }) {
                return@withMembershipLock null
            }
            if (isKeptApart(groupId)) return@withMembershipLock null
            // KMK v0.9.0 (maintainer decision 2026-12-01): an exact title in exactly one group joins it, as before Codex's
            // stricter rule. A saved Not the same manga or Keep apart still stops it, and every join can be undone.
            if (join.hasAutomaticJoinRejection(manga, members)) return@withMembershipLock null

            // Existing propagation may attach a group work, but an automatic join must never merge independent local records.
            val keys = members.map { it.source to it.url } + (manga.source to manga.url)
            if (!canShareTracking(keys)) return@withMembershipLock null
            val link = join.saveLocked(manga, groupId, automatic = true) as? GroupJoinResult.Saved ?: return@withMembershipLock null
            Match(groupId, groupTitle, link)
        } ?: return null
        if (saved == null) return PossibleVersion(groupId, title)

        // A title-only join confirms the group as part of this join, so Undo takes those confirmations back too.
        val confirmJoin = !hasConfirmedIdentity(saved.link.source, saved.link.url, saved.members.toList())
        val result = join.resume(
            saved,
            loadChapters = false,
            canShareLocked = {
                // Sharing is separately locked. Recheck manual choices before each write.
                !isKeptApart(groupId) &&
                    autoJoinKey(saved.link.source, saved.link.url) !in preferences.automaticExactNameGroupJoinExclusions().get() &&
                    !join.hasAutomaticJoinRejection(saved.link.source, saved.link.url, saved.members.toList()) &&
                    canShareTracking(saved.members.map { it.source to it.url })
            },
            confirmJoin = confirmJoin,
        )
        val current = result is GroupJoinResult.Added ||
            GroupTrackingMembershipCoordinator.withMembershipLock { join.isCurrentLocked(saved) }
        return if (current) Joined(title, saved.entryId, groupId) else null
    }

    private suspend fun hasConfirmedIdentity(source: Long, url: String, members: List<CrossSourceMangaLink>): Boolean =
        identity.value.confirmedGroupMembers(source, url, members).size == members.size

    // A former peer can disappear or change its name. Keep the saved separation as a veto on unattended placement.
    private fun isKeptApart(groupId: String): Boolean =
        preferences.sameNameGroupsKeptApart().get().any { saved ->
            val groups = saved.split(',')
            groups.size > 1 && groupId in groups
        }

    private suspend fun canShareTracking(keys: List<Pair<Long, String>>): Boolean =
        keys.mapNotNull { (source, url) -> tracker.getWorkIdBySourceUrl(source, url) }.distinct().size <= 1

    suspend fun undo(entryId: String) = join.undo(entryId) { keys -> preferences.suppressAutomaticExactNameJoin(keys) }
}

// KMK v0.9.0: manga already asked about in this run of the app
private val possibleVersionShown: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()

@Composable
internal fun AutomaticExactNameGroupJoinOnOpen(mangaId: Long, initialized: Boolean, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    LaunchedEffect(mangaId, initialized) {
        if (!initialized) return@LaunchedEffect
        try {
            val (action, result) = withIOContext {
                val action = AutomaticExactNameGroupJoin()
                action to action.onMangaOpened(mangaId)
            }
            val joined = when (result) {
                is AutomaticExactNameGroupJoin.Joined -> result
                is AutomaticExactNameGroupJoin.PossibleVersion -> {
                    // KMK v0.9.0: ask once per manga each time the app runs; Review opens the group choice with Add here
                    if (navigator == null || !possibleVersionShown.add(mangaId)) return@LaunchedEffect
                    val response = snackbar.showSnackbar(
                        message = context.stringResource(KMR.strings.automatic_exact_name_group_possible_version, result.title),
                        actionLabel = context.stringResource(KMR.strings.automatic_exact_name_group_possible_version_review),
                        withDismissAction = true,
                    )
                    if (response == SnackbarResult.ActionPerformed) {
                        navigator.push(CrossExtensionMatchScreen.fromMode(mangaId, CrossExtensionMatchMode.Group))
                    }
                    return@LaunchedEffect
                }
                null -> return@LaunchedEffect
            }
            val response = snackbar.showSnackbar(
                message = context.stringResource(KMR.strings.automatic_exact_name_group_join_added, joined.title),
                actionLabel = context.stringResource(KMR.strings.automatic_exact_name_group_join_undo),
                withDismissAction = true,
            )
            if (response == SnackbarResult.ActionPerformed) {
                val message = when (action.undo(joined.entryId).result) {
                    GroupUndoResult.RESTORED -> KMR.strings.rated_manga_group_undo_restored
                    GroupUndoResult.MEMBERSHIP_RESTORED -> KMR.strings.automatic_exact_name_group_join_undo_pending
                    GroupUndoResult.RECOVERY_CONFLICT -> KMR.strings.group_undo_recovery_conflict
                    GroupUndoResult.CONFLICT -> KMR.strings.rated_manga_group_undo_conflict
                    GroupUndoResult.FAILED -> KMR.strings.rated_manga_group_undo_failed
                }
                snackbar.showSnackbar(context.stringResource(message))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.WARN) { "Automatic exact-title group join did not finish" }
        }
    }
}

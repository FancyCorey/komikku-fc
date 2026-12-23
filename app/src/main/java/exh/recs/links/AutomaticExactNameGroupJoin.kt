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
import exh.recs.settings.RecommendationDiagnosticsSettingsScreen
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
import tachiyomi.i18n.MR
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

private fun String.isUsableGroupTitle(url: String, groupId: String): Boolean =
    isNotBlank() && trim() != url.trim() && trim() != groupId

private fun autoJoinKey(source: Long, url: String) = Hash.sha256("$source:$url")

/** Read and write these local choices under the membership coordinator. */
internal fun SourcePreferences.suppressAutomaticExactNameJoin(keys: Collection<Pair<Long, String>>) {
    val preference = automaticExactNameGroupJoinExclusions()
    val current = preference.get()
    val updated = current + keys.map { (source, url) -> autoJoinKey(source, url) }
    if (updated != current) preference.set(updated)
}

internal const val FOR_YOU_AUTO_GROUP_LIMIT = 12
private const val FOR_YOU_AUTO_GROUP_CARD_LIMIT = 240

internal class AutomaticExactNameGroupJoin(
    private val preferences: SourcePreferences = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val links: GetCrossSourceMangaLinks = Injekt.get(),
    private val tracker: LocalTrackerRepository = Injekt.get(),
    private val join: GroupJoinAction = GroupJoinAction(),
    private val identity: Lazy<CrossSourceIdentityAuthorizationResolver> = lazy { CrossSourceIdentityAuthorizationResolver() },
    private val enqueue: suspend (Long, String, CrossSourceMangaLink) -> Unit = { id, workId, link ->
        LocalTrackerAutoQueue.enqueue(id, workId, joined = link)
    },
    private val groupTitles: suspend () -> List<Pair<String, String>> = {
        val customTitles = Injekt.get<GetCustomMangaInfo>().titleOverrides()
        Injekt.get<DatabaseHandler>().await {
            manga_cross_source_group_primaryQueries.getLocalGroupTitles { groupId, mangaId, url, localTitle, savedTitle ->
                val title = (mangaId?.let(customTitles::get) ?: localTitle)
                    ?.takeIf { it.isUsableGroupTitle(url, groupId) }
                    ?: savedTitle.takeIf { it.isUsableGroupTitle(url, groupId) }
                groupId to title
            }.executeAsList().mapNotNull { (groupId, title) -> title?.let { groupId to it } }
        }
    },
) {
    sealed interface OpenResult

    /** [title] is the name of the group the manga joined; [groupId] lets a notice open that group. */
    data class Joined(val title: String, val entryId: String, val groupId: String? = null, val mangaId: Long? = null) : OpenResult

    data class PossibleVersion(val groupId: String, val title: String) : OpenResult

    private data class Match(val title: String, val saved: GroupJoinResult.Saved, val mangaId: Long)

    suspend fun onMangaOpened(mangaId: Long): OpenResult? {
        if (!preferences.automaticExactNameGroupJoinEnabled().get()) return null
        val match = GroupTrackingMembershipCoordinator.withMembershipLock {
            val manga = getManga.await(mangaId)?.takeIf { it.initialized } ?: return@withMembershipLock null
            saveMatchLocked(manga) { uniqueExactGroup(manga.title, groupTitles()) }
        } ?: return null
        return finish(match)
    }

    /** Check one settled feed against one title snapshot. Membership changes share the same lock as manual joins. */
    suspend fun onCandidatesFound(
        candidates: List<Manga>,
        limit: Int = FOR_YOU_AUTO_GROUP_LIMIT,
        isCurrent: () -> Boolean = { true },
    ): List<Joined> {
        if (candidates.isEmpty() || limit <= 0 || !preferences.automaticExactNameGroupJoinEnabled().get()) return emptyList()
        val eligible = candidates.asSequence()
            .filter { it.id > 0 && it.source > 0L && it.url.isNotBlank() }
            .distinctBy { it.source to it.url }
            .take(FOR_YOU_AUTO_GROUP_CARD_LIMIT)
            .toList()
        if (eligible.isEmpty()) return emptyList()

        val matches = GroupTrackingMembershipCoordinator.withMembershipLock {
            if (!isCurrent() || !preferences.automaticExactNameGroupJoinEnabled().get()) return@withMembershipLock emptyList()
            val titles = groupTitles().groupBy { exactGroupTitleKey(it.second) }.mapValues { (_, groups) ->
                groups.distinctBy { it.first }.singleOrNull()
            }
            if (titles.isEmpty()) return@withMembershipLock emptyList()
            val stored = getManga.await(eligible.map { it.id }).associateBy { it.id }
            val matchedGroups = mutableSetOf<String>()
            var attempts = 0
            buildList {
                for (card in eligible) {
                    if (!isCurrent() || attempts >= limit.coerceAtMost(FOR_YOU_AUTO_GROUP_LIMIT)) break
                    val manga = stored[card.id]?.takeIf { it.source == card.source && it.url == card.url } ?: continue
                    val key = exactGroupTitleKey(manga.title)
                    val group = titles[key]?.takeIf { key.isNotEmpty() && it.first !in matchedGroups } ?: continue
                    val match = try {
                        saveMatchLocked(manga, onUnlinkedMatch = { attempts++ }) { group }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN) { "An automatic group join could not be saved" }
                        null
                    }
                    if (match != null) {
                        // Another save to the same group would invalidate this join's sharing snapshot.
                        matchedGroups += group.first
                        add(match)
                    }
                }
            }
        }
        return matches.mapNotNull { finish(it, isCurrent) }
    }

    private suspend fun saveMatchLocked(
        manga: Manga,
        onUnlinkedMatch: () -> Unit = {},
        findGroup: suspend () -> Pair<String, String>?,
    ): Match? {
        if (!preferences.automaticExactNameGroupJoinEnabled().get() || manga.source <= 0L || manga.url.isBlank()) return null
        if (autoJoinKey(manga.source, manga.url) in preferences.automaticExactNameGroupJoinExclusions().get()) return null
        if (links.awaitBySourceUrl(manga.source, manga.url) != null) return null
        val (groupId, title) = findGroup() ?: return null
        onUnlinkedMatch()
        val members = links.awaitByGroupId(groupId)
        if (members.size < 2 || members.any { it.source <= 0L || it.source == manga.source || it.url.isBlank() }) return null
        if (isKeptApart(groupId) || join.hasAutomaticJoinRejection(manga, members)) return null

        // An automatic join must never merge independently tracked local works.
        val keys = members.map { it.source to it.url } + (manga.source to manga.url)
        if (!canShareTracking(keys)) return null
        val saved = join.saveLocked(manga, groupId, automatic = true) as? GroupJoinResult.Saved ?: return null
        return Match(title, saved, manga.id)
    }

    private suspend fun finish(match: Match, isCurrent: () -> Boolean = { true }): Joined? {
        val (title, saved, mangaId) = match
        val (source, url, groupId) = saved.link
        try {
            // Confirmations made by a title-only join are attached to that join's Undo entry.
            val confirmJoin = !hasConfirmedIdentity(source, url, saved.members.toList())
            val result = join.resume(
                saved,
                loadChapters = false,
                canShareLocked = {
                    preferences.automaticExactNameGroupJoinEnabled().get() &&
                        !isKeptApart(groupId) &&
                        autoJoinKey(source, url) !in preferences.automaticExactNameGroupJoinExclusions().get() &&
                        !join.hasAutomaticJoinRejection(source, url, saved.members.toList()) &&
                        canShareTracking(saved.members.map { it.source to it.url })
                },
                confirmJoin = confirmJoin,
            )
            if (result is GroupJoinResult.Added) {
                // Both entry points offer Undo for partial joins. Only completed joins can dispatch.
                if (result.sharingComplete && isCurrent() && !preferences.evaluationMode().get()) {
                    GroupTrackingMembershipCoordinator.withMembershipLock {
                        val workId = tracker.getWorkIdBySourceUrl(source, url)
                        if (!workId.isNullOrBlank() && join.isCurrentLocked(saved) && !tracker.isLocalTrackingExcluded(source, url) &&
                            hasConfirmedIdentity(source, url, saved.members.toList()) &&
                            preferences.automaticExactNameGroupJoinEnabled().get() && !isKeptApart(groupId) &&
                            autoJoinKey(source, url) !in preferences.automaticExactNameGroupJoinExclusions().get() &&
                            preferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get() &&
                            isCurrent() && !preferences.evaluationMode().get()
                        ) {
                            enqueue(mangaId, workId, saved.link)
                        }
                    }
                }
                return Joined(title, saved.entryId, groupId, mangaId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN) { "Sharing after automatic grouping did not finish" }
        }
        // The journal can still undo a committed link if its sharing was interrupted.
        return GroupTrackingMembershipCoordinator.withMembershipLock {
            if (links.awaitBySourceUrl(source, url) == saved.link) Joined(title, saved.entryId, groupId, mangaId) else null
        }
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
        // Let the opening transition settle and skip work for a title the reader immediately leaves.
        kotlinx.coroutines.delay(350L)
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
                // KMK: after undoing an automatic join, offer the setting that turns automatic grouping off
                val undone = message == KMR.strings.rated_manga_group_undo_restored ||
                    message == KMR.strings.automatic_exact_name_group_join_undo_pending
                val followUp = snackbar.showSnackbar(
                    message = context.stringResource(message),
                    actionLabel = context.stringResource(MR.strings.action_settings).takeIf { undone && navigator != null },
                    withDismissAction = undone,
                )
                if (followUp == SnackbarResult.ActionPerformed) {
                    navigator?.push(RecommendationDiagnosticsSettingsScreen(anchor = "automatic_exact_name_group_join"))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.WARN) { "Automatic exact-title group join did not finish" }
        }
    }
}

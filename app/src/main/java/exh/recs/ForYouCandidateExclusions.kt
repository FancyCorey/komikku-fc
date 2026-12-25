package exh.recs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.recs.settings.RecommendationForYouPreviewSnapshot
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.RatedMangaVisibility
import tachiyomi.domain.taste.repository.TasteRepository
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Current negative choices and hidden manga by source identity, including authorized copies of the same manga. */
internal fun observeForYouCandidateExclusions(
    repository: TasteRepository,
    visibility: Flow<RatedMangaVisibility>,
    hidden: Flow<Set<MangaTasteKey>> = flowOf(emptySet()),
): Flow<Set<MangaTasteKey>> = combine(
    repository.getAllMangaTastesAsFlow(),
    repository.getAllCrossSourceMangaLinksAsFlow(),
    repository.getAllCrossSourceIdentityDecisionsAsFlow(),
    visibility,
    hidden,
    ::forYouCandidateExclusions,
).distinctUntilChanged().flowOn(Dispatchers.Default)

private fun forYouCandidateExclusions(
    tastes: List<MangaTaste>,
    links: List<CrossSourceMangaLink>,
    decisions: List<CrossSourceIdentityDecision>,
    visibility: RatedMangaVisibility,
    hidden: Set<MangaTasteKey>,
): Set<MangaTasteKey> {
    val negatives = tastes.asSequence()
        .filter { it.rating == MangaRating.DISLIKE.value || it.rating == MangaRating.NOT_INTERESTED.value }
        .mapTo(HashSet(hidden)) { MangaTasteKey(it.source, it.url) }
    val direct = if (visibility == RatedMangaVisibility.HIDE_ALL_RATED) {
        tastes.mapTo(HashSet(hidden)) { MangaTasteKey(it.source, it.url) }
    } else {
        negatives
    }
    if (negatives.isEmpty()) return direct

    val linksByKey = links.associateBy { MangaTasteKey(it.source, it.url) }
    val membersByGroup = links.groupBy { it.groupId }
    val decisionsByPair = decisions.associateBy { it.pair }
    return buildSet {
        addAll(direct)
        for (negative in negatives) {
            val link = linksByKey[negative] ?: continue
            val members = CrossSourceIdentityAuthorizationResolver.confirmedGroupMembers(
                CrossSourceRecordKey(link.source, link.url),
                membersByGroup.getValue(link.groupId),
                decisionsByPair,
            )
            members.forEach { add(MangaTasteKey(it.source, it.url)) }
        }
    }
}

internal sealed interface ForYouExclusionRead {
    data object Loading : ForYouExclusionRead
    data object Failed : ForYouExclusionRead
    data class Ready(val excluded: Set<MangaTasteKey>) : ForYouExclusionRead

    val keys: Set<MangaTasteKey>?
        get() = (this as? Ready)?.excluded
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class ForYouExclusionReader(
    private val read: () -> Flow<Set<MangaTasteKey>>,
) {
    private val attempts = MutableStateFlow(0)

    val updates = attempts.flatMapLatest {
        flow { emitAll(read()) }
            .map<Set<MangaTasteKey>, ForYouExclusionRead> { ForYouExclusionRead.Ready(it) }
            .retryWhen { failure, attempt ->
                if (failure is CancellationException || failure !is Exception || attempt >= 2) return@retryWhen false
                emit(ForYouExclusionRead.Loading)
                delay(250L * (attempt + 1))
                true
            }
            .catch { failure ->
                if (failure is CancellationException || failure !is Exception) throw failure
                logcat(LogPriority.WARN) { "For You candidate exclusions could not be read" }
                emit(ForYouExclusionRead.Failed)
            }
            .onStart { emit(ForYouExclusionRead.Loading) }
    }

    fun retry() {
        attempts.update { it + 1 }
    }
}

internal fun forYouExclusionReader(
    sourcePreferences: SourcePreferences = Injekt.get(),
) = ForYouExclusionReader {
    observeForYouCandidateExclusions(
        Injekt.get(),
        sourcePreferences.recommendationRatedMangaVisibility().changes(),
        ForYouHiddenManga(sourcePreferences.forYouHiddenManga()).changes(),
    )
}

@Composable
internal fun rememberForYouCandidateExclusions(): Pair<ForYouExclusionRead, () -> Unit> {
    val reader = remember { forYouExclusionReader() }
    val read by reader.updates.collectAsState(initial = ForYouExclusionRead.Loading)
    return read to reader::retry
}

@Composable
internal fun ForYouExclusionStatus(read: ForYouExclusionRead, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    when (read) {
        ForYouExclusionRead.Loading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        ForYouExclusionRead.Failed -> EmptyScreen(
            stringRes = KMR.strings.rec_candidate_exclusions_read_failed,
            modifier = modifier,
            actions = persistentListOf(EmptyScreenAction(MR.strings.action_retry, Icons.Outlined.Refresh, onRetry)),
        )
        is ForYouExclusionRead.Ready -> Unit
    }
}

// Most source rows are unchanged. Allocate a replacement only on the first hidden title.
internal fun PersonalRecommendationResult.withoutExcluded(excluded: Set<MangaTasteKey>): PersonalRecommendationResult {
    if (this !is PersonalRecommendationResult.Success || excluded.isEmpty()) return this
    var kept: ArrayList<PersonalRecommendation>? = null
    for ((index, card) in result.withIndex()) {
        if (MangaTasteKey(card.manga.source, card.manga.url) in excluded) {
            if (kept == null) {
                kept = ArrayList(result.size - 1)
                for (previous in 0 until index) kept.add(result[previous])
            }
        } else {
            kept?.add(card)
        }
    }
    return if (kept == null) this else copy(result = kept)
}

internal fun <K> PersistentMap<K, PersonalRecommendationResult>.withoutExcluded(
    excluded: Set<MangaTasteKey>,
): PersistentMap<K, PersonalRecommendationResult> {
    if (excluded.isEmpty()) return this
    var updated: PersistentMap.Builder<K, PersonalRecommendationResult>? = null
    for ((key, row) in this) {
        val filtered = row.withoutExcluded(excluded)
        if (filtered !== row) {
            if (updated == null) updated = builder()
            updated[key] = filtered
        }
    }
    return updated?.build() ?: this
}

/** Projects the retained results before the UI deduplicates rows or opens a drill-down. */
internal fun BrowsePersonalRecommendationsScreenModel.State.forYouDisplayState(
    exclusions: Set<MangaTasteKey>?,
): BrowsePersonalRecommendationsScreenModel.State {
    if (exclusions == null) {
        return copy(items = persistentMapOf(), combinedResult = null, combinedDetailResult = null, isLoading = true)
    }
    if (exclusions.isEmpty()) return this

    fun PersonalRecommendationResult.nonEmpty(): PersonalRecommendationResult? =
        if (this is PersonalRecommendationResult.Success && result.isEmpty()) null else this

    return copy(
        items = items.withoutExcluded(exclusions),
        combinedResult = combinedResult?.withoutExcluded(exclusions)?.nonEmpty(),
        combinedDetailResult = combinedDetailResult?.withoutExcluded(exclusions)?.nonEmpty(),
    )
}

internal fun RecommendationForYouPreviewSnapshot?.forYouDisplaySnapshot(
    exclusions: Set<MangaTasteKey>?,
): RecommendationForYouPreviewSnapshot? {
    if (this == null || exclusions == null) return null
    if (exclusions.isEmpty()) return this
    return copy(
        rows = rows.mapNotNull { row ->
            val remaining = row.mangas.filterNot { MangaTasteKey(it.sourceId, it.url) in exclusions }
            row.copy(mangas = remaining).takeIf { remaining.isNotEmpty() }
        },
    )
}

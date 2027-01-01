package exh.recs.links

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.source.Source
import exh.recs.matching.SameMangaCandidateResult
import exh.recs.matching.SameMangaCandidateSearcher
import exh.recs.matching.SameMangaMatchSettings
import exh.recs.matching.SameMangaSearchScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.model.CrossSourceRecordKey

internal fun Manga.newGroupKey() = CrossSourceRecordKey(source, url)

internal data class NewGroupPick(val manga: Manga, val sourceName: String) {
    val key: CrossSourceRecordKey get() = manga.newGroupKey()
}

internal enum class NewGroupStep { PICKS, SEARCH, MATCHES, REVIEW }

internal data class NewGroupSourceRow(
    val source: Source,
    val result: SameMangaCandidateResult,
    val retried: Boolean = false,
)

internal data class NewGroupDraftState(
    val step: NewGroupStep = NewGroupStep.PICKS,
    val picks: List<NewGroupPick> = emptyList(),
    val matches: List<NewGroupPick> = emptyList(),
    val origin: NewGroupPick? = null,
    val library: List<NewGroupPick>? = null,
    val searchRows: List<NewGroupSourceRow> = emptyList(),
    val matchRows: List<NewGroupSourceRow> = emptyList(),
    val searchCount: Int? = null,
    val matchCount: Int? = null,
    val searching: Boolean = false,
    val libraryQuery: String = "",
    val searchQuery: String = "",
    val matchQuery: String = "",
    val submittedSearch: String = "",
    val submittedMatch: String = "",
    val grouped: Map<CrossSourceRecordKey, String> = emptyMap(),
    val reviewed: List<NewGroupPick> = emptyList(),
    val reviewFrom: NewGroupStep = NewGroupStep.PICKS,
    val saving: Boolean = false,
    val membershipChanges: Map<CrossSourceRecordKey, String> = emptyMap(),
    val error: Boolean = false,
    val reviewStale: Boolean = false,
) {
    fun withSourceResult(matching: Boolean, item: NewGroupSourceRow): NewGroupDraftState {
        val rows = if (matching) matchRows else searchRows
        val index = rows.indexOfFirst { it.source.id == item.source.id }
        val updated = if (index < 0) rows + item else rows.toMutableList().apply { set(index, item) }
        return if (matching) copy(matchRows = updated) else copy(searchRows = updated)
    }

    val selection: List<NewGroupPick>
        get() = when (step) {
            NewGroupStep.MATCHES -> listOfNotNull(origin) + matches
            NewGroupStep.REVIEW -> reviewed
            else -> picks
        }

    /** Library titles that can still be picked and match the search. */
    val libraryMatches: List<NewGroupPick> by lazy {
        val picked = picks.mapTo(mutableSetOf()) { it.key }
        library.orEmpty().filter { it.key !in grouped && it.key !in picked && matchesLibraryQuery(it) }
    }

    /** Everything the search found is already picked, so there is nothing missing to report. */
    val allMatchesPicked: Boolean get() = libraryMatches.isEmpty() && picks.any(::matchesLibraryQuery)

    private fun matchesLibraryQuery(pick: NewGroupPick): Boolean {
        val query = libraryQuery.trim()
        return pick.manga.title.contains(query, ignoreCase = true) || pick.manga.ogTitle.contains(query, ignoreCase = true)
    }

    val canPickAll: Boolean get() = libraryMatches.isNotEmpty()

    fun pickAll(): NewGroupDraftState = if (canPickAll) copy(picks = picks + libraryMatches) else this

    fun toggle(pick: NewGroupPick): NewGroupDraftState {
        if (pick.key in grouped) return this
        fun toggleIn(current: List<NewGroupPick>) =
            if (current.any { it.key == pick.key }) current.filterNot { it.key == pick.key } else current + pick
        return if (step == NewGroupStep.MATCHES) copy(matches = toggleIn(matches)) else copy(picks = toggleIn(picks))
    }

    fun review(): NewGroupDraftState {
        if (selection.size < 2) return this
        return copy(step = NewGroupStep.REVIEW, reviewed = selection.toList(), reviewFrom = step, error = false)
    }

    fun editAfterConflict(): NewGroupDraftState {
        val removed = membershipChanges.keys
        val survivors = reviewed.filterNot { it.key in removed }
        return if (reviewFrom == NewGroupStep.MATCHES && origin?.key !in removed) {
            copy(
                step = NewGroupStep.MATCHES,
                reviewed = emptyList(),
                matches = matches.filterNot { it.key in removed },
                membershipChanges = emptyMap(),
            )
        } else {
            copy(
                step = NewGroupStep.PICKS,
                picks = survivors,
                origin = null,
                matches = emptyList(),
                reviewed = emptyList(),
                membershipChanges = emptyMap(),
            )
        }
    }
}

internal class NewGroupDraftModel(
    private val management: LinkGroupManagementScreenModel,
    private val searcher: Lazy<SameMangaCandidateSearcher> = lazy { SameMangaCandidateSearcher(coroutineDispatcher = Dispatchers.IO) },
) : StateScreenModel<NewGroupDraftState>(NewGroupDraftState()) {
    private var search: Job? = null
    private var libraryLoad: Job? = null
    private var generation = 0

    fun open() {
        discard()
        libraryLoad = screenModelScope.launch {
            try {
                val library = management.candidates().map { NewGroupPick(it.manga, it.sourceName) }
                val grouped = management.newGroupMemberships()
                mutableState.update { it.copy(library = library, grouped = grouped) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.update { it.copy(library = emptyList(), error = true) }
            }
        }
    }

    fun discard() {
        libraryLoad?.cancel()
        search?.cancel()
        generation++
        mutableState.value = NewGroupDraftState()
    }

    fun query(value: String) {
        mutableState.update {
            when (it.step) {
                NewGroupStep.PICKS -> it.copy(libraryQuery = value)
                NewGroupStep.SEARCH -> it.copy(searchQuery = value)
                NewGroupStep.MATCHES -> it.copy(matchQuery = value)
                NewGroupStep.REVIEW -> it
            }
        }
    }

    fun openSearch() {
        val current = state.value
        val query = current.libraryQuery.ifBlank { current.searchQuery }
        mutableState.update { it.copy(step = NewGroupStep.SEARCH, searchQuery = query) }
        if (query.isNotBlank() && query.trim() != current.submittedSearch) submit()
    }

    fun findVersions() {
        val origin = state.value.picks.singleOrNull() ?: return
        val sameOrigin = state.value.origin?.key == origin.key
        mutableState.update {
            if (sameOrigin) {
                it.copy(step = NewGroupStep.MATCHES)
            } else {
                it.copy(step = NewGroupStep.MATCHES, origin = origin, matchQuery = origin.manga.title, matches = emptyList())
            }
        }
        if (!sameOrigin || state.value.matchRows.isEmpty()) submit()
    }

    fun back() {
        val current = state.value
        if (current.saving) return
        when (current.step) {
            NewGroupStep.REVIEW -> mutableState.update { it.copy(step = it.reviewFrom, reviewed = emptyList(), error = false) }
            NewGroupStep.MATCHES, NewGroupStep.SEARCH -> {
                search?.cancel()
                generation++
                mutableState.update {
                    it.copy(
                        step = NewGroupStep.PICKS,
                        searching = false,
                        submittedSearch = if (it.step == NewGroupStep.SEARCH && it.searching) "" else it.submittedSearch,
                    )
                }
            }
            NewGroupStep.PICKS -> Unit
        }
    }

    fun toggle(pick: NewGroupPick) = mutableState.update { it.toggle(pick) }

    fun pickAll() = mutableState.update { it.pickAll() }

    fun clearPicks() = mutableState.update { it.copy(picks = emptyList()) }

    fun review() = mutableState.update { it.review().copy(reviewStale = false) }

    fun editAfterConflict() = mutableState.update { it.editAfterConflict() }

    fun submit() = launchSearch(null)

    fun retry(sourceId: Long? = null) {
        val current = state.value
        if (current.searching) return
        val rows = if (current.step == NewGroupStep.MATCHES) current.matchRows else current.searchRows
        val failed = rows.filter { it.result is SameMangaCandidateResult.Error && (sourceId == null || it.source.id == sourceId) }
        if (failed.isNotEmpty()) launchSearch(failed.map { it.source })
    }

    private fun launchSearch(retry: List<Source>?) {
        val current = state.value
        val matching = current.step == NewGroupStep.MATCHES
        val query = if (retry != null) {
            if (matching) current.submittedMatch else current.submittedSearch
        } else {
            if (matching) current.matchQuery.trim() else current.searchQuery.trim()
        }
        if (query.isBlank()) return
        search?.cancel()
        val ticket = ++generation
        mutableState.update {
            val initial = if (matching) {
                it.copy(searching = true, error = false, submittedMatch = query, matchRows = if (retry == null) emptyList() else it.matchRows, matches = if (retry == null) emptyList() else it.matches)
            } else {
                it.copy(searching = true, error = false, submittedSearch = query, searchRows = if (retry == null) emptyList() else it.searchRows)
            }
            retry.orEmpty().fold(initial) { state, source ->
                state.withSourceResult(matching, NewGroupSourceRow(source, SameMangaCandidateResult.Loading, retried = true))
            }
        }
        search = screenModelScope.launch {
            try {
                val sources = withContext(Dispatchers.IO) { retry ?: searcher.value.getGlobalSearchSources() }
                if (ticket != generation) return@launch
                val membership = management.newGroupMemberships()
                if (ticket == generation) {
                    mutableState.update {
                        val withMembership = it.copy(grouped = membership)
                        when {
                            retry != null -> withMembership
                            matching -> withMembership.copy(matchCount = sources.size)
                            else -> withMembership.copy(searchCount = sources.size)
                        }
                    }
                }
                searcher.value.search(
                    queries = listOf(query),
                    settings = SameMangaMatchSettings(10, false, 2, false),
                    originManga = current.origin?.takeIf { matching }?.manga,
                    sources = sources,
                    scope = SameMangaSearchScope.GLOBAL,
                    retryFailed = retry != null,
                ) result@{ result ->
                    // Timeouts can deliver from the searcher's timeout dispatcher.
                    withContext(Dispatchers.Main.immediate) {
                        if (ticket == generation) {
                            mutableState.update { it.withSourceResult(matching, NewGroupSourceRow(result.source, result.result, retried = retry != null)) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (ticket == generation) mutableState.update { it.copy(error = true) }
            } finally {
                if (ticket == generation) mutableState.update { it.copy(searching = false) }
            }
        }
    }

    fun save(
        tracking: NewGroupTrackingPlan,
        status: tachiyomi.domain.tracker.model.LocalTrackedWorkStatus?,
        onSaved: (LinkGroupMutationResult) -> Unit,
    ) {
        val current = state.value
        if (current.saving || current.reviewed.size < 2 || current.membershipChanges.isNotEmpty()) return
        mutableState.update { it.copy(saving = true, error = false) }
        management.createReviewedGroup(current.reviewed.map { it.manga }, tracking, status) { result ->
            mutableState.update {
                it.copy(
                    saving = false,
                    reviewStale = result.stale && result.changedGroups.isEmpty(),
                    error = !result.succeeded && result.changedGroups.isEmpty(),
                    membershipChanges = result.changedGroups,
                    grouped = it.grouped + result.changedGroups,
                )
            }
            if (result.succeeded) onSaved(result)
        }
    }
}

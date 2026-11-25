package exh.recs.matching

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.source.service.SourcePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.UUID

enum class CrossSourceIdentityReviewFilter { CONFIRMED, REJECTED, LEGACY, NEEDS_REVIEW }

data class CrossSourceIdentityReviewRow(
    val token: String,
    val filter: CrossSourceIdentityReviewFilter,
    val firstTitle: String,
    val secondTitle: String,
    val firstSource: String?,
    val secondSource: String?,
)

class CrossSourceIdentityReviewScreenModel(
    private val getDecisions: GetCrossSourceIdentityDecisions = Injekt.get(),
    private val getLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val controller: CrossSourceIdentityDecisionController = CrossSourceIdentityDecisionController(),
) : StateScreenModel<CrossSourceIdentityReviewScreenModel.State>(State()) {

    companion object {
        const val MAX_REVIEW_ROWS = 500
    }

    private var pairByToken: Map<String, CrossSourceIdentityPair> = emptyMap()
    private var pageJob: Job? = null

    fun selectFilter(filter: CrossSourceIdentityReviewFilter) {
        val current = state.value
        if (current.isMutating || filter == current.selectedFilter) return
        loadPage(filter, 0)
    }

    fun nextPage() {
        val current = state.value
        if (!current.isLoading && !current.isMutating && !current.failed && current.hasNextPage) {
            loadPage(current.selectedFilter, current.pageIndex + 1)
        }
    }

    fun previousPage() {
        val current = state.value
        if (!current.isLoading && !current.isMutating && current.pageIndex > 0) {
            loadPage(current.selectedFilter, current.pageIndex - 1)
        }
    }

    fun inspect(token: String) {
        if (token in pairByToken) mutableState.update { it.copy(inspectedToken = token) }
    }

    fun dismissInspection() {
        mutableState.update { it.copy(inspectedToken = null) }
    }

    fun mutate(token: String, mutation: CrossSourceIdentityMutation) {
        if (state.value.isLoading || state.value.isMutating) return
        val pair = pairByToken[token] ?: return
        mutableState.update { it.copy(isMutating = true, feedback = null) }
        screenModelScope.launch {
            val result = try {
                controller.mutate(pair, mutation)
            } finally {
                mutableState.update { it.copy(isMutating = false) }
            }
            mutableState.update { it.copy(inspectedToken = null, feedback = result) }
            reload()
        }
    }

    fun reload() {
        val current = state.value
        if (!current.isMutating) loadPage(current.selectedFilter, current.pageIndex)
    }

    private fun loadPage(filter: CrossSourceIdentityReviewFilter, index: Int) {
        pageJob?.cancel()
        pairByToken = emptyMap()
        mutableState.update { previous ->
            previous.copy(
                rows = emptyList(),
                selectedFilter = filter,
                pageIndex = index,
                hasNextPage = false,
                inspectedToken = null,
                isLoading = true,
                failed = false,
                feedback = previous.feedback.takeIf { filter == previous.selectedFilter && index == previous.pageIndex },
            )
        }
        pageJob = screenModelScope.launch {
            try {
                val decisions = getDecisions.awaitAll()
                val links = if (filter == CrossSourceIdentityReviewFilter.LEGACY) getLinks.awaitAll() else emptyList()
                val page = CrossSourceIdentityReviewPolicy.page(filter, index, MAX_REVIEW_ROWS, decisions, links)
                val evaluationMode = sourcePreferences.evaluationMode().get()
                val rows = page.pairs.map { buildRow(it, filter, evaluationMode) }
                ensureActive()
                pairByToken = rows.map { it.token }.zip(page.pairs).toMap()
                mutableState.update {
                    it.copy(rows = rows, pageIndex = page.index, hasNextPage = page.hasNext, isLoading = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                mutableState.update { it.copy(isLoading = false, failed = true) }
            }
        }
    }

    private suspend fun buildRow(
        pair: CrossSourceIdentityPair,
        filter: CrossSourceIdentityReviewFilter,
        evaluationMode: Boolean,
    ): CrossSourceIdentityReviewRow {
        val display = if (evaluationMode) {
            CrossSourceIdentityReviewPolicy.display(true, null, null, null, null)
        } else {
            CrossSourceIdentityReviewPolicy.display(
                evaluationMode = false,
                firstTitle = safely { getManga.await(pair.left.url, pair.left.source)?.title },
                secondTitle = safely { getManga.await(pair.right.url, pair.right.source)?.title },
                firstSource = safely { sourceManager.get(pair.left.source)?.name },
                secondSource = safely { sourceManager.get(pair.right.source)?.name },
            )
        }
        return CrossSourceIdentityReviewRow(
            token = UUID.randomUUID().toString(),
            filter = filter,
            firstTitle = display.firstTitle,
            secondTitle = display.secondTitle,
            firstSource = display.firstSource,
            secondSource = display.secondSource,
        )
    }

    private suspend fun <T> safely(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    data class State(
        val rows: List<CrossSourceIdentityReviewRow> = emptyList(),
        val selectedFilter: CrossSourceIdentityReviewFilter = CrossSourceIdentityReviewFilter.CONFIRMED,
        val pageIndex: Int = 0,
        val hasNextPage: Boolean = false,
        val inspectedToken: String? = null,
        val isLoading: Boolean = true,
        val isMutating: Boolean = false,
        val failed: Boolean = false,
        val feedback: CrossSourceIdentityMutationResult? = null,
    ) {
        val inspectedRow: CrossSourceIdentityReviewRow?
            get() = rows.firstOrNull { it.token == inspectedToken }
    }
}

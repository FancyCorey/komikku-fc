package exh.recs.matching

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.source.service.SourcePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceRecordKey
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
    val firstCover: MangaCover? = null,
    val secondCover: MangaCover? = null,
)

class CrossSourceIdentityReviewScreenModel(
    private val getDecisions: GetCrossSourceIdentityDecisions = Injekt.get(),
    private val getLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val controller: CrossSourceIdentityDecisionController = CrossSourceIdentityDecisionController(),
    private val loadDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : StateScreenModel<CrossSourceIdentityReviewScreenModel.State>(State()) {

    companion object {
        const val MAX_REVIEW_ROWS = 50
    }

    private var pairByToken: Map<String, CrossSourceIdentityPair> = emptyMap()
    private var pageJob: Job? = null

    fun selectFilter(filter: CrossSourceIdentityReviewFilter) {
        val current = state.value
        if (current.isMutating || filter == current.selectedFilter) return
        loadPage(filter, 0)
    }

    fun selectPage(index: Int) {
        val current = state.value
        if (!current.isLoading && !current.isMutating && index in 0 until current.pageCount && index != current.pageIndex) {
            loadPage(current.selectedFilter, index)
        }
    }

    fun nextPage() = selectPage(state.value.pageIndex + 1)

    fun previousPage() = selectPage(state.value.pageIndex - 1)

    fun inspect(token: String) {
        if (!state.value.isLoading && token in pairByToken) mutableState.update { it.copy(inspectedToken = token) }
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
        val current = state.value
        val samePage = filter == current.selectedFilter && index == current.pageIndex
        val previousTokens = if (samePage) pairByToken.entries.associate { (token, pair) -> pair to token } else emptyMap()
        if (!samePage) pairByToken = emptyMap()
        mutableState.update { previous ->
            previous.copy(
                rows = previous.rows.takeIf { samePage }.orEmpty(),
                selectedFilter = filter,
                pageIndex = index,
                pageCount = previous.pageCount.takeIf { samePage || filter == previous.selectedFilter } ?: 0,
                inspectedToken = null,
                isLoading = true,
                failed = false,
                feedback = previous.feedback.takeIf { samePage },
            )
        }
        pageJob = screenModelScope.launch {
            try {
                val loaded = withContext(loadDispatcher) {
                    val decisions = getDecisions.awaitAll()
                    val links = if (filter == CrossSourceIdentityReviewFilter.LEGACY) getLinks.awaitAll() else emptyList()
                    val page = CrossSourceIdentityReviewPolicy.page(filter, index, MAX_REVIEW_ROWS, decisions, links)
                    val evaluationMode = sourcePreferences.evaluationMode().get()
                    val keys = page.pairs.flatMap { listOf(it.left, it.right) }.distinct()
                    val titles = if (evaluationMode) emptyMap() else keys.associateWith { safely { getManga.await(it.url, it.source) } }
                    val sources = if (evaluationMode) {
                        emptyMap()
                    } else {
                        keys.map { it.source }.distinct().associateWith {
                            safely { sourceManager.get(it)?.name }
                        }
                    }
                    val rows = page.pairs.map { pair ->
                        buildRow(pair, filter, evaluationMode, titles, sources, previousTokens[pair] ?: UUID.randomUUID().toString())
                    }
                    LoadedPage(page, rows)
                }
                ensureActive()
                pairByToken = loaded.rows.map { it.token }.zip(loaded.page.pairs).toMap()
                mutableState.update {
                    it.copy(rows = loaded.rows, pageIndex = loaded.page.index, pageCount = loaded.page.pageCount, isLoading = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                mutableState.update { it.copy(isLoading = false, failed = true) }
            }
        }
    }

    private data class LoadedPage(
        val page: CrossSourceIdentityReviewPolicy.Page,
        val rows: List<CrossSourceIdentityReviewRow>,
    )

    private fun buildRow(
        pair: CrossSourceIdentityPair,
        filter: CrossSourceIdentityReviewFilter,
        evaluationMode: Boolean,
        titles: Map<CrossSourceRecordKey, Manga?>,
        sources: Map<Long, String?>,
        token: String,
    ): CrossSourceIdentityReviewRow {
        val first = titles[pair.left]
        val second = titles[pair.right]
        val display = if (evaluationMode) {
            CrossSourceIdentityReviewPolicy.display(true, null, null, null, null)
        } else {
            CrossSourceIdentityReviewPolicy.display(
                evaluationMode = false,
                firstTitle = first?.title,
                secondTitle = second?.title,
                firstSource = sources[pair.left.source],
                secondSource = sources[pair.right.source],
            )
        }
        return CrossSourceIdentityReviewRow(
            token = token,
            filter = filter,
            firstTitle = display.firstTitle,
            secondTitle = display.secondTitle,
            firstSource = display.firstSource,
            secondSource = display.secondSource,
            firstCover = first?.asMangaCover(),
            secondCover = second?.asMangaCover(),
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
        val pageCount: Int = 0,
        val inspectedToken: String? = null,
        val isLoading: Boolean = true,
        val isMutating: Boolean = false,
        val failed: Boolean = false,
        val feedback: CrossSourceIdentityMutationResult? = null,
    ) {
        val hasNextPage: Boolean get() = pageIndex + 1 < pageCount

        val inspectedRow: CrossSourceIdentityReviewRow?
            get() = rows.firstOrNull { it.token == inspectedToken }
    }
}

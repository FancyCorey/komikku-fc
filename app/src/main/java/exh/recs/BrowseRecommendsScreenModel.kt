package exh.recs

import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreenModel
import exh.metadata.metadata.RaisedSearchMetadata
import exh.recs.sources.RECOMMENDS_SOURCE
import exh.recs.sources.RecommendationPagingSource
import exh.recs.sources.RecommendationSource
import exh.recs.sources.StaticResultPagingSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class BrowseRecommendsScreenModel(
    private val args: BrowseRecommendsScreen.Args,
    private val getManga: GetManga = Injekt.get(),
) : BrowseSourceScreenModel(
    sourceId = when (args) {
        is BrowseRecommendsScreen.Args.SingleSourceManga -> args.sourceId
        is BrowseRecommendsScreen.Args.MergedSourceMangas -> args.results.recAssociatedSourceId ?: RECOMMENDS_SOURCE
    },
    listingQuery = null,
) {
    // KMK: finish the single seed read before either the toolbar or paging requests its source.
    private val ready = MutableStateFlow<Result<RecommendationPagingSource>?>(null)
    val preparedSource = ready.asStateFlow()
    private var seed: Manga? = null

    init {
        screenModelScope.launchIO {
            try {
                if (args is BrowseRecommendsScreen.Args.SingleSourceManga) {
                    seed = getManga.await(args.mangaId)
                }
                ready.value = Result.success(newSource())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ready.value = Result.failure(failure)
            }
        }
    }

    private fun newSource(): RecommendationPagingSource = when (args) {
        is BrowseRecommendsScreen.Args.MergedSourceMangas -> StaticResultPagingSource(args.results)
        is BrowseRecommendsScreen.Args.SingleSourceManga -> RecommendationPagingSource.createSources(
            requireNotNull(seed),
            RecommendationSource(sourceId),
            eligibleCrossExtensionSources = emptyList(),
        ).first { it::class.qualifiedName == args.recommendationSourceName }
    }

    // Paging needs a fresh instance after invalidation.
    override fun createSourcePagingSource(query: String, filters: FilterList) = newSource()

    override fun Flow<Manga>.combineMetadata(metadata: RaisedSearchMetadata?): Flow<Pair<Manga, RaisedSearchMetadata?>> {
        // Overridden to prevent our custom metadata from being replaced from a cache
        return flatMapLatest { manga -> flowOf(manga to metadata) }
    }

    init {
        mutableState.update { it.copy(filterable = false) }
    }
}

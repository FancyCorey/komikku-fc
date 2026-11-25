package exh.recs.sources

import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.getOrThrowSourceRuntimeException
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import exh.md.similar.MangaDexSimilarPagingSource
import exh.recs.ForYouDataSavingPolicy
import exh.source.COMICK_IDS
import exh.source.MANGADEX_IDS
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.source.BaseSourcePagingSource
import tachiyomi.data.source.NoResultsException
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.i18n.sy.SYMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

/**
 * General class for recommendation sources.
 */
abstract class RecommendationPagingSource(
    protected val manga: Manga,
    // KMK -->
    source: RecommendationSource = RecommendationSource(),
    // KMK <--
) : BaseSourcePagingSource(source) {
    // Display name
    abstract val name: String

    // Localized category name
    open val category: StringResource = SYMR.strings.similar_titles

    /**
     * Recommendation sources that display results from a source extension,
     * can override this property to associate results with a specific source.
     * This is used to redirect the user directly to the corresponding MangaScreen.
     * If null, the user will be prompted to choose a source via SmartSearch when clicking on a recommendation.
     */
    open val associatedSourceId: Long? = null

    companion object {
        // KMK -->
        private const val MAX_CROSS_EXTENSION_SOURCES = 20
        // KMK <--

        internal fun createSources(
            manga: Manga,
            // KMK -->
            recommendationSource: RecommendationSource,
            // KMK --> v0.7.43: group-seeded recommendations pass the combined/weighted group tag
            // list here so cross-extension rows search by the whole group's genres, not just
            // this one manga's. Null (single-manga path) keeps using manga.genre as before.
            groupGenreOverride: List<String>? = null,
            // KMK --> v0.7.44: group-seeded recommendations pass the combined/alternate group title
            // list so a source that has no useful tag match can still fall back to a title search
            // across every linked version, not just the primary manga's title.
            groupTitlesOverride: List<String>? = null,
            // KMK --> v0.7.44: when non-null (group-seeded path only), used instead of
            // `sourceManager.getVisibleSources().take(...)` for cross-extension rows, so
            // group recommendations honor the same language/priority/disabled/disliked source
            // policy as For You (RecommendationSourceSelector). Computed by the caller (already
            // running in a coroutine) so this function can stay non-suspend. Null (single-manga
            // path) keeps the existing raw visible-source behavior unchanged.
            eligibleCrossExtensionSources: List<Source>? = null,
            // KMK <--
            // KMK v0.8.6: shared across every CrossExtensionGenreSearchSource created by this call so
            // nested detail-enrichment requests are bounded by one total budget across all
            // concurrently active GROUP_PREVIEW sources, not per-source. Null (single-manga path)
            // keeps each source's enrichment unbounded-within-itself, same as before.
            sharedEnrichmentSemaphore: kotlinx.coroutines.sync.Semaphore? = null,
            // KMK v0.8.24 network review: "Use less data on recommendations" is active for this load; searches fewer
            // installed sources and trims each one's query variations and detail requests (ForYouDataSavingPolicy).
            dataSaving: Boolean = false,
        ): List<RecommendationPagingSource> {
            return buildList {
                add(AniListPagingSource(manga))
                add(MangaUpdatesCommunityPagingSource(manga))
                add(MangaUpdatesSimilarPagingSource(manga))
                add(MyAnimeListPagingSource(manga))

                // Only include MangaDex if the delegate sources are enabled and the source is MD-based
                if (
                    // KMK -->
                    recommendationSource.isMangaDexSource()
                    // KMK <--
                ) {
                    add(
                        MangaDexSimilarPagingSource(
                            manga,
                            // KMK -->
                            recommendationSource,
                            // KMK <--
                        ),
                    )
                }

                // Only include Comick if the source manga is from there
                if (
                    // KMK -->
                    recommendationSource.isComickSource()
                    // KMK <--
                ) {
                    add(
                        ComickPagingSource(
                            manga,
                            // KMK -->
                            recommendationSource,
                            // KMK <--
                        ),
                    )
                }

                // KMK -->
                // When cross-extension search is enabled, add one source per installed extension
                // (capped at MAX_CROSS_EXTENSION_SOURCES). Each source searches by genre and
                // enriches the top results so RecommendationScorer has real genre data to compare.
                val sourcePreferences: SourcePreferences = Injekt.get()
                if (sourcePreferences.recommendationCrossExtensionSearch().get()) {
                    val crossExtensionSources = eligibleCrossExtensionSources ?: run {
                        val sourceManager: SourceManager = Injekt.get()
                        sourceManager.getVisibleSources().take(MAX_CROSS_EXTENSION_SOURCES)
                    }
                    // KMK v0.8.24: the caller's order is the priority order, so saving keeps the first sources
                    val searchedSources = if (dataSaving) {
                        crossExtensionSources.take(ForYouDataSavingPolicy.SAVING_MAX_CROSS_EXTENSION_SOURCES)
                    } else {
                        crossExtensionSources
                    }
                    searchedSources.forEach { catalogueSource ->
                        add(
                            CrossExtensionGenreSearchSource(
                                manga,
                                catalogueSource,
                                groupGenreOverride,
                                groupTitlesOverride,
                                sharedEnrichmentSemaphore,
                                dataSaving = dataSaving,
                            ),
                        )
                    }
                }
                // KMK <--
            }.sortedWith(compareBy({ it.name }, { it.category.resourceId }))
        }
    }
}

internal data class RecommendationProviderKey(
    val implementation: String,
    val sourceId: Long?,
) {
    val itemKey: String get() = "$implementation:$sourceId"
}

internal val RecommendationPagingSource.providerKey: RecommendationProviderKey
    get() = RecommendationProviderKey(javaClass.name, associatedSourceId)

/**
 * General class for recommendation sources backed by trackers.
 */
abstract class TrackerRecommendationPagingSource(
    protected val endpoint: String,
    manga: Manga,
) : RecommendationPagingSource(manga) {
    private val getTracks: GetTracks by injectLazy()

    protected val trackerManager: TrackerManager by injectLazy()
    protected val client by lazy { Injekt.get<NetworkHelper>().client }
    protected val json by injectLazy<Json>()

    /**
     * Tracker id associated with the recommendation source.
     *
     * If not null and the tracker is attached to the source manga,
     * the remote id will be used to directly identify the manga on the tracker.
     * Otherwise, a search will be performed using the manga title.
     */
    abstract val associatedTrackerId: Long?

    abstract suspend fun getRecsBySearch(search: String): List<SManga>
    abstract suspend fun getRecsById(id: String): List<SManga>

    override suspend fun requestNextPage(currentPage: Int): MangasPage {
        val tracks = getTracks.await(manga.id)

        val recs = try {
            val id = tracks.find { it.trackerId == associatedTrackerId }?.remoteId
            val results = if (id != null) {
                getRecsById(id.toString())
            } else {
                getRecsBySearch(manga.ogTitle)
            }
            logcat { "Recommendation results loaded count=${results.size}" }

            results.ifEmpty { throw NoResultsException() }
        } catch (e: Exception) {
            // 'No results' should not be logged as it happens frequently and is expected
            if (e !is NoResultsException) {
                logcat(LogPriority.ERROR) { "Recommendation results failed" }
            }
            throw e
        }

        return MangasPage(recs, false)
    }
}

// KMK -->
class RecommendationSource(
    override val id: Long = RECOMMENDS_SOURCE,
    sourceManager: SourceManager = Injekt.get(),
) : Source {
    private val delegate by lazy {
        sourceManager.get(id)
    }

    fun isComickSource(): Boolean = id in COMICK_IDS
    fun isMangaDexSource(): Boolean = id in MANGADEX_IDS

    override val name: String by lazy { delegate?.name ?: "Recommends Source" }
    override val lang: String by lazy { delegate?.lang ?: "all" }
    override val supportsLatest by lazy { delegate?.supportsLatest ?: false }

    // KMK v0.8.10-fix6: this wrapper is a synthetic recommendation source that delegates to a real
    // installed source. If any caller invokes it directly, the delegate call must be source-runtime
    // safe at this boundary too -- not only at some outer caller that may or may not wrap it.
    private fun requireDelegate(): Source = delegate ?: throw UnsupportedOperationException()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): eu.kanade.tachiyomi.source.model.SMangaUpdate {
        val src = requireDelegate()
        return SourceRuntime.run(src, SourceRuntimeOperation.MangaUpdate) {
            getMangaUpdate(manga, chapters, fetchDetails, fetchChapters)
        }.getOrThrowSourceRuntimeException()
    }

    override suspend fun getPageList(chapter: SChapter): List<eu.kanade.tachiyomi.source.model.Page> {
        val src = requireDelegate()
        return SourceRuntime.run(src, SourceRuntimeOperation.PageList) {
            getPageList(chapter)
        }.getOrThrowSourceRuntimeException()
    }

    override suspend fun getPopularManga(page: Int): MangasPage {
        val src = requireDelegate()
        return SourceRuntime.run(src, SourceRuntimeOperation.Popular) {
            getPopularManga(page)
        }.getOrThrowSourceRuntimeException()
    }

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val src = requireDelegate()
        return SourceRuntime.run(src, SourceRuntimeOperation.Latest) {
            getLatestUpdates(page)
        }.getOrThrowSourceRuntimeException()
    }

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
        val src = requireDelegate()
        return SourceRuntime.run(src, SourceRuntimeOperation.Search) {
            getSearchManga(page, query, filters)
        }.getOrThrowSourceRuntimeException()
    }

    override fun getFilterList(): FilterList {
        val src = requireDelegate()
        return SourceRuntime.runBlockingSourceCall(src, SourceRuntimeOperation.FilterList) {
            getFilterList()
        }.getOrThrowSourceRuntimeException()
    }
}

const val RECOMMENDS_SOURCE = -1L
// KMK <--

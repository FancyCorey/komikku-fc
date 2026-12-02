package exh.recs.evaluation

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import exh.recs.PersonalRecommendationScorer
import exh.recs.RecommendationQueryPlanner
import exh.recs.discovery.SourceDiscoveryWork
import exh.recs.discovery.distinctSourceDiscoverySamples
import exh.recs.discovery.readSourceDiscoveryWorks
import exh.recs.discovery.sourceDiscoveryKey
import exh.recs.sources.GenreFilterMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.manga.model.toDomainManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetTagAliases
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.TagPreference
import tachiyomi.domain.taste.model.TasteProfile
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->
/**
 * Bounded second-stage probe that runs a small For You-like search against an already-installed
 * source and measures recommendation quality.
 *
 * v0.7.13: Added bounded metadata enrichment (getMangaDetails for candidates without genre),
 * matching For You's behavior more closely. Raw search results from many extensions carry no
 * genre/tag metadata; without enrichment the scorer sees empty genres and produces low/zero
 * scores even for perfectly good sources. The enrichment cap keeps network work bounded.
 *
 * v0.7.35: All source/extension calls (getFilterList, getSearchManga, getMangaDetails) now run
 * on [ioDispatcher] (default Dispatchers.IO). This prevents NetworkOnMainThreadException that
 * was causing mass-fail in the recommendation-quality probe rows. NetworkOnMainThreadException
 * now only occurs if it somehow reaches the error handler; it is classified as an internal probe
 * execution error and does not influence source quality scoring.
 *
 * Constraints (all enforced here, no caller setup needed):
 * - At most [RecommendationQueryPlanner.MAX_STRATEGIES_PER_SOURCE] query plans.
 * - Page 1 only — no pagination, no chapter list fetch, no image fetch.
 * - Per-plan search timeout of [PLAN_TIMEOUT_MS] (30 s).
 * - Per-candidate detail enrichment timeout of [ENRICH_TIMEOUT_MS] (10 s).
 * - At most [ENRICH_CAP_PER_RUN] candidates enriched per run (5), sequential.
 * - Errors are recorded in the outcome, not re-thrown to the caller.
 *
 * This probe intentionally does NOT persist results to the DB itself.
 * The evaluation or compatibility runner persists the outcome via the repository.
 */
class SourceRecommendationFitProbe(
    private val getTagAliases: GetTagAliases = Injekt.get(),
    // KMK --> v0.7.35: injectable dispatcher so tests can supply a test dispatcher
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    // KMK <--
) {

    companion object {
        private const val PLAN_TIMEOUT_MS = 30_000L
        private const val RAW_CAP = 20

        // KMK --> v0.7.13: enrichment constants — kept small to bound network calls
        private const val ENRICH_CAP_PER_RUN = 5
        private const val ENRICH_TIMEOUT_MS = 10_000L
        // KMK <--
    }

    /**
     * Run the bounded probe against [source] using [tasteProfile].
     * Never throws — errors become [SourceRecommendationFitProbeOutcome.errorCount] entries.
     */
    suspend fun probe(
        source: Source,
        tasteProfile: TasteProfile,
    ): SourceRecommendationFitProbeOutcome = probe(source, tasteProfile, ::readSourceDiscoveryWorks)

    internal suspend fun probe(
        source: Source,
        tasteProfile: TasteProfile,
        readKnownWorks: suspend (List<Manga>) -> Map<CrossSourceRecordKey, SourceDiscoveryWork>?,
    ): SourceRecommendationFitProbeOutcome {
        val topTags = topTags(tasteProfile)
        if (topTags.isEmpty()) {
            return SourceRecommendationFitProbeOutcome(reasons = listOf("No taste profile tags"))
        }

        val aliasMap = try {
            getTagAliases.awaitAliasMap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
        val groupToAliases = try {
            getTagAliases.awaitGroupToAliasesMap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
        val aliasCandidates = buildAliasCandidates(topTags, groupToAliases)

        val plans = RecommendationQueryPlanner.buildPlans(topTags)

        var queryCount = 0
        var querySuccessCount = 0
        var noMatchesCount = 0
        var errorCount = 0
        val reasons = mutableListOf<String>()
        val rawByUrl = linkedMapOf<String, SManga>()

        for (plan in plans) {
            try {
                // KMK --> v0.7.35: force IO dispatcher — getFilterList can hit disk/network
                // KMK v0.8.10-fix4: routed through SourceRuntime instead of catch(Exception) --
                // still rethrows CancellationException/fatal Error, and records a recoverable
                // extension LinkageError in SourceRuntimeFailureRegistry instead of only being
                // caught by the outer per-plan catch(Error) below.
                val filterList = SourceRuntime.run(source, SourceRuntimeOperation.FilterList, ioDispatcher) {
                    getFilterList()
                }.getOrElse { FilterList() }
                // KMK <--
                val searchParams = GenreFilterMapper.buildSearch(
                    filterList,
                    plan.tags,
                    aliasCandidates,
                    plan.forceTextOnly,
                    blockedGenres = tasteProfile.blockedGroups.toList(),
                )

                queryCount++
                // KMK --> v0.7.35: force IO dispatcher — getSearchManga performs network I/O
                // KMK v0.8.10-fix4: routed through SourceRuntime instead of a raw call inside
                // withTimeoutOrNull -- records a recoverable extension LinkageError in
                // SourceRuntimeFailureRegistry and reports it as this query plan's own error/reason
                // instead of only being caught by the outer per-plan catch(Error) below.
                val searchResult = withTimeoutOrNull(PLAN_TIMEOUT_MS) {
                    SourceRuntime.run(source, SourceRuntimeOperation.Search, ioDispatcher) {
                        getSearchManga(1, searchParams.textQuery, searchParams.filters)
                    }
                }
                // KMK <--

                if (searchResult == null) {
                    reasons.add("Plan ${plan.type.name}: timed out")
                    errorCount++
                    continue
                }
                val page = searchResult.getOrElse { throwable ->
                    errorCount++
                    val errorLabel = if (throwable.javaClass.name.contains("NetworkOnMainThreadException")) {
                        "internal-threading-error"
                    } else {
                        "internal failure"
                    }
                    reasons.add("Plan ${plan.type.name}: error — $errorLabel")
                    continue
                }

                querySuccessCount++
                if (page.mangas.isEmpty()) {
                    noMatchesCount++
                    reasons += "Plan ${plan.type.name}: no raw results"
                    continue
                }

                val sample = page.mangas.take(RAW_CAP)
                for (raw in sample) {
                    if (raw.url.isBlank()) continue
                    val previous = rawByUrl[raw.url]
                    if (previous == null || previous.getGenres().orEmpty().none { it.isNotBlank() }) {
                        rawByUrl[raw.url] = raw
                    }
                }
                reasons += "Plan ${plan.type.name}: ${sample.size} sampled results"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorCount++
                // KMK --> v0.7.35: classify NetworkOnMainThreadException as an internal probe
                // threading bug so it is visible in diagnostics but does not lower source quality.
                val errorLabel = if (e.javaClass.name.contains("NetworkOnMainThreadException")) {
                    "internal-threading-error"
                } else {
                    "internal failure"
                }
                reasons.add("Plan ${plan.type.name}: error — $errorLabel")
                // KMK <--
            }
            // KMK v0.8.10-fix4: the fix3 catch(Error) that used to sit here is no longer needed --
            // every direct source call in this loop (getFilterList, getSearchManga, getMangaUpdate)
            // now goes through SourceRuntime.run(), which already unwraps/classifies a recoverable
            // extension LinkageError into this query plan's own errorCount/reasons above (via
            // .getOrElse{}/.getOrNull()) and rethrows anything genuinely fatal directly. A raw Error
            // reaching this point would not be from a source call at all, so it is intentionally
            // left to propagate rather than swallowed here.
        }

        var enrichmentAttempts = 0
        var enrichedCandidateCount = 0
        val sampled = rawByUrl.map { (url, raw) ->
            val manga = raw.toDomainManga(source.id).copy(url = url)
            if (!manga.needsProbeEnrichment() || enrichmentAttempts >= ENRICH_CAP_PER_RUN) return@map manga

            enrichmentAttempts++
            val enriched = withTimeoutOrNull(ENRICH_TIMEOUT_MS) {
                SourceRuntime.run(source, SourceRuntimeOperation.MangaUpdate, ioDispatcher) {
                    getMangaUpdate(
                        manga = raw,
                        chapters = emptyList(),
                        fetchDetails = true,
                        fetchChapters = false,
                    ).manga
                }.getOrNull()
            }
            if (enriched == null) {
                manga
            } else {
                enrichedCandidateCount++
                enriched.toDomainManga(source.id).copy(url = url)
            }
        }
        val knownWorks = readKnownWorks(sampled)
        val distinctSamples = distinctSourceDiscoverySamples(sampled, knownWorks)
        val hasSampleEvidence = querySuccessCount > 0 &&
            (distinctSamples.isNotEmpty() || noMatchesCount == querySuccessCount)
        val knownCandidateCount = knownWorks?.takeIf { hasSampleEvidence }?.let { works ->
            distinctSamples.count { works.getValue(it.sourceDiscoveryKey).known }
        }
        val unseen = distinctSamples.filterNot { knownWorks?.get(it.sourceDiscoveryKey)?.known == true }
        val scored = unseen.filterNot { it.needsProbeEnrichment() }
            .map { PersonalRecommendationScorer.score(it, tasteProfile, aliasMap) }
        val visible = scored.filter { !it.blocked && it.score > 0.0 && it.matchedGroups.isNotEmpty() }
        val weakMetadataCandidateCount = distinctSamples.count { it.needsProbeEnrichment() }

        return SourceRecommendationFitProbeOutcome(
            queryCount = queryCount,
            querySuccessCount = querySuccessCount,
            rawResultCount = distinctSamples.size,
            visibleCandidateCount = visible.size,
            filteredOutCount = scored.size - visible.size,
            blockedTagCandidateCount = scored.count { it.blocked },
            matchedGroupCount = visible.flatMap { it.matchedGroups }.distinct().size,
            noMatchesCount = noMatchesCount,
            errorCount = errorCount,
            avgCandidateScore = if (visible.isEmpty()) 0.0 else visible.map { it.score }.average(),
            reasons = reasons,
            enrichedCandidateCount = enrichedCandidateCount,
            weakMetadataCandidateCount = weakMetadataCandidateCount,
            newMatchCount = knownCandidateCount?.let {
                visible.size.takeIf { count -> count > 0 || unseen.none { it.needsProbeEnrichment() } }
            },
            knownCandidateCount = knownCandidateCount,
            metadataCandidateCount = distinctSamples.size - weakMetadataCandidateCount,
        )
    }

    private fun topTags(profile: TasteProfile): List<String> {
        val preferred = profile.explicitTagPreferences.filterValues { it == TagPreference.PREFER.value }.keys
        val learned = profile.learnedTagWeights.entries
            .filter { it.value > 0.3 && it.key !in profile.explicitTagPreferences }
            .sortedByDescending { it.value }
            .map { it.key }
        return (preferred + learned).filter { it.isNotBlank() && it !in profile.blockedGroups }.take(5)
    }

    private fun buildAliasCandidates(
        topTags: List<String>,
        groupToAliases: Map<String, List<String>>,
    ): Map<String, List<String>> = buildMap {
        for (tag in topTags) {
            val builtIn = GenreFilterMapper.BUILT_IN_SYNONYMS[tag]
            val user = groupToAliases[tag]
            val merged = buildList {
                if (builtIn != null) addAll(builtIn)
                if (user != null) addAll(user)
            }
            if (merged.isNotEmpty()) put(tag, merged)
        }
    }
}

// KMK --> v0.7.13: probe-local enrichment check — genre absence is the signal, not initialized flag
private fun Manga.needsProbeEnrichment(): Boolean = genre.orEmpty().none { it.isNotBlank() }
// KMK <--
// KMK <--

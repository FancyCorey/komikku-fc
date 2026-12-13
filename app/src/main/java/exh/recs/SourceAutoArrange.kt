package exh.recs

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import exh.recs.discovery.SourceEvidenceSelectionPolicy
import exh.recs.evaluation.SourceAutoRecheckPolicy
import exh.recs.sourceprefs.RecommendationSourcePreferenceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.history.repository.RecentReadingRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetDisabledRecommendationSources
import tachiyomi.domain.taste.interactor.GetSourceEvaluations
import tachiyomi.domain.taste.interactor.GetSourceRecommendationFit
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

// KMK -->

/**
 * Orders the For You sources by match quality and reading, around the ones the user placed. Pinned, disabled and disliked
 * sources keep their positions; every other source is refilled into the free positions by score. Pure, so it can be tested
 * alone.
 */
internal object SourceAutoArrange {
    private const val MAX_VISIBLE_MATCHES = 5
    private const val LOVE_BONUS = 0.16
    private const val LIKE_BONUS = 0.08

    fun preferenceBonuses(loved: String, liked: String): Map<Long, Double> =
        preferenceBonuses(RecommendationSourcePreferenceStore.parse(loved), RecommendationSourcePreferenceStore.parse(liked))

    fun preferenceBonuses(loved: Set<String>, liked: Set<String>): Map<Long, Double> {
        val lovedIds = RecommendationSourcePreferenceStore.installedSourceIds(loved)
        val likedIds = RecommendationSourcePreferenceStore.installedSourceIds(liked)
        return likedIds.associateWith { LIKE_BONUS } + lovedIds.associateWith { LOVE_BONUS }
    }

    fun matchScores(rows: Map<Source, PersonalRecommendationResult>): Map<Long, Double> =
        rows.mapNotNull { (source, result) ->
            val row = result as? PersonalRecommendationResult.Success ?: return@mapNotNull null
            if (row.isEmpty) return@mapNotNull null
            val score = row.result.asSequence()
                .filter { !it.looser && it.score.isFinite() && it.score > 0.0 }
                .map { it.score }
                .sortedDescending()
                .take(MAX_VISIBLE_MATCHES)
                .sum()
            source.id to score
        }.toMap()

    /** Blend the fresh matches with the source's quality and the reader's explicit preference. */
    fun arrangeVisibleRows(
        order: List<Source>,
        matchScores: Map<Long, Double>,
        pinned: Set<Long>,
        quality: Map<Long, Double>,
        preferenceBonuses: Map<Long, Double>,
    ): List<Source> {
        val evidence = order.filter { it.id !in pinned && it.id in matchScores }
        if (evidence.size < 2) return order
        val movable = evidence.toHashSet()
        val bestMatch = evidence.maxOf { matchScores.getValue(it.id) }.takeIf { it > 0.0 } ?: return order
        val ranked = evidence.sortedWith(
            compareByDescending<Source> { matchScores.getValue(it.id) > 0.0 }
                .thenByDescending { source ->
                    val tasteFit = matchScores.getValue(source.id) / bestMatch
                    QUALITY_WEIGHT * quality.getOrDefault(source.id, 0.0) +
                        TASTE_WEIGHT * tasteFit +
                        preferenceBonuses.getOrDefault(source.id, 0.0)
                },
        ).iterator()
        return order.map { if (it in movable) ranked.next() else it }
    }

    private const val QUALITY_WEIGHT = 0.5
    private const val TASTE_WEIGHT = 0.5
    private const val HISTORY_SHARE_WITH_EVALUATION = 0.25
    private const val HISTORY_SHARE_WITHOUT_EVALUATION = 0.5

    fun qualityScores(
        sources: Set<Long>,
        measuredQuality: Map<Long, Double>,
        fitScores: Map<Long, Int>,
    ): Map<Long, Double> = buildMap {
        for (id in sources) {
            // The evaluation score already accounts for how many distinct new works surfaced.
            val measured = measuredQuality[id]?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)
            val historical = fitScores[id]?.takeIf { it >= 0 }
                ?.toDouble()?.div(SourceFitLabel.GreatFit.fitScore)
            val quality = when {
                measured != null && historical != null ->
                    measured * (1.0 - HISTORY_SHARE_WITH_EVALUATION) + historical * HISTORY_SHARE_WITH_EVALUATION
                measured != null -> measured
                historical != null -> historical * HISTORY_SHARE_WITHOUT_EVALUATION
                else -> continue
            }
            put(id, quality)
        }
    }

    fun arrange(
        order: List<Long>,
        movable: Set<Long>,
        quality: Map<Long, Double>,
        reading: Map<Long, Int>,
        preferenceBonuses: Map<Long, Double>,
    ): List<Long> {
        val candidates = order.filter { it in movable }
        if (candidates.size < 2) return order
        val maxReading = candidates.maxOf { reading[it] ?: 0 }
        val sorted = candidates.sortedByDescending { id ->
            val readingFit = if (maxReading > 0) (reading[id] ?: 0).toDouble() / maxReading else 0.0
            QUALITY_WEIGHT * quality.getOrDefault(id, 0.0) +
                TASTE_WEIGHT * readingFit +
                preferenceBonuses.getOrDefault(id, 0.0)
        }.iterator()
        return order.map { if (it in movable) sorted.next() else it }
    }
}

/**
 * Keeps the stored For You source order arranged while auto-arrange is on. Reruns when the switch, the pins, evaluations,
 * fit history, disabled sources or installed extensions change.
 */
class SourceAutoArrangeRunner(
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val extensionManager: ExtensionManager = Injekt.get(),
    private val getSourceEvaluations: GetSourceEvaluations = Injekt.get(),
    private val getSourceRecommendationFit: GetSourceRecommendationFit = Injekt.get(),
    private val getDisabledRecommendationSources: GetDisabledRecommendationSources = Injekt.get(),
    private val recentReadingRepository: RecentReadingRepository = Injekt.get(),
) {
    private val mutableQuality = MutableStateFlow<Map<Long, Double>>(emptyMap())
    internal val quality = mutableQuality.asStateFlow()
    private val mutableDisplayedOrder = MutableStateFlow<ForYouSourceOrderSnapshot?>(null)
    internal val displayedOrder = mutableDisplayedOrder.asStateFlow()

    internal fun recordDisplayedOrder(order: ForYouSourceOrderSnapshot?) {
        mutableDisplayedOrder.value = order
    }

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        combine(
            listOf<Flow<Any?>>(
                sourcePreferences.recommendationSourceAutoArrange().changes(),
                sourcePreferences.recommendationPinnedSourceIds().changes(),
                sourcePreferences.recommendationSourceOrder().changes().map { it.isBlank() }.distinctUntilChanged(),
                sourcePreferences.recommendationSourceFitStats().changes(),
                sourcePreferences.lovedRecommendationSourceKeys().changes(),
                sourcePreferences.likedRecommendationSourceKeys().changes(),
                sourcePreferences.dislikedRecommendationSourceKeys().changes(),
                sourcePreferences.dislikedSourceQualityKeys().changes(),
                getSourceEvaluations.observeChanges(),
                getDisabledRecommendationSources.subscribe(),
                extensionManager.installedExtensionsFlow,
            ),
        ) { Unit }
            .debounce(DEBOUNCE_MS)
            .onEach {
                if (!sourcePreferences.recommendationSourceAutoArrange().get()) {
                    mutableQuality.value = emptyMap()
                    return@onEach
                }
                try {
                    arrangeNow()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) { "Could not auto-arrange For You sources" }
                }
            }
            .flowOn(Dispatchers.IO)
            .launchIn(scope)
    }

    private suspend fun arrangeNow() {
        val installed = SourceAutoRecheckPolicy.installedSourceIdentities(extensionManager.installedExtensionsFlow.value)
        if (installed.size < 2) {
            mutableQuality.value = emptyMap()
            return
        }
        val disabled = getDisabledRecommendationSources.await().toSet()
        val measured = SourceEvidenceSelectionPolicy.installedDiscoveryScores(
            installed,
            getSourceEvaluations.awaitAll(),
            getSourceRecommendationFit.awaitAll(),
        )
        val fitScores = SourceFitStatsStore.parse(sourcePreferences.recommendationSourceFitStats().get())
            .mapValues { (_, stats) -> stats.fitLabel.fitScore }
        val quality = SourceAutoArrange.qualityScores(installed.keys, measured, fitScores)
        val reading = readingBySource()
        // The reader can drag, pin, switch modes, or reset while the evidence is being read.
        synchronized(sourcePreferences) {
            val priority = sourcePreferences.recommendationSourcePriority()
            if (!priority.automatic) return
            val stored = RecommendationSourceOrdering.parse(priority.order)
            val order = RecommendationSourceOrdering.applyAll(sourceManager.getVisibleSources(), stored).map { it.id }
            val pinned = priority.pins.mapNotNullTo(mutableSetOf()) { it.toLongOrNull() }
            val disliked = RecommendationSourcePreferenceStore.installedSourceIds(
                RecommendationSourcePreferenceStore.parse(sourcePreferences.dislikedRecommendationSourceKeys().get()) +
                    RecommendationSourcePreferenceStore.parse(sourcePreferences.dislikedSourceQualityKeys().get()),
            )
            val movable = order.filterTo(mutableSetOf()) {
                it in installed && it !in pinned && it !in disabled && it !in disliked
            }
            val preferenceBonuses = SourceAutoArrange.preferenceBonuses(
                sourcePreferences.lovedRecommendationSourceKeys().get(),
                sourcePreferences.likedRecommendationSourceKeys().get(),
            )
            mutableQuality.value = quality
            val arranged = SourceAutoArrange.arrange(order, movable, quality, reading, preferenceBonuses)
            if (arranged != order) {
                val merged = RecommendationSourceOrdering.mergeVisibleOrder(stored, arranged, order.toSet())
                sourcePreferences.saveRecommendationSourceOrder(RecommendationSourceOrdering.serialize(merged))
            }
        }
    }

    /** Different manga read from each source in the last [READING_WINDOW_DAYS] days. */
    private suspend fun readingBySource(): Map<Long, Int> {
        val since = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(READING_WINDOW_DAYS)
        return recentReadingRepository.getRecentMangaCountsBySource(since)
    }

    private companion object {
        const val DEBOUNCE_MS = 2_000L
        const val READING_WINDOW_DAYS = 90L
    }
}

// KMK <--

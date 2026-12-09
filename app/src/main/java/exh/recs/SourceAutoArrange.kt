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

    /** Prioritize useful matches from this run, bounded so a long row cannot win on size alone. */
    fun arrangeVisibleRows(
        order: List<Source>,
        rows: Map<Source, PersonalRecommendationResult>,
        pinned: Set<Long>,
    ): List<Source> {
        val evidence = order.mapNotNull { source ->
            if (source.id in pinned) return@mapNotNull null
            val row = rows[source] as? PersonalRecommendationResult.Success ?: return@mapNotNull null
            if (row.isEmpty) return@mapNotNull null
            val score = row.result.asSequence()
                .filter { !it.looser && it.score.isFinite() && it.score > 0.0 }
                .map { it.score }
                .sortedDescending()
                .take(MAX_VISIBLE_MATCHES)
                .sum()
            source to score
        }.toMap()
        if (evidence.size < 2) return order
        val ranked = evidence.keys.sortedByDescending(evidence::getValue).iterator()
        return order.map { if (it in evidence) ranked.next() else it }
    }

    const val QUALITY_WEIGHT = 0.5
    const val READING_WEIGHT = 0.5

    /** A source without measured discovery scores counts its rolling fit label at this share. */
    const val FIT_LABEL_SHARE = 0.5

    fun arrange(
        order: List<Long>,
        movable: Set<Long>,
        measuredQuality: Map<Long, Double>,
        fitScores: Map<Long, Int>,
        reading: Map<Long, Int>,
    ): List<Long> {
        val candidates = order.filter { it in movable }
        if (candidates.size < 2) return order
        val maxMeasured = candidates.maxOf { measuredQuality[it] ?: 0.0 }
        val maxFit = candidates.maxOf { fitScores[it] ?: 0 }
        val maxReading = candidates.maxOf { reading[it] ?: 0 }
        fun quality(id: Long): Double {
            val measured = measuredQuality[id]
            return when {
                measured != null && maxMeasured > 0.0 -> (measured / maxMeasured).coerceIn(0.0, 1.0)
                maxFit > 0 -> ((fitScores[id] ?: 0).coerceAtLeast(0).toDouble() / maxFit) * FIT_LABEL_SHARE
                else -> 0.0
            }
        }
        fun readingShare(id: Long): Double =
            if (maxReading > 0) (reading[id] ?: 0).toDouble() / maxReading else 0.0
        val sorted = candidates
            .sortedByDescending { QUALITY_WEIGHT * quality(it) + READING_WEIGHT * readingShare(it) }
            .iterator()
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
    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        combine(
            listOf<Flow<Any?>>(
                sourcePreferences.recommendationSourceAutoArrange().changes(),
                sourcePreferences.recommendationPinnedSourceIds().changes(),
                sourcePreferences.recommendationSourceOrder().changes().map { it.isBlank() }.distinctUntilChanged(),
                sourcePreferences.recommendationSourceFitStats().changes(),
                getSourceEvaluations.subscribeAll(),
                getDisabledRecommendationSources.subscribe(),
                extensionManager.installedExtensionsFlow,
            ),
        ) { Unit }
            .debounce(DEBOUNCE_MS)
            .onEach {
                if (!sourcePreferences.recommendationSourceAutoArrange().get()) return@onEach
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
        if (installed.size < 2) return
        val disabled = getDisabledRecommendationSources.await().toSet()
        val measured = SourceEvidenceSelectionPolicy.installedDiscoveryScores(
            installed,
            getSourceEvaluations.awaitAll(),
            getSourceRecommendationFit.awaitAll(),
        )
        val fitScores = SourceFitStatsStore.parse(sourcePreferences.recommendationSourceFitStats().get())
            .mapValues { (_, stats) -> stats.fitLabel.fitScore }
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
            val arranged = SourceAutoArrange.arrange(order, movable, measured, fitScores, reading)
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

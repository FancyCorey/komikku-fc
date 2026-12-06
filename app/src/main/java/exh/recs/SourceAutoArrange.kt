package exh.recs

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.repository.MangaRepository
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
    private val historyRepository: HistoryRepository = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
) {
    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        combine(
            listOf<Flow<Any?>>(
                sourcePreferences.recommendationSourceAutoArrange().changes(),
                sourcePreferences.recommendationPinnedSourceIds().changes(),
                sourcePreferences.recommendationSourceFitStats().changes(),
                getSourceEvaluations.subscribeAll(),
                getDisabledRecommendationSources.subscribe(),
                extensionManager.installedExtensionsFlow,
            ),
        ) { values -> values }
            .debounce(DEBOUNCE_MS)
            .onEach { values ->
                if (values[0] != true) return@onEach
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
        val orderPref = sourcePreferences.recommendationSourceOrder()
        val visible = sourceManager.getVisibleSources()
        val order = RecommendationSourceOrdering.applyAll(visible, RecommendationSourceOrdering.parse(orderPref.get()))
            .map { it.id }
        val installed = SourceAutoRecheckPolicy.installedSourceIdentities(extensionManager.installedExtensionsFlow.value)
        val pinned = sourcePreferences.recommendationPinnedSourceIds().get().mapNotNullTo(mutableSetOf()) { it.toLongOrNull() }
        val disliked = RecommendationSourcePreferenceStore.installedSourceIds(
            RecommendationSourcePreferenceStore.parse(sourcePreferences.dislikedRecommendationSourceKeys().get()) +
                RecommendationSourcePreferenceStore.parse(sourcePreferences.dislikedSourceQualityKeys().get()),
        )
        val disabled = getDisabledRecommendationSources.await().toSet()
        val movable = order.filterTo(mutableSetOf()) {
            it in installed && it !in pinned && it !in disabled && it !in disliked
        }
        val measured = SourceEvidenceSelectionPolicy.installedDiscoveryScores(
            installed,
            getSourceEvaluations.awaitAll(),
            getSourceRecommendationFit.awaitAll(),
        )
        val fitScores = SourceFitStatsStore.parse(sourcePreferences.recommendationSourceFitStats().get())
            .mapValues { (_, stats) -> stats.fitLabel.fitScore }
        val arranged = SourceAutoArrange.arrange(order, movable, measured, fitScores, readingBySource())
        if (arranged == order) return
        val merged = RecommendationSourceOrdering.mergeVisibleOrder(
            existingStoredOrder = RecommendationSourceOrdering.parse(orderPref.get()),
            visibleOrderedIds = arranged,
            allVisibleSourceIds = order.toSet(),
        )
        orderPref.set(RecommendationSourceOrdering.serialize(merged))
    }

    /** Different manga read from each source in the last [READING_WINDOW_DAYS] days. */
    private suspend fun readingBySource(): Map<Long, Int> {
        val since = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(READING_WINDOW_DAYS)
        val mangaIds = historyRepository.getHistory("", null, null, null).first()
            .filter { (it.readAt?.time ?: 0L) >= since }
            .mapTo(mutableSetOf()) { it.mangaId }
        if (mangaIds.isEmpty()) return emptyMap()
        return mangaRepository.getMangaByIds(mangaIds).map { it.source }
            .groupingBy { it }
            .eachCount()
    }

    private companion object {
        const val DEBOUNCE_MS = 2_000L
        const val READING_WINDOW_DAYS = 90L
    }
}

// KMK <--

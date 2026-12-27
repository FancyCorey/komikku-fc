package exh.recs.anilist

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import logcat.LogPriority
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class AniListChartsScreenModel(
    private val getChart: GetAniListChart = Injekt.get(),
) : StateScreenModel<AniListChartsScreenModel.State>(State()) {

    /** @param entries null while loading. */
    data class State(
        val chart: AniListChart = AniListChart.TRENDING,
        val entries: List<AniListChartEntry>? = null,
        val failed: Boolean = false,
    )

    private var job: Job? = null

    fun choose(chart: AniListChart) {
        if (chart == state.value.chart) return
        mutableState.update { State(chart) }
        load()
    }

    /** Also run when the row comes back on screen, so a title added since then is marked as in the library. */
    fun load() {
        job?.cancel()
        val chart = state.value.chart
        mutableState.update { it.copy(failed = false) }
        job = screenModelScope.launchIO {
            val entries = try {
                getChart.await(chart)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "Couldn't load the AniList list: ${e::class.simpleName}" }
                null
            }
            mutableState.update {
                when {
                    it.chart != chart -> it
                    entries == null -> it.copy(failed = it.entries == null)
                    else -> it.copy(entries = entries, failed = false)
                }
            }
        }
    }
}

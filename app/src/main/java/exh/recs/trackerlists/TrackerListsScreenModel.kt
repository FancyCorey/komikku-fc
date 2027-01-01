package exh.recs.trackerlists

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import logcat.LogPriority
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class TrackerListsScreenModel(
    private val preferences: TrackerListsPreferences = Injekt.get(),
    private val getList: GetTrackerList = Injekt.get(),
) : StateScreenModel<TrackerListsScreenModel.State>(
    State(
        place = preferences.place.get(),
        slot = preferences.slot.get(),
        all = TrackerListsPreferences.ordered(preferences.order.get()),
        enabled = preferences.enabled.get(),
    ),
) {

    /** @param entries null while loading. */
    data class State(
        val place: TrackerListsPlace = TrackerListsPlace.BOTTOM,
        val slot: Int = 0,
        val all: List<TrackerListService> = TrackerListService.entries,
        val enabled: Set<String> = setOf(TrackerListService.ANILIST.name),
        private val chosenService: TrackerListService? = null,
        private val chosenSort: TrackerListSort = TrackerListSort.TRENDING,
        val entries: List<TrackerListEntry>? = null,
        val failed: Boolean = false,
    ) {
        val shown: List<TrackerListService> = all.filter { it.name in enabled }
        val spot: TrackerListsSpot get() = TrackerListsSpot(place, slot)
        val visible: Boolean get() = place != TrackerListsPlace.HIDDEN && shown.isNotEmpty()

        /** Null when every tracker is off. */
        val service: TrackerListService? get() = chosenService?.takeIf { it in shown } ?: shown.firstOrNull()
        val sort: TrackerListSort get() = service?.sorts?.let { sorts -> chosenSort.takeIf { it in sorts } ?: sorts.first() } ?: chosenSort
    }

    private var job: Job? = null
    private var placeBeforeHiding = TrackerListsPlace.BOTTOM

    init {
        combine(preferences.place.changes(), preferences.order.changes(), preferences.enabled.changes(), ::Triple)
            .onEach { (place, order, enabled) ->
                change { it.copy(place = place, all = TrackerListsPreferences.ordered(order), enabled = enabled) }
            }
            .launchIn(screenModelScope)
        preferences.slot.changes()
            .onEach { slot -> change { it.copy(slot = slot) } }
            .launchIn(screenModelScope)
    }

    fun choose(service: TrackerListService) = change { it.copy(chosenService = service) }

    fun choose(sort: TrackerListSort) = change { it.copy(chosenSort = sort) }

    fun place(place: TrackerListsPlace) {
        val current = preferences.place.get()
        if (current != TrackerListsPlace.HIDDEN) placeBeforeHiding = current
        preferences.place.set(place)
    }

    fun place(spot: TrackerListsSpot) {
        if (spot.place == TrackerListsPlace.BETWEEN) preferences.slot.set(spot.slot)
        // At once, so the dragged row doesn't jump back while the preferences are saved.
        change { it.copy(place = spot.place, slot = if (spot.place == TrackerListsPlace.BETWEEN) spot.slot else it.slot) }
        place(spot.place)
    }

    fun undoHide() = preferences.place.set(placeBeforeHiding)

    fun setEnabled(service: TrackerListService, enabled: Boolean) {
        val current = preferences.enabled.get()
        preferences.enabled.set(if (enabled) current + service.name else current - service.name)
    }

    fun move(from: Int, to: Int) {
        val order = TrackerListsPreferences.ordered(preferences.order.get()).toMutableList()
        if (from !in order.indices || to !in order.indices || from == to) return
        order.add(to, order.removeAt(from))
        // At once, so a dragged row doesn't jump back while the preference is saved.
        change { it.copy(all = order) }
        preferences.order.set(order.joinToString(",") { it.name })
    }

    private fun change(update: (State) -> State) {
        val before = state.value
        mutableState.update {
            val next = update(it)
            if (next.service == it.service && next.sort == it.sort) next else next.copy(entries = null, failed = false)
        }
        val now = state.value
        // The first list is loaded once the row is on screen.
        if (job != null && now.visible && (now.service != before.service || now.sort != before.sort)) load()
    }

    /** Also run when the row comes back on screen, so a title added since then is marked as in the library. */
    fun load() {
        job?.cancel()
        val service = state.value.service ?: return
        val sort = state.value.sort
        mutableState.update { it.copy(failed = false) }
        job = screenModelScope.launchIO {
            val entries = try {
                getList.await(service, sort)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "Couldn't load the ${service.title} list: ${e::class.simpleName}" }
                null
            }
            mutableState.update {
                when {
                    it.service != service || it.sort != sort -> it
                    entries == null -> it.copy(failed = it.entries == null)
                    else -> it.copy(entries = entries, failed = false)
                }
            }
        }
    }
}

package eu.kanade.tachiyomi.ui.history

import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import logcat.LogPriority
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.history.service.HistoryPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class HistorySettingsScreenModel(
    val historyPreferences: HistoryPreferences = Injekt.get(),
    // KMK -->
    val libraryPreferences: LibraryPreferences = Injekt.get(),
    getCategories: GetCategories = Injekt.get(),
    // KMK <--
) : ScreenModel {

    // KMK -->
    val categories: StateFlow<List<Category>> = getCategories.subscribe()
        .map { it.filterNot(Category::isSystemCategory) }
        .catch { logcat(LogPriority.ERROR, it) }
        .stateIn(screenModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    // KMK <--

    fun toggleFilter(preference: (HistoryPreferences) -> Preference<TriState>) {
        preference(historyPreferences).getAndSet {
            it.next()
        }
    }

    fun toggleSwitch(preference: (HistoryPreferences) -> Preference<Boolean>) {
        preference(historyPreferences).getAndSet { !it }
    }
}

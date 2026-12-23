package eu.kanade.tachiyomi.ui.browse.extension

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.ExtensionFilterScreen
import eu.kanade.presentation.util.Screen
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen

class ExtensionFilterScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { ExtensionFilterScreenModel() }
        val state by screenModel.state.collectAsState()

        // KMK: an initial error used to leave this screen on the spinner indefinitely.
        when (val current = state) {
            ExtensionFilterState.Loading -> LoadingScreen()
            ExtensionFilterState.Failed -> EmptyScreen(
                stringRes = KMR.strings.kmk_filter_languages_error,
                actions = persistentListOf(
                    EmptyScreenAction(MR.strings.action_retry, Icons.Filled.Refresh, screenModel::retry),
                ),
            )
            is ExtensionFilterState.Success -> ExtensionFilterScreen(
                navigateUp = navigator::pop,
                state = current,
                onClickToggle = screenModel::toggle,
            )
        }
    }
}

package eu.kanade.tachiyomi.ui.setting

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.more.settings.screen.SearchableSettings
import eu.kanade.presentation.more.settings.screen.SettingsAppearanceScreen
import eu.kanade.presentation.more.settings.screen.SettingsDataScreen
import eu.kanade.presentation.more.settings.screen.SettingsMainScreen
import eu.kanade.presentation.more.settings.screen.SettingsMangadexScreen
import eu.kanade.presentation.more.settings.screen.SettingsTrackingScreen
import eu.kanade.presentation.more.settings.screen.about.AboutScreen
import eu.kanade.presentation.util.DefaultNavigatorScreenTransition
import eu.kanade.presentation.util.LocalBackPress
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.isTabletUi
import tachiyomi.presentation.core.components.TwoPanelBox

class SettingsScreen(
    private val destination: Int? = null,
) : Screen() {

    constructor(destination: Destination) : this(destination.id)

    // KMK -->
    @Transient
    private var pages: Navigator? = null

    /** Goes back to [page] if it's open in here, and says whether it was. */
    internal fun returnTo(page: cafe.adriel.voyager.core.screen.Screen): Boolean =
        pages?.returnToOpenPage(page) ?: false
    // KMK <--

    @Composable
    override fun Content() {
        val parentNavigator = LocalNavigator.currentOrThrow
        // Contextual shortcuts open the requested settings page by itself. Keep the two-pane shell
        // for the general Settings entry point, but omit the unrelated category list for Tracking.
        if (!isTabletUi() || destination == Destination.Tracking.id) {
            Navigator(
                screen = when (destination) {
                    Destination.About.id -> AboutScreen()
                    Destination.DataAndStorage.id -> SettingsDataScreen
                    Destination.Tracking.id -> SettingsTrackingScreen
                    // KMK -->
                    Destination.Mangadex.id -> SettingsMangadexScreen
                    // KMK <--
                    else -> SettingsMainScreen
                },
                onBackPressed = null,
            ) {
                // KMK -->
                SideEffect { pages = it }
                // KMK <--
                val pop: () -> Unit = {
                    if (it.canPop) {
                        it.pop()
                    } else {
                        parentNavigator.pop()
                    }
                }
                CompositionLocalProvider(LocalBackPress provides pop) {
                    DefaultNavigatorScreenTransition(navigator = it)
                }
            }
        } else {
            Navigator(
                screen = when (destination) {
                    Destination.About.id -> AboutScreen()
                    Destination.DataAndStorage.id -> SettingsDataScreen
                    Destination.Tracking.id -> SettingsTrackingScreen
                    // KMK -->
                    Destination.Mangadex.id -> SettingsMangadexScreen
                    // KMK <--
                    else -> SettingsAppearanceScreen
                },
                onBackPressed = null,
            ) {
                // KMK -->
                SideEffect { pages = it }
                // KMK <--
                val insets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal)
                TwoPanelBox(
                    modifier = Modifier
                        .windowInsetsPadding(insets)
                        .consumeWindowInsets(insets),
                    startContent = {
                        CompositionLocalProvider(LocalBackPress provides parentNavigator::pop) {
                            SettingsMainScreen.Content(twoPane = true)
                        }
                    },
                    endContent = { DefaultNavigatorScreenTransition(navigator = it) },
                )
            }
        }
    }

    sealed class Destination(val id: Int) {
        data object About : Destination(0)
        data object DataAndStorage : Destination(1)
        data object Tracking : Destination(2)
        // KMK -->
        // Komikku destinations start at 100 to stay clear of ids upstream adds.
        data object Mangadex : Destination(100)
        // KMK <--
    }
}

// KMK -->
/** Goes back to [page] if this navigator has it open, and says whether it did. */
internal fun Navigator.returnToOpenPage(page: cafe.adriel.voyager.core.screen.Screen): Boolean {
    if (items.none { it::class == page::class }) return false
    popUntil { it::class == page::class }
    return true
}

/** Shows [page] for a tapped notification, without opening a second copy when it's already open. */
internal fun Navigator.showSettingsPage(page: cafe.adriel.voyager.core.screen.Screen, highlight: String? = null) {
    SearchableSettings.highlightKey = highlight
    val top = lastItem
    if ((top as? SettingsScreen)?.returnTo(page) == true || returnToOpenPage(page)) {
        SearchableSettings.highlightAgain()
    } else {
        popUntilRoot()
        push(page)
    }
}
// KMK <--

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
import eu.kanade.presentation.more.settings.screen.SettingsConnectionScreen
import eu.kanade.presentation.more.settings.screen.SettingsDataScreen
import eu.kanade.presentation.more.settings.screen.SettingsDiscordScreen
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
    // KMK: opens on this page, for a tapped notification
    private val page: cafe.adriel.voyager.core.screen.Screen? = null,
) : Screen() {

    constructor(destination: Destination) : this(destination.id)

    // KMK -->
    @Transient
    private var pages: Navigator? = null

    @Transient
    private var returnPage: cafe.adriel.voyager.core.screen.Screen? = null

    internal fun hasOpen(page: cafe.adriel.voyager.core.screen.Screen): Boolean =
        pages?.items.orEmpty().any { it::class == page::class }

    /** Goes back to [page], which [hasOpen]. While another screen covers this one, that waits until it's shown again. */
    internal fun returnTo(page: cafe.adriel.voyager.core.screen.Screen, covered: Boolean) {
        if (covered) returnPage = page else pages?.returnToOpenPage(page)
    }

    private fun onShown(navigator: Navigator) {
        pages = navigator
        returnPage?.let(navigator::returnToOpenPage)
        returnPage = null
    }
    // KMK <--

    @Composable
    override fun Content() {
        val parentNavigator = LocalNavigator.currentOrThrow
        // Contextual shortcuts open the requested settings page by itself. Keep the two-pane shell
        // for the general Settings entry point, but omit the unrelated category list for Tracking.
        if (!isTabletUi() || destination == Destination.Tracking.id) {
            Navigator(
                screen = /* KMK --> */ page ?: /* KMK <-- */ when (destination) {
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
                SideEffect { onShown(it) }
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
            val start = /* KMK --> */ page ?: /* KMK <-- */ when (destination) {
                Destination.About.id -> AboutScreen()
                Destination.DataAndStorage.id -> SettingsDataScreen
                Destination.Tracking.id -> SettingsTrackingScreen
                // KMK -->
                Destination.Mangadex.id -> SettingsMangadexScreen
                // KMK <--
                else -> SettingsAppearanceScreen
            }
            Navigator(
                // KMK: a page inside a section opens on top of it, so the list still shows where you are
                screens = listOfNotNull(SettingsConnectionScreen.takeIf { start == SettingsDiscordScreen }, start),
                onBackPressed = null,
            ) {
                // KMK -->
                SideEffect { onShown(it) }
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
    val open = items.filterIsInstance<SettingsScreen>().lastOrNull { it.hasOpen(page) }
    if (open != null) {
        val covered = lastItem !== open
        popUntil { it === open }
        open.returnTo(page, covered)
        SearchableSettings.highlightAgain()
    } else {
        // Inside Settings, so the list or the back arrow leads out of the page.
        popUntilRoot()
        push(SettingsScreen(page = page))
    }
}
// KMK <--

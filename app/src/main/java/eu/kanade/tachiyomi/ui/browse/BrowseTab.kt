package eu.kanade.tachiyomi.ui.browse

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.core.preference.asState
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.components.TabbedScreen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.connections.discord.DiscordRPCService
import eu.kanade.tachiyomi.data.connections.discord.DiscordScreen
import eu.kanade.tachiyomi.ui.browse.extension.ExtensionsScreenModel
import eu.kanade.tachiyomi.ui.browse.extension.extensionsTab
import eu.kanade.tachiyomi.ui.browse.feed.FeedScreenModel
import eu.kanade.tachiyomi.ui.browse.feed.feedTab
import eu.kanade.tachiyomi.ui.browse.migration.sources.migrateSourceTab
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.browse.source.sourcesTab
import eu.kanade.tachiyomi.ui.main.MainActivity
import exh.recs.personalRecommendationsTab
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

data object BrowseTab : Tab {
    @Suppress("unused")
    private fun readResolve(): Any = BrowseTab

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.anim_browse_enter)
            return TabOptions(
                index = 3u,
                title = stringResource(MR.strings.browse),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    override suspend fun onReselect(navigator: Navigator) {
        navigator.push(GlobalSearchScreen())
    }

    private val switchToExtensionTabChannel = Channel<Unit>(1, BufferOverflow.DROP_OLDEST)

    fun showExtension() {
        switchToExtensionTabChannel.trySend(Unit)
    }

    // KMK v0.8.18-fix1: mirrors showExtension() above -- lets a caller outside BrowseTab's own
    // composition (Source Evaluation's app-bar action, the collection quick-access panel) jump to the
    // For You sub-tab once BrowseTab is the selected tab and its Content() is composed. A no-op if the
    // For You tab is hidden (hideForYouTab) -- callers must check that preference themselves before
    // offering this action, since there is nothing to switch to in that case.
    private val switchToForYouTabChannel = Channel<Unit>(1, BufferOverflow.DROP_OLDEST)

    fun showForYou() {
        switchToForYouTabChannel.trySend(Unit)
    }

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        // SY -->
        val hideFeedTab by remember { Injekt.get<UiPreferences>().hideFeedTab.asState(scope) }
        val feedTabInFront by remember { Injekt.get<UiPreferences>().feedTabInFront.asState(scope) }
        // SY <--
        // KMK -->
        val uiPreferences = remember { Injekt.get<UiPreferences>() }
        val hideMigrateTab by remember { uiPreferences.hideMigrateTab().asState(scope) }
        val hideForYouTab by remember { uiPreferences.hideForYouTab().asState(scope) }
        val browseTabOrder by remember { uiPreferences.browseTabOrder().asState(scope) }
        var editingTabs by remember { mutableStateOf(false) }
        // KMK <--

        // Hoisted for extensions tab's search bar
        val extensionsScreenModel = rememberScreenModel { ExtensionsScreenModel() }
        val extensionsState by extensionsScreenModel.state.collectAsState()

        // KMK -->
        val feedScreenModel = rememberScreenModel { FeedScreenModel() }
        val bulkFavoriteScreenModel = rememberScreenModel { BulkFavoriteScreenModel() }
        // KMK <--

        // SY -->
        // KMK --> build tab list dynamically so Migrate and For You can be hidden independently
        // KMK v0.9.0: For You sits right after Sources so a phone shows it without scrolling the tab row. Tabs are keyed so
        // showExtension() and showForYou() find their page whatever is hidden or moved.
        // KMK: the reader's own order from Edit tabs (long press a tab); visibility uses the existing hide settings
        val tabOrder = BrowseTabLayout.parse(browseTabOrder, feedTabInFront)
        val hiddenTabs = buildSet {
            if (hideFeedTab) add(BROWSE_TAB_FEED)
            if (hideForYouTab) add(BROWSE_TAB_FOR_YOU)
            if (hideMigrateTab) add(BROWSE_TAB_MIGRATE)
        }
        val keyedTabs = tabOrder.filterNot { it in hiddenTabs }.map { key ->
            key to when (key) {
                BROWSE_TAB_FEED -> feedTab(feedScreenModel, bulkFavoriteScreenModel)
                BROWSE_TAB_FOR_YOU -> personalRecommendationsTab()
                BROWSE_TAB_EXTENSIONS -> extensionsTab(extensionsScreenModel)
                BROWSE_TAB_MIGRATE -> migrateSourceTab()
                else -> sourcesTab()
            }
        }
        val tabs = keyedTabs.map { it.second }.toImmutableList()
        val extensionsIndex = keyedTabs.indexOfFirst { it.first == BROWSE_TAB_EXTENSIONS }
        val forYouIndex = keyedTabs.indexOfFirst { it.first == BROWSE_TAB_FOR_YOU }
        // KMK <--
        // SY <--

        val state = rememberPagerState { tabs.size }

        TabbedScreen(
            titleRes = MR.strings.browse,
            tabs = tabs,
            state = state,
            searchQuery = extensionsState.searchQuery,
            onChangeSearchQuery = extensionsScreenModel::search,
            // KMK -->
            feedScreenModel = feedScreenModel,
            bulkFavoriteScreenModel = bulkFavoriteScreenModel,
            onLongPressTabs = { editingTabs = true },
            onLongPressTabsLabel = stringResource(KMR.strings.browse_tabs_edit),
            // KMK <--
        )
        // KMK -->
        if (editingTabs) {
            BrowseTabsEditDialog(
                order = tabOrder,
                hidden = hiddenTabs,
                hideable = BrowseTabLayout.HIDEABLE,
                titles = mapOf(
                    BROWSE_TAB_FEED to SYMR.strings.feed,
                    BROWSE_TAB_SOURCES to MR.strings.label_sources,
                    BROWSE_TAB_FOR_YOU to KMR.strings.taste_recommendations_tab,
                    BROWSE_TAB_EXTENSIONS to MR.strings.label_extensions,
                    BROWSE_TAB_MIGRATE to MR.strings.label_migration,
                ),
                onMove = { key, delta ->
                    uiPreferences.browseTabOrder().set(BrowseTabLayout.serialize(BrowseTabLayout.move(tabOrder, key, delta)))
                },
                onShowChange = { key, shown ->
                    when (key) {
                        BROWSE_TAB_FEED -> uiPreferences.hideFeedTab.set(!shown)
                        BROWSE_TAB_FOR_YOU -> uiPreferences.hideForYouTab().set(!shown)
                        BROWSE_TAB_MIGRATE -> uiPreferences.hideMigrateTab().set(!shown)
                        else -> Unit
                    }
                },
                onReset = {
                    uiPreferences.browseTabOrder().delete()
                    uiPreferences.feedTabInFront.delete()
                    uiPreferences.hideFeedTab.delete()
                    uiPreferences.hideForYouTab().delete()
                    uiPreferences.hideMigrateTab().delete()
                },
                onDismissRequest = { editingTabs = false },
            )
        }
        // KMK <--
        LaunchedEffect(extensionsIndex) {
            switchToExtensionTabChannel.receiveAsFlow()
                // KMK --> the Extensions page wherever it sits
                .collectLatest { if (extensionsIndex >= 0) state.scrollToPage(extensionsIndex) }
            // KMK <--
        }

        // KMK v0.8.18-fix1: For You index mirrors the tabs buildList order above -- Sources,
        // (Feed if visible), Extensions, (Migrate if visible), then For You last (unless hidden, in
        // which case the tab doesn't exist and showForYou() below is a no-op since the page index
        // computed here would be out of range and scrollToPage would simply have nothing extra to do).
        LaunchedEffect(forYouIndex) {
            switchToForYouTabChannel.receiveAsFlow()
                .collectLatest {
                    if (forYouIndex >= 0) state.scrollToPage(forYouIndex)
                }
        }

        LaunchedEffect(Unit) {
            (context as? MainActivity)?.ready = true

            // AM (DISCORD) -->
            with(DiscordRPCService) {
                discordScope.launchIO { setScreen(context, DiscordScreen.BROWSE) }
            }
            // <-- AM (DISCORD)
        }
    }
}

// KMK v0.9.0 -->
private const val BROWSE_TAB_FEED = BrowseTabLayout.FEED
private const val BROWSE_TAB_SOURCES = BrowseTabLayout.SOURCES
private const val BROWSE_TAB_FOR_YOU = BrowseTabLayout.FOR_YOU
private const val BROWSE_TAB_EXTENSIONS = BrowseTabLayout.EXTENSIONS
private const val BROWSE_TAB_MIGRATE = BrowseTabLayout.MIGRATE
// KMK <--

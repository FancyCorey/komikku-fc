package eu.kanade.tachiyomi.ui.deeplink

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen

class DeepLinkScreen(
    val query: String = "",
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow

        val screenModel = rememberScreenModel {
            DeepLinkScreenModel(query = query)
        }
        val state by screenModel.state.collectAsState()
        NavigationEffect(state)
        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.action_search_hint),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            LoadingScreen(Modifier.padding(contentPadding))
        }
    }

    // KMK --> Only the current destination can consume a resolved link after composition.
    @Composable
    internal fun NavigationEffect(state: DeepLinkScreenModel.State) {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val currentKey = navigator.lastItem.key
        LaunchedEffect(state, currentKey) {
            if (currentKey != key || navigator.lastItem.key != key) return@LaunchedEffect
            when (val result = state) {
                DeepLinkScreenModel.State.Loading -> Unit
                DeepLinkScreenModel.State.NoResults -> navigator.replace(GlobalSearchScreen(query))
                is DeepLinkScreenModel.State.Result -> {
                    val chapterId = result.chapterId
                    if (chapterId == null) {
                        navigator.replace(MangaScreen(result.manga.id, true))
                    } else if (navigator.pop()) {
                        context.startActivity(ReaderActivity.newIntent(context, result.manga.id, chapterId))
                    }
                }
            }
        }
    }
    // KMK <--
}

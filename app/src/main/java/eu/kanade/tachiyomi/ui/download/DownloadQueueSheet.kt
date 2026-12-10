package eu.kanade.tachiyomi.ui.download

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.lifecycle.DisposableEffectIgnoringConfiguration
import cafe.adriel.voyager.navigator.CurrentScreen
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.tachiyomi.ui.manga.MangaScreen

internal val LocalOpenDownloadQueue = staticCompositionLocalOf<() -> Unit> { {} }

internal class DownloadQueueSheetActions(
    val close: () -> Unit,
    val openManga: (Long) -> Unit,
)

internal val LocalDownloadQueueSheetActions =
    staticCompositionLocalOf<DownloadQueueSheetActions?> { null }

@OptIn(ExperimentalMaterial3Api::class, InternalVoyagerApi::class)
@Composable
internal fun DownloadQueueSheet(navigator: Navigator, onDismissRequest: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = 720.dp,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.90f)) {
            CompositionLocalProvider(
                LocalDownloadQueueSheetActions provides DownloadQueueSheetActions(
                    close = onDismissRequest,
                    openManga = {
                        onDismissRequest()
                        navigator.push(MangaScreen(it))
                    },
                ),
            ) {
                Navigator(DownloadQueueScreen) { sheetNavigator ->
                    CurrentScreen()
                    DisposableEffectIgnoringConfiguration {
                        onDispose { sheetNavigator.items.asReversed().forEach(sheetNavigator::dispose) }
                    }
                }
            }
        }
    }
}

package eu.kanade.tachiyomi.ui.more

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.more.NewUpdateScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.updater.AppUpdateDownloadJob
import eu.kanade.tachiyomi.data.updater.AppUpdateNotifier
import eu.kanade.tachiyomi.util.system.openInBrowser
import exh.source.ExhPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class NewUpdateScreen(
    private val versionName: String,
    private val changelogInfo: String,
    private val releaseLink: String,
    private val downloadLink: String,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        // KMK -->
        val screenModel = rememberScreenModel { ReleaseNotesScreenModel(changelogInfo) }
        val releaseNotes by screenModel.state.collectAsState()
        // KMK <--

        NewUpdateScreen(
            versionName = versionName,
            // KMK -->
            releaseNotes = releaseNotes,
            // KMK <--
            onOpenInBrowser = { context.openInBrowser(releaseLink) },
            onRejectUpdate = navigator::pop,
            onAcceptUpdate = {
                AppUpdateDownloadJob.start(
                    context = context,
                    url = downloadLink,
                    title = versionName,
                )
                navigator.pop()
            },
            // KMK -->
            onSkipVersion = {
                Injekt.get<ExhPreferences>().skippedAppVersion.set(versionName)
                // It may have been announced, or be downloading already
                AppUpdateDownloadJob.stop(context)
                AppUpdateNotifier(context).cancel()
                navigator.pop()
            },
            // KMK <--
        )
    }
}

package eu.kanade.presentation.more.settings.screen.about

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.mikepenz.aboutlibraries.ui.compose.android.produceLibraries
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer
import com.mikepenz.aboutlibraries.ui.compose.variant.LibraryDetailMode
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

class OpenSourceLicensesScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.licenses),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            val libraries by produceLibraries(R.raw.aboutlibraries)
            LibrariesContainer(
                libraries = libraries,
                modifier = Modifier
                    .fillMaxSize(),
                contentPadding = contentPadding,
                detailMode = LibraryDetailMode.Sheet,
                onLibraryClick = { library ->
                    val noticeResource = OpenSourceLicenseNotices.forLibrary(library.uniqueId)
                    val licenses = library.licenses.toOpenSourceLicenseEntries()
                    val originalUrl = library.licenses.singleOrNull()?.url?.takeUnless(String::isBlank)
                    val needsDetailScreen = noticeResource != null || library.licenses.size > 1 ||
                        (originalUrl != null && originalUrl != licenses.singleOrNull()?.url)
                    if (needsDetailScreen) {
                        val notice = noticeResource?.let { resource ->
                            OpenSourceLicenseNotice(
                                title = resource.title,
                                content = context.resources.openRawResource(resource.resourceId)
                                    .bufferedReader(Charsets.UTF_8)
                                    .use { reader -> reader.readText() },
                            )
                        }
                        navigator.push(
                            OpenSourceLibraryLicenseScreen(
                                name = library.name,
                                website = library.website,
                                licenses = licenses,
                                notice = notice,
                            ),
                        )
                    }
                    needsDetailScreen
                },
            )
        }
    }
}

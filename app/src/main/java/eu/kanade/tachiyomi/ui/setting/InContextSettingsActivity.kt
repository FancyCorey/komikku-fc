// KMK -->
package eu.kanade.tachiyomi.ui.setting

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.presentation.more.settings.screen.SearchableSettings
import eu.kanade.presentation.more.settings.screen.SettingsReaderScreen
import eu.kanade.presentation.util.DefaultNavigatorScreenTransition
import eu.kanade.presentation.util.LocalBackPress
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.util.view.setComposeContent
import exh.recs.settings.RecommendationDiagnosticsSettingsScreen
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.kmk.KMR

/** True on a settings page opened by [InContextSettingsActivity], where links into the main app can't work. */
val LocalInContextSettings = staticCompositionLocalOf { false }

/**
 * Opens one settings page on top of the screen that asked for it, scrolled to the setting that controls that
 * screen. Back closes it and returns to the same place, with any open dialog still open. The reader uses this so
 * its reading session survives the trip to settings.
 */
class InContextSettingsActivity : BaseActivity() {

    init {
        registerSecureActivity(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = Target.fromId(intent.getStringExtra(TARGET_EXTRA))?.screen(this)
        if (screen == null) {
            finish()
            return
        }
        setComposeContent {
            Navigator(screen = screen, onBackPressed = null) { navigator ->
                val back: () -> Unit = { if (navigator.canPop) navigator.pop() else finish() }
                CompositionLocalProvider(LocalBackPress provides back, LocalInContextSettings provides true) {
                    DefaultNavigatorScreenTransition(navigator = navigator)
                }
            }
        }
    }

    enum class Target(val id: String) {
        /** Ask for a rating after finishing, and offer to rate other versions. */
        RATING_PROMPT("rating_prompt") {
            override fun screen(context: Context): Screen =
                RecommendationDiagnosticsSettingsScreen(anchor = "chapter_completion_rating_prompt")
        },

        /** Where the reader offers another source: at gaps and at the end. */
        ALTERNATE_SOURCES("alternate_sources") {
            override fun screen(context: Context): Screen {
                SearchableSettings.highlightKey = context.stringResource(KMR.strings.alternate_source_offer_end)
                return SettingsReaderScreen
            }
        },

        /** What grouped versions share: ratings, then reading progress and tracking. */
        GROUP_SHARING("group_sharing") {
            override fun screen(context: Context): Screen =
                RecommendationDiagnosticsSettingsScreen(anchor = "confirmed_tracked_version_rating_propagation")
        },
        ;

        abstract fun screen(context: Context): Screen

        companion object {
            fun fromId(id: String?): Target? = entries.firstOrNull { it.id == id }
        }
    }

    companion object {
        private const val TARGET_EXTRA = "kmk_in_context_settings_target"

        fun intent(context: Context, target: Target): Intent =
            Intent(context, InContextSettingsActivity::class.java).putExtra(TARGET_EXTRA, target.id)
    }
}
// KMK <--

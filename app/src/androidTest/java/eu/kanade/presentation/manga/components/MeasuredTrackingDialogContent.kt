package eu.kanade.presentation.manga.components

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.util.Locale

internal fun AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>.setMeasuredTrackingDialogContent(
    locale: Locale,
    content: @Composable () -> Unit,
) {
    var showDialog by mutableStateOf(false)
    val activity = activity
    val host = runOnUiThread {
        // A localized Activity-backed context supplies both Compose configuration and dialog resources.
        val localizedContext = ContextThemeWrapper(activity, activity.theme).apply {
            applyOverrideConfiguration(Configuration().apply { setLocale(locale) })
        }
        ComposeView(localizedContext).apply {
            setContent {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) {
                        if (showDialog) content()
                    }
                }
            }
            activity.setContentView(this)
        }
    }

    runOnIdle {
        assertEquals(locale, host.resources.configuration.locales[0])
        assertTrue("Tracking dialog needs an attached, measured Activity host", host.isAttachedToWindow && host.isLaidOut)
        assertTrue("Measured Activity host needs positive bounds", host.width > 0 && host.height > 0)
        showDialog = true
    }
}

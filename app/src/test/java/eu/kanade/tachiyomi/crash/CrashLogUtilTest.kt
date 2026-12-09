package eu.kanade.tachiyomi.crash

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.util.CrashLogUtil
import exh.util.FakePreferenceStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class CrashLogUtilTest {
    @Test
    fun startupLoggingDoesNotCollectCrashReportDiagnostics() {
        val loggingSetup = File("src/main/java/eu/kanade/tachiyomi/App.kt").readText()
            .substringAfter("private fun setupExhLogging() {", missingDelimiterValue = "")
            .substringBefore("private inner class DisableIncognitoReceiver", missingDelimiterValue = "")
        assertTrue(loggingSetup.contains("XLog.init("))
        assertFalse(loggingSetup.contains("CrashLogUtil"))
    }

    @Test
    fun debugInfoDefersExtensionLookupUntilTheFirstExtensionReport() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val preferences = BasePreferences(context, FakePreferenceStore())
        preferences.installationId.set("diagnostics-test")
        var resolutions = 0
        val originalScope = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply {
            addSingleton(preferences)
            addSingletonFactory<ExtensionManager> {
                resolutions++
                extensionManagerWithObsoleteExtension()
            }
        }

        try {
            val diagnostics = CrashLogUtil(context)
            assertEquals(0, resolutions)
            assertTrue(diagnostics.getDebugInfo().contains("Installation ID: diagnostics-test"))
            assertEquals(0, resolutions)

            assertEquals(expectedReport, diagnostics.getExtensionsInfo())
            assertEquals(1, resolutions)
            assertEquals(expectedReport, diagnostics.getExtensionsInfo())
            assertEquals(1, resolutions)
        } finally {
            Injekt = originalScope
        }
    }

    @Test
    fun extensionReportUsesAnExplicitManager() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val extensionManager = extensionManagerWithObsoleteExtension()
        val preferences = BasePreferences(context, FakePreferenceStore())

        assertEquals(expectedReport, CrashLogUtil(context, extensionManager, preferences).getExtensionsInfo())
        assertEquals(
            expectedReport,
            CrashLogUtil(context, extensionManager = extensionManager, preferences = preferences).getExtensionsInfo(),
        )
    }

    private fun extensionManagerWithObsoleteExtension(): ExtensionManager {
        val extension = Extension.Installed(
            name = "Example extension",
            pkgName = "example.extension",
            versionName = "1.0",
            versionCode = 1,
            libVersion = 1.0,
            lang = "en",
            isNsfw = false,
            signatureHash = "",
            pkgFactory = null,
            sources = emptyList(),
            icon = null,
            isObsolete = true,
            isShared = false,
        )
        return mockk {
            every { installedExtensionsFlow } returns MutableStateFlow(listOf(extension))
            every { availableExtensionsFlow } returns MutableStateFlow(emptyList())
        }
    }

    private val expectedReport = """
        Problematic extensions:
        - Example extension
          Installed: 1.0 / Available: ?
          Orphaned: true
    """.trimIndent()
}

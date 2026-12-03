package exh.gettingstarted

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK v0.9.0: How to get manga can be reopened any time, not only from setup and empty screens
class GettingStartedEntryPointsTest {

    private fun source(path: String) = File("src/main/java/$path").readText()

    @Test
    fun `More opens the guide just above Help`() {
        val more = source("eu/kanade/presentation/more/MoreScreen.kt")
        val guide = more.indexOf("KMR.strings.getting_started_title")
        assertTrue(guide >= 0 && guide < more.indexOf("MR.strings.label_help"))
        assertTrue(more.contains("onPreferenceClick = onClickGettingStarted"))
        assertTrue(source("eu/kanade/tachiyomi/ui/more/MoreTab.kt").contains("onClickGettingStarted = { navigator.push(exh.gettingstarted.GettingStartedScreen()) }"))
    }

    @Test
    fun `Settings Browse opens the guide next to Extension stores`() {
        val browse = source("eu/kanade/presentation/more/settings/screen/SettingsBrowseScreen.kt")
        val stores = browse.indexOf("navigator.push(ExtensionStoresScreen())")
        val guide = browse.indexOf("navigator.push(exh.gettingstarted.GettingStartedScreen())")
        assertTrue(stores >= 0 && guide > stores)
        assertTrue(browse.contains("KMR.strings.getting_started_settings_summary"))
    }
}

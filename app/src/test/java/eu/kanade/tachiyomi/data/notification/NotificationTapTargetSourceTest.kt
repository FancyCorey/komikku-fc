package eu.kanade.tachiyomi.data.notification

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class NotificationTapTargetSourceTest {
    private val sources = File("src/main/java").takeIf(File::isDirectory) ?: File("app/src/main/java")

    @Test
    fun `every notification opens a page when tapped`() {
        val builders = sources.walkTopDown()
            .filter { it.extension == "kt" && it.name != "NotificationExtensions.kt" }
            .filter { Regex("""\bnotificationBuilder\(\s*Notifications\.""").containsMatchIn(it.readText()) }
            .toList()
        assertTrue(builders.size >= 12, "Found only ${builders.map { it.name }}")
        assertEquals(emptyList<String>(), builders.filterNot { "setContentIntent(" in it.readText() }.map { it.name })
    }

    @Test
    fun `pages opened by notifications are handled by the main screen`() {
        val main = File(sources, "eu/kanade/tachiyomi/ui/main/MainActivity.kt").readText()
        val actions = sources.walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            Regex("""openPagePendingActivity\(context, Constants\.(\w+)\)""").findAll(file.readText()).map { it.groupValues[1] }
        }.toSet()
        assertTrue("OPEN_SYNC_SETTINGS" in actions && "OPEN_BACKUP_SETTINGS" in actions)
        assertEquals(emptyList<String>(), actions.filterNot { "Constants.$it ->" in main })
    }

    @Test
    fun `opening a tab closes the page covering it`() {
        val main = File(sources, "eu/kanade/tachiyomi/ui/main/MainActivity.kt").readText()
        val open = main.substringAfter("if (tabToOpen != null) {").substringBefore("ready = true")
        assertTrue(open.indexOf("navigator.popUntilRoot()") in 0 until open.indexOf("HomeScreen.openTab(tabToOpen)"))
    }

    @Test
    fun `sync notifications open sync settings`() {
        val sync = File(sources, "eu/kanade/tachiyomi/data/sync/SyncNotifier.kt").readText()
        assertEquals(2, Regex("""setContentIntent\(.*OPEN_SYNC_SETTINGS""").findAll(sync).count())
    }

    @Test
    fun `settings pages opened from outside point at a setting and reuse an open page`() {
        val main = File(sources, "eu/kanade/tachiyomi/ui/main/MainActivity.kt").readText()
        val opened = Regex("""showSettingsPage\(\s*([\w()]+)([,)])""").findAll(main).toList()
        assertEquals(
            setOf("SettingsDataScreen", "SettingsDiscordScreen", "AboutScreen()", "SettingsReaderScreen", "SettingsMangadexScreen"),
            opened.map { it.groupValues[1] }.toSet(),
        )
        assertTrue(opened.all { it.groupValues[2] == "," })
        assertEquals(emptyList<String>(), Regex("""push\(\S*Settings\w+Screen\)""").findAll(main).map { it.value }.toList())
    }
}

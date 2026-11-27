package eu.kanade.tachiyomi.crash

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class CrashDisclosureSourceTest {
    private fun source(path: String): String = Files.readAllBytes(Path.of(path)).toString(Charsets.UTF_8)

    @Test
    fun `default crash surface does not render exception text`() {
        val screen = source("src/main/java/eu/kanade/presentation/crash/CrashScreen.kt")

        assertFalse("text = exception.toString()" in screen)
        assertTrue("if (detailsVisible)" in screen)
        assertTrue("crash_screen_show_details" in screen)
        assertTrue("exception?.message" in screen)
    }

    @Test
    fun `both crash-log entries use the same explicit confirmation`() {
        val activity = source("src/main/java/eu/kanade/tachiyomi/crash/CrashActivity.kt")
        val screen = source("src/main/java/eu/kanade/presentation/crash/CrashScreen.kt")
        val advanced = source("src/main/java/eu/kanade/presentation/more/settings/screen/SettingsAdvancedScreen.kt")
        val action = source("src/main/java/eu/kanade/presentation/crash/CrashLogShareAction.kt")

        assertTrue("CrashScreen(" in activity)
        assertTrue("rememberCrashLogShareAction(exception, exportCrashLogs)" in screen)
        assertTrue("onAcceptClick = requestCrashLogShare" in screen)
        assertTrue("return listOf(\n            crashLogSharePreference()," in advanced)
        assertTrue("title = stringResource(MR.strings.pref_dump_crash_logs)" in advanced)
        assertTrue("onClick = rememberCrashLogShareAction(exportCrashLogs = exportCrashLogs)" in advanced)
        assertTrue(listOf(activity, screen, advanced).none { "dumpLogs(" in it })

        assertTrue("var showConfirmation by remember { mutableStateOf(false) }" in action)
        assertTrue("if (showConfirmation)" in action)
        assertTrue("crash_screen_share_warning_message" in action)
        assertTrue("onDismissRequest = { showConfirmation = false }" in action)
        assertTrue("return { showConfirmation = true }" in action)
        val confirm = action.substringAfter("confirmButton = {").substringBefore("return { showConfirmation")
        assertTrue("crash_screen_share_warning_confirm" in confirm)
        assertEquals(1, Regex("dumpLogs\\(").findAll(action).count())
        assertTrue("CrashLogUtil(context).dumpLogs(exception)" in confirm)
    }

    @Test
    fun `intent transport is bounded and missing payload is not force unwrapped`() {
        val handler = source("src/main/java/eu/kanade/tachiyomi/crash/GlobalExceptionHandler.kt")

        assertTrue("CrashPayloadPolicy.detailsForTransport" in handler)
        assertTrue("CrashPayloadPolicy.acceptEncodedPayload" in handler)
        assertFalse("getStringExtra(INTENT_EXTRA)!!" in handler)
        assertFalse("value.stackTraceToString()" in handler)
    }
}

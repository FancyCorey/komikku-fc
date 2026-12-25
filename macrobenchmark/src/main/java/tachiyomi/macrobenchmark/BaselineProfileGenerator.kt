package tachiyomi.macrobenchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test

class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() = baselineProfileRule.collect(
        packageName = "app.komikku.benchmark",
        profileBlock = {
            pressHome()
            startActivityAndWait()

            // KMK: a cold install may still be showing its update notice.
            dismissFirstRunUiIfPresent()
            fun visit(label: String) {
                val tab = device.wait(Until.findObject(By.text(label)), 10_000)
                    ?: error("$label did not appear")
                tab.click()
                device.waitForIdle()
            }

            visit("Updates")
            visit("History")
            openAndScrollForYou()
            visit("More")
            visit("Settings")
        },
    )
}

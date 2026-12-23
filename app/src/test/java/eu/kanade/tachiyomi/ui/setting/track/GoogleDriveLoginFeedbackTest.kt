package eu.kanade.tachiyomi.ui.setting.track

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK: Google closes its permission step without a result when it doesn't recognise the app, so that must not look
// like nothing happened.
class GoogleDriveLoginFeedbackTest {

    @Test
    fun `an unfinished Google permission step tells you you're not signed in`() {
        val activity = File("src/main/java/eu/kanade/tachiyomi/ui/setting/track/GoogleDriveLoginActivity.kt").readText()
        val consent = activity.substringAfter("private val consent").substringBefore("override fun onCreate")
        val notOk = consent.substringAfter("result.resultCode != Activity.RESULT_OK || data == null) {").substringBefore("} else {")
        assertTrue("showFailure()" in notOk)
        assertTrue("finish()" !in notOk)
    }
}

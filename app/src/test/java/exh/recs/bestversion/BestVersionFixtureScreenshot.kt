package exh.recs.bestversion

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import java.io.File

internal const val BEST_VERSION_FIXTURE = "best-version-fixture"

/** Export only the tagged fixture, never another window or the surrounding activity. */
internal fun ComposeTestRule.exportBestVersionFixture(name: String) {
    val path = System.getenv("KMK_BEST_VERSION_SCREENSHOT_DIR")?.takeIf { it.isNotBlank() } ?: return
    val directory = File(path)
    require(directory.isAbsolute) { "KMK_BEST_VERSION_SCREENSHOT_DIR must be an absolute path" }
    waitForIdle()
    val image = onNodeWithTag(BEST_VERSION_FIXTURE).captureToImage()
    val pixels = IntArray(image.width * image.height)
    image.readPixels(pixels)
    check(pixels.any { it != pixels[0] }) { "Native Robolectric rendering returned a blank fixture for $name" }
    check(directory.mkdirs() || directory.isDirectory) { "Cannot create the screenshot directory" }
    File(directory, "$name.png").outputStream().use { stream ->
        check(image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream)) {
            "Could not encode the $name fixture"
        }
    }
}

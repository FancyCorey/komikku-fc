package eu.kanade.tachiyomi.extension

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK: Source.icon caches one bitmap per drawable, so the drawables must be stable and refreshed on updates.
class ExtensionIconCacheSourceTest {

    private val manager = File("src/main/java/eu/kanade/tachiyomi/extension/ExtensionManager.kt").readText()
    private val scroller =
        File("../presentation-core/src/main/java/tachiyomi/presentation/core/components/VerticalFastScroller.kt").readText()
    private val coverMetadata = File("src/main/java/eu/kanade/tachiyomi/data/coil/MangaCoverMetadata.kt").readText()

    @Test
    fun `installs, updates and removals drop the cached extension icon`() {
        assertEquals(2, Regex("iconMap\\.remove\\(extension\\.pkgName\\)").findAll(manager).count())
        val unregister = manager.substringAfter("private fun unregisterExtension(pkgName: String) {").substringBefore("}")
        assertTrue(unregister.contains("iconMap.remove(pkgName)"))
    }

    @Test
    fun `built-in source icons reuse one drawable`() {
        val icons = manager.substringAfter("fun getAppIconForSource").substringBefore("@Volatile")
        assertTrue(icons.contains("builtInIcon(R.mipmap.ic_ehentai_source)"))
        assertTrue(icons.contains("builtInIcon(R.mipmap.ic_merged_source)"))
        assertTrue(!icons.contains("ContextCompat.getDrawable(context, R.mipmap"))
    }

    @Test
    fun `fast scroller drags never reuse a finished gesture key and grid tracking sees row jumps`() {
        val resetKey = Regex("dragScrollKey\\.value = if \\(isThumbDragged\\) thumbOffsetY else Float\\.NaN")
        assertEquals(2, resetKey.findAll(scroller).count())
        assertTrue(scroller.contains("snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }"))
    }

    @Test
    fun `cover metadata snapshots are detached copies`() {
        val save = coverMetadata.substringAfter("fun savePrefs()")
        assertTrue(save.contains("HashMap(MangaCover.coverRatioMap)"))
        assertTrue(save.contains("HashMap(MangaCover.dominantCoverColorMap)"))
        assertTrue(!save.substringBefore("private const").contains(".toMap()"))
    }
}

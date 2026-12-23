package eu.kanade.tachiyomi.data.cache

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK: an empty page list is a failed fetch. Caching it made Retry replay the failure after reconnecting.
class ChapterCacheEmptyPageListSourceTest {

    private val cache = File("src/main/java/eu/kanade/tachiyomi/data/cache/ChapterCache.kt").readText()
    private val loader = File("src/main/java/eu/kanade/tachiyomi/extension/util/ExtensionLoader.kt").readText()

    @Test
    fun `empty page lists are never written and a cached empty list is a miss`() {
        val put = cache.substringAfter("fun putPageListToCache").substringBefore("json.encodeToString(pages)")
        assertTrue(put.contains("if (pages.isEmpty()) return"))

        val get = cache.substringAfter("fun getPageListFromCache").substringBefore("fun putPageListToCache")
        assertTrue(get.contains(".ifEmpty { throw IOException("))
    }

    @Test
    fun `private extension archives are parsed once per discovery`() {
        val discovery = loader.substringAfter("val privateExtPkgs =").substringBefore("return runBlocking")
        assertTrue(discovery.contains("?.toList()"))
        assertTrue(discovery.contains("privateExtPkgsByName[sharedPkg.packageInfo.packageName]?.singleOrNull()"))
        assertTrue(!discovery.contains("privateExtPkgs\n                    .singleOrNull"))
    }
}

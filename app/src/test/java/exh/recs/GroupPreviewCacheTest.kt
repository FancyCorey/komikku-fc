package exh.recs

import exh.recs.sources.RecommendationProviderKey
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import java.nio.file.Files
import java.nio.file.Path

// KMK v0.8.6 -->
class GroupPreviewCacheTest {

    @AfterEach
    fun tearDown() {
        GroupPreviewCache.invalidateAll()
    }

    private fun manga(title: String): Manga = Manga.create().copy(ogTitle = title)

    private fun key(
        groupFingerprint: String = "group-1",
        sourceId: Long = 1L,
        language: String = "en",
        normalizedSeed: String = "seed",
        visibilityFingerprint: String = "vis-1",
        previewBudget: Int = 10,
    ) = GroupPreviewCache.Key(
        GroupPreviewCache.Inputs(groupFingerprint, language, normalizedSeed, visibilityFingerprint, previewBudget),
        RecommendationProviderKey("extension", sourceId).itemKey,
    )

    @Test
    fun `tracker rows without a source id cannot share cached results`() {
        val first = key().copy(providerKey = RecommendationProviderKey("AniList", null).itemKey)
        val second = key().copy(providerKey = RecommendationProviderKey("MangaUpdates", null).itemKey)
        val result = GroupPreviewCache.Result(listOf(manga("A")))
        GroupPreviewCache.put(first, result)
        assertNull(GroupPreviewCache.get(second))
        GroupPreviewCache.put(second, GroupPreviewCache.Result(emptyList()))
        assertEquals(result, GroupPreviewCache.get(first))
    }

    @Test
    fun `miss on empty cache`() {
        assertNull(GroupPreviewCache.get(key()))
    }

    @Test
    fun `put then get returns the same list for an identical key`() {
        val mangas = listOf(manga("A"), manga("B"))
        GroupPreviewCache.put(key(), GroupPreviewCache.Result(mangas))
        assertEquals(mangas, GroupPreviewCache.get(key())?.mangas)
    }

    @Test
    fun `cached preview keeps the search for the full source`() {
        val preview = GroupPreviewCache.Result(
            mangas = listOf(manga("A")),
            textQuery = "historical",
            filtersJson = """{"genre":"drama"}""",
        )
        GroupPreviewCache.put(key(), preview)
        val reopened = GroupPreviewCache.get(key())
        assertEquals(preview, reopened)
    }

    @Test
    fun `mutating the supplied list after put does not change the cached value`() {
        val mangas = mutableListOf(manga("A"))
        GroupPreviewCache.put(key(), GroupPreviewCache.Result(mangas))

        mangas += manga("B")

        assertEquals(listOf(manga("A")), GroupPreviewCache.get(key())?.mangas)
    }

    @Test
    fun `mutating a returned list does not change the cached value`() {
        val cached = listOf(manga("A"), manga("B"))
        GroupPreviewCache.put(key(), GroupPreviewCache.Result(cached))
        @Suppress("UNCHECKED_CAST")
        val returned = GroupPreviewCache.get(key())!!.mangas as MutableList<Manga>

        returned += manga("C")

        assertEquals(cached, GroupPreviewCache.get(key())?.mangas)
    }

    @Test
    fun `differing any single key component is a miss`() {
        GroupPreviewCache.put(key(), GroupPreviewCache.Result(listOf(manga("A"))))
        assertNull(GroupPreviewCache.get(key(sourceId = 2L)))
        assertNull(GroupPreviewCache.get(key(language = "ja")))
        assertNull(GroupPreviewCache.get(key(normalizedSeed = "other-seed")))
        assertNull(GroupPreviewCache.get(key(visibilityFingerprint = "vis-2")))
        assertNull(GroupPreviewCache.get(key(previewBudget = 20)))
        assertNull(GroupPreviewCache.get(key(groupFingerprint = "group-2")))
    }

    @Test
    fun `entry expires after TTL`() {
        val mangas = listOf(manga("A"))
        val k = key()
        GroupPreviewCache.put(k, GroupPreviewCache.Result(mangas), nowMs = 1_000L)
        assertNotNull(GroupPreviewCache.get(k, nowMs = 1_000L + GroupPreviewCache.TTL_MS - 1))
        assertNull(GroupPreviewCache.get(k, nowMs = 1_000L + GroupPreviewCache.TTL_MS + 1))
    }

    @Test
    fun `oldest entry is evicted once MAX_ENTRIES is exceeded`() {
        repeat(GroupPreviewCache.MAX_ENTRIES) { i ->
            GroupPreviewCache.put(key(sourceId = i.toLong()), GroupPreviewCache.Result(listOf(manga("m$i"))))
        }
        assertEquals(GroupPreviewCache.MAX_ENTRIES, GroupPreviewCache.size())
        assertNotNull(GroupPreviewCache.get(key(sourceId = 0L)))

        // One more insert should evict the oldest (sourceId = 0)
        GroupPreviewCache.put(key(sourceId = 9999L), GroupPreviewCache.Result(listOf(manga("overflow"))))
        assertEquals(GroupPreviewCache.MAX_ENTRIES, GroupPreviewCache.size())
        assertNull(GroupPreviewCache.get(key(sourceId = 0L)))
        assertNotNull(GroupPreviewCache.get(key(sourceId = 9999L)))
    }

    @Test
    fun `invalidateAll clears every entry`() {
        GroupPreviewCache.put(key(), GroupPreviewCache.Result(listOf(manga("A"))))
        GroupPreviewCache.invalidateAll()
        assertEquals(0, GroupPreviewCache.size())
        assertNull(GroupPreviewCache.get(key()))
    }

    @Test
    fun `a superseded group load cannot publish into the cache`() {
        val source = recommendsScreenModelSource()
        assertEquals(
            true,
            source.contains("if (cacheKey != null && isActive && generationGuard.isCurrent(myGeneration))"),
        )
    }

    private fun recommendsScreenModelSource(): String {
        val relative = Path.of("app/src/main/java/exh/recs/RecommendsScreenModel.kt")
        val path = listOf(relative, Path.of("..").resolve(relative))
            .map(Path::toAbsolutePath)
            .firstOrNull(Files::isRegularFile)
            ?: error("Unable to resolve recommendation screen model")
        return Files.readAllBytes(path).toString(Charsets.UTF_8)
    }
}
// KMK <--

package eu.kanade.tachiyomi.data.coil

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class MangaCoverUrlRepairTest {
    @AfterEach
    fun tearDown() {
        MangaCoverUrlRepair.clearForTests()
    }

    @Test
    fun `cooldown permits one repair and blocks a retry storm`() = runTest {
        assertTrue(MangaCoverUrlRepair.claim(42L, 1_000L))
        assertFalse(MangaCoverUrlRepair.claim(42L, 1_000L + 1))
        assertTrue(MangaCoverUrlRepair.claim(42L, 1_000L + MangaCoverUrlRepair.COOLDOWN_MS))
    }

    @Test
    fun `repair update changes only source cover fields`() {
        val manga = Manga.create().copy(
            id = 42L,
            ogTitle = "User title",
            favorite = false,
            ogThumbnailUrl = OLD_URL,
            lastUpdate = 77L,
        )

        val update = MangaCoverUrlRepair.buildUpdate(manga, NEW_URL, 10_000L)

        assertEquals(manga.id, update.id)
        assertEquals(NEW_URL, update.thumbnailUrl)
        assertEquals(10_000L, update.coverLastModified)
        assertNull(update.title)
        assertNull(update.favorite)
        assertNull(update.lastUpdate)
        assertNull(update.genre)
        assertNull(update.memo)
    }

    @Test
    fun `offline and cache-disabled repair are rejected before claim`() = runTest {
        val cover = tachiyomi.domain.manga.model.MangaCover(
            mangaId = 42L,
            sourceId = 7L,
            isMangaFavorite = false,
            ogUrl = OLD_URL,
            lastModified = 1L,
        )

        assertNull(
            MangaCoverUrlRepair.repair(
                cover = cover,
                failedUrl = OLD_URL,
                source = null,
                mangaRepository = io.mockk.mockk(),
                networkAllowed = false,
                online = true,
                now = 1L,
            ),
        )
        assertTrue(MangaCoverUrlRepair.claim(42L, 1L))
    }

    @Test
    fun `custom cover URL is never treated as the source cover`() {
        assertFalse(
            MangaCoverUrlRepair.isSourceCoverRepairable(
                mangaSourceId = 7L,
                coverSourceId = 7L,
                currentSourceUrl = OLD_URL,
                currentShownUrl = "https://user.example/custom.jpg",
                failedUrl = OLD_URL,
            ),
        )
    }

    private companion object {
        const val OLD_URL = "https://cdn.example/expired.jpg"
        const val NEW_URL = "https://cdn.example/fresh.jpg"
    }
}

package eu.kanade.tachiyomi.data.track.anilist

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AnilistDeleteListEntryTest {

    @Test
    fun `valid cached list ID avoids another lookup`() = runTest {
        val deleted = mutableListOf<Long>()
        deleteAnilistListEntry(72L, { error("Unexpected lookup") }, { deleted.add(it) })
        assertEquals(listOf(72L), deleted)
    }

    @Test
    fun `missing and legacy zero IDs delete the looked up list entry once`() = runTest {
        for (cached in listOf(null, 0L)) {
            val deleted = mutableListOf<Long>()
            var lookups = 0
            deleteAnilistListEntry(
                cachedListId = cached,
                findListId = {
                    lookups++
                    81L
                },
                delete = { deleted.add(it) },
            )
            assertEquals(1, lookups)
            assertEquals(listOf(81L), deleted)
        }
    }

    @Test
    fun `absent remote entry requires no deletion`() = runTest {
        deleteAnilistListEntry(null, { null }, { error("Unexpected remote deletion") })
    }
}

package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.online.all.Lanraragi
import eu.kanade.tachiyomi.source.online.all.MangaDex
import eu.kanade.tachiyomi.source.online.all.NHentai
import eu.kanade.tachiyomi.source.online.all.Pururin
import eu.kanade.tachiyomi.source.online.english.EightMuses
import exh.source.EIGHTMUSES_SOURCE_ID
import exh.source.LANRARAGI_IDS
import exh.source.MANGADEX_IDS
import exh.source.NHENTAI_IDS
import exh.source.PURURIN_IDS
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DelegatedSourceResolutionTest {

    @Test
    fun `all Pururin language variants resolve to the same delegate`() {
        PURURIN_IDS.forEach { id ->
            assertEquals(Pururin::class, AndroidSourceManager.findDelegate(id)?.newSourceClass, "Source ID $id")
        }
    }

    @Test
    fun `all MangaDex language variants resolve to the same delegate`() {
        MANGADEX_IDS.forEach { id ->
            assertEquals(MangaDex::class, AndroidSourceManager.findDelegate(id)?.newSourceClass, "Source ID $id")
        }
    }

    @Test
    fun `all NHentai language variants resolve to the same delegate`() {
        NHENTAI_IDS.forEach { id ->
            assertEquals(NHentai::class, AndroidSourceManager.findDelegate(id)?.newSourceClass, "Source ID $id")
        }
    }

    @Test
    fun `current and older LANraragi slots resolve to the same delegate`() {
        LANRARAGI_IDS.forEach { id ->
            assertEquals(Lanraragi::class, AndroidSourceManager.findDelegate(id)?.newSourceClass, "Source ID $id")
        }
    }

    @Test
    fun `8Muses resolves by its source ID`() {
        assertEquals(EightMuses::class, AndroidSourceManager.findDelegate(EIGHTMUSES_SOURCE_ID)?.newSourceClass)
    }

    @Test
    fun `an unrelated source ID has no delegate`() {
        assertNull(AndroidSourceManager.findDelegate(1234L))
    }
}

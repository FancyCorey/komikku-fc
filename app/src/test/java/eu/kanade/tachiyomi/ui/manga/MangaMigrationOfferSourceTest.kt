package eu.kanade.tachiyomi.ui.manga

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class MangaMigrationOfferSourceTest {
    @Test
    fun `automatic migration waits for existing dialogs and checks the old entry again`() {
        val source = File("src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreenModel.kt").readText()
            .substringAfter("fun offerMigrationFrom(")
            .substringBefore("fun showMigrateDialog(")
        val wait = source.indexOf("first { it.dialog == null }")
        val recheck = source.indexOf("getManga.await(oldMangaId)?.takeIf { it.favorite }")
        val publish = source.indexOf("mutableState.compareAndSet(")
        assertTrue(wait in 0 until recheck)
        assertTrue(recheck in 0 until publish)
        assertTrue(source.indexOf("current.dialog != null") in 0 until publish)
    }
}

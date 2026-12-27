package exh.recs.matching

import exh.recs.TestInjektSupport
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class SameMangaNamesTest {
    private fun manga(title: String) = Manga.create().copy(ogTitle = title, url = "/$title")

    @Test
    fun `only names that really differ are searched too, at most two`() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        val group = listOf("Solo Climber", "solo climber", " ", "Lonely Mountain", "LONELY MOUNTAIN", "Alone Up High", "Fourth Name")
        assertEquals(
            listOf("Lonely Mountain", "Alone Up High"),
            SameMangaNames.otherNames(manga("Solo Climber"), group.map(::manga)).map { it.title },
        )
        assertEquals(emptyList<Manga>(), SameMangaNames.otherNames(manga("Solo Climber"), emptyList()))
    }
}

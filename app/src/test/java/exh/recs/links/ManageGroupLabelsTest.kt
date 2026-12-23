package exh.recs.links

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

class ManageGroupLabelsTest {
    @Test
    fun `the batch add selection keeps every checked edition even when titles match`() {
        fun candidate(source: Long, url: String) =
            LinkGroupCandidate(Manga.create().copy(source = source, url = url, ogTitle = "Reprint"), "Source")

        val first = candidate(1, "/same")
        val second = candidate(2, "/same")
        val unchecked = candidate(1, "/other")
        val selected = setOf(CrossSourceRecordKey(2, "/same"), CrossSourceRecordKey(1, "/same"))

        assertEquals(listOf(first.manga, second.manga), selectedManagedManga(listOf(first, unchecked, second), selected))
    }

    @Test
    fun `a unique member identifies one collision and a number identifies the other`() {
        val first = group("private-first", "Original", "Digital")
        val second = group("private-second", "Original")
        val groups = listOf(first, second)

        assertEquals(ManagedGroupCaption("Original", includes = "Digital"), managedGroupCaption(first, groups))
        assertEquals(ManagedGroupCaption("Original", number = 2), managedGroupCaption(second, groups))
    }

    @Test
    fun `identical groups keep distinct captions when destination rows are reordered`() {
        val first = group("private-first", "Original", "Digital")
        val second = group("private-second", "original", "digital")
        val groups = listOf(second, first)

        assertEquals(1, managedGroupCaption(first, groups).number)
        assertEquals(2, managedGroupCaption(second, groups).number)
        assertEquals(managedGroupCaption(second, groups), managedGroupCaption(second, groups.reversed()))
    }

    @Test
    fun `captions accept masked sources and skip technical title fallbacks`() {
        val first = group("private-first", "", source = 12)
        val second = group("private-second", "", source = 99)
        val firstMember = first.members.single().let { it.copy(link = it.link.copy(title = it.link.url), sourceName = "12") }
        val firstWithFallbacks = first.copy(links = listOf(firstMember.link), members = listOf(firstMember), primary = firstMember)
        val groups = listOf(firstWithFallbacks, second)

        assertNull(firstMember.managedEdition().sourceName)
        val caption = managedGroupCaption(firstWithFallbacks, groups) { if (it.key.source == 12L) "Source A" else "Source B" }
        assertEquals(ManagedGroupCaption(null, primarySource = "Source A"), caption)
    }

    @Test
    fun `member and candidate labels omit blank names and id placeholders`() {
        val member = group("group", "Edition", source = 12).members.single()
        val manga = Manga.create().copy(source = 12, url = member.link.url, ogTitle = "Edition")

        assertNull(member.copy(sourceName = " 12 ").managedEdition().sourceName)
        assertNull(LinkGroupCandidate(manga, "  ").managedEdition().sourceName)
        assertEquals("Source 12", member.copy(sourceName = " Source 12 ").managedEdition().sourceName)
        assertEquals("Source 12", LinkGroupCandidate(manga, " Source 12 ").managedEdition().sourceName)
    }

    @Test
    fun `identical edition labels have stable ordinals without numbering a unique edition`() {
        val first = ManagedEdition(CrossSourceRecordKey(3, "/private-a"), "Reprint", "Source")
        val second = ManagedEdition(CrossSourceRecordKey(3, "/private-b"), "reprint", "source")
        val unique = ManagedEdition(CrossSourceRecordKey(3, "/private-c"), "Digital", "Source")
        val editions = listOf(second, first, unique, first)

        val numbers = managedEditionNumbers(editions)
        assertEquals(mapOf(first.key to 1, second.key to 2), numbers)
        assertEquals(numbers, managedEditionNumbers(editions.reversed()))
        assertTrue(unique.key !in numbers)
    }

    @Test
    fun `same-site duplicates are told apart by the differing address part`() {
        val numeric = ManagedEdition(CrossSourceRecordKey(3, "84264"), "Blinker", "Site")
        val slug = ManagedEdition(CrossSourceRecordKey(3, "/manga/magic-academy-blinker/"), "blinker", "site")
        val unique = ManagedEdition(CrossSourceRecordKey(3, "/manga/other/"), "Other", "Site")

        val addresses = managedEditionAddresses(listOf(numeric, slug, unique))
        assertEquals(mapOf(numeric.key to "84264", slug.key to "magic-academy-blinker"), addresses)
        assertEquals("a".repeat(27) + "…", "/title/${"a".repeat(40)}?page=2".addressHint())
    }

    @Test
    fun `duplicates whose addresses end the same keep entry numbers`() {
        val first = ManagedEdition(CrossSourceRecordKey(3, "/a/series/"), "Blinker", "Site")
        val second = ManagedEdition(CrossSourceRecordKey(3, "/b/Series"), "Blinker", "Site")

        assertTrue(managedEditionAddresses(listOf(first, second)).isEmpty())
        assertEquals(mapOf(first.key to 1, second.key to 2), managedEditionNumbers(listOf(first, second)))
    }

    private fun group(id: String, vararg titles: String, source: Long = 1L): LinkGroup {
        val members = titles.mapIndexed { index, title ->
            LinkGroupMember(CrossSourceMangaLink(source, "/private-$id-$index", id, title, 1L, 1L), null, "Source")
        }
        return LinkGroup(id, members.map { it.link }, members, members.first())
    }
}

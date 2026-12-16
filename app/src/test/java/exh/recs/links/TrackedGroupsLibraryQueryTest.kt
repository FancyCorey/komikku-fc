package exh.recs.links

import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.data.openInMemoryTestDriver
import tachiyomi.domain.manga.interactor.GetCustomMangaInfo

class TrackedGroupsLibraryQueryTest {
    @Test
    fun `ordered pages retain global rank and captions when peers are outside the requested order`() {
        openInMemoryTestDriver().use { driver ->
            val db = catalogueTestDatabase(driver)
            val inputs = CatalogueInputs("{}", """{"1":{"name":"First","key":"first"},"2":{"name":"Second","key":"second"}}""", emptyList())
            val ids = (0..GROUP_PAGE_SIZE).map { "group-$it" }
            ids.forEachIndexed { index, id ->
                db.manga_cross_source_linkQueries.upsert(1, "/$id", id, "Title $index", 1, 1)
            }
            db.manga_cross_source_linkQueries.upsert(2, "/peer", "peer", "Title 0", 1, 1)
            db.manga_cross_source_linkQueries.upsert(2, "/alias", ids.first(), "The Alias", 1, 1)
            val index = driver.readTrackedGroupSearchEntries(inputs)
            assertEquals(listOf(ids.first()), TrackedGroupSearch("the alias").order(index, TrackedGroupSort.RELEVANCE, null))
            val order = TrackedGroupOrder(ids.reversed())
            val custom = mockk<GetCustomMangaInfo>()
            val first = driver.readCatalogueWindow(inputs, "", null, null, null, custom, { null }, order)
            assertTrue(first.hasMore)
            assertEquals(ids.reversed().dropLast(1), first.groups.map { it.groupId })
            val second = driver.readCatalogueWindow(inputs, "", first.groups.last(), null, null, custom, { null }, order)
            assertFalse(second.hasMore)
            assertTrue(second.groups.single().collides)
            assertEquals(ids.first(), second.groups.single().groupId)
        }
    }
}

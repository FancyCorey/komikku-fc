package eu.kanade.tachiyomi.ui.library

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetMergedMangaById
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaMergeRepository

class MergedLibraryLookupTest {
    @Test
    fun zeroSingleAndMultipleParentsUseOnlyTheNecessaryQueries() = runTest {
        val repository = mockk<MangaMergeRepository>()
        val lookup = GetMergedMangaById(repository)
        val child = Manga.create().copy(id = 123L)
        val grouped = mapOf(1L to listOf(child), 2L to listOf(child))
        coEvery { repository.getMergedMangaById(1L) } returns listOf(child)
        coEvery { repository.getMergedMangaByIds(setOf(1L, 2L)) } returns grouped
        assertEquals(emptyMap<Long, List<Manga>>(), lookup.awaitMany(emptySet()))
        assertEquals(listOf(child), lookup.awaitMany(setOf(1L))[1L])
        assertEquals(grouped, lookup.awaitMany(setOf(1L, 2L)))
        coVerify(exactly = 1) { repository.getMergedMangaById(any()) }
        coVerify(exactly = 1) { repository.getMergedMangaByIds(any()) }
    }
}

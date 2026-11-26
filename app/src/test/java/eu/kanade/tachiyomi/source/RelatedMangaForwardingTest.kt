package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import exh.pref.DelegateSourcePreferences
import exh.source.DelegatedHttpSource
import exh.source.EnhancedHttpSource
import exh.util.FakePreferenceStore
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class RelatedMangaForwardingTest {

    @Test
    fun `enhancement forwards every related manga callback and flag to the selected owner`() = runTest {
        withDelegatePreference { preferences ->
            val original = RecordingSource("original", false)
            val enhanced = RecordingSource("enhanced", true)
            val wrapper = EnhancedHttpSource(original, enhanced)
            val seed = manga("Seed")
            for ((enabled, selected, idle) in listOf(Triple(false, original, enhanced), Triple(true, enhanced, original))) {
                preferences.delegateSources().set(enabled)
                original.calls.clear()
                enhanced.calls.clear()
                assertEquals(enabled, wrapper.supportsRelatedMangas)
                assertEquals(!enabled, wrapper.disableRelatedMangasBySearch)
                assertEquals(enabled, wrapper.disableRelatedMangas)
                val batches = mutableListOf<Triple<String, String, Boolean>>()
                val push: suspend (Pair<String, List<SManga>>, Boolean) -> Unit = { (keyword, titles), complete ->
                    batches += Triple(keyword, titles.single().title, complete)
                }
                val errors = mutableListOf<Throwable>()
                wrapper.getRelatedMangaList(seed, { errors += it }, push)
                wrapper.getRelatedMangaListByExtension(seed, push)
                wrapper.getRelatedMangaListBySearch(seed, push)
                assertEquals(selected.name, wrapper.fetchRelatedMangaList(seed).single().title)
                assertEquals(listOf(selected.name), with(wrapper) { seed.title.stripKeywordForRelatedMangas() })

                assertEquals(
                    listOf(
                        Triple("first", selected.name, false),
                        Triple("second", selected.name, true),
                        Triple("extension", selected.name, false),
                        Triple("search", selected.name, true),
                    ),
                    batches,
                )
                assertSame(selected.failure, errors.single())
                assertEquals(listOf("aggregate", "extension", "search", "fetch", "strip"), selected.calls)
                assertTrue(idle.calls.isEmpty())
            }
        }
    }

    @Test
    fun `delegated orchestration keeps its own search override and honors source opt outs`() = runTest {
        withDelegatePreference { preferences ->
            preferences.delegateSources().set(true)
            val original = RecordingSource("extension", true).also {
                it.disableRelatedMangas = false
            }
            val searchQueries = mutableListOf<String>()
            val delegated = object : DelegatedHttpSource(original) {
                override fun String.stripKeywordForRelatedMangas() = listOf("extra")

                override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
                    searchQueries += query
                    return MangasPage(listOf(manga("Search: $query")), false)
                }
            }
            val wrapper = EnhancedHttpSource(original, delegated)
            val seed = manga("Seed")
            val errors = mutableListOf<Throwable>()
            suspend fun related(): Map<String, String> = buildMap {
                wrapper.getRelatedMangaList(seed, { errors += it }) { (keyword, titles), complete ->
                    assertFalse(complete)
                    put(keyword, titles.single().title)
                }
            }

            assertEquals(mapOf("" to "extension", "Seed" to "Search: Seed", "extra" to "Search: extra"), related())
            assertEquals(listOf("fetch"), original.calls)
            assertEquals(setOf("Seed", "extra"), searchQueries.toSet())

            original.failFetch = true
            assertEquals(mapOf("Seed" to "Search: Seed", "extra" to "Search: extra"), related())
            assertTrue(errors.isEmpty())

            original.failFetch = false
            original.disableRelatedMangasBySearch = true
            searchQueries.clear()
            assertEquals(mapOf("" to "extension"), related())
            assertTrue(searchQueries.isEmpty())

            original.supportsRelatedMangas = false
            original.calls.clear()
            assertTrue(related().isEmpty())
            assertTrue(original.calls.isEmpty())

            original.supportsRelatedMangas = true
            original.disableRelatedMangasBySearch = false
            original.disableRelatedMangas = true
            assertTrue(related().isEmpty())
            assertTrue(original.calls.isEmpty())
            assertTrue(searchQueries.isEmpty())
        }
    }

    @Test
    fun `incompatible delegated fetch fails before invoking the original extension`() = runTest {
        val original = RecordingSource("original", true)
        val delegated = object : DelegatedHttpSource(original) {
            override val versionId = original.versionId + 1
        }
        val failure = runCatching { delegated.fetchRelatedMangaList(manga("Seed")) }.exceptionOrNull()
        assertTrue(failure is DelegatedHttpSource.IncompatibleDelegateException)
        assertTrue(original.calls.isEmpty())
    }

    private suspend fun withDelegatePreference(block: suspend (DelegateSourcePreferences) -> Unit) {
        val preferences = DelegateSourcePreferences(FakePreferenceStore())
        val previous = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply { addSingleton(preferences) }
        try {
            block(preferences)
        } finally {
            Injekt = previous
        }
    }

    private class RecordingSource(override val name: String, enhanced: Boolean) : HttpSource() {
        override val baseUrl = "https://example.invalid"
        override val lang = "en"
        override val supportsLatest = false
        override var supportsRelatedMangas = enhanced
        override var disableRelatedMangasBySearch = !enhanced
        override var disableRelatedMangas = enhanced
        var failFetch = false
        val failure = IllegalStateException(name)
        val calls = mutableListOf<String>()

        override suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> {
            calls += "fetch"
            if (failFetch) throw failure
            return listOf(manga(name))
        }

        override suspend fun getRelatedMangaList(
            manga: SManga,
            exceptionHandler: (Throwable) -> Unit,
            pushResults: suspend (Pair<String, List<SManga>>, Boolean) -> Unit,
        ) {
            calls += "aggregate"
            pushResults("first" to listOf(manga(name)), false)
            exceptionHandler(failure)
            pushResults("second" to listOf(manga(name)), true)
        }

        override suspend fun getRelatedMangaListByExtension(
            manga: SManga,
            pushResults: suspend (Pair<String, List<SManga>>, Boolean) -> Unit,
        ) {
            calls += "extension"
            pushResults("extension" to listOf(manga(name)), false)
        }

        override suspend fun getRelatedMangaListBySearch(
            manga: SManga,
            pushResults: suspend (Pair<String, List<SManga>>, Boolean) -> Unit,
        ) {
            calls += "search"
            pushResults("search" to listOf(manga(name)), true)
        }

        override fun String.stripKeywordForRelatedMangas(): List<String> {
            calls += "strip"
            return listOf(name)
        }
    }

    private companion object {
        fun manga(label: String): SManga = SManga.create().apply {
            url = "/$label"
            title = label
        }
    }
}

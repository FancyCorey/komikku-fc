package eu.kanade.tachiyomi.data.track.myanimelist

import eu.kanade.tachiyomi.data.track.AutomaticTrackerSearch
import eu.kanade.tachiyomi.data.track.myanimelist.dto.MALSearchResult
import exh.recs.links.TrackerMatchPolicy
import io.mockk.mockk
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MyAnimeListSearchTest {
    private val api = MyAnimeListApi(1, OkHttpClient(), mockk())
    private val query = "The Journey"
    private val context = AutomaticTrackerSearch { true }

    private fun read(titles: String, type: String = "manhwa") = api.searchItems(
        Json.decodeFromString<MALSearchResult>(
            """
            {"data":[{"node":{"id":7,"title":"A Knight Abroad","num_chapters":0,
              "main_picture":null,"media_type":"$type","status":"publishing","start_date":null$titles}}],
              "paging":{"next":null}}
            """.trimIndent(),
        ),
        query,
        context,
    )

    @Test
    fun parsesServiceAliasesAsEvidenceForOneEntry() {
        val hits = read(""","alternative_titles":{"en":"A Knight Abroad","ja":"旅","synonyms":["The Journey",null,""]}""")
        val hit = hits.single()
        assertEquals(listOf("A Knight Abroad", "旅", query), hit.alternativeTitles)
        assertEquals(query, context.submittedQuery)
        assertEquals("A Knight Abroad", hit.title)
        assertEquals(7L, TrackerMatchPolicy.confidentMatch(listOf(query), listOf(hits))?.remote_id)
        assertTrue(read(""","alternative_titles":{"en":"The Journey"}""", "light_novel").isEmpty())
    }

    @Test
    fun variantsWithoutAliasesStillUseTheMainTitle() {
        for (metadata in listOf("", "null", "{}", """{"en":"","synonyms":null}""")) {
            val hits = read(if (metadata.isEmpty()) "" else ""","alternative_titles":$metadata""")
            assertTrue(hits.single().alternativeTitles.isEmpty())
            // A second result, so the full title's only result can't settle the match
            val several = listOf(hits + read("").onEach { it.remote_id = 8L }.onEach { it.title = "Unrelated" })
            assertNull(TrackerMatchPolicy.confidentMatch(listOf(query), several))
            assertEquals(7L, TrackerMatchPolicy.confidentMatch(listOf("A Knight Abroad"), several)?.remote_id)
        }
    }
}

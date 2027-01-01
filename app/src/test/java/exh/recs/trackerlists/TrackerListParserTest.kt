package exh.recs.trackerlists

import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class TrackerListParserTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `Kitsu titles carry their tags, without adult manga and novels`() {
        val answer = """{"data":[
            {"id":"5","type":"manga","attributes":{"canonicalTitle":"R","titles":{"en":"E","ja_jp":"N","en_jp":null},
             "abbreviatedTitles":["S",null],"ageRating":"PG","subtype":"manga",
             "posterImage":{"medium":"https://example.invalid/5.jpg","meta":{"dimensions":{}}}},
             "relationships":{"categories":{"data":[{"type":"categories","id":"9"}]}}},
            {"id":"6","attributes":{"canonicalTitle":"Adult","ageRating":"R18","subtype":"manga"}},
            {"id":"7","attributes":{"canonicalTitle":"Novel","ageRating":null,"subtype":"novel"}},
            {"id":"8","attributes":{"canonicalTitle":"Bare","titles":null,"abbreviatedTitles":null,"posterImage":null}}
            ],"included":[{"id":"9","type":"categories","attributes":{"title":"Comedy"}}]}"""
        TrackerListParser.kitsu(json, answer) shouldBe listOf(
            TrackerListTitle(5, listOf("E", "R", "N", "S"), "https://example.invalid/5.jpg", listOf("Comedy")),
            TrackerListTitle(8, listOf("Bare"), null, emptyList()),
        )
        TrackerListParser.kitsuIds(json, answer) shouldBe listOf(5L, 6L, 7L, 8L)
    }

    @Test
    fun `MangaUpdates titles leave out novels and adult genres`() {
        TrackerListParser.mangaUpdates(
            json,
            """{"results":[
            {"record":{"series_id":27180626786,"title":"One","type":"Manhwa","image":{"url":{"original":"https://example.invalid/1.jpg"}},"genres":[{"genre":"Action"}]}},
            {"record":{"series_id":2,"title":"Two","type":"Novel","image":{"url":{"original":null}},"genres":[]}},
            {"record":{"series_id":3,"title":"Three","type":"Manga","genres":[{"genre":"Adult"}]}}]}""",
        ) shouldBe listOf(TrackerListTitle(27180626786, listOf("One"), "https://example.invalid/1.jpg", listOf("Action")))
    }

    @Test
    fun `MangaBaka titles leave out novels and anything not rated safe or suggestive`() {
        TrackerListParser.mangaBaka(
            json,
            """{"data":[
            {"id":1,"title":"One","romanized_title":"Ichi","native_title":"One","type":"manga","content_rating":"safe",
             "cover":{"raw":{"url":"x"},"x250":{"x1":"a","x2":"https://example.invalid/1.jpg"}},"genres":["drama"],"tags":["Politics"]},
            {"id":2,"title":"Two","type":"manga","content_rating":"erotica","cover":null},
            {"id":3,"title":"Three","type":"manga"},
            {"id":4,"title":"Four","type":"novel","content_rating":"safe"},
            {"id":5,"title":"Five","type":"manhwa","content_rating":"suggestive","cover":{"x250":null},"genres":null,"tags":null}]}""",
        ) shouldBe listOf(
            TrackerListTitle(1, listOf("One", "Ichi"), "https://example.invalid/1.jpg", listOf("drama", "Politics")),
            TrackerListTitle(5, listOf("Five"), null, emptyList()),
        )
    }

    @Test
    fun `Shikimori titles leave out censored ones`() {
        TrackerListParser.shikimori(
            json,
            """{"data":{"mangas":[
            {"id":"2","name":"R","english":"E","japanese":"N","synonyms":["S"],"isCensored":false,
             "poster":{"mainUrl":"https://example.invalid/2.webp"},"genres":[{"name":"Seinen"}]},
            {"id":"3","name":"Hidden","isCensored":true},
            {"id":"4","name":"Bare","english":null,"japanese":null,"synonyms":null,"isCensored":null,"poster":null,"genres":null}]}}""",
        ) shouldBe listOf(
            TrackerListTitle(2, listOf("E", "R", "N", "S"), "https://example.invalid/2.webp", listOf("Seinen")),
            TrackerListTitle(4, listOf("Bare"), null, emptyList()),
        )
    }
}

package exh.mangabaka

import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

class MangaBakaLibraryFileTest {

    @Test
    fun `the file from the site is read`() {
        val title = MangaBakaLibraryFile.parse(
            """{"schema_version":2,"library":[{"source":{"mangabaka":101,"anilist":5},"state":"reading",
            "progress_chapter":"12.5","rating":85,"is_private":true,"start_date":"2024-01-02T00:00:00.000Z","finish_date":null,
            "titles":{"primary":"The Title","native":"N","romanized":"R"},"total_chapters":"72",
            "cover":{"raw":{"url":"raw"},"x250":{"x1":"small"}}}]}""",
        ).shouldNotBeNull().single()
        title shouldBe MangaBakaTitle(
            id = 101,
            names = listOf("The Title", "R", "N"),
            coverUrl = "small",
            status = MangaBaka.READING,
            chapter = 12.5,
            totalChapters = 72,
            score = 85.0,
            private = true,
            startDate = LocalDate.of(2024, 1, 2).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            finishDate = 0,
        )
    }

    @Test
    fun `the split form is read, with one name per language first`() {
        val titles = MangaBakaLibraryFile.parse(
            """{"data":[{"entry":{"state":"completed","series_id":7,"progress_chapter":null},"series":{"id":7,"titles":[
            {"title":"JP","language":"ja"},{"title":"Other","language":"en"},{"title":"Main","language":"en","is_primary":true},
            {"title":"Romaji","language":"ja-Latn"}]}},
            {"entry":{"state":"completed"},"series":{"id":8,"titles":[]}}]}""",
        ).shouldNotBeNull()
        titles.map { it.id to it.names } shouldBe listOf(7L to listOf("Main", "Romaji", "JP", "Other"))
        titles.single().chapter shouldBe 0.0
    }

    @Test
    fun `a plain list is read, and each title counts once`() {
        val row = """{"id":5,"title":"Flat","state":"dropped","progress_chapter":"10","start_date":"soon"}"""
        val title = MangaBakaLibraryFile.parse("[$row,$row]").shouldNotBeNull().single()
        title.names shouldBe listOf("Flat")
        title.status shouldBe MangaBaka.DROPPED
        title.startDate shouldBe 0
    }

    @Test
    fun `other files are refused, an empty library isn't`() {
        MangaBakaLibraryFile.parse("not json {").shouldBeNull()
        MangaBakaLibraryFile.parse("""{"schema":"something else"}""").shouldBeNull()
        MangaBakaLibraryFile.parse("""[{"title":"No reading status"}]""").shouldBeNull()
        MangaBakaLibraryFile.parse("""{"library":[]}""") shouldBe emptyList()
    }
}

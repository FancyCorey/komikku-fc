package eu.kanade.tachiyomi.data.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import exh.recs.TestInjektSupport
import exh.recs.links.catalogueTestDatabase
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.history.HistoryRepositoryImpl
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga

/**
 * The Library and History only count the chapters of the manga they show. Their numbers have to stay the same as
 * when every chapter was counted.
 */
class LibraryAndHistoryQueriesTest {
    private lateinit var driver: JdbcSqliteDriver
    private lateinit var manga: MangaRepositoryImpl
    private lateinit var history: HistoryRepositoryImpl

    // 1 to 3 saved, 4 to 6 not saved, 9 a saved merged manga made of 2 and 5, 10 an unsaved merged manga made of 3
    @BeforeEach
    fun open() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        Class.forName("org.sqlite.JDBC")
        driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        val handler = AndroidDatabaseHandler(catalogueTestDatabase(driver), driver)
        manga = MangaRepositoryImpl(handler)
        history = HistoryRepositoryImpl(handler)
        listOf(1 to 1, 2 to 1, 3 to 1, 4 to 0, 5 to 0, 6 to 0, 9 to 1, 10 to 0).forEach { (id, saved) ->
            execute(
                "INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags, " +
                    "cover_last_modified, date_added) VALUES " +
                    "($id, ${if (id >= 9) 6969 else 1}, '/$id', 'Manga $id', 0, $saved, 1, 0, 0, 0, 0)",
            )
        }
        // Six chapters each, except manga 3, which has none. Manga 6 is never read.
        listOf(1, 2, 4, 5, 6).forEach { id ->
            (1..6).forEach { number ->
                val chapter = id * 100 + number
                val read = if (id != 6 && number <= id) 1 else 0
                execute(
                    "INSERT INTO chapters(_id, manga_id, url, name, scanlator, read, bookmark, last_page_read, " +
                        "chapter_number, source_order, date_fetch, date_upload) VALUES ($chapter, $id, '/$chapter', " +
                        "'Ch $number', ${if (number % 2 == 0) "'B'" else "NULL"}, $read, ${number % 3 / 2}, 0, " +
                        "$number, $number, ${chapter * 10}, ${chapter * 7})",
                )
                if (read == 1) {
                    execute("INSERT INTO history(chapter_id, last_read, time_read) VALUES ($chapter, ${5000 - chapter}, 9)")
                }
            }
        }
        execute("INSERT INTO excluded_scanlators(manga_id, scanlator) VALUES (1, 'B'), (4, ''), (9, 'B')")
        execute("INSERT INTO hidden_chapters(chapter_id, by_user) VALUES (101, 1), (203, 1), (505, 0)")
        execute("INSERT INTO categories(_id, name, sort, flags, manga_order) VALUES (3, 'Reading', 1, 0, ''), (4, 'Done', 2, 0, '')")
        execute("INSERT INTO mangas_categories(manga_id, category_id) VALUES (1, 3), (1, 4), (9, 4)")
        listOf(Triple(9, 2, "/2"), Triple(9, 5, "/5"), Triple(10, 3, "/3")).forEach { (merged, member, url) ->
            execute(
                "INSERT INTO merged(info_manga, get_chapter_updates, chapter_sort_mode, chapter_priority, " +
                    "download_chapters, merge_id, merge_url, manga_id, manga_url, manga_source) " +
                    "VALUES (0, 1, 0, 0, 1, $merged, '/$merged', $member, '$url', 1)",
            )
        }
    }

    @AfterEach
    fun close() = driver.close()

    private fun execute(sql: String) {
        driver.execute(null, sql, 0)
    }

    private fun rows(sql: String, columns: Int): List<List<String?>> = driver.executeQuery(
        identifier = null,
        sql = sql,
        mapper = { cursor ->
            val found = mutableListOf<List<String?>>()
            while (cursor.next().value) found += List(columns) { cursor.getString(it) }
            QueryResult.Value(found)
        },
        parameters = 0,
    ).value

    private fun LibraryManga.numbers() = listOf(
        id,
        totalChapters,
        readCount,
        bookmarkCount,
        latestUpload,
        chapterFetchedAt,
        lastRead,
    ).map { it.toString() }

    @Test
    fun `the Library shows the numbers of the view that counts everything`(): Unit = runBlocking {
        val expected = rows(
            "SELECT _id, totalCount, readCount, bookmarkCount, latestUpload, chapterFetchedAt, lastRead " +
                "FROM libraryView WHERE favorite = 1 ORDER BY _id",
            7,
        )
        expected.map { it.first() } shouldBe listOf("1", "2", "3", "9")
        val library = manga.getLibraryManga().sortedBy { it.id }
        library.map { it.numbers() } shouldBe expected
        library.associate { it.id to it.categories.sorted() } shouldBe
            mapOf(1L to listOf(3L, 4L), 2L to listOf(0L), 3L to listOf(0L), 9L to listOf(4L))
        // Manga 1: six chapters, less three from group B and one that is hidden
        library.first { it.id == 1L }.totalChapters shouldBe 2
        library.first { it.id == 3L }.totalChapters shouldBe 0
    }

    @Test
    fun `a manga joins the Library with its numbers when it is saved`(): Unit = runBlocking {
        execute("UPDATE mangas SET favorite = 1 WHERE _id = 5")
        // Six chapters, less the hidden one, of which 501 to 504 are read
        val saved = manga.getLibraryManga().first { it.id == 5L }
        saved.totalChapters shouldBe 5
        saved.readCount shouldBe 4
    }

    @Test
    fun `History lists the last chapter read of each manga with its own counts`(): Unit = runBlocking {
        val shown = history.getHistory("", null, null, null, emptySet(), emptySet()).first()
        // The lowest chapter number was read last. Manga 3 has no chapters and manga 6 was never read.
        shown.map { it.chapterId } shouldBe listOf(101L, 201L, 401L, 501L)
        val counts = rows(
            "SELECT DISTINCT mangaId, totalCount, readCount FROM historyView ORDER BY mangaId",
            3,
        )
        counts shouldBe listOf(
            listOf("1", "2", "0"),
            listOf("2", "5", "2"),
            listOf("4", "3", "2"),
            listOf("5", "5", "4"),
        )
        history.getLastHistory()?.chapterId shouldBe 101L
    }

    @Test
    fun `cleared history leaves the list`(): Unit = runBlocking {
        execute("UPDATE history SET last_read = 0")
        history.getHistory("", null, null, null, emptySet(), emptySet()).first().shouldBeEmpty()
        history.getLastHistory() shouldBe null
    }

    @Test
    fun `For You knows a manga that is saved, read, started or rated, and only of the ones asked about`(): Unit = runBlocking {
        execute("UPDATE chapters SET last_page_read = 4 WHERE _id = 602")
        manga.getKnownRecommendationMangaIds(listOf(1, 3, 4, 6, 10)) shouldBe setOf(1L, 3L, 4L, 6L)
        execute("UPDATE chapters SET last_page_read = 0 WHERE _id = 602")
        manga.getKnownRecommendationMangaIds(listOf(6, 10)) shouldBe emptySet()
        execute("INSERT INTO history(chapter_id, last_read, time_read) VALUES (603, 77, 1)")
        manga.getKnownRecommendationMangaIds(listOf(6, 10)) shouldBe setOf(6L)
    }

    @Test
    fun `the tags read for the taste profile are the ones the whole manga has`(): Unit = runBlocking {
        execute("UPDATE mangas SET genre = 'Action, Slice of Life' WHERE _id IN (1, 4)")
        val ids = listOf(1L, 4L, 5L, 77L)
        val genres = manga.getGenresByIds(ids)
        genres shouldBe manga.getMangaByIds(ids).associate { it.id to it.genre }
        genres.keys shouldBe setOf(1L, 4L, 5L)
        genres[4L] shouldBe listOf("Action", "Slice of Life")
    }

    @Test
    fun `the head start History opens with is the top of the whole list, with the same numbers`(): Unit = runBlocking {
        // Manga 2 shows bookmarked chapters only, manga 5 the ones without a bookmark
        execute("UPDATE mangas SET chapter_flags = ${Manga.CHAPTER_SHOW_BOOKMARKED} WHERE _id = 2")
        execute("UPDATE mangas SET chapter_flags = ${Manga.CHAPTER_SHOW_NOT_BOOKMARKED} WHERE _id = 5")
        val whole = history.getHistory("", null, null, null, emptySet(), emptySet()).first()
        whole.size shouldBe 4
        history.getRecentHistory(50) shouldBe whole
        // The last three reads are of manga 1 and 2
        history.getRecentHistory(3) shouldBe whole.take(2)
        execute("UPDATE history SET last_read = 0")
        history.getRecentHistory(50).shouldBeEmpty()
    }
}

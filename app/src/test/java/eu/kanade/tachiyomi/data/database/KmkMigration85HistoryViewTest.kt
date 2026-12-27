package eu.kanade.tachiyomi.data.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.data.Database

class KmkMigration85HistoryViewTest {

    @Test
    fun `upgrade from 85 keeps what History shows`() {
        Class.forName("org.sqlite.JDBC")
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            Database.Schema.create(driver)
            val freshView = driver.viewSql()
            driver.execute(null, "DROP VIEW historyView", 0)
            driver.execute(null, VIEW_BEFORE, 0)
            driver.addReading()
            val before = driver.shownHistory()

            Database.Schema.migrate(driver, 85L, 86L)

            // Two chapters read in each of two manga, and nothing of the one that was never read
            assertEquals(4, before.size)
            assertEquals(before, driver.shownHistory())
            assertEquals(freshView, driver.viewSql())
        }
    }

    private fun JdbcSqliteDriver.addReading() {
        (1..3).forEach { id ->
            execute(
                null,
                "INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags, " +
                    "cover_last_modified, date_added) VALUES ($id, 1, '/$id', 'Manga $id', 0, 0, 1, 0, 0, 0, 0)",
                0,
            )
            (1..4).forEach { number ->
                val chapter = id * 10 + number
                execute(
                    null,
                    "INSERT INTO chapters(_id, manga_id, url, name, scanlator, read, bookmark, last_page_read, " +
                        "chapter_number, source_order, date_fetch, date_upload) VALUES ($chapter, $id, '/$chapter', " +
                        "'Ch $number', ${if (number == 4) "'B'" else "NULL"}, ${number % 2}, ${number / 3}, 0, " +
                        "$number, $number, 0, 0)",
                    0,
                )
                if (id < 3 && number < 3) {
                    execute(null, "INSERT INTO history(chapter_id, last_read, time_read) VALUES ($chapter, ${chapter * 10}, 9)", 0)
                }
            }
        }
        execute(null, "INSERT INTO excluded_scanlators(manga_id, scanlator) VALUES (1, 'B')", 0)
        execute(null, "INSERT INTO hidden_chapters(chapter_id, by_user) VALUES (21, 1)", 0)
    }

    private fun JdbcSqliteDriver.shownHistory() = rows(
        "SELECT mangaId, chapterId, totalCount, readCount, bookmarkCount, bookmarkReadCount, readAt, maxReadAt, " +
            "maxReadAtChapterId FROM historyView WHERE readAt > 0 ORDER BY readAt",
        columns = 9,
    )

    private fun JdbcSqliteDriver.viewSql() = rows("SELECT sql FROM sqlite_master WHERE name = 'historyView'", columns = 1)
        .single().single()!!
        .lines().filterNot { it.trim().startsWith("--") }.joinToString(" ").split(Regex("\\s+")).joinToString(" ")

    private fun JdbcSqliteDriver.rows(sql: String, columns: Int): List<List<String?>> = executeQuery(
        identifier = null,
        sql = sql,
        mapper = { cursor ->
            val found = mutableListOf<List<String?>>()
            while (cursor.next().value) found += List(columns) { cursor.getString(it) }
            QueryResult.Value(found)
        },
        parameters = 0,
    ).value

    private companion object {
        val VIEW_BEFORE = """
            CREATE VIEW historyView AS
            SELECT
                history._id AS id,
                mangas._id AS mangaId,
                chapters._id AS chapterId,
                mangas.title,
                mangas.thumbnail_url AS thumbnailUrl,
                mangas.source,
                mangas.favorite,
                mangas.cover_last_modified,
                chapters.chapter_number AS chapterNumber,
                mangas.chapter_flags AS chapterFlags,
                chapters.read AS read,
                chapters.last_page_read AS lastPageRead,
                coalesce(C.total, 0) AS totalCount,
                coalesce(C.readCount, 0) AS readCount,
                coalesce(C.bookmarkCount, 0) AS bookmarkCount,
                coalesce(C.bookmarkReadCount, 0) AS bookmarkReadCount,
                history.last_read AS readAt,
                history.time_read AS readDuration,
                max_last_read.last_read AS maxReadAt,
                max_last_read.chapter_id AS maxReadAtChapterId
            FROM mangas
            JOIN chapters
            ON mangas._id = chapters.manga_id
            JOIN history
            ON chapters._id = history.chapter_id
            JOIN (
                SELECT chapters.manga_id,chapters._id AS chapter_id, MAX(history.last_read) AS last_read
                FROM chapters JOIN history
                ON chapters._id = history.chapter_id
                GROUP BY chapters.manga_id
            ) AS max_last_read
            ON chapters.manga_id = max_last_read.manga_id
            LEFT JOIN(
                SELECT
                    chapters.manga_id,
                    count(*) AS total,
                    sum(read) AS readCount,
                    sum(bookmark) AS bookmarkCount,
                    sum(CASE WHEN bookmark = 1 AND read = 1 THEN 1 ELSE 0 END) AS bookmarkReadCount,
                    excluded_scanlators.scanlator AS ex_scanlator
                FROM chapters
                LEFT JOIN excluded_scanlators
                ON chapters.manga_id = excluded_scanlators.manga_id
                AND coalesce(chapters.scanlator, '') = excluded_scanlators.scanlator
                LEFT JOIN hidden_chapters
                ON hidden_chapters.chapter_id = chapters._id
                WHERE ex_scanlator IS NULL
                AND hidden_chapters.chapter_id IS NULL
                GROUP BY chapters.manga_id
            ) AS C
            ON mangas._id = C.manga_id
        """.trimIndent()
    }
}

package tachiyomi.data.chapter

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.domain.chapter.interactor.GetAvailableScanlators
import eu.kanade.domain.manga.interactor.SetExcludedScanlators
import eu.kanade.tachiyomi.data.download.ScanlatorBranchPolicy
import exh.source.MERGED_SOURCE_ID
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter

class ScanlatorListingTest {
    @Test
    fun `ordinary and merged listings keep all branches available across filter writes`() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver)
            val database = Database(
                driver = driver,
                historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
                mangasAdapter = Mangas.Adapter(
                    genreAdapter = StringListColumnAdapter,
                    update_strategyAdapter = UpdateStrategyColumnAdapter,
                    memoAdapter = MemoColumnAdapter,
                ),
                chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
            )
            val handler = AndroidDatabaseHandler(database, driver)
            val chapters = ChapterRepositoryImpl(handler)
            val branches = GetAvailableScanlators(chapters)
            val filters = SetExcludedScanlators(handler)
            for (id in 1..2) {
                val source = if (id == 2) MERGED_SOURCE_ID else 1L
                driver.execute(
                    null,
                    """
                    INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer,
                        chapter_flags, cover_last_modified, date_added)
                    VALUES ($id, $source, '/$id', 'Title', 0, 1, 1, 0, 0, 0, 0)
                    """.trimIndent(),
                    0,
                )
            }
            driver.execute(
                null,
                """
                INSERT INTO merged(info_manga, get_chapter_updates, chapter_sort_mode, chapter_priority,
                    download_chapters, merge_id, merge_url, manga_id, manga_url, manga_source)
                VALUES (1, 1, 0, 0, 1, 2, '/2', 1, '/1', 1)
                """.trimIndent(),
                0,
            )
            listOf("'A'", "NULL", "' '", "'A'").forEachIndexed { index, key ->
                driver.execute(
                    null,
                    """
                    INSERT INTO chapters(manga_id, url, name, scanlator, read, bookmark, last_page_read,
                        chapter_number, source_order, date_fetch, date_upload)
                    VALUES (1, '/ch$index', 'Chapter', $key, 0, 0, 0, ${if (index == 3) 8 else 7}, $index, 0, 0)
                    """.trimIndent(),
                    0,
                )
            }
            fun libraryCount(id: Long): Long = driver.executeQuery(
                null,
                "SELECT totalCount FROM libraryView WHERE _id = ?",
                { cursor ->
                    check(cursor.next().value)
                    QueryResult.Value(checkNotNull(cursor.getLong(0)))
                },
                1,
            ) { bindLong(0, id) }.value
            for (id in 1L..2L) {
                suspend fun listed(filtered: Boolean) = if (id == 1L) {
                    chapters.getChapterByMangaId(id, filtered)
                } else {
                    chapters.getMergedChapterByMangaId(id, filtered)
                }
                suspend fun available() = if (id == 1L) branches.await(id) else branches.awaitMerge(id)
                val keys = available()
                assertEquals(setOf("A", "", " "), keys)
                filters.await(id, ScanlatorBranchPolicy.excludeOtherBranches(keys, emptySet(), "A"))
                val visible = listed(true).sortedBy { it.chapterNumber }
                assertEquals(listOf("A", "A"), visible.map { it.scanlator })
                assertEquals(visible.size.toLong(), libraryCount(id))
                assertEquals(4L, libraryCount(if (id == 1L) 2L else 1L))
                assertEquals(keys, available())
                val all = listed(false)
                val downloaded = all.single { it.scanlator == null }
                val next = ScanlatorBranchPolicy.oneCopyPerNumber(visible, all, setOf(downloaded.id), "A").take(1)
                assertEquals(listOf(8.0), next.map { it.chapterNumber })
                filters.await(id, setOf("A"))
                assertEquals(setOf(null, " "), listed(true).map { it.scanlator }.toSet())
                filters.await(id, emptySet())
                assertEquals(4, listed(true).size)
                assertEquals(4L, libraryCount(id))
            }
        } finally {
            driver.close()
        }
    }
}

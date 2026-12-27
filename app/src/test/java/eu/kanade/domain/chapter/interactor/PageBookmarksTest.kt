package eu.kanade.domain.chapter.interactor

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.data.backup.models.BackupPageBookmark
import exh.recs.TestInjektSupport
import exh.recs.links.catalogueTestDatabase
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.chapter.ChapterRepositoryImpl
import tachiyomi.domain.chapter.model.Chapter

class PageBookmarksTest {
    private lateinit var driver: JdbcSqliteDriver
    private lateinit var chapters: ChapterRepositoryImpl
    private lateinit var pages: PageBookmarks

    @BeforeEach
    fun open() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        Class.forName("org.sqlite.JDBC")
        driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        val handler = AndroidDatabaseHandler(catalogueTestDatabase(driver), driver)
        execute("PRAGMA foreign_keys = ON")
        chapters = ChapterRepositoryImpl(handler)
        pages = PageBookmarks(handler)
        execute(
            "INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags, " +
                "cover_last_modified, date_added) VALUES (1, 1, '/1', 'One', 0, 1, 1, 0, 0, 0, 0), " +
                "(9, 6969, '/9', 'Merged', 0, 1, 1, 0, 0, 0, 0)",
        )
        execute(
            "INSERT INTO merged(info_manga, get_chapter_updates, chapter_sort_mode, chapter_priority, " +
                "download_chapters, merge_id, merge_url, manga_id, manga_url, manga_source) " +
                "VALUES (0, 1, 0, 0, 1, 9, '/9', 1, '/1', 1)",
        )
        execute(
            "INSERT INTO chapters(_id, manga_id, url, name, scanlator, read, bookmark, last_page_read, " +
                "chapter_number, source_order, date_fetch, date_upload) VALUES " +
                "(12, 1, '/2', 'Ch 2', 'A', 0, 0, 0, 2, 0, 5, 5), (11, 1, '/1', 'Ch 1', 'A', 0, 0, 0, 1, 1, 5, 5)",
        )
    }

    @AfterEach
    fun close() = driver.close()

    private fun execute(sql: String) {
        driver.execute(null, sql, 0)
    }

    private suspend fun listed(mangaId: Long = 1) = pages.subscribe(mangaId).first().map { it.chapterName to it.page }

    @Test
    fun `pages are listed in reading order, also from a merged manga`(): Unit = runBlocking {
        pages.set(12, 0, bookmarked = true)
        pages.set(11, 8, bookmarked = true)
        pages.set(11, 2, bookmarked = true)
        pages.set(11, 2, bookmarked = true)
        // A chapter that isn't saved has nothing to keep the bookmark with
        pages.set(99, 1, bookmarked = true)

        listed() shouldBe listOf("Ch 1" to 2, "Ch 1" to 8, "Ch 2" to 0)
        listed(9) shouldBe listed()
        pages.getForBackup(9) shouldBe emptyList()
        pages.subscribeToChapter(11).first() shouldBe setOf(2, 8)

        pages.set(11, 2, bookmarked = false)
        listed() shouldBe listOf("Ch 1" to 8, "Ch 2" to 0)
    }

    @Test
    fun `a backup adds its pages, and sync also removes the others`(): Unit = runBlocking {
        pages.set(11, 2, bookmarked = true)
        val saved = listOf(BackupPageBookmark("/2", 4), BackupPageBookmark("/gone", 1))

        pages.restore(1, saved, exact = false)
        pages.getForBackup(1) shouldBe listOf(BackupPageBookmark("/1", 2), BackupPageBookmark("/2", 4))

        pages.restore(1, saved, exact = true)
        pages.getForBackup(1) shouldBe listOf(BackupPageBookmark("/2", 4))
    }

    @Test
    fun `a chapter uploaded again keeps its pages`(): Unit = runBlocking {
        pages.set(11, 2, bookmarked = true)
        val old = chapters.getChapterByMangaId(1).filter { it.id == 11L }
        val kept = pages.of(old)
        chapters.removeChaptersWithIds(listOf(11))
        listed() shouldBe emptyList()

        val new = chapters.addAll(
            listOf(Chapter.create().copy(mangaId = 1, url = "/1-v2", name = "Ch 1 v2", chapterNumber = 1.0, sourceOrder = 1)),
        )
        pages.carryOver(kept, new)
        listed() shouldBe listOf("Ch 1 v2" to 2)
    }
}

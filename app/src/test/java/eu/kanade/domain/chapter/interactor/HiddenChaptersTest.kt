package eu.kanade.domain.chapter.interactor

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.domain.manga.interactor.GetExcludedScanlators
import exh.recs.TestInjektSupport
import exh.recs.links.catalogueTestDatabase
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Database
import tachiyomi.data.chapter.ChapterRepositoryImpl
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.interactor.SetMangaChapterFlags

class HiddenChaptersTest {
    private lateinit var driver: JdbcSqliteDriver
    private lateinit var chapters: ChapterRepositoryImpl
    private lateinit var manga: MangaRepositoryImpl
    private lateinit var hidden: HiddenChapters
    private lateinit var sync: SyncChaptersWithSource

    @BeforeEach
    fun open() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        Class.forName("org.sqlite.JDBC")
        driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        val handler = AndroidDatabaseHandler(catalogueTestDatabase(driver), driver)
        execute("PRAGMA foreign_keys = ON")
        chapters = ChapterRepositoryImpl(handler)
        manga = MangaRepositoryImpl(handler)
        hidden = HiddenChapters(handler)
        sync = SyncChaptersWithSource(
            downloadManager = mockk(),
            downloadProvider = mockk(),
            chapterRepository = chapters,
            shouldUpdateDbChapter = mockk { every { await(any(), any()) } returns false },
            updateManga = mockk(relaxed = true),
            updateChapter = mockk(),
            getChaptersByMangaId = GetChaptersByMangaId(chapters),
            getExcludedScanlators = GetExcludedScanlators(handler),
            libraryPreferences = mockk { every { markDuplicateReadChapterAsRead.get() } returns emptySet() },
            hiddenChapters = hidden,
            pageBookmarks = PageBookmarks(handler),
        )
        execute(
            "INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags, " +
                "cover_last_modified, date_added) VALUES (1, 1, '/1', 'One', 0, 1, 1, 0, 0, 0, 0), " +
                "(9, 6969, '/9', 'Merged', 0, 1, 1, 0, 0, 0, 0)",
        )
        execute(
            "INSERT INTO chapters(_id, manga_id, url, name, scanlator, read, bookmark, last_page_read, " +
                "chapter_number, source_order, date_fetch, date_upload) VALUES " +
                "(11, 1, '/a1', 'Ch 1', 'A', 0, 0, 0, 1, 4, 5, 5), (12, 1, '/b1', 'Ch 1', 'B', 0, 0, 0, 1, 3, 5, 5), " +
                "(13, 1, '/b2', 'Ch 2', 'B', 0, 0, 0, 2, 2, 5, 5), (14, 1, '/n', 'Notice', 'A', 0, 0, 0, -1, 1, 5, 5)",
        )
    }

    @AfterEach
    fun close() = driver.close()

    private fun execute(sql: String) {
        driver.execute(null, sql, 0)
    }

    private fun number(sql: String): Long = driver.executeQuery(
        identifier = null,
        sql = sql,
        mapper = { cursor ->
            cursor.next()
            QueryResult.Value(cursor.getLong(0) ?: 0L)
        },
        parameters = 0,
    ).value

    private suspend fun listed() = chapters.getChapterByMangaId(1, applyFilter = true).map { it.id }.sorted()
    private suspend fun listedUrls() = chapters.getChapterByMangaId(1, applyFilter = true).map { it.url }
    private suspend fun chapter(id: Long): Chapter = chapters.getChapterByMangaId(1).single { it.id == id }

    private suspend fun replace(removed: Set<String>, vararg replacements: Chapter) {
        val retained = chapters.getChapterByMangaId(1).filterNot { it.url in removed }
        sync.await((retained + replacements).map { it.toSChapter() }, manga.getMangaById(1), mockk())
    }

    private suspend fun showOnce(once: Boolean) {
        SetMangaChapterFlags(manga).awaitSetShowOnce(manga.getMangaById(1), once)
        hidden.refreshCopies(1)
    }

    @Test
    fun `a hidden chapter leaves the list, the unread number and Updates, but isn't deleted`(): Unit = runBlocking {
        hidden.hide(listOf(chapter(14)))

        listed() shouldBe listOf(11L, 12L, 13L)
        number("SELECT totalCount FROM libraryView WHERE _id = 1") shouldBe 3
        number("SELECT count(*) FROM updatesView WHERE mangaId = 1") shouldBe 3
        chapters.getChapterByMangaId(1).size shouldBe 4
        hidden.subscribe(1).first().map { it.id } shouldBe listOf(14L)

        hidden.show(listOf(chapter(14)))
        listed().size shouldBe 4
        number("SELECT totalCount FROM libraryView WHERE _id = 1") shouldBe 4
    }

    @Test
    fun `showing each chapter once hides copies until it is switched off`(): Unit = runBlocking {
        showOnce(true)
        listed() shouldBe listOf(12L, 13L, 14L)
        number("SELECT totalCount FROM libraryView WHERE _id = 1") shouldBe 3
        // Copies aren't the user's own choice, so they aren't offered as hidden chapters
        hidden.subscribe(1).first() shouldBe emptyList()

        showOnce(false)
        listed().size shouldBe 4
    }

    @Test
    fun `another copy takes over when the kept one is hidden or its group excluded`(): Unit = runBlocking {
        showOnce(true)
        hidden.hide(listOf(chapter(12)))
        listed() shouldBe listOf(11L, 13L, 14L)

        hidden.show(listOf(chapter(12)))
        listed() shouldBe listOf(12L, 13L, 14L)

        execute("INSERT INTO excluded_scanlators(manga_id, scanlator) VALUES (1, 'B')")
        hidden.refreshCopies(1)
        listed() shouldBe listOf(11L, 14L)
    }

    @Test
    fun `resetting the chapter settings keeps the choice`(): Unit = runBlocking {
        showOnce(true)
        SetMangaChapterFlags(manga).awaitSetAllFlags(1, 2, 0, 0, 0, 0, 0)
        manga.getMangaById(1).showsEachChapterOnce shouldBe true
        manga.getMangaById(1).unreadFilterRaw shouldBe 2
        SetMangaChapterFlags(manga).awaitSetAllFlags(1, 0, 0, 0, 0, 0, 0)
        manga.getMangaById(1).unreadFilterRaw shouldBe 0
    }

    @Test
    fun `restoring adds what a backup hid, and a sync also shows what it no longer hides`(): Unit = runBlocking {
        hidden.hide(listOf(chapter(14)))
        hidden.getUrls(1) shouldBe listOf("/n")

        hidden.restore(1, listOf("/a1", "/gone"), exact = false)
        hidden.getUrls(1).sorted() shouldBe listOf("/a1", "/n")
        hidden.restore(1, listOf("/a1"), exact = true)
        hidden.getUrls(1) shouldBe listOf("/a1")
        hidden.restore(1, emptyList(), exact = false)
        hidden.getUrls(1) shouldBe listOf("/a1")
    }

    @Test
    fun `a manual hide follows a unique URL replacement within the same group`(): Unit = runBlocking {
        val old = chapter(11)
        hidden.hide(listOf(old))

        replace(setOf(old.url), old.copy(url = "/a1-new"))

        hidden.getUrls(1) shouldBe listOf("/a1-new")
        chapters.getChapterByMangaId(1).map { it.url }.toSet() shouldBe setOf("/a1-new", "/b1", "/b2", "/n")
        listedUrls().toSet() shouldBe setOf("/b1", "/b2", "/n")
    }

    @Test
    fun `a manual hide does not follow a different group`(): Unit = runBlocking {
        val old = chapter(11)
        hidden.hide(listOf(old))

        replace(setOf(old.url), old.copy(url = "/c1", scanlator = "C"))

        hidden.getUrls(1) shouldBe emptyList()
        listedUrls().toSet() shouldBe setOf("/c1", "/b1", "/b2", "/n")
    }

    @Test
    fun `a manual hide does not follow multiple same-group replacements`(): Unit = runBlocking {
        val old = chapter(11)
        hidden.hide(listOf(old))

        replace(setOf(old.url), old.copy(url = "/a1-part1"), old.copy(url = "/a1-part2"))

        hidden.getUrls(1) shouldBe emptyList()
        listedUrls().toSet() shouldBe setOf("/a1-part1", "/a1-part2", "/b1", "/b2", "/n")
    }

    @Test
    fun `a visible removed chapter also counts toward replacement ambiguity`(): Unit = runBlocking {
        val old = chapter(11)
        val other = old.copy(url = "/a1-part2")
        chapters.addAll(listOf(other))
        hidden.hide(listOf(old))

        replace(setOf(old.url, other.url), old.copy(url = "/a1-new"))

        hidden.getUrls(1) shouldBe emptyList()
        listedUrls().toSet() shouldBe setOf("/a1-new", "/b1", "/b2", "/n")
    }

    @Test
    fun `a retained same-group part makes a URL replacement ambiguous`(): Unit = runBlocking {
        val firstPart = chapter(11)
        val secondPart = firstPart.copy(url = "/a1-part2", name = "Ch 1 Part 2")
        val thirdPart = firstPart.copy(url = "/a1-part3", name = "Ch 1 Part 3")
        chapters.addAll(listOf(secondPart))
        hidden.hide(listOf(firstPart))

        replace(setOf(firstPart.url), thirdPart)

        hidden.getUrls(1) shouldBe emptyList()
        listedUrls().toSet() shouldBe setOf(secondPart.url, thirdPart.url, "/b1", "/b2", "/n")
    }

    @Test
    fun `an automatically hidden copy stays distinct from a manual hide after a URL change`(): Unit = runBlocking {
        showOnce(true)
        val old = chapter(11)
        listedUrls().toSet() shouldBe setOf("/b1", "/b2", "/n")

        replace(setOf(old.url), old.copy(url = "/a1-new"))

        hidden.getUrls(1) shouldBe emptyList()
        showOnce(false)
        listedUrls().toSet() shouldBe setOf("/a1-new", "/b1", "/b2", "/n")
    }

    @Test
    fun `it also counts for a merged manga, and goes away with the chapter`(): Unit = runBlocking {
        execute(
            "INSERT INTO merged(info_manga, get_chapter_updates, chapter_sort_mode, chapter_priority, " +
                "download_chapters, merge_id, merge_url, manga_id, manga_url, manga_source) " +
                "VALUES (0, 1, 0, 0, 1, 9, '/9', 1, '/1', 1)",
        )
        hidden.hide(listOf(chapter(14)))
        chapters.getMergedChapterByMangaId(9, applyFilter = true).map { it.id }.sorted() shouldBe listOf(11L, 12L, 13L)
        number("SELECT totalCount FROM libraryView WHERE _id = 9") shouldBe 3
        hidden.subscribe(9).first().map { it.id } shouldBe listOf(14L)

        chapters.removeChaptersWithIds(listOf(14L))
        number("SELECT count(*) FROM hidden_chapters") shouldBe 0
    }

    @Test
    fun `updating the app adds it to an existing library`() {
        val views = listOf("libraryView", "historyView", "updatesView")
        // The old views don't matter here, only that they are replaced
        views.forEach {
            execute("DROP VIEW $it")
            execute("CREATE VIEW $it AS SELECT 1 AS old")
        }
        execute("DROP TABLE hidden_chapters")
        execute("DROP TABLE page_bookmarks")
        listOf("earlier_local_tracking_values", "earlier_tracker_values", "earlier_replaced_tracker_values").forEach { execute("DROP TRIGGER $it") }
        execute("DROP TABLE earlier_tracking_values")

        Database.Schema.migrate(driver, 84L, Database.Schema.version)

        execute("INSERT INTO hidden_chapters(chapter_id, by_user) VALUES (14, 1)")
        execute("INSERT INTO page_bookmarks(chapter_id, page) VALUES (14, 3)")
        number("SELECT totalCount FROM libraryView WHERE _id = 1") shouldBe 3
        number("SELECT count(*) FROM updatesView WHERE mangaId = 1") shouldBe 3
        number("SELECT count(*) FROM historyView") shouldBe 0
        Database.Schema.version shouldBe 87L
    }
}

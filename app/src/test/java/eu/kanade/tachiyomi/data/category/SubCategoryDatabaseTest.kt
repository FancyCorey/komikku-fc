package eu.kanade.tachiyomi.data.category

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.data.backup.create.creators.CategoriesBackupCreator
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.restore.restorers.CategoriesRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import exh.favorites.LocalFavoritesStorage
import exh.recs.TestInjektSupport
import exh.source.EXH_SOURCE_ID
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import tachiyomi.data.category.CategoryRepositoryImpl
import tachiyomi.data.history.HistoryRepositoryImpl
import tachiyomi.domain.category.interactor.CreateCategoryWithName
import tachiyomi.domain.category.interactor.DeleteCategory
import tachiyomi.domain.category.interactor.EditCategory
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.ReorderCategory
import tachiyomi.domain.category.model.CategoryChoices
import tachiyomi.domain.category.model.CategoryReadingMode
import tachiyomi.domain.category.model.CategoryUpdate
import tachiyomi.domain.category.model.CategoryUpdateInterval
import tachiyomi.domain.category.model.chooseReadingMode
import tachiyomi.domain.category.model.chooseUpdateInterval
import tachiyomi.domain.category.model.chosenReadingMode
import tachiyomi.domain.category.model.chosenUpdateInterval
import tachiyomi.domain.category.model.readingModeFor
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.model.Manga

private class Preferences : PreferenceStore by InMemoryPreferenceStore() {
    override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> =
        InMemoryPreferenceStore.InMemoryPreference(key, null, defaultValue)
}

class SubCategoryDatabaseTest {
    private lateinit var driver: JdbcSqliteDriver
    private lateinit var handler: AndroidDatabaseHandler
    private lateinit var repository: CategoryRepositoryImpl
    private lateinit var getCategories: GetCategories
    private val library = LibraryPreferences(Preferences())
    private val downloads = DownloadPreferences(Preferences())

    private val create by lazy { CreateCategoryWithName(repository, library) }
    private val edit by lazy { EditCategory(repository, library, downloads) }
    private val delete by lazy { DeleteCategory(repository, library, downloads) }

    @BeforeEach
    fun open() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        // The shared test JVM may have initialized DriverManager before SQLite was visible.
        Class.forName("org.sqlite.JDBC")
        driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        Database.Schema.create(driver)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        handler = AndroidDatabaseHandler(
            Database(
                driver = driver,
                historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
                mangasAdapter = Mangas.Adapter(
                    genreAdapter = StringListColumnAdapter,
                    update_strategyAdapter = UpdateStrategyColumnAdapter,
                    memoAdapter = MemoColumnAdapter,
                ),
                chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
            ),
            driver,
        )
        repository = CategoryRepositoryImpl(handler)
        getCategories = GetCategories(repository)
    }

    @AfterEach
    fun close() = driver.close()

    private suspend fun id(path: String): Long {
        val categories = getCategories.await()
        val (main, sub) = path.split('/').let { it.first() to it.getOrNull(1) }
        val mainId = categories.single { it.name == main && it.parentId == null && it.id != 0L }.id
        return if (sub == null) mainId else categories.single { it.name == sub && it.parentId == mainId }.id
    }

    private suspend fun make(vararg paths: String) = paths.forEach { path ->
        val parts = path.split('/')
        create.await(parts.last(), if (parts.size == 1) null else id(parts.first()))
    }

    private suspend fun tree(): List<String> {
        val categories = getCategories.await().filterNot { it.isSystemCategory }
        return categories.map { category ->
            listOfNotNull(categories.find { it.id == category.parentId }?.name, category.name).joinToString("/")
        }
    }

    private suspend fun addManga(mangaId: Long, vararg paths: String) {
        val values = "($mangaId, 1, '/$mangaId', 'Manga $mangaId', 0, 1, 1, 0, 0, 0, 0, 0)"
        driver.execute(
            null,
            "INSERT INTO mangas(_id, source, url, title, status, favorite, initialized, viewer, chapter_flags, " +
                "cover_last_modified, date_added, next_update) VALUES $values",
            0,
        )
        paths.forEach { path ->
            val category = id(path)
            handler.await { mangas_categoriesQueries.insert(mangaId, category) }
        }
    }

    @Test
    fun `how often a category is checked is kept by its sub-categories and forgotten with it`() = runBlocking {
        make("Manga", "Manga/Reading", "Manga/Finished")
        val (main, reading, finished) = listOf("Manga", "Manga/Reading", "Manga/Finished").map { id(it) }
        library.chooseUpdateInterval(main, CategoryUpdateInterval.WEEKLY)
        library.chooseUpdateInterval(main, CategoryUpdateInterval.MONTHLY)
        library.chooseUpdateInterval(reading, CategoryUpdateInterval.DAILY)
        library.categoriesByUpdateInterval.getValue(CategoryUpdateInterval.WEEKLY).get() shouldBe emptySet()

        delete.await(main)

        library.chosenUpdateInterval(main) shouldBe null
        library.chosenUpdateInterval(reading) shouldBe CategoryUpdateInterval.DAILY
        library.chosenUpdateInterval(finished) shouldBe CategoryUpdateInterval.MONTHLY
        library.categoriesByUpdateInterval.values.all { it.key() in LibraryPreferences.categoryPreferenceKeys } shouldBe
            true
    }

    @Test
    fun `a category's reading mode reaches its sub-categories and is forgotten with it`() = runBlocking {
        make("Manhwa", "Manhwa/Reading", "Manhwa/Paged", "Other")
        addManga(1, "Manhwa/Reading")
        addManga(2, "Manhwa/Paged", "Other")
        addManga(3, "Other")
        library.chooseReadingMode(id("Manhwa"), CategoryReadingMode.LONG_STRIP)
        library.chooseReadingMode(id("Manhwa/Paged"), CategoryReadingMode.RIGHT_TO_LEFT)
        suspend fun modes() = (1L..3L).map { library.readingModeFor(getCategories.await(it)) }
        val expected = listOf(CategoryReadingMode.LONG_STRIP, CategoryReadingMode.RIGHT_TO_LEFT, null)
        modes() shouldBe expected

        val main = id("Manhwa")
        delete.await(main)

        modes() shouldBe expected
        library.chosenReadingMode(main) shouldBe null
        library.categoryChoices.all { it.key() in LibraryPreferences.categoryPreferenceKeys } shouldBe true
        CategoryReadingMode.entries.all { ReadingMode.fromPreference(it.flagValue).name.isNotEmpty() } shouldBe true
    }

    private suspend fun categoriesOf(mangaId: Long) = getCategories.await(mangaId).map { it.name }.sorted()

    /** Reads one chapter of this manga. The higher its number, the more recent. */
    private fun read(mangaId: Long) {
        driver.execute(
            null,
            "INSERT INTO chapters(_id, manga_id, url, name, read, bookmark, last_page_read, chapter_number, source_order, " +
                "date_fetch, date_upload) VALUES ($mangaId, $mangaId, '/c$mangaId', 'Chapter 1', 0, 0, 0, 1, 0, 0, 0)",
            0,
        )
        driver.execute(null, "INSERT INTO history(chapter_id, last_read, time_read) VALUES ($mangaId, ${1000 + mangaId}, 0)", 0)
    }

    private suspend fun history(include: List<String> = emptyList(), exclude: List<String> = emptyList()): List<Long> {
        val choices = CategoryChoices(getCategories.await(), include.map { id(it) }.toSet(), exclude.map { id(it) }.toSet())
        return HistoryRepositoryImpl(handler)
            .getHistory("", null, null, null, choices.allIncluded, choices.allExcluded)
            .first()
            .map { it.mangaId }
    }

    @Test
    fun `history shows the chosen categories`() = runBlocking<Unit> {
        make("Manga", "Manga/Reading", "Manga/Dropped", "Manhwa")
        addManga(1, "Manga")
        addManga(2, "Manga/Reading")
        addManga(3, "Manga/Dropped", "Manhwa")
        addManga(4)
        addManga(5, "Manhwa")
        (1L..5L).forEach(::read)

        history() shouldBe listOf(5L, 4L, 3L, 2L, 1L)
        history(include = listOf("Manga")) shouldBe listOf(3L, 2L, 1L)
        history(include = listOf("Manga/Reading")) shouldBe listOf(2L)
        history(include = listOf("Manga/Reading", "Manhwa")) shouldBe listOf(5L, 3L, 2L)
        // A sub-category left out on its own, and an exclusion wins over another category that is included
        history(include = listOf("Manga"), exclude = listOf("Manga/Dropped")) shouldBe listOf(2L, 1L)
        history(include = listOf("Manhwa"), exclude = listOf("Manga")) shouldBe listOf(5L)
        // Leaving out a category keeps everything else, manga without a category too
        history(exclude = listOf("Manga")) shouldBe listOf(5L, 4L)
    }

    @Test
    fun `history categories cover merged manga but not manga that left the library`() = runBlocking<Unit> {
        make("Manga")
        addManga(1, "Manga")
        addManga(2)
        addManga(3, "Manga")
        driver.execute(null, "UPDATE mangas SET favorite = 0 WHERE _id IN (2, 3)", 0)
        // 1 is the merged manga that is shown, 2 is one of the manga in it. The last row lost its manga.
        listOf("2", "NULL").forEach { child ->
            driver.execute(
                null,
                "INSERT INTO merged(info_manga, get_chapter_updates, chapter_sort_mode, chapter_priority, download_chapters, " +
                    "merge_id, merge_url, manga_id, manga_url, manga_source) VALUES (0, 1, 0, 0, 1, 1, '/1', $child, '/$child', 1)",
                0,
            )
        }
        (2L..3L).forEach(::read)

        history(include = listOf("Manga")) shouldBe listOf(2L)
        history(exclude = listOf("Manga")) shouldBe listOf(3L)
    }

    @Test
    fun `a deleted category leaves the history filter and its sub-categories stay in it`() = runBlocking<Unit> {
        make("Manga", "Manga/Reading", "Manhwa")
        val sub = id("Manga/Reading")
        library.historyCategoriesInclude.set(setOf(id("Manga").toString()))
        library.historyCategoriesExclude.set(setOf(id("Manhwa").toString()))
        delete.await(id("Manga"))
        delete.await(id("Manhwa"))
        library.historyCategoriesInclude.get() shouldBe setOf(sub.toString())
        library.historyCategoriesExclude.get() shouldBe emptySet()
    }

    @Test
    fun `new sub-categories go after the ones already in their main category`() = runBlocking<Unit> {
        make("Manga", "Manhwa", "Manga/Reading", "Manhwa/Reading", "Manga/Completed")
        tree() shouldContainExactly listOf("Manga", "Manga/Reading", "Manga/Completed", "Manhwa", "Manhwa/Reading")
        // Backups use these numbers to say which category a manga is in
        repository.getAll().filterNot { it.isSystemCategory }.map { it.order } shouldBe listOf(0L, 1L, 2L, 3L, 4L)
    }

    @Test
    fun `dragging stays inside one level and a main category takes its sub-categories along`() = runBlocking<Unit> {
        make("Manga", "Manga/Reading", "Manga/Completed", "Manhwa", "Manhwa/Reading", "Favourites")
        val reorder = ReorderCategory(repository)
        reorder.await(getCategories.await().single { it.id == id("Manga") }, 2)
        tree() shouldContainExactly
            listOf("Manhwa", "Manhwa/Reading", "Favourites", "Manga", "Manga/Reading", "Manga/Completed")
        reorder.await(getCategories.await().single { it.id == id("Manga/Completed") }, 0)
        tree() shouldContainExactly
            listOf("Manhwa", "Manhwa/Reading", "Favourites", "Manga", "Manga/Completed", "Manga/Reading")
    }

    @Test
    fun `there are only ever two levels`() = runBlocking<Unit> {
        make("Manga", "Manga/Reading", "Manhwa", "Favourites")
        edit.await(id("Manga"), "Manga", id("Manhwa")) shouldBe EditCategory.Result.NotPossible
        edit.await(id("Favourites"), "Favourites", id("Manga/Reading")) shouldBe EditCategory.Result.NotPossible
        edit.await(id("Manhwa"), "Manhwa", id("Manhwa")) shouldBe EditCategory.Result.NotPossible
        edit.moveInto(listOf(id("Favourites"), id("Manga")), id("Manhwa")) shouldBe EditCategory.Result.NotPossible
        tree() shouldContainExactly listOf("Manga", "Manga/Reading", "Manhwa", "Favourites")
    }

    @Test
    fun `moving categories in and out keeps their manga`() = runBlocking<Unit> {
        make("Plan to read", "Manga", "Manga/Reading", "Dropped")
        addManga(1, "Dropped")
        addManga(2, "Plan to read", "Manga/Reading")
        edit.moveInto(listOf(id("Plan to read"), id("Dropped")), id("Manga")) shouldBe EditCategory.Result.Success
        tree() shouldContainExactly listOf("Manga", "Manga/Reading", "Manga/Plan to read", "Manga/Dropped")
        edit.await(id("Manga/Dropped"), "Gave up", null) shouldBe EditCategory.Result.Success
        tree() shouldContainExactly listOf("Manga", "Manga/Reading", "Manga/Plan to read", "Gave up")
        categoriesOf(1) shouldBe listOf("Gave up")
        categoriesOf(2) shouldBe listOf("Plan to read", "Reading")
    }

    @Test
    fun `deleting a sub-category leaves its manga in the main category, once each`() = runBlocking<Unit> {
        make("Manga", "Manga/On hold", "Manga/Reading")
        addManga(1, "Manga/On hold")
        addManga(2, "Manga", "Manga/On hold")
        addManga(3, "Manga/On hold", "Manga/Reading")
        library.defaultCategory.set(id("Manga/On hold").toInt())
        val onHold = getCategories.await().single { it.name == "On hold" }
        delete.countMovedManga(onHold) shouldBe 3
        delete.await(onHold.id) shouldBe DeleteCategory.Result.Success
        tree() shouldContainExactly listOf("Manga", "Manga/Reading")
        categoriesOf(1) shouldBe listOf("Manga")
        categoriesOf(2) shouldBe listOf("Manga")
        categoriesOf(3) shouldBe listOf("Manga", "Reading")
        library.defaultCategory.get() shouldBe id("Manga").toInt()
    }

    @Test
    fun `deleting a main category keeps its sub-categories, their manga and what they followed`() = runBlocking<Unit> {
        make("Manga", "Manga/Reading", "Manga/Completed", "Reading")
        addManga(1, "Manga")
        addManga(2, "Manga/Reading")
        addManga(3, "Manga", "Reading")
        val manga = getCategories.await().single { it.id == id("Manga") }
        val reading = id("Manga/Reading").toString()
        val completed = id("Manga/Completed").toString()
        repository.updatePartial(CategoryUpdate(id = manga.id, flags = 5))
        library.updateCategories.set(setOf(manga.id.toString()))
        library.updateCategoriesExclude.set(setOf(completed))
        downloads.downloadNewChapterCategoriesExclude.set(setOf(manga.id.toString()))
        downloads.removeExcludeCategories.set(setOf(manga.id.toString()))
        library.filterCategoriesInclude.set(setOf(manga.id.toString()))

        delete.countMovedManga(manga) shouldBe 1
        delete.await(manga.id) shouldBe DeleteCategory.Result.Success

        tree().sorted() shouldContainExactly listOf("Completed", "Reading", "Reading (Manga)")
        categoriesOf(1) shouldBe emptyList()
        categoriesOf(2) shouldBe listOf("Reading (Manga)")
        categoriesOf(3) shouldBe listOf("Reading")
        library.updateCategories.get() shouldBe setOf(reading)
        library.updateCategoriesExclude.get() shouldBe setOf(completed)
        downloads.downloadNewChapterCategoriesExclude.get() shouldBe setOf(reading, completed)
        downloads.removeExcludeCategories.get() shouldBe setOf(reading, completed)
        library.filterCategoriesInclude.get() shouldBe emptySet()
        getCategories.await().single { it.name == "Reading (Manga)" }.flags shouldBe 5

        // The freed ID can be used again without adopting anything
        make("New")
        getCategories.await().count { it.parentId != null } shouldBe 0
    }

    @Test
    fun `the update leaves every existing category a main category`() {
        val old = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            old.execute(
                null,
                "CREATE TABLE categories(_id INTEGER NOT NULL PRIMARY KEY, name TEXT NOT NULL, sort INTEGER NOT NULL, " +
                    "flags INTEGER NOT NULL, manga_order TEXT NOT NULL, hidden INTEGER NOT NULL DEFAULT 0)",
                0,
            )
            old.execute(null, "INSERT INTO categories VALUES (0, '', -1, 0, '', 0), (4, 'Reading', 0, 68, '', 1)", 0)
            Database.Schema.migrate(old, 83, 84)
            old.executeQuery(
                null,
                "SELECT name, flags, hidden, parent_id FROM categories WHERE _id = 4",
                { cursor ->
                    cursor.next()
                    QueryResult.Value(listOf(cursor.getString(0), cursor.getLong(1), cursor.getLong(2), cursor.getLong(3)))
                },
                0,
            ).value shouldBe listOf("Reading", 68L, 1L, 0L)
            Database.Schema.version shouldBe 87
        } finally {
            old.close()
        }
    }

    private suspend fun backup() = CategoriesBackupCreator(getCategories)().let {
        val serializer = ListSerializer(BackupCategory.serializer())
        ProtoBuf.decodeFromByteArray(serializer, ProtoBuf.encodeToByteArray(serializer, it))
    }

    private suspend fun restore(backup: List<BackupCategory>, isSync: Boolean = false) =
        CategoriesRestorer(handler, getCategories, library, isSync)(backup)

    @Test
    fun `two restored Reading paths stay separate from each other and an existing flat category`() = runBlocking<Unit> {
        make("Reading")
        addManga(1L, "Reading")
        val saved = listOf(
            BackupCategory("Manga", 0, 7, parent = ""),
            BackupCategory("Manhwa", 1, 8, parent = ""),
            BackupCategory("Reading", 2, 9, parent = "Manga"),
            BackupCategory("Reading", 3, 10, parent = "Manhwa"),
        )
        restore(saved)
        val paths = listOf("Reading", "Manga/Reading", "Manhwa/Reading")
        val ids = paths.map { id(it) }
        ids.distinct().size shouldBe 3
        addManga(2L, paths[1])
        addManga(3L, paths[2])
        restore(saved.reversed())
        tree().size shouldBe 5
        paths.map { id(it) } shouldBe ids
        (1L..3L).map { getCategories.await(it).single().id } shouldBe ids
    }

    @Test
    fun `a backup brings the arrangement back`() = runBlocking<Unit> {
        make("Manga", "Manga/Reading", "Manhwa", "Manhwa/Reading", "Favourites")
        val saved = backup()
        val before = tree()
        getCategories.await().filterNot { it.isSystemCategory }.forEach { repository.delete(it.id) }
        restore(saved)
        tree() shouldBe before
        restore(saved)
        tree() shouldBe before
    }

    @Test
    fun `restoring onto flat categories puts them in place instead of adding them twice`() = runBlocking<Unit> {
        make("Reading", "Manga")
        restore(listOf(BackupCategory("Manga", 0, 7, parent = ""), BackupCategory("Reading", 1, 8, parent = "Manga")))
        tree() shouldContainExactly listOf("Manga", "Manga/Reading")
    }

    @Test
    fun `an older backup never takes a category out of its main category`() = runBlocking<Unit> {
        make("Manga", "Manga/Reading", "Manhwa", "Manhwa/Reading")
        val before = tree()
        addManga(1L, "Manga/Reading")
        addManga(2L, "Manhwa/Reading")
        restore(listOf(BackupCategory("Reading", 0, 1), BackupCategory("Manga", 1, 2)))
        tree() shouldBe before + "Reading"
        addManga(3L, "Reading")
        restore(listOf(BackupCategory("Reading", 0, 1, parent = "")))
        tree() shouldBe before + "Reading"
        (1L..3L).map { getCategories.await(it).single().id } shouldBe
            listOf(id("Manga/Reading"), id("Manhwa/Reading"), id("Reading"))
        restore(listOf(BackupCategory("New", 0, 1)))
        tree() shouldBe before + "Reading" + "New"
    }

    @Test
    fun `legacy flat membership preserves both existing same-name subcategories`() = runBlocking<Unit> {
        val paths = listOf("Manga/Reading", "Manhwa/Reading")
        make("Manga", paths[0], "Manhwa", paths[1])
        addManga(1L, *paths.toTypedArray())
        addManga(2L)
        val legacy = BackupCategory("Reading", order = 0, id = 7)
        val backup = listOf(legacy)
        restore(backup)
        val restorer = MangaRestorer(
            handler = handler,
            getCategories = getCategories,
            getMangaByUrlAndSourceId = mockk(),
            getChaptersByMangaId = mockk(),
            updateManga = mockk(),
            getTracks = mockk(),
            insertTrack = mockk(),
            fetchInterval = mockk { every { getWindow(any()) } returns (0L to 0L) },
            setCustomMangaInfo = mockk(),
            insertFlatMetadata = mockk(),
            getFlatMetadataById = mockk(),
        )
        val existing = Manga.create().copy(id = 1L)
        restorer.restoreCategories(existing, listOf(legacy.order), backup)
        getCategories.await(1L).map { it.id }.toSet() shouldBe paths.map { id(it) }.toSet()

        restorer.restoreCategories(Manga.create().copy(id = 2L), listOf(legacy.order), backup)
        getCategories.await(2L).map { it.id } shouldBe listOf(id("Reading"))

        val explicit = BackupCategory("Reading", order = 0, id = 7, parent = "")
        restorer.restoreCategories(existing, listOf(explicit.order), listOf(explicit))
        getCategories.await(1L).map { it.id } shouldBe listOf(id("Reading"))
    }

    @Test
    fun `a sync moves a category in and out of a main category`() = runBlocking<Unit> {
        make("Manga", "Reading")
        val id = id("Reading")
        restore(listOf(BackupCategory("Manga", parent = ""), BackupCategory("Reading", 1, parent = "Manga")), isSync = true)
        id("Manga/Reading") shouldBe id
        restore(listOf(BackupCategory("Manga", parent = ""), BackupCategory("Reading", 1, parent = "")), isSync = true)
        id("Reading") shouldBe id
        tree() shouldContainExactly listOf("Manga", "Reading")
    }

    @Test
    fun `E-Hentai counts a sub-category as its main category`() = runBlocking<Unit> {
        make("Zero", "Zero/Sub", "One", "One/Sub")
        addManga(1, "One/Sub")
        addManga(2, "Zero/Sub")
        val getFavorites = mockk<GetFavorites> {
            coEvery { await() } returns listOf(1L, 2L).map { mangaId ->
                mockk<Manga> {
                    every { id } returns mangaId
                    every { source } returns EXH_SOURCE_ID
                    every { url } returns "/g/$mangaId/token$mangaId/"
                    every { ogTitle } returns "Gallery $mangaId"
                    every { favorite } returns true
                }
            }
        }
        val storage = LocalFavoritesStorage(getFavorites, getCategories, mockk(), mockk { coEvery { await() } returns emptyList() }, mockk())
        storage.getChangedDbEntries().added.associate { it.gid to it.category } shouldBe mapOf("1" to 1, "2" to 0)
    }
}

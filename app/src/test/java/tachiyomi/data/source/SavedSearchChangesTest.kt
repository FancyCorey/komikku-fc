package tachiyomi.data.source

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import exh.recs.links.catalogueTestDatabase
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.domain.source.interactor.InsertSavedSearch
import tachiyomi.domain.source.model.SavedSearch

class SavedSearchChangesTest {
    @Test
    fun `renaming and replacing keep the search a feed points to`(): Unit = runBlocking {
        Class.forName("org.sqlite.JDBC")
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        val repository = SavedSearchRepositoryImpl(AndroidDatabaseHandler(catalogueTestDatabase(driver), driver))
        val searches = InsertSavedSearch(repository)
        repository.insertAll(
            listOf(SavedSearch(-1, 1, "Romance", "a", "[1]"), SavedSearch(-1, 1, "Action", "b", null)),
        )
        val id = repository.getBySourceId(1).single { it.name == "Romance" }.id

        searches.replace(id, SavedSearch(-1, 1, "Romance", null, "[2]"))
        searches.rename(id, "Love")

        repository.getById(id) shouldBe SavedSearch(id, 1, "Love", null, "[2]")
        repository.getBySourceId(1).map { it.name }.sorted() shouldBe listOf("Action", "Love")
        driver.close()
    }
}

package eu.kanade.domain.extension.interactor

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import mihon.data.extension.repository.ExtensionStoreRepositoryImpl
import mihon.data.extension.service.ExtensionStoreService
import mihon.domain.extension.model.ChangedExtensionStore
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.model.ExtensionStoreChangedException
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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

class ExtensionStoreIdentityTest {
    private val original = ExtensionStore(
        indexUrl = "https://store.invalid/repo.json",
        name = "Original",
        badgeLabel = "O",
        signingKey = "original-key",
        contact = ExtensionStore.Contact("", null),
        isLegacy = true,
        extensionListUrl = null,
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun `detached lists verify the current descriptor before requesting any entries`() = runBlocking<Unit> {
        val requests = mutableListOf<String>()
        var servedKey = "other"
        val httpClient = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request().url.toString()
            val body = when (chain.request().url.encodedPath) {
                "/repo.json" -> """{"meta":{"name":"Replacement","website":"","signingKeyFingerprint":"$servedKey"}}"""
                "/index.min.json" -> "[]"
                else -> error("Unexpected request")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val network = mockk<NetworkHelper> { every { client } returns httpClient }
        val service = ExtensionStoreService(network, Json { explicitNulls = false }, ProtoBuf)
        val split = original.copy(isLegacy = false, extensionListUrl = "https://store.invalid/list.json")
        for (saved in listOf(original, split)) {
            requests.clear()
            val error = service.getExtensions(saved).exceptionOrNull() as ExtensionStoreChangedException
            error.changed shouldBe ChangedExtensionStore(saved, "Replacement")
            requests shouldBe listOf(saved.indexUrl)
        }
        servedKey = original.signingKey
        requests.clear()
        service.getExtensions(original).getOrThrow().isEmpty() shouldBe true
        requests shouldBe listOf(original.indexUrl, "https://store.invalid/index.min.json")
    }

    @Test
    fun `refresh preserves a differently signed destination added during fetch`() = runBlocking<Unit> {
        // The shared test JVM may have initialized DriverManager before SQLite was visible.
        Class.forName("org.sqlite.JDBC")
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver)
            val db = Database(
                driver = driver,
                historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
                mangasAdapter = Mangas.Adapter(
                    genreAdapter = StringListColumnAdapter,
                    update_strategyAdapter = UpdateStrategyColumnAdapter,
                    memoAdapter = MemoColumnAdapter,
                ),
                chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
            )
            val service = mockk<ExtensionStoreService>()
            val repository = ExtensionStoreRepositoryImpl(service, AndroidDatabaseHandler(db, driver))
            val destination = original.copy(indexUrl = "https://mirror.invalid/index", signingKey = "other")
            coEvery { service.fetch(original.indexUrl) } returns Result.success(original)
            repository.insert(original.indexUrl).getOrThrow()
            coEvery { service.fetch(destination.indexUrl) } returns Result.success(destination)
            coEvery { service.fetch(original.indexUrl) } coAnswers {
                repository.insert(destination.indexUrl).getOrThrow()
                Result.success(original.copy(indexUrl = destination.indexUrl))
            }

            val refresh = repository.refreshAll()
            refresh.renamed shouldBe emptyMap<String, String>()
            refresh.changed shouldBe listOf(ChangedExtensionStore(original, original.name))
            repository.getAll().toSet() shouldBe setOf(original, destination)
        } finally {
            driver.close()
        }
    }
}

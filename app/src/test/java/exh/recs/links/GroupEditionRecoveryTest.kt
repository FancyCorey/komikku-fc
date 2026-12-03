package exh.recs.links

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.data.openInMemoryTestDriver
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class GroupEditionRecoveryTest {
    private val key = CrossSourceRecordKey(81245L, "/exact-edition")
    private val cover = "https://example.invalid/cover.jpg"
    private val source = mockk<Source> {
        every { id } returns key.source
    }

    @Test
    fun `existing exact edition keeps its ID without contacting the source`() = runTest {
        withStore { repository, database ->
            val stored = repository.insertNetworkManga(listOf(edition())).single()
            val staleHint = stored.copy(id = stored.id + 1)
            val helper = recovery(repository, database)

            assertEquals(stored.id, helper.recover(key, "Old link title", staleHint)?.id)
            coVerify(exactly = 0) { source.getMangaUpdate(any(), any(), any(), any()) }
        }
    }

    @Test
    fun `concurrent recovery inserts one exact edition using a detail response without a URL`() = runTest {
        withStore { repository, database ->
            val entered = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } coAnswers {
                val request = firstArg<SManga>()
                assertEquals(key.url, request.url)
                assertEquals("Link title", request.title)
                entered.complete(Unit)
                finish.await()
                SMangaUpdate(SManga.create().apply { title = "Exact edition" }, emptyList())
            }
            val firstHelper = recovery(repository, database)
            val secondHelper = recovery(repository, database)
            val first = async { firstHelper.recover(key, "Link title") }
            entered.await()
            val second = async { secondHelper.recover(key, "Link title") }
            finish.complete(Unit)

            val recovered = requireNotNull(first.await())
            assertEquals(recovered.id, second.await()?.id)
            assertEquals(key.url, recovered.url)
            assertEquals(key.source, recovered.source)
            assertEquals("Exact edition", recovered.title)
            assertEquals(listOf(recovered), repository.getAll())
            coVerify(exactly = 1) { source.getMangaUpdate(any(), emptyList(), true, false) }
        }
    }

    @Test
    fun `a different returned URL never becomes a recovered edition`() = runTest {
        withStore { repository, database ->
            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } returns details("/other-edition")

            assertNull(recovery(repository, database).recover(key, "Link title"))
            assertEquals(emptyList<Manga>(), repository.getAll())
        }
    }

    @Test
    fun `hydration fills a missing source cover without overwriting other fields`() = runTest {
        withStore { repository, database ->
            val stored = repository.insertNetworkManga(listOf(edition())).single()
            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } returns details()
            val helper = recovery(repository, database)

            val hydrated = helper.hydrateCover(key, "Link title", stored, masked = false)

            assertEquals(stored.id, hydrated?.id)
            assertEquals(stored.title, hydrated?.title)
            assertEquals(stored.description, hydrated?.description)
            assertEquals(cover, hydrated?.thumbnailUrl)
            assertEquals(cover, repository.getMangaById(stored.id).thumbnailUrl)
            assertEquals(hydrated, helper.hydrateCover(key, "Link title", stored, masked = false))
            coVerify(exactly = 1) { source.getMangaUpdate(any(), emptyList(), true, false) }
        }
    }

    @Test
    fun `a cover saved while hydration fetches takes precedence`() = runTest {
        withStore { repository, database ->
            val stored = repository.insertNetworkManga(listOf(edition())).single()
            val entered = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } coAnswers {
                entered.complete(Unit)
                finish.await()
                details()
            }
            val helper = recovery(repository, database)
            val request = async { helper.hydrateCover(key, "Link title", stored, masked = false) }
            entered.await()
            val concurrentlySavedCover = "https://example.invalid/concurrent.jpg"
            repository.update(MangaUpdate(stored.id, thumbnailUrl = concurrentlySavedCover))
            finish.complete(Unit)

            assertEquals(concurrentlySavedCover, request.await()?.thumbnailUrl)
            assertEquals(concurrentlySavedCover, repository.getMangaById(stored.id).thumbnailUrl)
        }
    }

    @Test
    fun `masked rows do not resolve dependencies and custom artwork uses its stored edition`() = runTest {
        var resolved = false
        val unbound = GroupEditionRecovery(repository = {
            resolved = true
            error("Masked lookup")
        })
        assertNull(unbound.hydrateCover(key, "Link title", masked = true))
        assertFalse(resolved)

        withStore { repository, database ->
            val stored = repository.insertNetworkManga(listOf(edition())).single()
            val helper = recovery(repository, database, hasCustomArtwork = { it.id == stored.id })

            assertEquals(stored.id, helper.hydrateCover(key, "Link title", masked = false)?.id)
            coVerify(exactly = 0) { source.getMangaUpdate(any(), any(), any(), any()) }
        }
    }

    @Test
    fun `source availability distinguishes the installed source from an absent source`() {
        val sources = mockk<SourceManager> {
            every { get(key.source) } returns source
            every { get(123L) } returns null
        }
        val helper = GroupEditionRecovery(sources = { sources })

        assertTrue(helper.sourceAvailable(key.source))
        assertFalse(helper.sourceAvailable(123L))
    }

    @Test
    fun `missing artwork source skips storage and can fetch once registered`() = runTest {
        withStore { repository, database ->
            var installed: Source? = null
            val sources = mockk<SourceManager> {
                every { get(key.source) } answers { installed }
            }
            var repositoryLookups = 0
            val helper = GroupEditionRecovery(
                repository = {
                    repositoryLookups++
                    repository
                },
                sources = { sources },
                database = { database },
                hasCustomArtwork = { false },
            )

            repeat(2) { assertNull(helper.hydrateCover(key, "Edition", masked = false)) }
            assertEquals(0, repositoryLookups)

            installed = source
            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } returns details()
            assertEquals(cover, helper.hydrateCover(key, "Edition", masked = false)?.thumbnailUrl)
            coVerify(exactly = 1) { source.getMangaUpdate(any(), emptyList(), true, false) }
        }
    }

    @Test
    fun `recent empty results suppress repeats and new visible rows still fetch after eviction`() = runTest {
        withStore { repository, database ->
            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } coAnswers {
                details(firstArg<SManga>().url, coverUrl = null)
            }
            val helper = recovery(repository, database)
            repeat(65) { index ->
                val candidate = key.copy(url = "/row/$index")
                assertNull(helper.hydrateCover(candidate, "Link title", masked = false))
                assertNull(helper.hydrateCover(candidate, "Link title", masked = false))
            }
            coVerify(exactly = 65) { source.getMangaUpdate(any(), emptyList(), true, false) }
            assertNull(helper.hydrateCover(key.copy(url = "/row/0"), "Link title", masked = false))
            coVerify(exactly = 66) { source.getMangaUpdate(any(), emptyList(), true, false) }
            assertEquals(emptyList<Manga>(), repository.getAll())
        }
    }

    @Test
    fun `failed artwork retries after monotonic expiry and explicit recovery bypasses the delay`() = runTest {
        withStore { repository, database ->
            val timeSource = TestTimeSource()
            val helper = recovery(repository, database, timeSource = timeSource)
            val other = key.copy(url = "/other-exact-edition")
            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } coAnswers {
                details(firstArg<SManga>().url, coverUrl = null)
            }
            assertNull(helper.hydrateCover(key, "Link title", masked = false))
            assertNull(helper.hydrateCover(other, "Other link title", masked = false))

            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } coAnswers {
                details(firstArg<SManga>().url)
            }
            timeSource += 29.seconds
            assertNull(helper.hydrateCover(key, "Link title", masked = false))
            assertNull(helper.hydrateCover(other, "Other link title", masked = false))
            coVerify(exactly = 2) { source.getMangaUpdate(any(), emptyList(), true, false) }
            assertEquals(cover, helper.recover(key, "Link title")?.thumbnailUrl)

            timeSource += 1.seconds
            assertEquals(cover, helper.hydrateCover(other, "Other link title", masked = false)?.thumbnailUrl)
            coVerify(exactly = 4) { source.getMangaUpdate(any(), emptyList(), true, false) }
        }
    }

    @Test
    fun `artwork without a title or URL uses only a known title for the requested edition`() = runTest {
        withStore { repository, database ->
            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } coAnswers {
                SMangaUpdate(SManga.create().apply { thumbnail_url = cover }, emptyList())
            }
            val helper = recovery(repository, database)
            val hint = edition()
            val recovered = requireNotNull(helper.hydrateCover(key, title = null, manga = hint, masked = false))
            assertEquals(key.url, recovered.url)
            assertEquals(key.source, recovered.source)
            assertEquals(hint.ogTitle, recovered.ogTitle)
            assertEquals(cover, recovered.thumbnailUrl)

            val other = key.copy(url = "/other-exact-edition")
            assertNull(helper.hydrateCover(other, title = other.url, manga = hint, masked = false))
            assertNull(repository.getMangaByUrlAndSourceId(other.url, other.source))
            assertEquals("Other link title", helper.recover(other, "Other link title", hint)?.title)
        }
    }

    @Test
    fun `cancelling a visible row cancels its source request and leaves storage untouched`() = runTest {
        withStore { repository, database ->
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } coAnswers {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
            }
            val helper = recovery(repository, database)
            val request = async { helper.hydrateCover(key, "Link title", masked = false) }
            started.await()
            request.cancelAndJoin()

            cancelled.await()
            assertNull(repository.getMangaByUrlAndSourceId(key.url, key.source))

            coEvery { source.getMangaUpdate(any(), emptyList(), true, false) } returns details()
            assertEquals(cover, helper.hydrateCover(key, "Link title", masked = false)?.thumbnailUrl)
        }
    }

    private suspend fun withStore(block: suspend (MangaRepository, DatabaseHandler) -> Unit) {
        openInMemoryTestDriver().use { driver ->
            val handler = AndroidDatabaseHandler(catalogueTestDatabase(driver), driver)
            block(MangaRepositoryImpl(handler), handler)
        }
    }

    private fun recovery(
        repository: MangaRepository,
        database: DatabaseHandler,
        hasCustomArtwork: (Manga) -> Boolean = { false },
        timeSource: TestTimeSource = TestTimeSource(),
    ): GroupEditionRecovery {
        val sources = mockk<SourceManager> {
            every { get(key.source) } returns source
        }
        return GroupEditionRecovery({ repository }, { sources }, { database }, hasCustomArtwork, timeSource)
    }

    private fun edition(): Manga = Manga.create().copy(
        source = key.source,
        url = key.url,
        ogTitle = "Stored title",
        ogDescription = "Stored description",
    )

    private fun details(url: String = key.url, coverUrl: String? = cover) = SMangaUpdate(
        SManga.create().apply {
            this.url = url
            title = "Remote title"
            description = "Remote description"
            thumbnail_url = coverUrl
        },
        emptyList(),
    )
}

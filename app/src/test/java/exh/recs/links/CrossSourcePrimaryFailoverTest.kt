package exh.recs.links

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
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
import tachiyomi.data.taste.TasteRepositoryImpl
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceGroupPrimaryCandidate
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.repository.TasteRepository

class CrossSourcePrimaryFailoverTest {
    private val original = CrossSourceMangaLink(11, "/first", "group", "First", 100, 100)
    private val alternate = CrossSourceMangaLink(22, "/second", "group", "Second", 200, 200)
    private val third = CrossSourceMangaLink(33, "/third", "group", "Third", 300, 300)
    private val saved = CrossSourceGroupPrimary("group", original.source, original.url, 123)

    @Test
    fun `a missing explicit primary moves to a live member without changing links`() = runTest {
        withRepository { repository ->
            repository.upsertCrossSourceMangaLinks(listOf(original, third, alternate))
            repository.upsertCrossSourceGroupPrimary(saved)
            reconcile(repository, original.source, alternate.source, third.source)

            val primary = repository.getCrossSourceGroupPrimary("group")
            assertEquals(alternate.source, primary?.source)
            assertEquals(alternate.url, primary?.url)
            assertEquals(setOf(original, alternate, third), repository.getCrossSourceMangaLinksByGroupId("group").toSet())
        }
    }

    @Test
    fun `a missing implicit head moves but a missing secondary without a saved primary does not`() = runTest {
        withRepository { repository ->
            val otherHead = alternate.copy(url = "/other-head", groupId = "other")
            val otherSecondary = original.copy(url = "/other-secondary", groupId = "other")
            repository.upsertCrossSourceMangaLinks(listOf(original, alternate, otherHead, otherSecondary))
            reconcile(repository, original.source, alternate.source)

            assertEquals(alternate.url, repository.getCrossSourceGroupPrimary("group")?.url)
            assertNull(repository.getCrossSourceGroupPrimary("other"))
        }
    }

    @Test
    fun `pending discovery and all missing keep explicit and implicit primaries`() = runTest {
        withRepository { repository ->
            val implicit = original.copy(url = "/implicit", groupId = "implicit")
            repository.upsertCrossSourceMangaLinks(listOf(original, alternate, implicit, third.copy(groupId = "implicit")))
            repository.upsertCrossSourceGroupPrimary(saved)
            val failover = CrossSourcePrimaryFailover(repository)
            val sources = failover.linkedSourceIds.first()

            failover.reconcile(sources) { source ->
                if (source == original.source) PrimarySourceAvailability.UNKNOWN else PrimarySourceAvailability.AVAILABLE
            }
            assertEquals(saved, repository.getCrossSourceGroupPrimary("group"))
            assertNull(repository.getCrossSourceGroupPrimary("implicit"))

            failover.reconcile(sources) { PrimarySourceAvailability.ABSENT }
            assertEquals(saved, repository.getCrossSourceGroupPrimary("group"))
            assertNull(repository.getCrossSourceGroupPrimary("implicit"))

            reconcile(repository, original.source, alternate.source, third.source)
            assertEquals(alternate.url, repository.getCrossSourceGroupPrimary("group")?.url)
            assertEquals(third.url, repository.getCrossSourceGroupPrimary("implicit")?.url)
        }
    }

    @Test
    fun `a manual primary written after implicit planning wins`() = runTest {
        withRepository { repository ->
            repository.upsertCrossSourceMangaLinks(listOf(original, alternate, third))
            val manual = CrossSourceGroupPrimary("group", third.source, third.url, 321)
            val racing = object : TasteRepository by repository {
                override suspend fun failOverCrossSourceGroupPrimary(
                    expected: CrossSourceGroupPrimaryCandidate,
                    replacement: CrossSourceGroupPrimary,
                    stillEligible: () -> Boolean,
                ): Boolean {
                    repository.upsertCrossSourceGroupPrimary(manual)
                    return repository.failOverCrossSourceGroupPrimary(expected, replacement, stillEligible)
                }
            }
            reconcile(racing, original.source, alternate.source)
            assertEquals(manual, repository.getCrossSourceGroupPrimary("group"))
        }
    }

    @Test
    fun `a moved replacement or a primary that reappears before commit prevents failover`() = runTest {
        withRepository { repository ->
            repository.upsertCrossSourceMangaLinks(listOf(original, alternate))
            repository.upsertCrossSourceGroupPrimary(saved)
            val failover = CrossSourcePrimaryFailover(repository)
            var primaryChecks = 0
            failover.reconcile(failover.linkedSourceIds.first()) { source ->
                when (source) {
                    original.source -> if (++primaryChecks == 1) PrimarySourceAvailability.ABSENT else PrimarySourceAvailability.AVAILABLE
                    alternate.source -> PrimarySourceAvailability.AVAILABLE
                    else -> PrimarySourceAvailability.UNKNOWN
                }
            }
            assertEquals(saved, repository.getCrossSourceGroupPrimary("group"))

            val moving = object : TasteRepository by repository {
                override suspend fun failOverCrossSourceGroupPrimary(
                    expected: CrossSourceGroupPrimaryCandidate,
                    replacement: CrossSourceGroupPrimary,
                    stillEligible: () -> Boolean,
                ): Boolean {
                    repository.upsertCrossSourceMangaLinks(listOf(alternate.copy(groupId = "other")))
                    return repository.failOverCrossSourceGroupPrimary(expected, replacement, stillEligible)
                }
            }
            reconcile(moving, original.source, alternate.source)
            assertEquals(saved, repository.getCrossSourceGroupPrimary("group"))
        }
    }

    @Test
    fun `link changes emit even if restored groups use the same source IDs`() = runTest {
        withRepository { repository ->
            repository.upsertCrossSourceMangaLinks(listOf(original, alternate))
            val failover = CrossSourcePrimaryFailover(repository)
            val subscribed = CompletableDeferred<Unit>()
            val observations = async {
                failover.linkedSourceIds.onEach { subscribed.complete(Unit) }.take(2).toList()
            }
            subscribed.await()

            val restoredHead = original.copy(url = "/restored-first", groupId = "restored")
            val restoredAlternate = alternate.copy(url = "/restored-second", groupId = "restored")
            repository.upsertCrossSourceMangaLinks(listOf(restoredHead, restoredAlternate))
            val (before, after) = observations.await()
            assertEquals(before.toSet(), after.toSet())
            failover.reconcile(after, availability = ::availabilityForRestoredGroup)

            assertEquals(restoredAlternate.url, repository.getCrossSourceGroupPrimary("restored")?.url)
        }
    }

    @Test
    fun `readiness emits when extension discovery completes without a registry change`() = runTest {
        val discovered = MutableStateFlow(false)
        val registered = MutableStateFlow(true)
        val inactive = MutableStateFlow(false)
        val subscribed = CompletableDeferred<Unit>()
        val states = async {
            groupPrimaryDiscoveryReady(discovered, registered, inactive, inactive)
                .onEach { subscribed.complete(Unit) }
                .take(2)
                .toList()
        }
        subscribed.await()

        discovered.value = true

        assertEquals(listOf(false, true), states.await())
    }

    @Test
    fun `refresh notification follows committed changes and is coalesced per pass`() = runTest {
        withRepository { repository ->
            val otherHead = original.copy(url = "/other-first", groupId = "other")
            val otherAlternate = alternate.copy(url = "/other-second", groupId = "other")
            repository.upsertCrossSourceMangaLinks(listOf(original, alternate, otherHead, otherAlternate))
            val failover = CrossSourcePrimaryFailover(repository)
            val sources = failover.linkedSourceIds.first()
            var notifications = 0

            failover.reconcile(sources, onCommitted = { notifications++ }) { PrimarySourceAvailability.UNKNOWN }
            assertEquals(0, notifications)
            failover.reconcile(sources, onCommitted = { notifications++ }, availability = ::availabilityForRestoredGroup)
            assertEquals(1, notifications)
            assertEquals(alternate.url, repository.getCrossSourceGroupPrimary("group")?.url)
            assertEquals(otherAlternate.url, repository.getCrossSourceGroupPrimary("other")?.url)
            failover.reconcile(sources, onCommitted = { notifications++ }, availability = ::availabilityForRestoredGroup)
            assertEquals(1, notifications)
        }
    }

    // KMK v0.9.0 -->
    private class MemoryDisplaced : DisplacedGroupPrimaries {
        var values = emptySet<String>()
        val store = PreferenceDisplacedGroupPrimaries({ values }, { values = it })
        override fun all() = store.all()
        override fun put(entry: DisplacedGroupPrimary) = store.put(entry)
        override fun remove(groupId: String) = store.remove(groupId)
    }

    private suspend fun pass(failover: CrossSourcePrimaryFailover, absent: Set<Long>) {
        failover.reconcile(failover.linkedSourceIds.first()) { source ->
            if (source in absent) PrimarySourceAvailability.ABSENT else PrimarySourceAvailability.AVAILABLE
        }
    }

    @Test
    fun `the chosen main comes back when its source returns, through a chain of failovers`() = runTest {
        withRepository { repository ->
            repository.upsertCrossSourceMangaLinks(listOf(original, alternate, third))
            repository.upsertCrossSourceGroupPrimary(saved)
            val memory = MemoryDisplaced()
            val failover = CrossSourcePrimaryFailover(repository, memory)

            pass(failover, absent = setOf(original.source))
            assertEquals(alternate.url, repository.getCrossSourceGroupPrimary("group")?.url)
            pass(failover, absent = setOf(original.source, alternate.source))
            assertEquals(third.url, repository.getCrossSourceGroupPrimary("group")?.url)
            assertEquals(original.url, memory.all().single().url)

            pass(failover, absent = emptySet())
            assertEquals(original.url, repository.getCrossSourceGroupPrimary("group")?.url)
            assertEquals(emptyList<DisplacedGroupPrimary>(), memory.all())
            assertEquals(setOf(original, alternate, third), repository.getCrossSourceMangaLinksByGroupId("group").toSet())
        }
    }

    @Test
    fun `a main the user chose while the source was gone is kept when it returns`() = runTest {
        withRepository { repository ->
            repository.upsertCrossSourceMangaLinks(listOf(original, alternate, third))
            repository.upsertCrossSourceGroupPrimary(saved)
            val memory = MemoryDisplaced()
            val failover = CrossSourcePrimaryFailover(repository, memory)

            pass(failover, absent = setOf(original.source))
            val manual = CrossSourceGroupPrimary("group", third.source, third.url, System.currentTimeMillis() + 1_000)
            repository.upsertCrossSourceGroupPrimary(manual)

            pass(failover, absent = emptySet())
            assertEquals(manual, repository.getCrossSourceGroupPrimary("group"))
            assertEquals(emptyList<DisplacedGroupPrimary>(), memory.all())
        }
    }

    @Test
    fun `a returning source that left the group does not become main again`() = runTest {
        withRepository { repository ->
            repository.upsertCrossSourceMangaLinks(listOf(original, alternate))
            repository.upsertCrossSourceGroupPrimary(saved)
            val memory = MemoryDisplaced()
            val failover = CrossSourcePrimaryFailover(repository, memory)

            pass(failover, absent = setOf(original.source))
            repository.upsertCrossSourceMangaLinks(listOf(original.copy(groupId = "elsewhere")))

            pass(failover, absent = emptySet())
            assertEquals(alternate.url, repository.getCrossSourceGroupPrimary("group")?.url)
            assertEquals(emptyList<DisplacedGroupPrimary>(), memory.all())
        }
    }

    @Test
    fun `a corrupt remembered entry is dropped on its own`() {
        val memory = MemoryDisplaced()
        memory.values = setOf("broken")
        memory.put(DisplacedGroupPrimary("g", 1, "/a", 2, "/b", 3))
        assertEquals(listOf(DisplacedGroupPrimary("g", 1, "/a", 2, "/b", 3)), memory.all())
        memory.remove("g")
        assertEquals(setOf("broken"), memory.values)
    }
    // KMK <--

    private fun availabilityForRestoredGroup(source: Long) =
        if (source == original.source) PrimarySourceAvailability.ABSENT else PrimarySourceAvailability.AVAILABLE

    private suspend fun reconcile(repository: TasteRepository, absent: Long, vararg available: Long) {
        val failover = CrossSourcePrimaryFailover(repository)
        failover.reconcile(failover.linkedSourceIds.first()) { source ->
            when {
                source == absent -> PrimarySourceAvailability.ABSENT
                source in available -> PrimarySourceAvailability.AVAILABLE
                else -> PrimarySourceAvailability.UNKNOWN
            }
        }
    }

    private suspend fun withRepository(block: suspend (TasteRepositoryImpl) -> Unit) {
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
            block(TasteRepositoryImpl(AndroidDatabaseHandler(database, driver)))
        } finally {
            driver.close()
        }
    }
}

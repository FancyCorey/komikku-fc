package exh.recs.matching

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.domain.source.service.SourcePreferences
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import exh.util.GroupUndoJournal
import exh.util.GroupUndoResult
import exh.util.GroupUndoService
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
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
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.repository.TasteRepository

class CrossExtensionGroupSelectionTest {
    private val originalGroupUndoIds = GroupUndoJournal.snapshot().map { it.id }.toSet()

    @AfterEach
    fun removeTestGroupUndoEntries() {
        GroupUndoJournal.snapshot().filter { it.id !in originalGroupUndoIds }.forEach { GroupUndoJournal.removeById(it.id) }
    }

    private val repo = FakeTasteRepository()
    private val links = GetCrossSourceMangaLinks(repo)
    private val decisions = GetCrossSourceIdentityDecisions(repo)
    private val identity = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(repo))
    private val writer = CrossExtensionGroupSelection(links, identity, repo::upsertCrossSourceMangaLinks)
    private val preferences = SourcePreferences(FakePreferenceStore())
    private val origin = manga(1)
    private val other = manga(2)
    private val sibling = manga(3)

    private fun manga(source: Long) = Manga.create().copy(source = source, url = "/hero", ogTitle = "Hero")
    private fun link(manga: Manga, groupId: String) = CrossSourceMangaLink(manga.source, manga.url, groupId, manga.title, 1, 1)
    private fun pair(a: Manga, b: Manga) = CrossSourceIdentityDecisionPolicy.canonicalPair(a.recordKey(), b.recordKey())

    private suspend fun CrossExtensionGroupSelection.addHere(
        manga: Manga,
        id: String,
        shown: List<CrossSourceRecordKey>,
        repository: TasteRepository = repo,
    ) = joinSuggested(manga, id, shown, null, emptySet(), preferences, repository, { _, _ -> }, { _, _, _ -> })

    @Test
    fun `the conservative favorite path still refuses implicit folds`() = runTest {
        val before = listOf(link(origin, "g1"), link(other, "g2"), link(sibling, "g2"))
        repo.upsertCrossSourceMangaLinks(before)
        assertEquals(MatchGroupWrite.MERGE_REQUIRED, writer.apply(origin, listOf(other), listOf(other)))
        // Rating's protected, already-rated candidates cannot hide the conflict in the original selection.
        assertEquals(MatchGroupWrite.MERGE_REQUIRED, writer.apply(origin, listOf(other), emptyList()))
        assertEquals(before.toSet(), links.awaitAll().toSet())
        assertNull(decisions.await(pair(origin, other)))
    }

    @Test
    fun `a legacy sibling rejection blocks apply and join before either changes the origin`() = runTest {
        repo.upsertCrossSourceMangaLinks(listOf(link(other, "legacy"), link(sibling, "legacy")))
        identity.mutate(pair(origin, sibling), CrossSourceIdentityMutation.REJECT)
        assertEquals(MatchGroupWrite.REJECTED, writer.apply(origin, listOf(other), listOf(other)))
        assertEquals(MatchGroupWrite.REJECTED, writer.addHere(origin, "legacy", listOf(other.recordKey(), sibling.recordKey())))
        assertNull(decisions.await(pair(origin, other)))
        assertNull(links.awaitBySourceUrl(origin.source, origin.url))
    }

    @Test
    fun `neutral admission refuses rejection and Keep apart`() = runTest {
        val before = listOf(link(origin, "origin"), link(other, "donor"), link(sibling, "donor"))
        repo.upsertCrossSourceMangaLinks(before)
        suspend fun apply() = writer.applyConfirmedGrouping(
            origin,
            listOf(other),
            preferences,
            repo,
            inTransaction = { error("Blocked admission must not open a write transaction") },
            recordConfirmations = { _, _ -> error("Blocked admission must not record decisions") },
            onSaved = { _, _ -> error("Blocked admission must not publish membership") },
        )

        preferences.sameNameGroupsKeptApart().set(setOf("donor,origin,third"))
        assertEquals(MatchGroupWrite.KEPT_APART, apply())
        preferences.sameNameGroupsKeptApart().set(emptySet())
        identity.mutate(pair(origin, sibling), CrossSourceIdentityMutation.REJECT)
        assertEquals(MatchGroupWrite.REJECTED, apply())
        assertEquals(before.toSet(), links.awaitAll().toSet())
        assertNull(decisions.await(pair(origin, other)))
    }

    @Test
    fun groupingConfirmsAnExistingMemberWithoutAPathAndUndoClearsBothNewDecisions() = runTest {
        repo.upsertCrossSourceMangaLinks(listOf(link(other, "saved"), link(sibling, "saved")))
        val prefs = FakePreferenceStore()
        val log = GroupJoinConfirmations(prefs, decisions, identity)
        var action: String? = null
        val result = writer.applyConfirmedGrouping(
            origin,
            listOf(other),
            preferences,
            repo,
            inTransaction = { write -> write() },
            recordConfirmations = { written, id ->
                action = id
                log.recordWritten(written, id)
            },
            onSaved = { _, members ->
                assertEquals(setOf(origin.recordKey(), other.recordKey(), sibling.recordKey()), members)
            },
        )
        assertEquals(MatchGroupWrite.SAVED, result)
        val expected = setOf(pair(origin, other), pair(origin, sibling))
        expected.forEach { assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decisions.await(it))) }
        // Simulate the rolling ownership log evicting this action before Undo.
        prefs.getString(GroupJoinConfirmations.PREFERENCE_KEY).delete()
        assertEquals(expected, log.reverseForAction(checkNotNull(action), requireComplete = true).toSet())
        expected.forEach { assertTrue(decisions.await(it)?.deletedAt != null) }
    }

    @Test
    fun `a confirmed fold is atomic with its identity and primary in SQLite`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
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
            val handler = AndroidDatabaseHandler(db, driver)
            val repo = TasteRepositoryImpl(handler)
            val links = GetCrossSourceMangaLinks(repo)
            val decisions = GetCrossSourceIdentityDecisions(repo)
            val identity = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(repo))
            val writer = CrossExtensionGroupSelection(links, identity, repo::upsertCrossSourceMangaLinks)
            val unrelated = manga(4)
            val before = listOf(link(origin, "origin"), link(other, "donor"), link(sibling, "donor"), link(unrelated, "disjoint"))
            val donorPrimary = CrossSourceGroupPrimary("donor", other.source, other.url, 1)
            repo.upsertCrossSourceMangaLinks(before)
            repo.upsertCrossSourceGroupPrimary(donorPrimary)
            identity.mutate(pair(other, sibling), CrossSourceIdentityMutation.CONFIRM)
            val failingWriter = object : TasteRepository by repo {
                override suspend fun restoreCrossSourceGroupState(
                    linkUpserts: List<CrossSourceMangaLink>,
                    linkDeletes: List<Pair<Long, String>>,
                    primaryUpserts: List<CrossSourceGroupPrimary>,
                    primaryDeletes: List<String>,
                ) {
                    repo.restoreCrossSourceGroupState(linkUpserts, linkDeletes, primaryUpserts, primaryDeletes)
                    assertEquals("origin", links.awaitBySourceUrl(other.source, other.url)?.groupId)
                    assertEquals(other.url, repo.getCrossSourceGroupPrimary("origin")?.url)
                    assertNull(repo.getCrossSourceGroupPrimary("donor"))
                    assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decisions.await(pair(origin, other))))
                    error("write failed before commit")
                }
            }

            val result = writer.applyConfirmedGrouping(
                origin,
                listOf(other),
                preferences,
                failingWriter,
                inTransaction = { write -> handler.await(inTransaction = true) { write() } },
                recordConfirmations = { _, _ -> error("Failed admission must not record decisions") },
                onSaved = { _, _ -> error("Failed admission must not publish membership") },
            )
            assertEquals(MatchGroupWrite.FAILED, result)
            assertEquals(before.toSet(), links.awaitAll().toSet())
            assertEquals(donorPrimary, repo.getCrossSourceGroupPrimary("donor"))
            assertNull(repo.getCrossSourceGroupPrimary("origin"))
            assertNull(decisions.await(pair(origin, other)))

            val committed = writer.applyConfirmedGrouping(
                origin,
                listOf(other),
                preferences,
                repo,
                inTransaction = { write -> handler.await(inTransaction = true) { write() } },
                recordConfirmations = { _, _ -> },
                onSaved = { group, members ->
                    assertEquals("origin", group)
                    assertEquals(setOf(origin.recordKey(), other.recordKey(), sibling.recordKey()), members)
                },
            )
            assertEquals(MatchGroupWrite.SAVED, committed)
            assertEquals(before.last(), links.awaitBySourceUrl(unrelated.source, unrelated.url))
            assertEquals(listOf(origin, other, sibling).map { it.recordKey() }.toSet(), links.awaitByGroupId("origin").map { it.recordKey() }.toSet())
            assertEquals(other.url, repo.getCrossSourceGroupPrimary("origin")?.url)
            assertNull(repo.getCrossSourceGroupPrimary("donor"))
            assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decisions.await(pair(origin, other))))
            // The sibling is already confirmed through the selected source, so no extra decision is needed.
            assertNull(decisions.await(pair(origin, sibling)))
        }
    }

    // KMK v0.9.0: the "same manga" decision and the membership it allows commit together
    @Test
    fun `a failed membership write leaves no same-manga decision behind`() = runTest {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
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
            val handler = AndroidDatabaseHandler(db, driver)
            val repo = TasteRepositoryImpl(handler)
            val links = GetCrossSourceMangaLinks(repo)
            val decisions = GetCrossSourceIdentityDecisions(repo)
            val identity = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(repo))
            val transaction: suspend (suspend () -> Boolean) -> Boolean = { write -> handler.await(inTransaction = true) { write() } }
            val before = listOf(link(other, "saved"), link(sibling, "saved"))
            repo.upsertCrossSourceMangaLinks(before)
            identity.mutate(pair(other, sibling), CrossSourceIdentityMutation.CONFIRM)
            val failing = CrossExtensionGroupSelection(
                links,
                identity,
                save = { error("membership write failed") },
                transaction = transaction,
            )
            val failingRepo = object : TasteRepository by repo {
                override suspend fun restoreCrossSourceGroupState(
                    linkUpserts: List<CrossSourceMangaLink>,
                    linkDeletes: List<Pair<Long, String>>,
                    primaryUpserts: List<CrossSourceGroupPrimary>,
                    primaryDeletes: List<String>,
                ) = error("membership write failed")
            }
            val shown = listOf(other.recordKey(), sibling.recordKey())

            assertEquals(MatchGroupWrite.FAILED, failing.addHere(origin, "saved", shown, failingRepo))
            assertNull(decisions.await(pair(origin, other)))
            assertEquals(MatchGroupWrite.FAILED, failing.apply(origin, listOf(other), listOf(other)))
            assertNull(decisions.await(pair(origin, other)))
            assertEquals(before.toSet(), links.awaitAll().toSet())

            val writer = CrossExtensionGroupSelection(links, identity, repo::upsertCrossSourceMangaLinks, transaction)
            assertEquals(MatchGroupWrite.SAVED, writer.addHere(origin, "saved", shown, repo))
            assertEquals("saved", links.awaitBySourceUrl(origin.source, origin.url)?.groupId)
            assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decisions.await(pair(origin, other))))
        }
    }

    @Test
    fun `a stale suggestion cannot resurrect a group or move a newly grouped origin`() = runTest {
        assertEquals(MatchGroupWrite.STALE, writer.addHere(origin, "gone", listOf(other.recordKey())))
        repo.upsertCrossSourceMangaLinks(listOf(link(sibling, "shown")))
        assertEquals(MatchGroupWrite.STALE, writer.addHere(origin, "shown", listOf(other.recordKey())))
        val before = listOf(link(origin, "current"), link(other, "shown"), link(sibling, "shown"))
        repo.upsertCrossSourceMangaLinks(before)
        assertEquals(MatchGroupWrite.STALE, writer.addHere(origin, "shown", listOf(other.recordKey())))
        assertEquals(MatchGroupWrite.STALE, writer.addHere(origin, "current", listOf(other.recordKey())))
        assertEquals(before.toSet(), links.awaitAll().toSet())
    }

    @Test
    fun `only an explicit Add here connects two islands in one legacy group`() = runTest {
        val third = manga(4)
        val fourth = manga(5)
        repo.upsertCrossSourceMangaLinks(listOf(other, sibling, third, fourth).map { link(it, "legacy") })
        identity.mutate(pair(other, sibling), CrossSourceIdentityMutation.CONFIRM)
        identity.mutate(pair(third, fourth), CrossSourceIdentityMutation.CONFIRM)
        assertEquals(MatchGroupWrite.REVIEW_REQUIRED, writer.apply(origin, listOf(other), listOf(other)))
        assertNull(links.awaitBySourceUrl(origin.source, origin.url))
        assertNull(decisions.await(pair(origin, other)))
        val shown = listOf(other, sibling, third, fourth).map { it.recordKey() }
        assertEquals(MatchGroupWrite.SAVED, writer.addHere(origin, "legacy", shown))
        assertTrue(identity.selectionCovers(links.awaitByGroupId("legacy"), listOf(origin.recordKey())))
    }

    @Test
    fun `an explicit group choice attaches to one member of a connected group`() = runTest {
        repo.upsertCrossSourceMangaLinks(listOf(link(other, "legacy"), link(sibling, "legacy")))
        identity.mutate(pair(other, sibling), CrossSourceIdentityMutation.CONFIRM)
        assertEquals(MatchGroupWrite.SAVED, writer.addHere(origin, "legacy", listOf(other.recordKey(), sibling.recordKey())))
        val explicitEdges = listOf(other, sibling).count {
            CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decisions.await(pair(origin, it)))
        }
        assertEquals(1, explicitEdges)
    }

    @Test
    fun `one existing group is reused without confirming legacy siblings by association`() = runTest {
        repo.upsertCrossSourceMangaLinks(listOf(link(other, "legacy"), link(sibling, "legacy")))
        assertEquals(MatchGroupWrite.REVIEW_REQUIRED, writer.apply(origin, listOf(other), listOf(other)))
        assertNull(decisions.await(pair(origin, other)))
        identity.mutate(pair(other, sibling), CrossSourceIdentityMutation.CONFIRM)
        assertEquals(MatchGroupWrite.SAVED, writer.apply(origin, listOf(other), listOf(other)))
        assertEquals(3, links.awaitByGroupId("legacy").size)
        assertNull(decisions.await(pair(origin, sibling)))
    }

    @Test
    fun protectedDonorSurvivesFoldAndUndoRestoresLinksPrimaryAndOnlyOwnedDecisions() = runTest {
        val third = manga(4)
        val before = listOf(link(origin, "a"), link(other, "b"), link(sibling, "b"), link(third, "c"))
        repo.upsertCrossSourceMangaLinks(before)
        val primary = CrossSourceGroupPrimary("a", origin.source, origin.url, 1)
        repo.upsertCrossSourceGroupPrimary(primary)
        identity.mutate(pair(other, sibling), CrossSourceIdentityMutation.CONFIRM)
        val existing = decisions.await(pair(other, sibling))
        preferences.sameNameGroupsKeptApart().set(setOf("b,c"))
        val log = GroupJoinConfirmations(FakePreferenceStore(), decisions, identity)
        var action: String? = null
        val result = writer.applyConfirmedGrouping(
            origin,
            listOf(other),
            preferences,
            repo,
            { it() },
            recordConfirmations = { written, id ->
                action = id
                log.recordWritten(written, id)
            },
            onSaved = { id, keys ->
                assertEquals("b", id)
                assertEquals(setOf(origin.recordKey(), other.recordKey(), sibling.recordKey()), keys)
            },
        )
        assertEquals(MatchGroupWrite.SAVED, result)
        assertEquals("b", links.awaitBySourceUrl(origin.source, origin.url)?.groupId)
        assertEquals(origin.source, repo.getCrossSourceGroupPrimary("b")?.source)
        assertEquals(setOf("b,c"), preferences.sameNameGroupsKeptApart().get())
        assertEquals(
            MatchGroupWrite.KEPT_APART,
            writer.applyConfirmedGrouping(origin, listOf(third), preferences, repo, { it() }, { _, _ -> }, { _, _ -> }),
        )

        preferences.sameNameGroupsKeptApart().set(setOf("b,c", "x,y"))
        val undo = GroupUndoService(links, GetCrossSourceGroupPrimary(repo), RestoreCrossSourceGroupState(repo)) { it() }
        val id = checkNotNull(action)
        assertEquals(GroupUndoResult.RESTORED, undo.restore(id).result)
        assertEquals(listOf(pair(origin, other)), log.reverseForAction(id, requireComplete = true))
        assertTrue(decisions.await(pair(origin, other))?.deletedAt != null)
        assertEquals(existing, decisions.await(pair(other, sibling)))
        assertEquals(before.toSet(), links.awaitAll().toSet())
        assertEquals(primary, repo.getCrossSourceGroupPrimary("a"))
        assertNull(repo.getCrossSourceGroupPrimary("b"))
        assertEquals(setOf("b,c", "x,y"), preferences.sameNameGroupsKeptApart().get())
    }

    @Test
    fun twoIndependentSeparationsCannotBeLostByRetiringEitherGroupId() = runTest {
        val before = listOf(link(origin, "a"), link(other, "b"))
        repo.upsertCrossSourceMangaLinks(before)
        preferences.sameNameGroupsKeptApart().set(setOf("a,c", "b,d"))
        val result = writer.applyConfirmedGrouping(
            origin,
            listOf(other),
            preferences,
            repo,
            { error("must not write") },
            { _, _ -> },
            { _, _ -> },
        )
        assertEquals(MatchGroupWrite.KEPT_APART, result)
        assertEquals(before.toSet(), links.awaitAll().toSet())
        assertTrue(decisions.awaitAll().isEmpty())
    }

    @Test
    fun foldRejectsNewSiblingAtTransactionBoundary() = runTest {
        repo.upsertCrossSourceMangaLinks(listOf(link(other, "saved")))
        val result = writer.applyConfirmedGrouping(
            origin,
            listOf(other),
            preferences,
            repo,
            inTransaction = { write ->
                repo.upsertCrossSourceMangaLinks(listOf(link(sibling, "saved")))
                write()
            },
            recordConfirmations = { _, _ -> error("stale selection") },
            onSaved = { _, _ -> error("stale selection") },
        )
        assertEquals(MatchGroupWrite.STALE, result)
        assertNull(links.awaitBySourceUrl(origin.source, origin.url))
        assertTrue(decisions.awaitAll().isEmpty())
    }
}

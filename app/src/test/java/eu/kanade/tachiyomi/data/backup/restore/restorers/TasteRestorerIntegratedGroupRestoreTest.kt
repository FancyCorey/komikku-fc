package eu.kanade.tachiyomi.data.backup.restore.restorers

// KMK HR-2026-08-26-BACKUP-RATING-GROUP-INTEGRITY -->
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceGroupPrimary
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceIdentityDecision
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceMangaLink
import eu.kanade.tachiyomi.data.backup.models.BackupMangaTaste
import exh.recs.links.SameNameGroupPlanner
import exh.taste.StubMangaRepository
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import exh.util.GroupJournalActionType
import exh.util.GroupJournalEntry
import exh.util.GroupLinkSnapshot
import exh.util.GroupUndoJournal
import exh.util.RatedLinkKey
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.UpsertCrossSourceMangaLinks
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.repository.AlternateSourceBridgeRepository

/**
 * Integrated create-decode/decode-restore relationship round trip for the
 * HR-2026-08-26-BACKUP-RATING-GROUP-INTEGRITY gate (section G of the 2026-08-26 recovery intake).
 * [TasteRestorerRatedMangaIdentityTest] already proves a single rating restores onto a minimal
 * created identity in isolation; this file proves the FULL relationship graph (rating, cross-source
 * link, group primary, identity decision) resolves together for alternates that are not library
 * favorites, plus the adversarial precedence/partial-failure cases the frozen contract's "Required
 * validation" section requires. All assertions run against the real [TasteRestorer] restore
 * functions in [BackupRestorer]'s own call order (manga tastes, then links, then primaries, then
 * identity decisions), never a copied expression.
 */
class TasteRestorerIntegratedGroupRestoreTest {

    private class RecordingMangaRepository : StubMangaRepository() {
        private val mangas = linkedMapOf<Pair<Long, String>, Manga>()
        var nextId = 1_000L
        var failOnUrl: String? = null

        override suspend fun getMangaById(id: Long): Manga =
            mangas.values.first { it.id == id }

        override suspend fun getMangaByUrlAndSourceId(url: String, sourceId: Long): Manga? =
            mangas[sourceId to url]

        override suspend fun insertNetworkManga(manga: List<Manga>, updateInfo: Boolean): List<Manga> {
            manga.firstOrNull { it.url == failOnUrl }?.let {
                if (it.url == "cancel-me") throw CancellationException("cancelled mid-restore")
                throw RuntimeException("simulated insert failure for ${it.url}")
            }
            return manga.map { incoming ->
                mangas.getOrPut(incoming.source to incoming.url) {
                    incoming.copy(id = nextId++)
                }
            }
        }

        fun all() = mangas.values.toList()
    }

    private fun restorer(
        tasteRepository: FakeTasteRepository,
        mangaRepository: RecordingMangaRepository,
        sourcePreferences: SourcePreferences = SourcePreferences(FakePreferenceStore()),
    ) = TasteRestorer(
        tasteRepository = tasteRepository,
        alternateSourceBridgeRepository = mockk<AlternateSourceBridgeRepository>(relaxed = true),
        mangaRepository = mangaRepository,
        getManga = GetManga(mangaRepository),
        getMangaTaste = GetMangaTaste(tasteRepository),
        getTagTaste = mockk(relaxed = true),
        getTagAliases = mockk(relaxed = true),
        getDisabledSources = mockk(relaxed = true),
        setSourceEnabled = mockk(relaxed = true),
        upsertTagAlias = mockk(relaxed = true),
        getCrossSourceMangaLinks = GetCrossSourceMangaLinks(tasteRepository),
        upsertCrossSourceMangaLinks = UpsertCrossSourceMangaLinks(tasteRepository),
        getCrossSourceGroupPrimary = GetCrossSourceGroupPrimary(tasteRepository),
        getMangaSourceQualitySignals = mockk(relaxed = true),
        upsertMangaSourceQualitySignal = mockk(relaxed = true),
        sourcePreferences = sourcePreferences,
    )

    // --- integrated round trip: two confirmed groups, alternates not library favorites ---

    @Test
    fun `two confirmed cross-source groups restore their ratings, links, primaries, and identity decisions together`() = runTest {
        val tastes = FakeTasteRepository()
        val mangas = RecordingMangaRepository()
        val restorerUnderTest = restorer(tastes, mangas)

        // Group "isekai-classic": origin (already local) LOVEd, alternate (not local) also LOVEd.
        // Group "shounen-arc": origin (not local) LIKEd, alternate (not local) DISLIKEd.
        val backupTastes = listOf(
            BackupMangaTaste(source = 1L, url = "/isekai/origin", title = "Isekai Origin", rating = MangaRating.LOVE.value, updatedAt = 1_000L),
            BackupMangaTaste(source = 2L, url = "/isekai/alt", title = "Isekai Alt", rating = MangaRating.LOVE.value, updatedAt = 1_000L),
            BackupMangaTaste(source = 3L, url = "/shounen/origin", title = "Shounen Origin", rating = MangaRating.LIKE.value, updatedAt = 1_000L),
            BackupMangaTaste(source = 4L, url = "/shounen/alt", title = "Shounen Alt", rating = MangaRating.DISLIKE.value, updatedAt = 1_000L),
        )
        val backupLinks = listOf(
            BackupCrossSourceMangaLink(source = 1L, url = "/isekai/origin", groupId = "isekai-classic", title = "Isekai Origin", updatedAt = 1_000L),
            BackupCrossSourceMangaLink(source = 2L, url = "/isekai/alt", groupId = "isekai-classic", title = "Isekai Alt", updatedAt = 1_000L),
            BackupCrossSourceMangaLink(source = 3L, url = "/shounen/origin", groupId = "shounen-arc", title = "Shounen Origin", updatedAt = 1_000L),
            BackupCrossSourceMangaLink(source = 4L, url = "/shounen/alt", groupId = "shounen-arc", title = "Shounen Alt", updatedAt = 1_000L),
        )
        val backupPrimaries = listOf(
            BackupCrossSourceGroupPrimary(groupId = "isekai-classic", source = 1L, url = "/isekai/origin", updatedAt = 1_000L),
            BackupCrossSourceGroupPrimary(groupId = "shounen-arc", source = 4L, url = "/shounen/alt", updatedAt = 1_000L),
        )
        val backupDecisions = listOf(
            BackupCrossSourceIdentityDecision(
                leftSource = 1L, leftUrl = "/isekai/origin",
                rightSource = 2L, rightUrl = "/isekai/alt",
                decision = "USER_CONFIRMED", decisionVersion = 1, evidenceVersion = 1,
                reasonCodes = listOf("USER_CONFIRMATION"),
                reviewState = "CURRENT", createdAt = 1_000L, updatedAt = 1_000L,
            ),
        )

        // Exact BackupRestorer call order: manga tastes, then links, then primaries, then decisions.
        val tasteErrors = restorerUnderTest.restoreMangaTastes(backupTastes)
        val linkErrors = restorerUnderTest.restoreCrossSourceMangaLinks(backupLinks)
        val primaryErrors = restorerUnderTest.restoreCrossSourceGroupPrimaries(backupPrimaries)
        val decisionErrors = restorerUnderTest.restoreCrossSourceIdentityDecisions(backupDecisions)

        assertEquals(emptyList<String>(), tasteErrors, "no rated member should be skipped")
        assertEquals(emptyList<String>(), linkErrors)
        assertEquals(emptyList<String>(), primaryErrors)
        assertEquals(emptyList<String>(), decisionErrors)

        // All four minimal identities were created, non-favorite and uninitialized.
        assertEquals(4, mangas.all().size)
        mangas.all().forEach {
            assertTrue(!it.favorite, "restored minimal identity must not be a library favorite")
            assertTrue(!it.initialized, "restored minimal identity must not be marked initialized")
        }

        // All four ratings are queryable, keyed to the newly-created local manga ids.
        val isekaiOrigin = mangas.all().single { it.url == "/isekai/origin" }
        val isekaiAlt = mangas.all().single { it.url == "/isekai/alt" }
        val shounenOrigin = mangas.all().single { it.url == "/shounen/origin" }
        val shounenAlt = mangas.all().single { it.url == "/shounen/alt" }
        assertEquals(MangaRating.LOVE.value, tastes.getMangaTaste(isekaiOrigin.id)?.rating)
        assertEquals(MangaRating.LOVE.value, tastes.getMangaTaste(isekaiAlt.id)?.rating)
        assertEquals(MangaRating.LIKE.value, tastes.getMangaTaste(shounenOrigin.id)?.rating)
        assertEquals(MangaRating.DISLIKE.value, tastes.getMangaTaste(shounenAlt.id)?.rating)

        // Both groups' link membership is visible -- the actual "grouping" the invariant cares about.
        val isekaiLinks = tastes.getCrossSourceMangaLinksByGroupId("isekai-classic")
        assertEquals(setOf("/isekai/origin", "/isekai/alt"), isekaiLinks.map { it.url }.toSet())
        val shounenLinks = tastes.getCrossSourceMangaLinksByGroupId("shounen-arc")
        assertEquals(setOf("/shounen/origin", "/shounen/alt"), shounenLinks.map { it.url }.toSet())

        // Both groups' primaries resolve to the confirmed choice.
        assertEquals(1L to "/isekai/origin", tastes.getCrossSourceGroupPrimary("isekai-classic")?.let { it.source to it.url })
        assertEquals(4L to "/shounen/alt", tastes.getCrossSourceGroupPrimary("shounen-arc")?.let { it.source to it.url })

        // The identity decision survives too.
        val decisions = tastes.getAllCrossSourceIdentityDecisions()
        assertEquals(1, decisions.size)
        assertEquals(tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue.USER_CONFIRMED, decisions.single().decision)
    }

    @Test
    fun membershipAndPrimaryFollowStrictlyNewerLinkAcrossGroupIds() = runTest {
        for (incomingTime in listOf(99L, 100L, 101L)) {
            val tastes = FakeTasteRepository()
            val restore = restorer(tastes, RecordingMangaRepository())
            val local = BackupCrossSourceMangaLink(source = 1, url = "/a", groupId = "local", title = "A", updatedAt = 100)
            val incoming = local.copy(groupId = "backup", updatedAt = incomingTime)
            val primary = BackupCrossSourceGroupPrimary(groupId = "local", source = 1, url = "/a", updatedAt = 100)
            assertEquals(emptyList<String>(), restore.restoreCrossSourceMangaLinks(listOf(local)))
            assertEquals(emptyList<String>(), restore.restoreCrossSourceGroupPrimaries(listOf(primary)))

            assertEquals(emptyList<String>(), restore.restoreCrossSourceMangaLinks(listOf(incoming)))
            assertEquals(
                emptyList<String>(),
                restore.restoreCrossSourceGroupPrimaries(
                    listOf(primary.copy(updatedAt = 200), primary.copy(groupId = "backup", updatedAt = 200)),
                ),
            )

            val moved = incomingTime > local.updatedAt
            val winner = if (moved) "backup" else "local"
            val loser = if (moved) "local" else "backup"
            val link = requireNotNull(tastes.getCrossSourceMangaLinkBySourceUrl(1, "/a"))
            assertEquals(winner, link.groupId)
            assertEquals(maxOf(100L, incomingTime), link.updatedAt)
            assertEquals("/a", tastes.getCrossSourceGroupPrimary(winner)?.url)
            assertNull(tastes.getCrossSourceGroupPrimary(loser))
        }
    }

    @Test
    fun movingANonPrimaryKeepsTheFormerGroupsPrimary() = runTest {
        val tastes = FakeTasteRepository()
        val restore = restorer(tastes, RecordingMangaRepository())
        val member = BackupCrossSourceMangaLink(source = 1, url = "/a", groupId = "local", title = "A", updatedAt = 100)
        val other = member.copy(url = "/b")
        restore.restoreCrossSourceMangaLinks(listOf(member, other))
        val primary = BackupCrossSourceGroupPrimary(groupId = "local", source = 1, url = "/b", updatedAt = 100)
        restore.restoreCrossSourceGroupPrimaries(listOf(primary))
        val incoming = member.copy(groupId = "backup", updatedAt = 102)
        assertEquals(emptyList<String>(), restore.restoreCrossSourceMangaLinks(listOf(incoming, incoming.copy(updatedAt = 101))))
        assertEquals(102L, tastes.getCrossSourceMangaLinkBySourceUrl(1, "/a")?.updatedAt)
        assertEquals("/b", tastes.getCrossSourceGroupPrimary("local")?.url)
    }

    private suspend fun restoreGroups(
        restore: TasteRestorer,
        links: List<BackupCrossSourceMangaLink>,
        primaries: List<BackupCrossSourceGroupPrimary> = emptyList(),
        decisions: List<BackupCrossSourceIdentityDecision> = emptyList(),
    ) = restore.restoreTasteProfileBundle(
        backupMangaTastes = emptyList(),
        backupTagTastes = emptyList(),
        backupTagAliases = emptyList(),
        backupDisabledSources = emptyList(),
        backupCrossSourceMangaLinks = links,
        backupCrossSourceGroupPrimaries = primaries,
        backupCrossSourceIdentityDecisions = decisions,
        backupAlternateSourceBridges = emptyList(),
        backupAlternateSourceBridgeMappings = emptyList(),
        backupMangaSourceQualitySignals = emptyList(),
        backupSeenMangaKeys = emptyList(),
        backupSavedFocusModes = emptyList(),
    )

    private fun link(source: Long, url: String, groupId: String, time: Long) =
        BackupCrossSourceMangaLink(source, url, groupId, title = "Same display title", updatedAt = time)

    @Test
    fun `overlap by exact edition folds transitively with stable primary and is unchanged on repeated restore`() = runTest {
        val tastes = FakeTasteRepository()
        val restore = restorer(tastes, RecordingMangaRepository())
        val a = link(11, "/a", "a-first", 10)
        val b = link(12, "/b", "a-first", 11)
        val c = link(13, "/c", "b-second", 20)
        val d = link(14, "/d", "c-third", 30)
        val incoming = listOf(a, b, b.copy(groupId = c.groupId, updatedAt = 21), c, c.copy(groupId = d.groupId), d)
        val primaries = listOf(
            BackupCrossSourceGroupPrimary(a.groupId, a.source, a.url, 12),
            BackupCrossSourceGroupPrimary(c.groupId, c.source, c.url, 52),
            BackupCrossSourceGroupPrimary(d.groupId, d.source, d.url, 53),
        )

        assertEquals(emptyList<String>(), restoreGroups(restore, incoming, primaries))
        val memberships = tastes.getAllCrossSourceMangaLinks().associateBy { it.source }
        val storedPrimaries = tastes.getAllCrossSourceGroupPrimaries()
        assertEquals(mapOf(11L to 10L, 12L to 21L, 13L to 20L, 14L to 30L), memberships.mapValues { it.value.updatedAt })
        assertEquals(setOf(a.groupId), memberships.values.map { it.groupId }.toSet())
        val primary = storedPrimaries.single()
        assertEquals(a.groupId, primary.groupId)
        assertEquals(d.source to d.url, primary.source to primary.url)
        assertEquals(53L, primary.updatedAt)

        assertEquals(emptyList<String>(), restoreGroups(restore, incoming.reversed(), primaries.reversed()))
        assertEquals(memberships, tastes.getAllCrossSourceMangaLinks().associateBy { it.source })
        assertEquals(storedPrimaries, tastes.getAllCrossSourceGroupPrimaries())
    }

    @Test
    fun `same timestamp legacy split folds into one group and retains the newer live primary`() = runTest {
        val tastes = FakeTasteRepository()
        val restore = restorer(tastes, RecordingMangaRepository())
        val a = link(11, "/a", "ab", 10)
        val b = link(12, "/b", "ab", 20)
        val c = link(13, "/c", "bc", 30)
        val bInBc = b.copy(groupId = "bc")
        val localPrimary = BackupCrossSourceGroupPrimary(c.groupId, c.source, c.url, 90)
        assertEquals(emptyList<String>(), restoreGroups(restore, listOf(a, bInBc, c), listOf(localPrimary)))
        val originalCreation = tastes.getAllCrossSourceMangaLinks().associate { it.source to it.createdAt }

        val incoming = listOf(a, b, bInBc, c)
        val backupPrimary = BackupCrossSourceGroupPrimary(a.groupId, a.source, a.url, 70)
        assertEquals(emptyList<String>(), restoreGroups(restore, incoming, listOf(backupPrimary)))
        val restored = tastes.getAllCrossSourceMangaLinks()
        assertEquals(setOf(11L, 12L, 13L), restored.map { it.source }.toSet())
        assertEquals(setOf("ab"), restored.map { it.groupId }.toSet())
        assertEquals(originalCreation, restored.associate { it.source to it.createdAt })
        assertNull(tastes.getCrossSourceGroupPrimary("bc"))
        assertEquals(90L, tastes.getCrossSourceGroupPrimary("ab")?.updatedAt)
        assertEquals(c.url, tastes.getCrossSourceGroupPrimary("ab")?.url)
    }

    @Test
    fun `live Keep apart preserves both equal-time groups and their primaries`() = runTest {
        val tastes = FakeTasteRepository()
        val preferences = SourcePreferences(FakePreferenceStore())
        val restore = restorer(tastes, RecordingMangaRepository(), preferences)
        val a = link(11, "/a", "ab", 10)
        val b = link(12, "/b", "ab", 20)
        val c = link(13, "/c", "cd", 30)
        val d = link(14, "/d", "cd", 40)
        val liveLinks = listOf(a, b, c, d)
        val livePrimaries = listOf(
            BackupCrossSourceGroupPrimary(a.groupId, a.source, a.url, 31),
            BackupCrossSourceGroupPrimary(d.groupId, d.source, d.url, 41),
        )
        assertEquals(emptyList<String>(), restoreGroups(restore, liveLinks, livePrimaries))
        preferences.sameNameGroupsKeptApart().set(setOf(SameNameGroupPlanner.setKey(listOf(c.groupId, a.groupId))))
        val savedLinks = tastes.getAllCrossSourceMangaLinks()
        val savedPrimaries = tastes.getAllCrossSourceGroupPrimaries()
        val overlap = liveLinks + b.copy(groupId = c.groupId)
        val incomingPrimaries = livePrimaries.map { it.copy(updatedAt = it.updatedAt + 20) }

        assertEquals(1, restoreGroups(restore, overlap, incomingPrimaries).size)
        assertEquals(savedLinks, tastes.getAllCrossSourceMangaLinks())
        assertEquals(savedPrimaries, tastes.getAllCrossSourceGroupPrimaries())

        val third = link(15, "/other", "third", 50)
        assertEquals(1, restoreGroups(restore, overlap + d.copy(groupId = third.groupId) + third, incomingPrimaries).size)
        assertEquals(savedLinks, tastes.getAllCrossSourceMangaLinks())
        assertEquals(savedPrimaries, tastes.getAllCrossSourceGroupPrimaries())

        // An ID with the same prefix is a different group. With that unrelated protection the
        // identical snapshot is actionable, so neither timestamps nor another veto hid the merge.
        preferences.sameNameGroupsKeptApart().set(setOf(SameNameGroupPlanner.setKey(listOf(a.groupId, "cd-other"))))
        assertEquals(emptyList<String>(), restoreGroups(restore, overlap, incomingPrimaries))
        assertEquals(setOf(a.groupId), tastes.getAllCrossSourceMangaLinks().map { it.groupId }.toSet())
        assertEquals(a.groupId, tastes.getAllCrossSourceGroupPrimaries().single().groupId)
    }

    @Test
    fun `matching titles and URL text with distinct source identities do not join unrelated groups`() = runTest {
        val tastes = FakeTasteRepository()
        val restore = restorer(tastes, RecordingMangaRepository())
        val incoming = listOf(
            link(11, "/same", "ab", 10),
            link(12, "/b", "ab", 20),
            link(13, "/same", "cd", 30),
            link(14, "/d", "cd", 40),
        )
        assertEquals(emptyList<String>(), restoreGroups(restore, incoming.reversed()))
        val groups = tastes.getAllCrossSourceMangaLinks().groupBy { it.groupId }
        assertEquals(
            mapOf("ab" to setOf(11L, 12L), "cd" to setOf(13L, 14L)),
            groups.mapValues { (_, rows) -> rows.mapTo(mutableSetOf()) { it.source } },
        )
    }

    @Test
    fun `older bridge rows cannot reconnect a newer live move`() = runTest {
        val tastes = FakeTasteRepository()
        val restore = restorer(tastes, RecordingMangaRepository())
        val a = link(11, "/a", "ab", 10)
        val b = link(12, "/b", "ab", 20)
        val c = link(13, "/c", "bc", 30)
        val moved = b.copy(groupId = "live", updatedAt = 100)
        val primary = BackupCrossSourceGroupPrimary(moved.groupId, moved.source, moved.url, 101)
        assertEquals(emptyList<String>(), restoreGroups(restore, listOf(moved), listOf(primary)))
        val originalLinks = tastes.getAllCrossSourceMangaLinks()
        val originalPrimaries = tastes.getAllCrossSourceGroupPrimaries()
        assertEquals(1, restoreGroups(restore, listOf(a, b, b.copy(groupId = c.groupId), c)).size)
        assertEquals(originalLinks, tastes.getAllCrossSourceMangaLinks())
        assertEquals(originalPrimaries, tastes.getAllCrossSourceGroupPrimaries())
    }

    @Test
    fun `saved or incoming rejection and newer separation block an overlap`() = runTest {
        val a = link(11, "/a", "ab", 10)
        val b = link(12, "/b", "ab", 20)
        val c = link(13, "/c", "bc", 30)
        val incoming = listOf(a, b, b.copy(groupId = c.groupId), c)
        val rejected = BackupCrossSourceIdentityDecision(
            leftSource = a.source, leftUrl = a.url,
            rightSource = c.source, rightUrl = c.url,
            decision = "USER_REJECTED", decisionVersion = 1, evidenceVersion = 1,
            reasonCodes = listOf("USER_REJECTION"), reviewState = "CURRENT",
            createdAt = 15, updatedAt = 50,
        )
        val separated = rejected.copy(
            decision = "USER_CONFIRMED",
            reasonCodes = listOf("USER_CONFIRMATION"),
            deletedAt = 50,
        )
        for ((local, incomingDecision) in listOf(rejected to null, null to rejected, null to separated)) {
            val tastes = FakeTasteRepository()
            val restore = restorer(tastes, RecordingMangaRepository())
            if (local != null) assertEquals(emptyList<String>(), restore.restoreCrossSourceIdentityDecisions(listOf(local)))
            assertEquals(1, restoreGroups(restore, incoming, decisions = listOfNotNull(incomingDecision)).size)
            assertTrue(tastes.getAllCrossSourceMangaLinks().isEmpty())
            assertEquals(1, tastes.getAllCrossSourceIdentityDecisions().size)
        }
    }

    @Test
    fun `recent local ungroup without an identity decision blocks an older overlapping import`() = runTest {
        val tastes = FakeTasteRepository()
        val restore = restorer(tastes, RecordingMangaRepository())
        val a = link(201, "/journal-a", "ab", 10)
        val b = link(202, "/journal-b", "ab", 20)
        val c = link(203, "/journal-c", "bc", 30)
        val key = RatedLinkKey(b.source, b.url)
        val id = GroupJournalEntry.newId()
        GroupUndoJournal.record(
            GroupJournalEntry(
                id = id,
                timestamp = 100,
                actionType = GroupJournalActionType.REMOVE_FROM_GROUP,
                touchedKeys = setOf(key),
                previousLinks = mapOf(key to GroupLinkSnapshot(b.source, b.url, b.groupId, b.title, 10, b.updatedAt)),
                expectedPostLinks = mapOf(key to null),
                touchedGroupIds = emptySet(),
                previousPrimaries = emptyMap(),
                expectedPostPrimaries = emptyMap(),
            ),
        )
        try {
            assertEquals(1, restoreGroups(restore, listOf(a, b, b.copy(groupId = c.groupId), c)).size)
            assertTrue(tastes.getAllCrossSourceMangaLinks().isEmpty())
            assertTrue(tastes.getAllCrossSourceIdentityDecisions().isEmpty())
        } finally {
            GroupUndoJournal.removeById(id)
        }
    }

    // --- precedence: an existing, newer local rating must not be overwritten by an older backup ---

    @Test
    fun `an existing newer local rating is never overwritten by an older backup value`() = runTest {
        val tastes = FakeTasteRepository()
        val mangas = RecordingMangaRepository()
        val restorerUnderTest = restorer(tastes, mangas)

        // Origin already exists locally (e.g. a previously-restored/minimal row) with a NEWER Love
        // rating. Deliberately not `favorite = true` here: Manga's private customMangaInfo init
        // block calls the Injekt-backed GetCustomMangaInfo only when favorite is true, which this
        // unit test's Injekt context does not register -- favorite status is irrelevant to the
        // precedence rule under test (existing-newer-wins), so this stays false like every other
        // minimal identity in this file.
        val origin = mangas.insertNetworkManga(
            listOf(Manga.create().copy(source = 5L, url = "/existing", ogTitle = "Existing", favorite = false)),
            updateInfo = false,
        ).single()
        tastes.upsertMangaTaste(
            tachiyomi.domain.taste.model.MangaTaste(
                mangaId = origin.id,
                source = 5L,
                url = "/existing",
                title = "Existing",
                rating = MangaRating.LOVE.value,
                createdAt = 500L,
                updatedAt = 5_000L,
            ),
        )

        // Backup carries an OLDER Dislike for the same manga.
        val errors = restorerUnderTest.restoreMangaTastes(
            listOf(BackupMangaTaste(source = 5L, url = "/existing", title = "Existing", rating = MangaRating.DISLIKE.value, updatedAt = 1_000L)),
        )

        assertEquals(emptyList<String>(), errors, "an older backup value is a no-op, not a failure")
        assertEquals(MangaRating.LOVE.value, tastes.getMangaTaste(origin.id)?.rating, "the newer local rating must survive")
    }

    // --- duplicate identity within the same restore batch ---

    @Test
    fun `duplicate identity rows in the same batch converge on the newest timestamp`() = runTest {
        val tastes = FakeTasteRepository()
        val mangas = RecordingMangaRepository()
        val restorerUnderTest = restorer(tastes, mangas)

        val errors = restorerUnderTest.restoreMangaTastes(
            listOf(
                BackupMangaTaste(source = 6L, url = "/dup", title = "Duplicate", rating = MangaRating.LIKE.value, updatedAt = 1_000L),
                BackupMangaTaste(source = 6L, url = "/dup", title = "Duplicate", rating = MangaRating.LOVE.value, updatedAt = 2_000L),
            ),
        )

        assertEquals(emptyList<String>(), errors)
        assertEquals(1, mangas.all().size, "a duplicate identity must not create two manga rows")
        val manga = mangas.all().single()
        assertEquals(MangaRating.LOVE.value, tastes.getMangaTaste(manga.id)?.rating, "the newer-timestamped duplicate must win")
    }

    // --- partial write failure: one entry fails, the rest of the batch still restores ---

    @Test
    fun `a single failing insert is reported and isolated -- the rest of the batch still restores`() = runTest {
        val tastes = FakeTasteRepository()
        val mangas = RecordingMangaRepository().apply { failOnUrl = "/broken" }
        val restorerUnderTest = restorer(tastes, mangas)

        val errors = restorerUnderTest.restoreMangaTastes(
            listOf(
                BackupMangaTaste(source = 7L, url = "/broken", title = "Broken", rating = MangaRating.LOVE.value, updatedAt = 1_000L),
                BackupMangaTaste(source = 8L, url = "/fine", title = "Fine", rating = MangaRating.LIKE.value, updatedAt = 1_000L),
            ),
        )

        assertEquals(1, errors.size, "exactly the failing entry must be reported")
        assertTrue(errors.single().contains("Broken"), "the error must identify the failing entry")
        assertEquals(listOf("/fine"), mangas.all().map { it.url }, "the unrelated entry must still restore")
        assertEquals(1, tastes.getAllMangaTastes().size)
    }

    // --- cancellation must propagate, never be swallowed as a reported error ---

    @Test
    fun `cancellation during a batch propagates instead of being reported as a restore error`() = runTest {
        val tastes = FakeTasteRepository()
        val mangas = RecordingMangaRepository().apply { failOnUrl = "cancel-me" }
        val restorerUnderTest = restorer(tastes, mangas)

        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                restorerUnderTest.restoreMangaTastes(
                    listOf(BackupMangaTaste(source = 9L, url = "cancel-me", title = "Cancel", rating = MangaRating.LOVE.value, updatedAt = 1_000L)),
                )
            }
        }
    }

    // --- missing primary: links still restore; querying the primary is a graceful null, not an error ---

    @Test
    fun `a group with links but no backed-up primary still restores its links, and the primary query is a graceful null`() = runTest {
        val tastes = FakeTasteRepository()
        val mangas = RecordingMangaRepository()
        val restorerUnderTest = restorer(tastes, mangas)

        restorerUnderTest.restoreMangaTastes(
            listOf(
                BackupMangaTaste(source = 10L, url = "/no-primary/a", title = "A", rating = MangaRating.LIKE.value, updatedAt = 1_000L),
                BackupMangaTaste(source = 11L, url = "/no-primary/b", title = "B", rating = MangaRating.LIKE.value, updatedAt = 1_000L),
            ),
        )
        val linkErrors = restorerUnderTest.restoreCrossSourceMangaLinks(
            listOf(
                BackupCrossSourceMangaLink(source = 10L, url = "/no-primary/a", groupId = "no-primary-group", title = "A", updatedAt = 1_000L),
                BackupCrossSourceMangaLink(source = 11L, url = "/no-primary/b", groupId = "no-primary-group", title = "B", updatedAt = 1_000L),
            ),
        )
        val primaryErrors = restorerUnderTest.restoreCrossSourceGroupPrimaries(emptyList())

        assertEquals(emptyList<String>(), linkErrors)
        assertEquals(emptyList<String>(), primaryErrors)
        assertEquals(2, tastes.getCrossSourceMangaLinksByGroupId("no-primary-group").size)
        assertNull(tastes.getCrossSourceGroupPrimary("no-primary-group"), "no primary backed up -- must resolve to null, not throw or error")
    }

    // --- malformed identity decision is skipped without corrupting other state ---

    @Test
    fun `a malformed identity decision is skipped with a bounded error and does not corrupt other decisions`() = runTest {
        val tastes = FakeTasteRepository()
        val mangas = RecordingMangaRepository()
        val restorerUnderTest = restorer(tastes, mangas)

        val errors = restorerUnderTest.restoreCrossSourceIdentityDecisions(
            listOf(
                // Blank left/right identity -- cannot safely resolve to any pair.
                BackupCrossSourceIdentityDecision(
                    leftSource = 0L, leftUrl = "", rightSource = 0L, rightUrl = "",
                    decision = "USER_CONFIRMED", decisionVersion = 1, evidenceVersion = 1,
                    reasonCodes = listOf("USER_CONFIRMATION"),
                    reviewState = "CURRENT", createdAt = 1_000L, updatedAt = 1_000L,
                ),
                BackupCrossSourceIdentityDecision(
                    leftSource = 12L, leftUrl = "/valid/a",
                    rightSource = 13L, rightUrl = "/valid/b",
                    decision = "USER_CONFIRMED", decisionVersion = 1, evidenceVersion = 1,
                    reasonCodes = listOf("USER_CONFIRMATION"),
                    reviewState = "CURRENT", createdAt = 1_000L, updatedAt = 1_000L,
                ),
            ),
        )

        assertEquals(1, errors.size, "exactly the malformed row must be reported")
        assertEquals(1, tastes.getAllCrossSourceIdentityDecisions().size, "the valid decision must still restore")
    }
}
// KMK <--

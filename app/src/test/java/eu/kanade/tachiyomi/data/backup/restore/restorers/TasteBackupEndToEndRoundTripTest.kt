package eu.kanade.tachiyomi.data.backup.restore.restorers

// KMK F2-02 (KFC-V0.8.21-FIX2-CORRECTIVE-RECHECK-AND-RELEASE-PROGRAM) -->
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backup.create.BackupCreator
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.create.creators.LocalTrackerBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.TasteBackupCreator
import eu.kanade.tachiyomi.data.backup.models.Backup
import exh.recs.links.LinkGroupManagementScreenModel
import exh.recs.links.LinkGroupMutationResult
import exh.recs.matching.ConfirmedGroupJoinSynchronizer
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.recs.matching.CrossSourceIdentityDecisionController
import exh.recs.matching.GroupJoinConfirmations
import exh.recs.matching.GroupTrackingLifecycle
import exh.recs.matching.GroupTrackingMembershipCoordinator
import exh.util.CrossSourceIdentityUndoJournal
import exh.util.FakePreferenceStore
import exh.util.GroupJournalActionType
import exh.util.GroupJournalEntry
import exh.util.GroupLinkSnapshot
import exh.util.GroupPrimarySnapshot
import exh.util.GroupUndoJournal
import exh.util.GroupUndoResult
import exh.util.GroupUndoService
import exh.util.RatedLinkKey
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.data.taste.AlternateSourceBridgeRepositoryImpl
import tachiyomi.data.taste.TasteRepositoryImpl
import tachiyomi.data.tracker.LocalTrackerRepositoryImpl
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.AlternateSourceBridgePolicy
import tachiyomi.domain.taste.model.AlternateSourceBridgeState
import tachiyomi.domain.taste.model.AlternateSourceBridgeTargetResolution
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceIdentityReasonCode
import tachiyomi.domain.taste.model.CrossSourceIdentityReplacement
import tachiyomi.domain.taste.model.CrossSourceIdentityReviewState
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.bridge
import tachiyomi.domain.taste.model.bridgeMapping
import tachiyomi.domain.taste.repository.AlternateSourceBridgeRepository
import tachiyomi.domain.taste.repository.TasteRepository
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus

/**
 * Host round trips through real repository-backed backup-model creation, ProtoBuf wire
 * encode/decode, and the restore bundle used by BackupRestorer. These cover ratings, cross-source
 * links, group primaries, identity decisions, and alternate-source bridge routes/mappings. Android
 * archive file I/O and BackupDecoder are separate device-level boundaries.
 *
 * This closes the exact gap [F2-02] reopened: [TasteRestorerIntegratedGroupRestoreTest] (still
 * valid, kept) constructs `Backup*` model instances directly in Kotlin and calls [TasteRestorer]
 * functions in restore order -- real restore-side behavior, but it never exercises real
 * [TasteBackupCreator] creation logic against a real database, and never passes the data through
 * the real protobuf wire format at all. This file does both: two INDEPENDENT real (if in-memory)
 * SQLDelight databases -- a "source device" and a "target device" -- connected only by a real
 * `ProtoBuf.encodeToByteArray`/`decodeFromByteArray` round trip of a real [Backup] object, restored
 * via [TasteRestorer.restoreTasteProfileBundle] (the same bundle [eu.kanade.tachiyomi.data.backup
 * .restore.BackupRestorer] itself now delegates to, extracted for exactly this purpose).
 *
 * The forensic root cause of the reopened "0 of 1 identity decision" result was determined by
 * directly inspecting the exact `.tachibk` file used for that restore test byte-for-byte: the
 * decision's own `created_at` (2026-08-26T16:15:07Z, read from the live device's pre-restore DB
 * pull) postdates that specific backup's capture (2026-08-26 10:57 local / ~15:57Z, ~18 minutes
 * earlier) -- the backup could not possibly have contained a decision that did not exist yet. Not a
 * restore-path defect, not a creation-path defect, not a category-selection exclusion (cross-source
 * links used the identical `tasteProfile` option gate and restored 1,829/1,829 in that same test).
 * The tests below prove the path is sound going forward, independent of that one historical timing
 * artifact.
 */
class TasteBackupEndToEndRoundTripTest {

    private class Repositories(
        val handler: AndroidDatabaseHandler,
        val taste: TasteRepositoryImpl,
        val manga: MangaRepositoryImpl,
        val bridge: AlternateSourceBridgeRepositoryImpl,
        val tracker: LocalTrackerRepositoryImpl,
    )

    private fun freshRepositories(): Repositories {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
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
        return Repositories(
            handler = handler,
            taste = TasteRepositoryImpl(handler),
            manga = MangaRepositoryImpl(handler),
            bridge = AlternateSourceBridgeRepositoryImpl(handler),
            tracker = LocalTrackerRepositoryImpl(handler),
        )
    }

    private fun freshTasteRepository(): TasteRepositoryImpl = freshRepositories().taste

    private fun creator(
        tasteRepository: TasteRepository,
        bridgeRepository: AlternateSourceBridgeRepository = mockk(relaxed = true),
    ) = TasteBackupCreator(
        tasteRepository = tasteRepository,
        alternateSourceBridgeRepository = bridgeRepository,
        getMangaTaste = GetMangaTaste(tasteRepository),
        getTagTaste = mockk(relaxed = true),
        getTagAliases = mockk(relaxed = true),
        getDisabledSources = mockk(relaxed = true),
        getCrossSourceMangaLinks = GetCrossSourceMangaLinks(tasteRepository),
        getCrossSourceGroupPrimary = GetCrossSourceGroupPrimary(tasteRepository),
        getMangaSourceQualitySignals = mockk(relaxed = true),
        sourcePreferences = mockk<SourcePreferences>(relaxed = true),
    )

    private fun restorer(
        tasteRepository: TasteRepository,
        mangaRepository: MangaRepository = mockk(relaxed = true),
        bridgeRepository: AlternateSourceBridgeRepository = mockk(relaxed = true),
    ) = TasteRestorer(
        tasteRepository = tasteRepository,
        alternateSourceBridgeRepository = bridgeRepository,
        mangaRepository = mangaRepository,
        getManga = GetManga(mangaRepository),
        getMangaTaste = GetMangaTaste(tasteRepository),
        getTagTaste = mockk(relaxed = true),
        getTagAliases = mockk(relaxed = true),
        getDisabledSources = mockk(relaxed = true),
        setSourceEnabled = mockk(relaxed = true),
        upsertTagAlias = mockk(relaxed = true),
        getCrossSourceMangaLinks = GetCrossSourceMangaLinks(tasteRepository),
        upsertCrossSourceMangaLinks = tachiyomi.domain.taste.interactor.UpsertCrossSourceMangaLinks(tasteRepository),
        getCrossSourceGroupPrimary = GetCrossSourceGroupPrimary(tasteRepository),
        getMangaSourceQualitySignals = mockk(relaxed = true),
        upsertMangaSourceQualitySignal = mockk(relaxed = true),
        sourcePreferences = mockk(relaxed = true),
    )

    /** Real protobuf wire round trip -- proves the wire format itself, not merely object equality. */
    private fun roundTripThroughWire(backup: Backup): Backup {
        val bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), backup)
        return ProtoBuf.decodeFromByteArray(Backup.serializer(), bytes)
    }

    @Test
    fun `an identity decision survives real creation, real wire encode-decode, and real restore, with no local manga row needed`() = runTest {
        val sourceRepo = freshTasteRepository()
        val now = System.currentTimeMillis()
        val left = CrossSourceRecordKey(10L, "/left")
        val right = CrossSourceRecordKey(20L, "/right")
        sourceRepo.upsertCrossSourceIdentityDecisions(
            listOf(
                CrossSourceIdentityDecision(
                    pair = CrossSourceIdentityDecisionPolicy.canonicalPair(left, right),
                    decision = CrossSourceIdentityDecisionValue.USER_CONFIRMED,
                    decisionVersion = CrossSourceIdentityDecisionPolicy.CURRENT_DECISION_VERSION,
                    evidenceVersion = CrossSourceIdentityDecisionPolicy.CURRENT_EVIDENCE_VERSION,
                    reasonCodes = setOf(CrossSourceIdentityReasonCode.USER_CONFIRMATION),
                    reviewState = CrossSourceIdentityReviewState.CURRENT,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                ),
            ),
        )

        // Real creation, from the real (if in-memory) source database.
        val backupDecisions = creator(sourceRepo).backupCrossSourceIdentityDecisions()
        assertEquals(1, backupDecisions.size, "real BackupCreator logic must produce exactly the one decision seeded")

        // Real wire round trip.
        val decoded = roundTripThroughWire(Backup(backupManga = emptyList(), backupCrossSourceIdentityDecisions = backupDecisions))
        assertEquals(1, decoded.backupCrossSourceIdentityDecisions.size)

        // Real restore, against an INDEPENDENT target database -- no manga row for either side of
        // the pair exists here at all, proving identity decisions restore without requiring a local
        // library row (unlike manga_taste, which does).
        val targetRepo = freshTasteRepository()
        val errors = restorer(targetRepo).restoreTasteProfileBundle(
            backupMangaTastes = emptyList(),
            backupTagTastes = emptyList(),
            backupTagAliases = emptyList(),
            backupDisabledSources = emptyList(),
            backupCrossSourceMangaLinks = emptyList(),
            backupCrossSourceGroupPrimaries = emptyList(),
            backupCrossSourceIdentityDecisions = decoded.backupCrossSourceIdentityDecisions,
            backupAlternateSourceBridges = emptyList(),
            backupAlternateSourceBridgeMappings = emptyList(),
            backupMangaSourceQualitySignals = emptyList(),
            backupSeenMangaKeys = emptyList(),
            backupSavedFocusModes = emptyList(),
        )

        assertTrue(errors.isEmpty(), "expected a clean restore, got: $errors")
        val restored = targetRepo.getAllCrossSourceIdentityDecisions()
        assertEquals(1, restored.size, "the identity decision must survive the complete create-encode-decode-restore path")
        assertEquals(CrossSourceIdentityDecisionValue.USER_CONFIRMED, restored.single().decision)
        assertEquals(CrossSourceIdentityReviewState.CURRENT, restored.single().reviewState)
    }

    @Test
    fun `ratings, links, a primary, and an identity decision for the same group all round trip together`() = runTest {
        val sourceRepo = freshTasteRepository()
        val now = System.currentTimeMillis()
        val a = CrossSourceRecordKey(1L, "/a")
        val b = CrossSourceRecordKey(2L, "/b")
        val groupId = "group-e2e"

        // KMK: manga_taste's primary key is mangaId -- both rows MUST use distinct fixture ids here
        // (they never correspond to real local rows in the SOURCE db either) or the second upsert
        // silently overwrites the first as a same-row collision.
        sourceRepo.upsertMangaTaste(MangaTaste(mangaId = 501, source = a.source, url = a.url, title = "Alpha", rating = MangaRating.LOVE.value, createdAt = now, updatedAt = now))
        sourceRepo.upsertMangaTaste(MangaTaste(mangaId = 502, source = b.source, url = b.url, title = "Alpha Alt", rating = MangaRating.LOVE.value, createdAt = now, updatedAt = now))
        sourceRepo.upsertCrossSourceMangaLinks(
            listOf(
                CrossSourceMangaLink(source = a.source, url = a.url, groupId = groupId, title = "Alpha", createdAt = now, updatedAt = now),
                CrossSourceMangaLink(source = b.source, url = b.url, groupId = groupId, title = "Alpha Alt", createdAt = now, updatedAt = now),
            ),
        )
        sourceRepo.upsertCrossSourceGroupPrimary(CrossSourceGroupPrimary(groupId = groupId, source = a.source, url = a.url, updatedAt = now))
        sourceRepo.upsertCrossSourceIdentityDecisions(
            listOf(
                CrossSourceIdentityDecision(
                    pair = CrossSourceIdentityDecisionPolicy.canonicalPair(a, b),
                    decision = CrossSourceIdentityDecisionValue.USER_CONFIRMED,
                    decisionVersion = CrossSourceIdentityDecisionPolicy.CURRENT_DECISION_VERSION,
                    evidenceVersion = CrossSourceIdentityDecisionPolicy.CURRENT_EVIDENCE_VERSION,
                    reasonCodes = setOf(CrossSourceIdentityReasonCode.USER_CONFIRMATION),
                    reviewState = CrossSourceIdentityReviewState.CURRENT,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                ),
            ),
        )

        val c = creator(sourceRepo)
        val backup = Backup(
            backupManga = emptyList(),
            backupMangaTastes = c.backupMangaTastes(),
            backupCrossSourceMangaLinks = c.backupCrossSourceMangaLinks(),
            backupCrossSourceGroupPrimaries = c.backupCrossSourceGroupPrimaries(),
            backupCrossSourceIdentityDecisions = c.backupCrossSourceIdentityDecisions(),
        )
        assertEquals(2, backup.backupMangaTastes.size)
        assertEquals(2, backup.backupCrossSourceMangaLinks.size)
        assertEquals(1, backup.backupCrossSourceGroupPrimaries.size)
        assertEquals(1, backup.backupCrossSourceIdentityDecisions.size)

        val decoded = roundTripThroughWire(backup)

        // Target device already has both sides of the pair as real local manga rows (e.g. both
        // extensions installed and both manga already known locally) -- this exercises the
        // resolves-by-(source,url) manga_taste path for real, alongside the manga-row-independent
        // relationship tables, so the FULL graph restores with zero errors, not just the relationship
        // tables in isolation.
        val target = freshRepositories()
        target.manga.insertNetworkManga(
            listOf(
                Manga.create().copy(source = a.source, url = a.url, ogTitle = "Alpha", favorite = false, initialized = true),
                Manga.create().copy(source = b.source, url = b.url, ogTitle = "Alpha Alt", favorite = false, initialized = true),
            ),
            updateInfo = false,
        )
        val errors = restorer(target.taste, target.manga).restoreTasteProfileBundle(
            backupMangaTastes = decoded.backupMangaTastes,
            backupTagTastes = emptyList(),
            backupTagAliases = emptyList(),
            backupDisabledSources = emptyList(),
            backupCrossSourceMangaLinks = decoded.backupCrossSourceMangaLinks,
            backupCrossSourceGroupPrimaries = decoded.backupCrossSourceGroupPrimaries,
            backupCrossSourceIdentityDecisions = decoded.backupCrossSourceIdentityDecisions,
            backupAlternateSourceBridges = emptyList(),
            backupAlternateSourceBridgeMappings = emptyList(),
            backupMangaSourceQualitySignals = emptyList(),
            backupSeenMangaKeys = emptyList(),
            backupSavedFocusModes = emptyList(),
        )

        assertTrue(errors.isEmpty(), "expected a fully clean restore of the whole relationship graph, got: $errors")
        assertEquals(2, target.taste.getAllMangaTastes().size)
        assertEquals(2, target.taste.getAllCrossSourceMangaLinks().size)
        assertEquals(1, target.taste.getAllCrossSourceGroupPrimaries().size)
        assertEquals(1, target.taste.getAllCrossSourceIdentityDecisions().size)
    }

    private fun backupCreator(source: Repositories, taste: TasteRepository = source.taste) = BackupCreator(
        context = mockk(),
        isAutoBackup = false,
        parser = ProtoBuf,
        getFavorites = mockk(),
        backupPreferences = mockk(),
        mangaRepository = source.manga,
        categoriesBackupCreator = mockk(),
        mangaBackupCreator = mockk(),
        preferenceBackupCreator = mockk(),
        extensionStoresBackupCreator = mockk(),
        sourcesBackupCreator = mockk(),
        feedBackupCreator = mockk(),
        tasteBackupCreator = creator(taste, source.bridge),
        localTrackerBackupCreator = LocalTrackerBackupCreator(source.tracker),
        savedSearchBackupCreator = mockk(),
        getMergedManga = mockk(),
    )

    @Test
    fun `local tracking opt-in captures exclusions even without tracked works`() = runTest {
        val source = freshRepositories()
        assertTrue(source.tracker.untrackSource(1L, "/excluded", "former"))
        val creator = backupCreator(source)
        val enabled = creator.captureGroupTracking(BackupOptions(tasteProfile = false, localTracker = true))
        val disabled = creator.captureGroupTracking(BackupOptions(tasteProfile = true, localTracker = false))

        assertTrue(enabled.works.isEmpty())
        assertEquals(listOf(1L to "/excluded"), enabled.exclusions.map { it.source to it.url })
        assertTrue(disabled.exclusions.isEmpty())
    }

    private suspend fun restoreIntoEmpty(archive: Backup): Repositories {
        val decoded = roundTripThroughWire(archive)
        val target = freshRepositories()
        assertTrue(target.manga.getFavorites().isEmpty())
        val restoreTaste = restorer(target.taste, target.manga)
        assertTrue(restoreTaste.restoreCrossSourceMangaLinks(decoded.backupCrossSourceMangaLinks).isEmpty())
        assertTrue(restoreTaste.restoreCrossSourceGroupPrimaries(decoded.backupCrossSourceGroupPrimaries).isEmpty())
        assertTrue(restoreTaste.restoreCrossSourceIdentityDecisions(decoded.backupCrossSourceIdentityDecisions).isEmpty())
        assertTrue(LocalTrackerBackupRestorer(target.tracker).restore(decoded.backupLocalTrackedWorks).isEmpty())
        assertTrue(target.manga.getFavorites().isEmpty())
        return target
    }

    private fun archive(capture: BackupCreator.GroupTrackingBackup) = Backup(
        backupManga = emptyList(),
        backupCrossSourceMangaLinks = capture.links,
        backupCrossSourceGroupPrimaries = capture.primaries,
        backupCrossSourceIdentityDecisions = capture.decisions,
        backupLocalTrackedWorks = capture.works,
    )

    @Test
    fun `combined backup cannot resurrect a group member across a leave`() = runTest {
        val a = CrossSourceRecordKey(1L, "/a")
        val b = CrossSourceRecordKey(2L, "/b")
        val group = "pair"
        val workId = "shared-work"
        val joinedAt = 1_000L
        val leftAt = 2_000L
        val decision = CrossSourceIdentityDecisionPolicy.userDecision(
            CrossSourceIdentityDecisionPolicy.canonicalPair(a, b),
            CrossSourceIdentityDecisionValue.USER_CONFIRMED,
            null,
            joinedAt,
        )
        val both = BackupOptions(tasteProfile = true, localTracker = true)

        suspend fun seed(source: Repositories) {
            source.taste.upsertCrossSourceMangaLinks(
                listOf(a, b).map { CrossSourceMangaLink(it.source, it.url, group, it.url, joinedAt, joinedAt) },
            )
            source.taste.upsertCrossSourceGroupPrimary(CrossSourceGroupPrimary(group, b.source, b.url, joinedAt))
            source.taste.upsertCrossSourceIdentityDecisions(listOf(decision))
            source.tracker.upsertWork(
                LocalTrackedWork(
                    id = workId,
                    title = "Pair",
                    normalizedTitle = "pair",
                    status = LocalTrackedWorkStatus.READING,
                    lastChapterSource = null,
                    lastChapterNumber = null,
                    lastChapterUrl = null,
                    lastChapterLabel = null,
                    lastProgressAt = null,
                    createdAt = joinedAt,
                    updatedAt = joinedAt,
                ),
            )
            for (version in listOf(a, b)) {
                source.tracker.upsertSource(
                    LocalTrackedWorkSource(
                        workId,
                        version.source,
                        version.url,
                        version.url,
                        100,
                        LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                        createdAt = joinedAt,
                        updatedAt = joinedAt,
                    ),
                )
                source.tracker.upsertSourceProgress(
                    LocalTrackedWorkSourceProgress(
                        workId,
                        version.source,
                        version.url,
                        2.5,
                        "/chapter",
                        "Chapter 2.5",
                        joinedAt,
                        updatedAt = joinedAt,
                    ),
                )
            }
        }

        suspend fun leave(source: Repositories, onEntry: () -> Unit = {}) {
            // Same locked two-commit ordering as LinkGroupManagementScreenModel.commit.
            GroupTrackingMembershipCoordinator.withMembershipLock {
                onEntry()
                source.tracker.separateSources(setOf(b.source to b.url), leftAt)
                source.taste.restoreCrossSourceGroupState(
                    emptyList(),
                    listOf(b.source to b.url),
                    listOf(CrossSourceGroupPrimary(group, a.source, a.url, leftAt)),
                    emptyList(),
                )
            }
            // Group-generated identity confirmation is taken back as a separate committed phase.
            assertTrue(
                source.taste.replaceCrossSourceIdentityDecision(
                    decision,
                    CrossSourceIdentityDecisionPolicy.clearedDecision(decision, leftAt),
                ),
            )
        }

        val oldSource = freshRepositories()
        seed(oldSource)
        val oldCreator = backupCreator(oldSource)
        val oldLinks = oldCreator.backupCrossSourceMangaLinks(both)
        leave(oldSource)
        // Reproduce the old BackupCreator field order with the real field readers.
        val mixed = restoreIntoEmpty(
            Backup(
                backupManga = emptyList(),
                backupCrossSourceMangaLinks = oldLinks,
                backupCrossSourceGroupPrimaries = oldCreator.backupCrossSourceGroupPrimaries(both),
                backupCrossSourceIdentityDecisions = oldCreator.backupCrossSourceIdentityDecisions(both),
                backupLocalTrackedWorks = oldCreator.backupLocalTrackedWorks(both),
            ),
        )
        assertEquals(null, oldSource.taste.getCrossSourceMangaLinkBySourceUrl(b.source, b.url))
        assertEquals(group, mixed.taste.getCrossSourceMangaLinkBySourceUrl(b.source, b.url)?.groupId)
        assertEquals(a.source, mixed.taste.getCrossSourceGroupPrimary(group)?.source)
        val mixedOwner = requireNotNull(mixed.tracker.getWorkIdBySourceUrl(b.source, b.url))
        assertTrue(mixedOwner != workId)
        assertEquals(2.5, mixed.tracker.getSourceProgress(mixedOwner, b.source, b.url)?.chapterNumber)

        val source = freshRepositories()
        seed(source)
        var pendingLeave: Job? = null
        var enteredLeave = false
        val observed = object : TasteRepository by source.taste {
            override suspend fun getAllCrossSourceMangaLinks(): List<CrossSourceMangaLink> {
                val rows = source.taste.getAllCrossSourceMangaLinks()
                if (pendingLeave == null) {
                    pendingLeave = launch(start = CoroutineStart.UNDISPATCHED) { leave(source) { enteredLeave = true } }
                    assertTrue(!enteredLeave, "leave entered between the first field read and snapshot completion")
                }
                return rows
            }
        }
        val fixedCreator = backupCreator(source, observed)
        val captured = fixedCreator.captureGroupTracking(both)
        requireNotNull(pendingLeave).join()
        assertTrue(enteredLeave)
        val beforeLeave = restoreIntoEmpty(archive(captured))
        assertEquals(group, beforeLeave.taste.getCrossSourceMangaLinkBySourceUrl(b.source, b.url)?.groupId)
        assertEquals(b.source, beforeLeave.taste.getCrossSourceGroupPrimary(group)?.source)
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(beforeLeave.taste.getCrossSourceIdentityDecision(decision.pair)))
        assertEquals(workId, beforeLeave.tracker.getWorkIdBySourceUrl(b.source, b.url))
        assertEquals(2.5, beforeLeave.tracker.getSourceProgress(workId, b.source, b.url)?.chapterNumber)

        val after = fixedCreator.captureGroupTracking(both)
        val afterLeave = restoreIntoEmpty(archive(after))
        assertEquals(null, afterLeave.taste.getCrossSourceMangaLinkBySourceUrl(b.source, b.url))
        assertEquals(a.source, afterLeave.taste.getCrossSourceGroupPrimary(group)?.source)
        assertTrue(!CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(afterLeave.taste.getCrossSourceIdentityDecision(decision.pair)))
        assertEquals(source.tracker.getWorkIdBySourceUrl(b.source, b.url), afterLeave.tracker.getWorkIdBySourceUrl(b.source, b.url))
        assertTrue(afterLeave.tracker.getWorkIdBySourceUrl(b.source, b.url) != workId)

        val tasteOnly = fixedCreator.captureGroupTracking(both.copy(localTracker = false))
        val trackerOnly = fixedCreator.captureGroupTracking(both.copy(tasteProfile = false))
        assertEquals(after.links, tasteOnly.links)
        assertEquals(after.primaries, tasteOnly.primaries)
        assertEquals(after.decisions, tasteOnly.decisions)
        assertTrue(tasteOnly.works.isEmpty())
        assertEquals(after.works, trackerOnly.works)
        assertTrue(trackerOnly.links.isEmpty() && trackerOnly.primaries.isEmpty() && trackerOnly.decisions.isEmpty())

        // Now run the real leave route and pause after membership was saved, just before its
        // ownership-checked identity write. A second former peer has an independent confirmation.
        val leaveSource = freshRepositories()
        seed(leaveSource)
        val c = CrossSourceRecordKey(3L, "/c")
        val independent = CrossSourceIdentityDecisionPolicy.userDecision(
            CrossSourceIdentityDecisionPolicy.canonicalPair(b, c),
            CrossSourceIdentityDecisionValue.USER_CONFIRMED,
            null,
            joinedAt,
        )
        leaveSource.taste.upsertCrossSourceMangaLinks(listOf(CrossSourceMangaLink(c.source, c.url, group, c.url, joinedAt, joinedAt)))
        leaveSource.taste.upsertCrossSourceIdentityDecisions(listOf(independent))
        val cleanupEntered = CompletableDeferred<Unit>()
        val releaseCleanup = CompletableDeferred<Unit>()
        var captureEntered = false
        val pausedIdentity = object : TasteRepository by leaveSource.taste {
            override suspend fun replaceCrossSourceIdentityDecisions(replacements: List<CrossSourceIdentityReplacement>): Boolean {
                cleanupEntered.complete(Unit)
                releaseCleanup.await()
                return leaveSource.taste.replaceCrossSourceIdentityDecisions(replacements)
            }

            override suspend fun getAllCrossSourceMangaLinks(): List<CrossSourceMangaLink> {
                captureEntered = true
                return leaveSource.taste.getAllCrossSourceMangaLinks()
            }
        }
        val decisions = GetCrossSourceIdentityDecisions(leaveSource.taste)
        val controller = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(pausedIdentity)) { leftAt }
        val preferences = FakePreferenceStore()
        val confirmations = GroupJoinConfirmations(preferences, decisions, controller)
        confirmations.recordWritten(listOf(decision), actionId = "join")
        val links = GetCrossSourceMangaLinks(leaveSource.taste)
        val primaries = GetCrossSourceGroupPrimary(leaveSource.taste)
        val restoreGroup = RestoreCrossSourceGroupState(leaveSource.taste)
        val synchronizer = lazy { mockk<ConfirmedGroupJoinSynchronizer>() }
        val lifecycle = GroupTrackingLifecycle(links, primaries, synchronizer, lazy { leaveSource.tracker }) { leftAt }
        val result = CompletableDeferred<LinkGroupMutationResult>()
        val priorIdentityJournalIds = CrossSourceIdentityUndoJournal.snapshot().map { it.id }.toSet()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = LinkGroupManagementScreenModel(
                getCrossSourceMangaLinks = links,
                mangaRepository = leaveSource.manga,
                sourceManager = mockk(relaxed = true),
                getCrossSourceGroupPrimary = primaries,
                restoreCrossSourceGroupState = restoreGroup,
                groupUndoService = GroupUndoService(links, primaries, restoreGroup, inTransaction = { it() }),
                joinSynchronizer = synchronizer,
                groupConfirmations = lazy { confirmations },
                sourcePreferences = lazy { SourcePreferences(preferences) },
                trackingLifecycle = lazy { lifecycle },
            )
            model.ungroupMember(b.source, b.url, group) { result.complete(it) }
            cleanupEntered.await()
            val capture = try {
                assertEquals(null, leaveSource.taste.getCrossSourceMangaLinkBySourceUrl(b.source, b.url))
                assertTrue(leaveSource.tracker.getWorkIdBySourceUrl(b.source, b.url) != workId)
                assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decisions.await(decision.pair)))

                val pending = async(start = CoroutineStart.UNDISPATCHED) {
                    backupCreator(leaveSource, pausedIdentity).captureGroupTracking(both)
                }
                pending to captureEntered
            } finally {
                releaseCleanup.complete(Unit)
            }
            val saved = result.await()
            assertTrue(saved.succeeded)
            val capturedAfterCleanup = capture.first.await()
            assertFalse(capture.second, "backup started reading during leave identity cleanup")
            val restored = restoreIntoEmpty(archive(capturedAfterCleanup))
            assertTrue(captureEntered)
            assertEquals(null, restored.taste.getCrossSourceMangaLinkBySourceUrl(b.source, b.url))
            assertTrue(restored.tracker.getWorkIdBySourceUrl(b.source, b.url) != workId)
            val authorization = CrossSourceIdentityAuthorizationResolver(GetCrossSourceIdentityDecisions(restored.taste))
            assertFalse(authorization.isConfirmed(a.source, a.url, b.source, b.url))
            assertTrue(authorization.isConfirmed(b.source, b.url, c.source, c.url))
            assertEquals(independent, restored.taste.getCrossSourceIdentityDecision(independent.pair))
        } finally {
            releaseCleanup.complete(Unit)
            if (result.isCompleted) result.await().undoEntryId?.let(GroupUndoJournal::removeById)
            CrossSourceIdentityUndoJournal.snapshot().filterNot { it.id in priorIdentityJournalIds }
                .forEach { CrossSourceIdentityUndoJournal.removeById(it.id) }
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `undo move backup captures restored membership and identity before sharing`() = runTest {
        val source = freshRepositories()
        val a = CrossSourceRecordKey(1L, "/a")
        val b = CrossSourceRecordKey(2L, "/b")
        val c = CrossSourceRecordKey(3L, "/c")
        val independentPeer = CrossSourceRecordKey(4L, "/independent")
        val origin = "origin"
        val destination = "destination"
        val beforeMove = 1_000L
        val movedAt = 2_000L
        val undoneAt = 3_000L
        val aLink = CrossSourceMangaLink(a.source, a.url, origin, "A", beforeMove, beforeMove)
        val priorBLink = CrossSourceMangaLink(b.source, b.url, origin, "B", beforeMove, beforeMove)
        val movedBLink = priorBLink.copy(groupId = destination, updatedAt = movedAt)
        val cLink = CrossSourceMangaLink(c.source, c.url, destination, "C", beforeMove, beforeMove)
        val priorOriginPrimary = CrossSourceGroupPrimary(origin, b.source, b.url, beforeMove)
        val movedOriginPrimary = CrossSourceGroupPrimary(origin, a.source, a.url, movedAt)
        val destinationPrimary = CrossSourceGroupPrimary(destination, c.source, c.url, beforeMove)
        val bKey = RatedLinkKey(b.source, b.url)
        val entry = GroupJournalEntry(
            id = GroupJournalEntry.newId(),
            timestamp = movedAt,
            actionType = GroupJournalActionType.MOVE_MEMBER,
            touchedKeys = setOf(bKey),
            previousLinks = mapOf(bKey to GroupLinkSnapshot.from(priorBLink)),
            expectedPostLinks = mapOf(bKey to GroupLinkSnapshot.from(movedBLink)),
            touchedGroupIds = setOf(origin),
            previousPrimaries = mapOf(origin to GroupPrimarySnapshot.from(priorOriginPrimary)),
            expectedPostPrimaries = mapOf(origin to GroupPrimarySnapshot.from(movedOriginPrimary)),
        )

        fun confirmed(peer: CrossSourceRecordKey, at: Long) = CrossSourceIdentityDecisionPolicy.userDecision(
            CrossSourceIdentityDecisionPolicy.canonicalPair(b, peer),
            CrossSourceIdentityDecisionValue.USER_CONFIRMED,
            null,
            at,
        )

        val prior = confirmed(a, beforeMove)
        val moved = confirmed(c, movedAt)
        val independent = confirmed(independentPeer, beforeMove)
        val links = GetCrossSourceMangaLinks(source.taste)
        val primaries = GetCrossSourceGroupPrimary(source.taste)
        val decisions = GetCrossSourceIdentityDecisions(source.taste)
        val replace = ReplaceCrossSourceIdentityDecisions(source.taste)
        val preferences = FakePreferenceStore()
        val moveConfirmations = GroupJoinConfirmations(preferences, decisions, CrossSourceIdentityDecisionController(decisions, replace) { movedAt })
        val undoConfirmations = GroupJoinConfirmations(preferences, decisions, CrossSourceIdentityDecisionController(decisions, replace) { undoneAt })
        val sharingEntered = CompletableDeferred<Unit>()
        val releaseSharing = CompletableDeferred<Unit>()
        val synchronizer = mockk<ConfirmedGroupJoinSynchronizer>()
        coEvery { synchronizer.resumeUndo(origin, any(), any(), any()) } coAnswers {
            sharingEntered.complete(Unit)
            releaseSharing.await()
            ConfirmedGroupJoinSynchronizer.JoinOutcome(sharingComplete = true)
        }
        val lifecycle = GroupTrackingLifecycle(links, primaries, lazy { synchronizer }, lazy { source.tracker }) { undoneAt }
        val capture = CompletableDeferred<BackupCreator.GroupTrackingBackup>()
        val service = GroupUndoService(links, primaries, RestoreCrossSourceGroupState(source.taste), inTransaction = { block ->
            val committed = source.handler.await(inTransaction = true) { block() }
            if (committed) {
                // Queue capture after the real DB commit, while the Undo still owns the membership lock.
                launch(start = CoroutineStart.UNDISPATCHED) {
                    capture.complete(backupCreator(source).captureGroupTracking(BackupOptions(tasteProfile = true, localTracker = true)))
                }
                assertFalse(capture.isCompleted)
            }
            committed
        })
        val priorIdentityJournalIds = CrossSourceIdentityUndoJournal.snapshot().map { it.id }.toSet()
        try {
            source.taste.upsertCrossSourceMangaLinks(listOf(aLink, movedBLink, cLink))
            source.taste.upsertCrossSourceGroupPrimary(movedOriginPrimary)
            source.taste.upsertCrossSourceGroupPrimary(destinationPrimary)
            source.taste.upsertCrossSourceIdentityDecisions(listOf(prior, independent))
            moveConfirmations.recordWritten(listOf(prior), actionId = "origin-join")
            assertEquals(listOf(prior.pair), moveConfirmations.reverseBetween(b, listOf(a), entry.id))
            source.taste.upsertCrossSourceIdentityDecisions(listOf(moved))
            moveConfirmations.recordWritten(listOf(moved), actionId = entry.id)
            for (work in listOf(origin, destination)) {
                source.tracker.upsertWork(
                    LocalTrackedWork(
                        id = work,
                        title = work,
                        normalizedTitle = work,
                        status = LocalTrackedWorkStatus.READING,
                        lastChapterSource = null,
                        lastChapterNumber = null,
                        lastChapterUrl = null,
                        lastChapterLabel = null,
                        lastProgressAt = null,
                        createdAt = beforeMove,
                        updatedAt = movedAt,
                    ),
                )
            }
            val progress = mapOf(a to 1.0, b to 2.5, c to 4.0)
            for ((version, chapter) in progress) {
                val work = if (version == a) origin else destination
                source.tracker.upsertSource(
                    LocalTrackedWorkSource(
                        work,
                        version.source,
                        version.url,
                        version.url,
                        100,
                        LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                        createdAt = beforeMove,
                        updatedAt = movedAt,
                    ),
                )
                source.tracker.upsertSourceProgress(
                    LocalTrackedWorkSourceProgress(work, version.source, version.url, chapter, "/chapter", "Chapter $chapter", movedAt, updatedAt = movedAt),
                )
            }
            GroupUndoJournal.record(entry)

            val undo = async { lifecycle.undo(entry.id, service, undoConfirmations) }
            try {
                sharingEntered.await()
                // Capture and restore while resumable sharing is paused.
                val restored = restoreIntoEmpty(archive(capture.await()))
                // Link creation time is assigned by restore and is not carried on the wire.
                assertEquals(
                    setOf(aLink, priorBLink, cLink).map { it.copy(createdAt = 0L) }.toSet(),
                    restored.taste.getAllCrossSourceMangaLinks().map { it.copy(createdAt = 0L) }.toSet(),
                )
                assertEquals(setOf(priorOriginPrimary, destinationPrimary), restored.taste.getAllCrossSourceGroupPrimaries().toSet())
                val authorization = CrossSourceIdentityAuthorizationResolver(GetCrossSourceIdentityDecisions(restored.taste))
                assertEquals(
                    listOf(true, false, true),
                    listOf(
                        authorization.isConfirmed(b.source, b.url, a.source, a.url),
                        authorization.isConfirmed(b.source, b.url, c.source, c.url),
                        authorization.isConfirmed(b.source, b.url, independentPeer.source, independentPeer.url),
                    ),
                    "Undo restored graph must authorize the prior pair, revoke the destination pair, and preserve the independent pair",
                )
                assertEquals(independent, restored.taste.getCrossSourceIdentityDecision(independent.pair))
                val bWork = checkNotNull(restored.tracker.getWorkIdBySourceUrl(b.source, b.url))
                assertEquals(3, setOf(origin, destination, bWork).size, "moved source remains split until sharing")
                for ((version, chapter) in progress) {
                    val work = when (version) {
                        a -> origin
                        b -> bWork
                        else -> destination
                    }
                    assertEquals(work, restored.tracker.getWorkIdBySourceUrl(version.source, version.url))
                    assertEquals(chapter, restored.tracker.getSourceProgress(work, version.source, version.url)?.chapterNumber)
                }
            } finally {
                releaseSharing.complete(Unit)
            }
            assertEquals(GroupUndoResult.RESTORED, undo.await().result)
        } finally {
            GroupUndoJournal.removeById(entry.id)
            CrossSourceIdentityUndoJournal.snapshot().filterNot { it.id in priorIdentityJournalIds }
                .forEach { CrossSourceIdentityUndoJournal.removeById(it.id) }
        }
    }

    @Test
    fun `populated alternate source route and chapter mapping survive creation wire and restore`() = runTest {
        val source = freshRepositories()
        val route = bridge(
            continuationUrl = "/chapter/next",
            returnAfterUrl = "/chapter/alternate",
            automaticReturn = true,
        )
        val mapping = bridgeMapping()
        source.bridge.upsert(AlternateSourceBridgeState(route, listOf(mapping)))

        val creator = creator(source.taste, source.bridge)
        val backup = Backup(
            backupManga = emptyList(),
            backupAlternateSourceBridges = creator.backupAlternateSourceBridges(),
            backupAlternateSourceBridgeMappings = creator.backupAlternateSourceBridgeMappings(),
        )
        assertEquals(1, backup.backupAlternateSourceBridges.size)
        assertEquals(1, backup.backupAlternateSourceBridgeMappings.size)
        val decoded = roundTripThroughWire(backup)

        val target = freshRepositories()
        val errors = restorer(target.taste, target.manga, target.bridge).restoreTasteProfileBundle(
            backupMangaTastes = emptyList(),
            backupTagTastes = emptyList(),
            backupTagAliases = emptyList(),
            backupDisabledSources = emptyList(),
            backupCrossSourceMangaLinks = emptyList(),
            backupCrossSourceGroupPrimaries = emptyList(),
            backupCrossSourceIdentityDecisions = emptyList(),
            backupAlternateSourceBridges = decoded.backupAlternateSourceBridges,
            backupAlternateSourceBridgeMappings = decoded.backupAlternateSourceBridgeMappings,
            backupMangaSourceQualitySignals = emptyList(),
            backupSeenMangaKeys = emptyList(),
            backupSavedFocusModes = emptyList(),
        )

        assertTrue(errors.isEmpty(), "expected a clean bridge restore, got: $errors")
        val restored = requireNotNull(target.bridge.get(route.key))
        assertEquals(route, restored.bridge)
        assertEquals(listOf(mapping), restored.mappings)
        assertEquals(
            AlternateSourceBridgeTargetResolution.Target(
                "/chapter/alternate",
                mapping.state,
                mapping.relation,
            ),
            AlternateSourceBridgePolicy.resolveAnchoredGapTarget(
                restored.bridge,
                restored.mappings,
                "/chapter/before",
                "/chapter/after",
            ),
        )
    }

    @Test
    fun `a real backup with an empty taste profile restores cleanly with zero errors and zero rows`() = runTest {
        val sourceRepo = freshTasteRepository()
        val c = creator(sourceRepo)
        val backup = Backup(
            backupManga = emptyList(),
            backupMangaTastes = c.backupMangaTastes(),
            backupCrossSourceMangaLinks = c.backupCrossSourceMangaLinks(),
            backupCrossSourceGroupPrimaries = c.backupCrossSourceGroupPrimaries(),
            backupCrossSourceIdentityDecisions = c.backupCrossSourceIdentityDecisions(),
        )
        val decoded = roundTripThroughWire(backup)

        val targetRepo = freshTasteRepository()
        val errors = restorer(targetRepo).restoreTasteProfileBundle(
            backupMangaTastes = decoded.backupMangaTastes,
            backupTagTastes = emptyList(),
            backupTagAliases = emptyList(),
            backupDisabledSources = emptyList(),
            backupCrossSourceMangaLinks = decoded.backupCrossSourceMangaLinks,
            backupCrossSourceGroupPrimaries = decoded.backupCrossSourceGroupPrimaries,
            backupCrossSourceIdentityDecisions = decoded.backupCrossSourceIdentityDecisions,
            backupAlternateSourceBridges = emptyList(),
            backupAlternateSourceBridgeMappings = emptyList(),
            backupMangaSourceQualitySignals = emptyList(),
            backupSeenMangaKeys = emptyList(),
            backupSavedFocusModes = emptyList(),
        )

        assertTrue(errors.isEmpty())
        assertTrue(targetRepo.getAllCrossSourceIdentityDecisions().isEmpty())
    }

    @Test
    fun `a tombstoned identity decision round trips its deletedAt and is not silently dropped by creation or decode`() = runTest {
        val sourceRepo = freshTasteRepository()
        val now = System.currentTimeMillis()
        val left = CrossSourceRecordKey(10L, "/left")
        val right = CrossSourceRecordKey(20L, "/right")
        sourceRepo.upsertCrossSourceIdentityDecisions(
            listOf(
                CrossSourceIdentityDecision(
                    pair = CrossSourceIdentityDecisionPolicy.canonicalPair(left, right),
                    decision = CrossSourceIdentityDecisionValue.USER_REJECTED,
                    decisionVersion = CrossSourceIdentityDecisionPolicy.CURRENT_DECISION_VERSION,
                    evidenceVersion = CrossSourceIdentityDecisionPolicy.CURRENT_EVIDENCE_VERSION,
                    reasonCodes = setOf(CrossSourceIdentityReasonCode.USER_CONFIRMATION),
                    reviewState = CrossSourceIdentityReviewState.CURRENT,
                    createdAt = now,
                    updatedAt = now + 1,
                    deletedAt = now + 1,
                ),
            ),
        )

        val backupDecisions = creator(sourceRepo).backupCrossSourceIdentityDecisions()
        assertEquals(1, backupDecisions.size, "a tombstoned row must still be captured by creation, not silently excluded")
        assertTrue(backupDecisions.single().deletedAt > 0L)

        val decoded = roundTripThroughWire(Backup(backupManga = emptyList(), backupCrossSourceIdentityDecisions = backupDecisions))
        assertEquals(1, decoded.backupCrossSourceIdentityDecisions.size)
        assertEquals(backupDecisions.single().deletedAt, decoded.backupCrossSourceIdentityDecisions.single().deletedAt)
    }
}
// KMK <--

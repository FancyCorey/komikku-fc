package eu.kanade.tachiyomi.ui.reader.bridge

import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.tachiyomi.data.download.DownloadManager
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.model.AlternateSourceBridge
import tachiyomi.domain.taste.model.AlternateSourceBridgeEvidenceState
import tachiyomi.domain.taste.model.AlternateSourceBridgeMapping
import tachiyomi.domain.taste.model.AlternateSourceBridgePolicy
import tachiyomi.domain.taste.model.AlternateSourceBridgeReviewState
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

class AlternateSourceReaderCandidateGatewayTest {

    @Test
    fun `ungrouped reader searches only on request and still requires confirmation`() = runTest {
        val reads = FakeCandidateReads().apply {
            context = context?.copy(following = null)
            live = listOf(AlternateSourceReaderLiveCandidateRead.Candidate(manga(LIVE_KEY, 44L, "Primary")))
        }
        val gateway = AlternateSourceReaderCandidateGateway(reads)
        val end = request().copy(followingPrimaryChapterId = null)
        assertTrue(gateway.discover(end, includeLiveSearch = false).candidates.isEmpty())
        assertEquals(0, reads.liveReadCount)
        val initial = gateway.discover(end, includeLiveSearch = false, searchIfEmpty = true)
        assertTrue(initial.searchedInstalledSources)
        val found = initial.candidates.single()
        assertEquals(LIVE_KEY, found.manga.recordKey())
        assertTrue(found.requiresPairConfirmation)
        assertEquals(1, reads.liveReadCount)
        reads.confirmed = listOf(CONFIRMED_KEY)
        val existing = gateway.discover(end, includeLiveSearch = false, searchIfEmpty = true)
        assertFalse(existing.searchedInstalledSources)
        assertFalse(existing.incomplete)
        assertTrue(existing.copy(unresolvedConfirmedCount = 1).incomplete)
        assertTrue(existing.copy(failedSourceCount = 1).incomplete)
        val known = existing.candidates.single()
        assertEquals(CONFIRMED_KEY, known.manga.recordKey())
        assertEquals(1, reads.liveReadCount)
    }

    @Test
    fun `live search result collector preserves callbacks arriving concurrently`() = runTest {
        val results = AlternateSourceReaderLiveCandidateResults()
        val writers = 8
        val resultsPerWriter = 1_000

        coroutineScope {
            repeat(writers) {
                launch(Dispatchers.Default) {
                    repeat(resultsPerWriter) {
                        results.add(AlternateSourceReaderLiveCandidateRead.SourceFailure)
                    }
                }
            }
        }

        assertEquals(writers * resultsPerWriter, results.snapshot().size)
    }

    @Test
    fun `known bridge is first and duplicate confirmed and live records are removed`() = runTest {
        val reads = FakeCandidateReads().apply {
            bridges = listOf(bridge(ALTERNATE_KEY))
            confirmed = listOf(ALTERNATE_KEY, CONFIRMED_KEY)
            live = listOf(
                AlternateSourceReaderLiveCandidateRead.Candidate(manga(ALTERNATE_KEY, 22L, "Duplicate")),
                AlternateSourceReaderLiveCandidateRead.Candidate(manga(LIVE_KEY, 44L, "Primary")),
            )
        }

        val result = AlternateSourceReaderCandidateGateway(reads).discover(request(), includeLiveSearch = true)

        assertEquals(listOf(ALTERNATE_KEY, CONFIRMED_KEY, LIVE_KEY), result.candidates.map { it.manga.recordKey() })
        assertEquals(
            listOf(
                AlternateSourceReaderCandidateOrigin.CURRENT_BRIDGE,
                AlternateSourceReaderCandidateOrigin.CONFIRMED_PAIR,
                AlternateSourceReaderCandidateOrigin.LIVE_SEARCH,
            ),
            result.candidates.map { it.origin },
        )
        assertEquals(0, result.failedSourceCount)
        assertEquals(1, reads.mappingReadCount)
    }

    @Test
    fun `reverse saved bridge from alternate origin discovers confirmed primary pair only`() = runTest {
        val reads = FakeCandidateReads().apply {
            context = AlternateSourceReaderCandidateContext(
                origin = manga(ALTERNATE_KEY, 22L, "Alternate"),
                preceding = chapter(201L, 22L, "/c/alternate-1"),
                following = chapter(202L, 22L, "/c/alternate-3"),
            )
            bridges = listOf(
                AlternateSourceBridge(
                    key = tachiyomi.domain.taste.model.AlternateSourceBridgeKey(PRIMARY_KEY, ALTERNATE_KEY),
                    version = AlternateSourceBridgePolicy.CURRENT_VERSION,
                    offsetMilli = 0,
                    offsetState = AlternateSourceBridgeEvidenceState.CONFIRMED,
                    reviewState = AlternateSourceBridgeReviewState.CURRENT,
                    createdAt = 1_000L,
                    updatedAt = 2_000L,
                ),
            )
            confirmed = listOf(PRIMARY_KEY)
        }

        val gateway = AlternateSourceReaderCandidateGateway(reads)
        val alternateOriginRequest = request(
            originKey = ALTERNATE_KEY,
            mangaId = 22L,
            chapterUrl = "/c/alternate-1",
            precedingChapterId = 201L,
            followingChapterId = 202L,
        )
        val result = gateway.discover(alternateOriginRequest, includeLiveSearch = false)

        assertEquals(listOf(PRIMARY_KEY), result.candidates.map { it.manga.recordKey() })
        assertEquals(AlternateSourceReaderCandidateOrigin.CURRENT_BRIDGE, result.candidates.single().origin)

        reads.confirmed = emptyList()
        assertTrue(gateway.discover(alternateOriginRequest, includeLiveSearch = false).candidates.isEmpty())
    }

    @Test
    fun `legacy group remains selectable but requires explicit pair confirmation`() = runTest {
        val reads = FakeCandidateReads().apply {
            links = listOf(
                link(PRIMARY_KEY, "group"),
                link(LEGACY_KEY, "group"),
            )
        }

        val candidate = AlternateSourceReaderCandidateGateway(reads)
            .discover(request(), includeLiveSearch = false)
            .candidates.single()

        assertEquals(AlternateSourceReaderCandidateOrigin.LEGACY_GROUP, candidate.origin)
        assertTrue(candidate.requiresPairConfirmation)
    }

    @Test
    fun `confirmed group does not require pair confirmation`() = runTest {
        val reads = FakeCandidateReads().apply {
            links = listOf(link(PRIMARY_KEY, "group"), link(CONFIRMED_KEY, "group"))
            confirmed = listOf(CONFIRMED_KEY)
        }

        val candidate = AlternateSourceReaderCandidateGateway(reads)
            .discover(request(), includeLiveSearch = false)
            .candidates.single()

        assertEquals(AlternateSourceReaderCandidateOrigin.CONFIRMED_PAIR, candidate.origin)
        assertFalse(candidate.requiresPairConfirmation)
    }

    @Test
    fun `live source failures preserve usable partial candidates`() = runTest {
        val reads = FakeCandidateReads().apply {
            live = listOf(
                AlternateSourceReaderLiveCandidateRead.SourceFailure,
                AlternateSourceReaderLiveCandidateRead.Candidate(manga(LIVE_KEY, 44L, "Primary")),
                AlternateSourceReaderLiveCandidateRead.SourceFailure,
            )
        }

        val result = AlternateSourceReaderCandidateGateway(reads).discover(request(), includeLiveSearch = true)

        assertEquals(1, result.candidates.size)
        assertEquals(2, result.failedSourceCount)
    }

    @Test
    fun `unrelated live search rows are withheld while search fallback remains available`() = runTest {
        val reads = FakeCandidateReads().apply {
            live = listOf(
                AlternateSourceReaderLiveCandidateRead.Candidate(manga(LIVE_KEY, 44L, "Cairo")),
                AlternateSourceReaderLiveCandidateRead.Candidate(manga(CONFIRMED_KEY, 33L, "Primary")),
            )
        }

        val result = AlternateSourceReaderCandidateGateway(reads).discover(request(), includeLiveSearch = true)

        assertEquals(listOf(CONFIRMED_KEY), result.candidates.map { it.manga.recordKey() })
    }

    @Test
    fun `invalid route context fails closed without reading candidate stores`() = runTest {
        val reads = FakeCandidateReads().apply { context = null }

        val result = AlternateSourceReaderCandidateGateway(reads).discover(request(), includeLiveSearch = true)

        assertTrue(result.candidates.isEmpty())
        assertEquals(0, reads.bridgeReadCount)
        assertEquals(0, reads.mappingReadCount)
        assertEquals(0, reads.liveReadCount)
    }

    @Test
    fun `usable versions come first, failing ones stay choices and missing extensions are only named`() = runTest {
        val reads = FakeCandidateReads().apply {
            links = listOf(link(PRIMARY_KEY, "group"), link(ALTERNATE_KEY, "group"), link(CONFIRMED_KEY, "group"), link(LEGACY_KEY, "group"))
            confirmed = listOf(ALTERNATE_KEY, CONFIRMED_KEY, NEVER_OPENED_KEY)
            notResponding = setOf(ALTERNATE_KEY.source)
            missingExtensions = setOf(LEGACY_KEY.source, NEVER_OPENED_KEY.source)
        }
        val gateway = AlternateSourceReaderCandidateGateway(reads)

        val mixed = gateway.discover(request(), includeLiveSearch = false)
        assertEquals(listOf(CONFIRMED_KEY, ALTERNATE_KEY), mixed.candidates.map { it.manga.recordKey() })
        assertEquals(
            listOf(AlternateSourceReaderAvailability.READY, AlternateSourceReaderAvailability.NOT_RESPONDING),
            mixed.candidates.map { it.availability },
        )
        assertEquals(setOf(LEGACY_KEY, NEVER_OPENED_KEY), mixed.missing.mapTo(mutableSetOf()) { it.record })
        assertEquals("Five", mixed.missing.first { it.record == LEGACY_KEY }.sourceLabel)
        assertFalse(mixed.incomplete, "a missing extension is not a failed lookup")

        // The extension is back: the saved version is a choice again, still under the same saved record.
        reads.missingExtensions = emptySet()
        reads.notResponding = emptySet()
        val recovered = gateway.discover(request(), includeLiveSearch = false)
        assertEquals(setOf(ALTERNATE_KEY, CONFIRMED_KEY, LEGACY_KEY), recovered.candidates.mapTo(mutableSetOf()) { it.manga.recordKey() })
        assertTrue(recovered.candidates.all { it.availability == AlternateSourceReaderAvailability.READY })
        assertTrue(recovered.missing.isEmpty())
        assertEquals(0, reads.liveReadCount)
        assertEquals(0, reads.chapterReadCount)
    }

    @Test
    fun `when every saved extension is missing nothing is searched until the reader asks`() = runTest {
        val reads = FakeCandidateReads().apply {
            context = context?.copy(following = null)
            confirmed = listOf(ALTERNATE_KEY, CONFIRMED_KEY)
            missingExtensions = setOf(ALTERNATE_KEY.source, CONFIRMED_KEY.source)
            live = listOf(AlternateSourceReaderLiveCandidateRead.Candidate(manga(LIVE_KEY, 44L, "Primary")))
        }
        val gateway = AlternateSourceReaderCandidateGateway(reads)
        val end = request().copy(followingPrimaryChapterId = null)

        val unavailable = gateway.discover(end, includeLiveSearch = false, searchIfEmpty = true)
        assertTrue(unavailable.candidates.isEmpty())
        assertEquals(2, unavailable.missing.size)
        assertFalse(unavailable.searchedInstalledSources)
        assertEquals(0, reads.liveReadCount)

        val searched = gateway.discover(end, includeLiveSearch = true)
        assertEquals(listOf(LIVE_KEY), searched.candidates.map { it.manga.recordKey() })
        assertEquals(1, reads.liveReadCount)
    }

    @Test
    fun `downloaded chapters keep a version without its extension usable`() = runTest {
        val reads = FakeCandidateReads().apply {
            confirmed = listOf(ALTERNATE_KEY, CONFIRMED_KEY)
            missingExtensions = setOf(ALTERNATE_KEY.source, CONFIRMED_KEY.source)
            downloaded = setOf(CONFIRMED_KEY)
        }

        val result = AlternateSourceReaderCandidateGateway(reads).discover(request(), includeLiveSearch = false)

        val offline = result.candidates.single()
        assertEquals(CONFIRMED_KEY, offline.manga.recordKey())
        assertEquals(AlternateSourceReaderAvailability.DOWNLOADED_ONLY, offline.availability)
        assertEquals(listOf(ALTERNATE_KEY), result.missing.map { it.record })
    }

    @Test
    fun `without its extension only the downloaded chapters of a version are listed`() = runTest {
        val saved = manga(CONFIRMED_KEY, 33L, "Confirmed")
        val chapters = listOf("/c/1", "/c/2", "/c/3").mapIndexed { index, url ->
            chapter(301L + index, saved.id, url).copy(name = "Chapter ${index + 1}", chapterNumber = index + 1.0)
        }
        val sources = mockk<SourceManager>()
        every { sources.get(any()) } returns null
        val downloads = mockk<DownloadManager> {
            every { getDownloadCount(saved) } returns 1
            every { isChapterDownloaded(any(), any(), any(), any(), any(), any(), any()) } answers { thirdArg<String>() == "/c/2" }
        }
        val byManga = mockk<GetChaptersByMangaId> { coEvery { await(saved.id, any()) } returns chapters }
        val sync = mockk<SyncChaptersWithSource>()
        val reads = DefaultAlternateSourceReaderCandidateReads(
            getManga = mockk(),
            getMangaByUrlAndSourceId = mockk(),
            getChapter = mockk(),
            getBridge = mockk(),
            getLinks = mockk(),
            getIdentityDecisions = mockk(),
            identityResolver = mockk(),
            sourcePreferences = mockk(relaxed = true),
            networkToLocalManga = mockk(),
            sourceManager = sources,
            syncChaptersWithSource = sync,
            downloadManager = downloads,
            getChaptersByMangaId = byManga,
            dispatcher = Dispatchers.Unconfined,
            scope = backgroundScope,
        )

        val offline = reads.chapters(saved) as AlternateSourceReaderChapterDiscovery.Available
        assertEquals(listOf("/c/2"), offline.chapters.map { it.url })
        assertTrue(offline.downloadedOnly)
        assertEquals(offline, reads.chaptersWithoutSaving(saved))
        verify { sync wasNot Called }

        every { downloads.getDownloadCount(saved) } returns 0
        assertEquals(AlternateSourceReaderChapterDiscovery.SourceUnavailable, reads.chapters(saved))
    }

    @Test
    fun `cancellation and fatal errors propagate unchanged`() {
        val cancellation = FakeCandidateReads().apply { bridgeFailure = CancellationException("cancel") }
        assertThrows(CancellationException::class.java) {
            runTest { AlternateSourceReaderCandidateGateway(cancellation).discover(request(), false) }
        }

        val fatal = FakeCandidateReads().apply { bridgeFailure = OutOfMemoryError("fatal") }
        assertThrows(OutOfMemoryError::class.java) {
            runTest { AlternateSourceReaderCandidateGateway(fatal).discover(request(), false) }
        }
    }

    @Test
    fun `chapter discovery is delegated without candidate preselection`() = runTest {
        val expected = AlternateSourceReaderChapterDiscovery.Available(
            listOf(AlternateSourceReaderChapterCandidate("/c/9", "Chapter 9", 9f, "Alpha")),
        )
        val reads = FakeCandidateReads().apply {
            confirmed = listOf(CONFIRMED_KEY)
            chapterResult = expected
        }
        val gateway = AlternateSourceReaderCandidateGateway(reads)
        val candidate = gateway.discover(request(), false).candidates.single()

        assertEquals(expected, gateway.chapters(candidate))
    }

    @Test
    fun `selected global search manga becomes an explicitly selectable candidate`() = runTest {
        val reads = FakeCandidateReads().apply { confirmed = listOf(CONFIRMED_KEY) }
        val candidate = AlternateSourceReaderCandidateGateway(reads)
            .candidateFromSelectedManga(request(), manga(CONFIRMED_KEY, 33L, "Confirmed"))

        assertEquals(AlternateSourceReaderCandidateOrigin.LIVE_SEARCH, candidate?.origin)
        assertFalse(candidate?.requiresPairConfirmation ?: true)
        assertEquals("Three", candidate?.sourceLabel)
    }

    private class FakeCandidateReads : AlternateSourceReaderCandidateReads {
        var context: AlternateSourceReaderCandidateContext? = AlternateSourceReaderCandidateContext(
            origin = manga(PRIMARY_KEY, 11L, "Primary"),
            preceding = chapter(101L, 11L, "/c/1"),
            following = chapter(102L, 11L, "/c/3"),
        )
        var bridges: List<AlternateSourceBridge> = emptyList()
        var mappings: List<AlternateSourceBridgeMapping> = emptyList()
        var links: List<CrossSourceMangaLink> = emptyList()
        var confirmed: List<CrossSourceRecordKey> = emptyList()
        var live: List<AlternateSourceReaderLiveCandidateRead> = emptyList()
        var sourceLabels: Map<Long, String> = mapOf(2L to "Two", 3L to "Three", 4L to "Four", 5L to "Five")
        var chapterResult: AlternateSourceReaderChapterDiscovery = AlternateSourceReaderChapterDiscovery.Empty
        var missingExtensions: Set<Long> = emptySet()
        var notResponding: Set<Long> = emptySet()
        var downloaded: Set<CrossSourceRecordKey> = emptySet()
        var chapterReadCount = 0
        var bridgeFailure: Throwable? = null
        var bridgeReadCount = 0
        var mappingReadCount = 0
        var liveReadCount = 0

        override suspend fun resolveContext(request: AlternateSourceReaderCandidateRequest): AlternateSourceReaderCandidateContext? {
            val resolved = context ?: return null
            val route = request.primaryRoute
            val origin = CrossSourceRecordKey(resolved.origin.source, resolved.origin.url)
            return resolved.takeIf {
                route.role == AlternateSourceReaderRouteRole.PRIMARY &&
                    route.record == origin &&
                    route.mangaId == resolved.origin.id &&
                    route.chapterId == request.precedingPrimaryChapterId &&
                    resolved.preceding.id == request.precedingPrimaryChapterId &&
                    resolved.preceding.url == route.chapterUrl &&
                    resolved.following?.id == request.followingPrimaryChapterId
            }
        }

        override suspend fun bridges(): List<AlternateSourceBridge> {
            bridgeReadCount++
            bridgeFailure?.let { throw it }
            return bridges
        }

        override suspend fun mappings(): List<AlternateSourceBridgeMapping> {
            mappingReadCount++
            return mappings
        }

        override suspend fun links() = links
        override suspend fun confirmedRecords(origin: CrossSourceRecordKey) = confirmed
        override suspend fun manga(record: CrossSourceRecordKey): Manga? = when (record) {
            PRIMARY_KEY -> manga(record, 11L, "Primary")
            ALTERNATE_KEY -> manga(record, 22L, "Alternate")
            CONFIRMED_KEY -> manga(record, 33L, "Confirmed")
            LEGACY_KEY -> manga(record, 55L, "Legacy")
            LIVE_KEY -> manga(record, 44L, "Live")
            else -> null
        }
        override suspend fun isConfirmed(origin: CrossSourceRecordKey, candidate: CrossSourceRecordKey) =
            candidate in confirmed
        override fun sourceLabel(sourceId: Long) = sourceLabels[sourceId]
        override fun isInstalled(sourceId: Long) = sourceId !in missingExtensions
        override fun isNotResponding(sourceId: Long) = sourceId in notResponding
        override suspend fun hasDownloads(manga: Manga) = manga.recordKey() in downloaded
        override suspend fun liveSearch(origin: Manga, otherVersions: List<Manga>): List<AlternateSourceReaderLiveCandidateRead> {
            liveReadCount++
            return live
        }
        override suspend fun chapters(manga: Manga) = chapterResult.also { chapterReadCount++ }
    }

    private companion object {
        val PRIMARY_KEY = CrossSourceRecordKey(1L, "/m/primary")
        val ALTERNATE_KEY = CrossSourceRecordKey(2L, "/m/alternate")
        val CONFIRMED_KEY = CrossSourceRecordKey(3L, "/m/confirmed")
        val LIVE_KEY = CrossSourceRecordKey(4L, "/m/live")
        val LEGACY_KEY = CrossSourceRecordKey(5L, "/m/legacy")

        /** Saved in the group, but never opened on this device, so it has no local manga. */
        val NEVER_OPENED_KEY = CrossSourceRecordKey(6L, "/m/never-opened")

        fun request(
            originKey: CrossSourceRecordKey = PRIMARY_KEY,
            mangaId: Long = 11L,
            chapterUrl: String = "/c/1",
            precedingChapterId: Long = 101L,
            followingChapterId: Long = 102L,
        ) = AlternateSourceReaderCandidateRequest(
            primaryRoute = AlternateSourceReaderRoute(
                role = AlternateSourceReaderRouteRole.PRIMARY,
                record = originKey,
                mangaId = mangaId,
                chapterUrl = chapterUrl,
                chapterId = precedingChapterId,
                pageIndex = 0,
            ),
            precedingPrimaryChapterId = precedingChapterId,
            followingPrimaryChapterId = followingChapterId,
        )

        fun manga(key: CrossSourceRecordKey, id: Long, title: String) = Manga.create().copy(
            id = id,
            source = key.source,
            url = key.url,
            ogTitle = title,
        )

        fun chapter(id: Long, mangaId: Long, url: String) = Chapter.create().copy(
            id = id,
            mangaId = mangaId,
            url = url,
            name = url,
        )

        fun bridge(alternate: CrossSourceRecordKey) = AlternateSourceBridge(
            key = tachiyomi.domain.taste.model.AlternateSourceBridgeKey(PRIMARY_KEY, alternate),
            version = AlternateSourceBridgePolicy.CURRENT_VERSION,
            offsetMilli = 0,
            offsetState = AlternateSourceBridgeEvidenceState.CONFIRMED,
            reviewState = AlternateSourceBridgeReviewState.CURRENT,
            createdAt = 1_000L,
            updatedAt = 2_000L,
        )

        fun link(key: CrossSourceRecordKey, group: String) = CrossSourceMangaLink(
            source = key.source,
            url = key.url,
            groupId = group,
            title = key.url,
            createdAt = 1_000L,
            updatedAt = 1_000L,
        )

        fun Manga.recordKey() = CrossSourceRecordKey(source, url)
    }
}

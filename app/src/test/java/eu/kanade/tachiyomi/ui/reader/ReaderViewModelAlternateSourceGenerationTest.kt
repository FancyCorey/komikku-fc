package eu.kanade.tachiyomi.ui.reader

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.hippo.unifile.UniFile
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.manga.interactor.SetMangaViewerFlags
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.interactor.GetIncognitoState
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.track.interactor.RecordLocalTrackedChapterProgress
import eu.kanade.domain.track.interactor.TrackChapter
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntimeFailure
import eu.kanade.tachiyomi.source.SourceRuntimeFailureKind
import eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderAheadPolicy
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderAheadState
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderLoadState
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderPhase
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderPresentation
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderRecoveryReason
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderRouteRole
import eu.kanade.tachiyomi.ui.reader.loader.DownloadPageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import exh.recs.matching.ConfirmedGroupLocalTrackingPropagator
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.SameMangaPreselectionMode
import exh.util.FakePreferenceStore
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.storage.UniFileTempFileManager
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryReadingMode
import tachiyomi.domain.category.model.chooseReadingMode
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.GetMergedChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.history.interactor.GetNextChapters
import tachiyomi.domain.history.interactor.UpsertHistory
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetCustomMangaInfo
import tachiyomi.domain.manga.interactor.GetFlatMetadataById
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.manga.interactor.GetMergedMangaById
import tachiyomi.domain.manga.interactor.GetMergedReferencesById
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetAlternateSourceBridge
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.ReplaceAlternateSourceBridge
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.SetMangaTasteBatch
import tachiyomi.domain.taste.model.AlternateSourceBridge
import tachiyomi.domain.taste.model.AlternateSourceBridgeKey
import tachiyomi.domain.taste.model.AlternateSourceBridgeMapping
import tachiyomi.domain.taste.model.AlternateSourceBridgeMappingKey
import tachiyomi.domain.taste.model.AlternateSourceBridgeMappingRelation
import tachiyomi.domain.taste.model.AlternateSourceBridgeMappingState
import tachiyomi.domain.taste.model.AlternateSourceBridgePolicy
import tachiyomi.domain.taste.model.AlternateSourceBridgeState
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingletonFactory
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Regression coverage for actual-ReaderViewModel chooser ownership and explicit Retry. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModelAlternateSourceGenerationTest {

    private val store = ViewModelStore()

    @Test
    fun nextDiscoveryRetryKeepsTheSingleVersionAndDoesNotOpenAChapterPicker() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = retainedFixture(endOfSeriesMapping = true)
            val current = requireNotNull(fixture)
            stubCandidateChapterThree(current)
            assertTrue(current.viewModel.init(MANGA_ID, SECOND_CHAPTER_ID, null).getOrThrow())
            awaitAheadAnswer(current)
            coEvery { current.getLinks.awaitAll() } throws IllegalStateException("discovery failed")
            current.viewModel.openLinkedVersionsAhead(SECOND_CHAPTER_ID, "$CANDIDATE_SOURCE_ID:$CANDIDATE_MANGA_URL")
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first { it is AlternateSourceReaderPresentation.RecoverableFailure }
            }
            coEvery { current.getLinks.awaitAll() } returns emptyList()
            current.viewModel.retryAlternateSourcePresentation()
            confirmUntilAlternate(current) { assertFalse(it is AlternateSourceReaderPresentation.ChoosingChapter) }
            assertEquals(CANDIDATE_CHAPTER3_ID, current.viewModel.currentChapter?.id)
            assertEquals(0, current.searchCalls.get())
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun previewSkipsDownloadAheadButIncognitoReadingCanStillQueueDownloads() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = fixture(
                downloadAhead = 1,
                incognito = true,
                chapterSorting = Manga.CHAPTER_SORTING_NUMBER,
            )
            val current = requireNotNull(fixture)
            val first = current.originChapters[0]
            val next = current.originChapters[1]
            val later = next.copy(id = next.id + 100, url = "/chapter/3", name = "Chapter 3", chapterNumber = 3.0)
            coEvery { current.getNextChapters.await(MANGA_ID, next.id) } returns listOf(later)
            every {
                current.downloadManager.isChapterDownloaded(next.name, next.scanlator, next.url, current.originManga.ogTitle, ORIGIN_SOURCE_ID, current.originManga.id)
            } returns true
            every {
                current.downloadManager.isChapterDownloaded(
                    first.name,
                    first.scanlator,
                    first.url,
                    current.originManga.ogTitle,
                    ORIGIN_SOURCE_ID,
                    current.originManga.id,
                    skipCache = true,
                )
            } returns true
            val directory = mockk<UniFile> { every { isFile } returns false }
            coEvery {
                current.downloadProvider.findOwnedChapterDir(first.name, first.scanlator, first.url, current.originManga, current.originSource)
            } returns directory
            every {
                current.downloadManager.buildPagesFromDownload(directory)
            } answers { List(4) { index -> Page(index, url = "page://$index") } }

            suspend fun selectMiddlePage(): ReaderPage {
                val chapters = requireNotNull(current.viewModel.state.value.viewerChapters)
                val chapter = chapters.currChapter
                assertEquals(FIRST_CHAPTER_ID, chapter.chapter.id)
                assertEquals(next.id, chapters.nextChapter?.chapter?.id)
                assertTrue(chapter.pageLoader is DownloadPageLoader)
                val selectedPage = requireNotNull(chapter.pages)[1]
                val existingJobs = scopeJobs(current)
                current.viewModel.onPageSelected(selectedPage, "2/4", false)
                awaitNewWorkCompletion(current, existingJobs)
                return selectedPage
            }

            assertTrue(current.viewModel.openFromIntent(MANGA_ID, FIRST_CHAPTER_ID, null, preview = true).getOrThrow())
            val previewPage = selectMiddlePage()
            verify(exactly = 0) { current.downloadManager.downloadChapters(any(), any(), any(), any(), any()) }
            verify(exactly = 0) { current.downloadManager.getQueuedDownloadOrNull(any()) }
            coVerify(exactly = 0) { current.getNextChapters.await(mangaId = any(), fromChapterId = any()) }

            assertTrue(current.viewModel.openFromIntent(MANGA_ID, FIRST_CHAPTER_ID, null, preview = false).getOrThrow())
            assertTrue(current.viewModel.incognitoMode)
            assertNotSame(previewPage.chapter, current.viewModel.state.value.viewerChapters?.currChapter)
            current.viewModel.onPageSelected(previewPage, "stale preview", false)
            assertEquals("2/4", current.viewModel.state.value.currentPageText)
            selectMiddlePage()
            coVerify(exactly = 1) { current.getNextChapters.await(mangaId = MANGA_ID, fromChapterId = next.id) }
            verify(exactly = 1) {
                current.downloadManager.downloadChapters(current.originManga, listOf(later), autoStart = true, preload = any(), ahead = true)
            }
            verify(exactly = 1) { current.downloadManager.downloadChapters(any(), any(), any(), any(), any()) }
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun correctionConflictCanRetryTheSameMappingWithoutReturningToTheChooser() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = retainedFixture(mappingState = AlternateSourceBridgeMappingState.PROVISIONAL)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            current.viewModel.enterAlternateSourceBridge(
                retainedBridgeKey(),
                FIRST_CHAPTER_ID,
                SECOND_CHAPTER_ID,
                confirmProvisional = true,
            )
            assertEquals(CANDIDATE_CHAPTER_ID, current.viewModel.currentChapter?.id)
            coEvery { ReaderViewModelTestBindings.replaceAlternateSourceBridge.await(any()) } returns false
            val beforeCorrection = scopeJobs(current)
            current.viewModel.correctAlternateSourceMapping()
            val failed = awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first { it is AlternateSourceReaderPresentation.RecoverableFailure }
            } as AlternateSourceReaderPresentation.RecoverableFailure
            assertTrue(failed.canRetry)
            awaitNewWorkCompletion(current, beforeCorrection)
            coVerify(exactly = 1) { ReaderViewModelTestBindings.replaceAlternateSourceBridge.await(any()) }

            var bridge = requireNotNull(ReaderViewModelTestBindings.getAlternateSourceBridge.await(retainedBridgeKey()))
            coEvery { ReaderViewModelTestBindings.getAlternateSourceBridge.await(retainedBridgeKey()) } answers { bridge }
            coEvery { ReaderViewModelTestBindings.replaceAlternateSourceBridge.await(any()) } answers {
                val replacement = firstArg<tachiyomi.domain.taste.model.AlternateSourceBridgeStateReplacement>()
                bridge = bridge.copy(
                    bridge = requireNotNull(replacement.replacementBridge),
                    mappings = replacement.mappingReplacements.mapNotNull { it.replacement },
                )
                true
            }
            current.viewModel.retryAlternateSourcePresentation()
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first { it == AlternateSourceReaderPresentation.Hidden }
            }
            coVerify(exactly = 2) { ReaderViewModelTestBindings.replaceAlternateSourceBridge.await(any()) }
            assertEquals(AlternateSourceBridgeMappingState.CONFIRMED, bridge.mappings.single().state)
            assertEquals(CANDIDATE_CHAPTER_ID, current.viewModel.currentChapter?.id)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun newIntentPreviewModeBelongsToTheCommittedRequest() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = fixture()
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            assertFalse(current.viewModel.incognitoMode)
            assertTrue(current.viewModel.openFromIntent(MANGA_ID, SECOND_CHAPTER_ID, null, preview = true).getOrThrow())
            assertTrue(current.viewModel.incognitoMode)
            current.viewModel.updateHistory()
            coVerify(exactly = 0) { current.upsertHistory.await(any()) }
            // A failed normal request cannot change the surviving preview's recording mode.
            coEvery { current.getChaptersByMangaId.await(MANGA_ID, any()) } throws IllegalStateException("controlled failure")
            assertTrue(current.viewModel.openFromIntent(MANGA_ID, FIRST_CHAPTER_ID, null).isFailure)
            assertTrue(current.viewModel.incognitoMode)
            coEvery { current.getChaptersByMangaId.await(MANGA_ID, any()) } returns current.originChapters
            assertTrue(current.viewModel.openFromIntent(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            assertFalse(current.viewModel.incognitoMode)
            current.viewModel.updateHistory()
            coVerify(exactly = 1) { current.upsertHistory.await(any()) }
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun previewExitBeforeInitializationOrAfterStartupFailureKeepsPendingDeletions() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = fixture(
                savedState = SavedStateHandle(mapOf(ReaderActivity.EXTRA_PREVIEW to true)),
            )
            val current = requireNotNull(fixture)
            val pending = PendingDeletionFixture(current)

            pending.finish()
            coEvery { current.getChaptersByMangaId.await(MANGA_ID, any()) } throws IllegalStateException("controlled failure")
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).isFailure)
            assertTrue(current.viewModel.needsInit())
            pending.finish()

            assertEquals(listOf(SECOND_CHAPTER_ID), pending.queued)
            coVerify(exactly = 0) { current.downloadManager.deletePendingChapters(null, any()) }
            verify(exactly = 2) { current.tempFileManager.deleteTempFiles() }
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun previewExitKeepsPendingDeletionsAcrossRouteChangesAndOrdinaryExitDrainsThem() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = fixture()
            val current = requireNotNull(fixture)
            val pending = PendingDeletionFixture(current)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())

            coEvery { current.getChaptersByMangaId.await(MANGA_ID, any()) } throws IllegalStateException("controlled failure")
            assertTrue(current.viewModel.openFromIntent(MANGA_ID, SECOND_CHAPTER_ID, null, preview = true).isFailure)
            assertFalse(current.viewModel.incognitoMode)
            pending.finish(previewRequested = true)

            coEvery { current.getChaptersByMangaId.await(MANGA_ID, any()) } returns current.originChapters
            assertTrue(current.viewModel.openFromIntent(MANGA_ID, SECOND_CHAPTER_ID, null, preview = true).getOrThrow())
            pending.finish()
            coEvery { current.getChaptersByMangaId.await(MANGA_ID, any()) } throws IllegalStateException("controlled failure")
            assertTrue(current.viewModel.openFromIntent(MANGA_ID, FIRST_CHAPTER_ID, null).isFailure)
            pending.finish()

            assertEquals(listOf(SECOND_CHAPTER_ID), pending.queued)
            coVerify(exactly = 0) { current.downloadManager.deletePendingChapters(null, any()) }

            coEvery { current.getChaptersByMangaId.await(MANGA_ID, any()) } returns current.originChapters
            assertTrue(current.viewModel.openFromIntent(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            pending.finish()
            assertTrue(pending.queued.isEmpty())
            coVerify(exactly = 1) { current.downloadManager.deletePendingChapters(null, any()) }
            verify(exactly = 4) { current.tempFileManager.deleteTempFiles() }
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun lastReadChapterFinishingAfterReaderExitStillDrainsDownloadDeletion() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val progressStarted = CompletableDeferred<Unit>()
        val releaseProgress = CompletableDeferred<Unit>()
        val deletion = Channel<Long>(Channel.UNLIMITED)
        val update = mockk<UpdateChapter>(relaxed = true)
        coEvery { update.await(any()) } coAnswers {
            if (firstArg<tachiyomi.domain.chapter.model.ChapterUpdate>().read == true) {
                progressStarted.complete(Unit)
                releaseProgress.await()
            }
            true
        }
        var fixture: Fixture? = null
        try {
            fixture = fixture(updateChapter = update)
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(0)
            val pending = PendingDeletionFixture(current)
            val queued = CopyOnWriteArrayList<Long>()
            coEvery { current.downloadManager.enqueueChaptersToDelete(any(), current.originManga, any(), any()) } coAnswers {
                firstArg<List<Chapter>>().also { chapters -> queued.addAll(chapters.map { it.id }) }
            }
            coEvery { current.downloadManager.deletePendingChapters(null, any()) } coAnswers {
                queued.toList().forEach { check(deletion.trySend(it).isSuccess) }
                queued.clear()
                emptySet()
            }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val chapter = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            val finalPage = requireNotNull(chapter.pages).last()
            current.viewModel.onPageSelected(finalPage, "1/1", false)
            awaitReal(5_000) { progressStarted.await() }
            pending.finish()
            assertTrue(deletion.tryReceive().isFailure)
            releaseProgress.complete(Unit)
            assertEquals(FIRST_CHAPTER_ID, awaitReal(5_000) { deletion.receive() })
            coVerify(exactly = 1) { current.downloadManager.enqueueChaptersToDelete(any(), current.originManga, any(), any()) }
        } finally {
            releaseProgress.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun viewerChangesKeepLivePageAndDoNotBlockEachOtherWhileEventsArePaused() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val flags = mockk<SetMangaViewerFlags>(relaxed = true)
        val writes = CopyOnWriteArrayList<String>()
        coEvery { flags.awaitSetReadingMode(any(), any()) } coAnswers {
            writes.add("mode")
            Unit
        }
        coEvery { flags.awaitSetOrientation(any(), any()) } coAnswers {
            writes.add("orientation")
            Unit
        }
        var fixture: Fixture? = null
        try {
            fixture = fixture(incognito = true, pageCount = 3, flags = flags)
            val model = requireNotNull(fixture).viewModel
            assertTrue(model.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val chapter = requireNotNull(model.state.value.viewerChapters).currChapter
            chapter.requestedPage = 2
            model.setMangaReadingMode(eu.kanade.tachiyomi.ui.reader.setting.ReadingMode.DEFAULT)
            model.setMangaOrientationType(eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation.DEFAULT)
            model.setMangaReadingMode(eu.kanade.tachiyomi.ui.reader.setting.ReadingMode.DEFAULT)
            awaitReal(5_000) { while (writes.size < 3) delay(10) }
            assertEquals(listOf("mode", "orientation", "mode"), writes)
            assertEquals(2, chapter.requestedPage)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun categoryReadingModeAppliesUnlessTheMangaHasItsOwn() = runTest {
        val category = Category(id = 7, name = "Manhwa", order = 1, flags = 0, hidden = false)
        val categories = mockk<GetCategories> { coEvery { await(any<Long>()) } returns listOf(category) }
        listOf(0L to 4, 2L to 2).forEach { (own, expected) ->
            // Closing a reader puts the real one back
            Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
            var fixture: Fixture? = null
            try {
                fixture = fixture(incognito = true, viewerFlags = own, getCategories = categories) {
                    it.chooseReadingMode(category.id, CategoryReadingMode.LONG_STRIP)
                }
                val model = requireNotNull(fixture).viewModel
                assertTrue(model.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
                assertEquals(expected, model.getMangaReadingMode())
                assertEquals(own.toInt(), model.getMangaReadingMode(resolveDefault = false))
            } finally {
                closeRetainedFixture(fixture)
            }
        }
    }

    @Test
    fun leavingReaderFinishesAcceptedModeWrite() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val saved = CompletableDeferred<Unit>()
        val flags = mockk<SetMangaViewerFlags>(relaxed = true)
        coEvery { flags.awaitSetReadingMode(any(), any()) } coAnswers {
            started.complete(Unit)
            release.await()
            saved.complete(Unit)
            Unit
        }
        var fixture: Fixture? = null
        try {
            fixture = fixture(flags = flags)
            val model = requireNotNull(fixture).viewModel
            assertTrue(model.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            model.setMangaReadingMode(eu.kanade.tachiyomi.ui.reader.setting.ReadingMode.DEFAULT)
            awaitReal(5_000) { started.await() }
            val jobs = scopeJobs(fixture).toList()
            store.clear()
            release.complete(Unit)
            awaitReal(5_000) {
                saved.await()
                jobs.joinAll()
            }
        } finally {
            release.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aDelayedEarlierPageCannotReplaceTheLaterPageOfTheSameChapter() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val gate = FirstProgressSaveGate()
        val saved = CopyOnWriteArrayList<tachiyomi.domain.chapter.model.ChapterUpdate>()
        val update = mockk<UpdateChapter>(relaxed = true)
        coEvery { update.await(any()) } coAnswers {
            saved += firstArg<tachiyomi.domain.chapter.model.ChapterUpdate>()
            true
        }
        val savedState = SavedStateHandle()
        var fixture: Fixture? = null
        try {
            fixture = fixture(savedState = savedState, updateChapter = update, pageCount = 3, syncPreferences = gate::preferences)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val pages = requireNotNull(requireNotNull(current.viewModel.state.value.viewerChapters).currChapter.pages)
            val existingJobs = scopeJobs(current)

            // Page 1's save is held back; the reader turns to page 2, which saves first.
            current.viewModel.onPageSelected(pages[0], "1/3", false)
            awaitReal(5_000) { gate.held.await() }
            current.viewModel.onPageSelected(pages[1], "2/3", false)
            awaitReal(5_000) { while (saved.none { it.lastPageRead == 1L }) delay(10) }
            gate.release.complete(Unit)
            awaitNewWorkCompletion(current, existingJobs)

            assertEquals(2, current.viewModel.state.value.currentPage)
            assertEquals(1, savedState.get<Int>("page_index"))
            assertEquals(1L, saved.last { it.id == FIRST_CHAPTER_ID }.lastPageRead)
            assertTrue("the late save of page 1 was written: $saved", saved.none { it.lastPageRead == 0L })
        } finally {
            gate.release.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aDelayedLastPageStillMarksTheChapterReadButKeepsTheLaterPage() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val gate = FirstProgressSaveGate()
        val saved = CopyOnWriteArrayList<tachiyomi.domain.chapter.model.ChapterUpdate>()
        val update = mockk<UpdateChapter>(relaxed = true)
        coEvery { update.await(any()) } coAnswers {
            saved += firstArg<tachiyomi.domain.chapter.model.ChapterUpdate>()
            true
        }
        val savedState = SavedStateHandle()
        var fixture: Fixture? = null
        try {
            fixture = fixture(savedState = savedState, updateChapter = update, pageCount = 3, syncPreferences = gate::preferences)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val pages = requireNotNull(requireNotNull(current.viewModel.state.value.viewerChapters).currChapter.pages)
            val existingJobs = scopeJobs(current)

            // The last page is reached, its save is held back, and the reader turns back to page 2.
            current.viewModel.onPageSelected(pages[2], "3/3", false)
            awaitReal(5_000) { gate.held.await() }
            current.viewModel.onPageSelected(pages[1], "2/3", false)
            awaitReal(5_000) { while (saved.none { it.lastPageRead == 1L }) delay(10) }
            gate.release.complete(Unit)
            awaitNewWorkCompletion(current, existingJobs)

            val chapterSaves = saved.filter { it.id == FIRST_CHAPTER_ID }
            assertTrue("completion was lost: $saved", chapterSaves.any { it.read == true })
            assertEquals(1L, chapterSaves.last().lastPageRead)
            assertEquals(2, current.viewModel.state.value.currentPage)
            assertEquals(1, savedState.get<Int>("page_index"))
        } finally {
            gate.release.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aFailedPageAfterADelayedValidPageKeepsTheValidSave() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val gate = FirstProgressSaveGate()
        val saved = CopyOnWriteArrayList<tachiyomi.domain.chapter.model.ChapterUpdate>()
        val update = mockk<UpdateChapter>(relaxed = true)
        coEvery { update.await(any()) } coAnswers {
            saved += firstArg<tachiyomi.domain.chapter.model.ChapterUpdate>()
            true
        }
        var fixture: Fixture? = null
        try {
            fixture = fixture(updateChapter = update, pageCount = 3, syncPreferences = gate::preferences)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val pages = requireNotNull(requireNotNull(current.viewModel.state.value.viewerChapters).currChapter.pages)
            val existingJobs = scopeJobs(current)

            // Page 2's save is held back; the reader turns to page 3, which failed to load and saves nothing.
            current.viewModel.onPageSelected(pages[1], "2/3", false)
            awaitReal(5_000) { gate.held.await() }
            pages[2].status = Page.State.Error(IllegalStateException("synthetic page failure"))
            current.viewModel.onPageSelected(pages[2], "3/3", false)
            gate.release.complete(Unit)
            awaitNewWorkCompletion(current, existingJobs)

            assertEquals(1L, saved.last { it.id == FIRST_CHAPTER_ID }.lastPageRead)
            assertTrue("a failed page was saved as read: $saved", saved.none { it.read == true })
        } finally {
            gate.release.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aDelayedLastPageSavedAfterBackKeepsThePageTheReaderTurnedBackTo() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val gate = FirstProgressSaveGate(holds = setOf(1, 2))
        val saved = CopyOnWriteArrayList<tachiyomi.domain.chapter.model.ChapterUpdate>()
        val update = mockk<UpdateChapter>(relaxed = true)
        coEvery { update.await(any()) } coAnswers {
            saved += firstArg<tachiyomi.domain.chapter.model.ChapterUpdate>()
            true
        }
        var fixture: Fixture? = null
        try {
            fixture = fixture(updateChapter = update, pageCount = 3, syncPreferences = gate::preferences)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val pages = requireNotNull(requireNotNull(current.viewModel.state.value.viewerChapters).currChapter.pages)

            val previousJobs = scopeJobs(current)
            // Both saves are held: the last page, then page 2. The reader presses Back and the screen closes
            // before either save runs.
            current.viewModel.onPageSelected(pages[2], "3/3", false)
            current.viewModel.onPageSelected(pages[1], "2/3", false)
            awaitReal(5_000) { gate.held.await() }
            current.viewModel.onActivityFinish()
            val saves = scopeJobs(current) - previousJobs
            store.clear()
            gate.release.complete(Unit)
            awaitReal(5_000) { saves.joinAll() }

            val chapterSaves = saved.filter { it.id == FIRST_CHAPTER_ID }
            assertEquals("completion saved once: $saved", 1, chapterSaves.count { it.read == true })
            assertEquals(1L, chapterSaves.last().lastPageRead)
        } finally {
            gate.release.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun theLatestPageStillSavesWhenBackClosesTheReaderDuringACompletionWrite() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val gate = FirstProgressSaveGate(holds = setOf(2))
        val completionWriting = CompletableDeferred<Unit>()
        val finishCompletion = CompletableDeferred<Unit>()
        val saved = CopyOnWriteArrayList<tachiyomi.domain.chapter.model.ChapterUpdate>()
        val update = mockk<UpdateChapter>(relaxed = true)
        coEvery { update.await(any()) } coAnswers {
            val change = firstArg<tachiyomi.domain.chapter.model.ChapterUpdate>()
            if (change.read == true) {
                completionWriting.complete(Unit)
                finishCompletion.await()
            }
            saved += change
            true
        }
        var fixture: Fixture? = null
        try {
            fixture = fixture(updateChapter = update, pageCount = 3, syncPreferences = gate::preferences)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val pages = requireNotNull(requireNotNull(current.viewModel.state.value.viewerChapters).currChapter.pages)

            // The last page's save is writing when the reader turns back to page 2 (held) and presses Back.
            current.viewModel.onPageSelected(pages[2], "3/3", false)
            awaitReal(5_000) { completionWriting.await() }
            current.viewModel.onPageSelected(pages[1], "2/3", false)
            awaitReal(5_000) { gate.held.await() }
            current.viewModel.onActivityFinish()
            store.clear()
            finishCompletion.complete(Unit)
            gate.release.complete(Unit)
            awaitReal(5_000) { while (saved.none { it.id == FIRST_CHAPTER_ID && it.lastPageRead == 1L }) delay(10) }

            val chapterSaves = saved.filter { it.id == FIRST_CHAPTER_ID }
            assertTrue("completion lost: $saved", chapterSaves.any { it.read == true })
            assertEquals(1L, chapterSaves.last().lastPageRead)
        } finally {
            finishCompletion.complete(Unit)
            gate.release.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aPageSaveNeverMarksTheChapterUnread() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val saved = CopyOnWriteArrayList<tachiyomi.domain.chapter.model.ChapterUpdate>()
        val update = mockk<UpdateChapter>(relaxed = true)
        coEvery { update.await(any()) } coAnswers {
            saved += firstArg<tachiyomi.domain.chapter.model.ChapterUpdate>()
            true
        }
        var fixture: Fixture? = null
        try {
            fixture = fixture(updateChapter = update, pageCount = 3)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val pages = requireNotNull(requireNotNull(current.viewModel.state.value.viewerChapters).currChapter.pages)
            val existingJobs = scopeJobs(current)

            // Even a chapter already marked read must not emit another completion on a normal page turn.
            requireNotNull(current.viewModel.state.value.viewerChapters).currChapter.chapter.read = true
            current.viewModel.onPageSelected(pages[1], "2/3", false)
            awaitNewWorkCompletion(current, existingJobs)

            val save = saved.last { it.id == FIRST_CHAPTER_ID }
            assertEquals(1L, save.lastPageRead)
            assertEquals(null, save.read)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aPreloadThatPassedItsCheckBeforeTheToolbarLoadCannotTakeOverTheNextChapter() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val toolbarFetching = CompletableDeferred<Unit>()
        val releaseToolbar = CompletableDeferred<Unit>()
        var fixture: Fixture? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            // The toolbar's fetch is held; any second fetch (a preload's) fails.
            val fetches = nextChapterPages(current) { call ->
                if (call == 1) {
                    toolbarFetching.complete(Unit)
                    releaseToolbar.await()
                    threePages()
                } else {
                    throw java.io.IOException("synthetic preload failure")
                }
            }
            val next = requireNotNull(current.viewModel.state.value.viewerChapters?.nextChapter)
            val preloadChecked = CompletableDeferred<Unit>()
            val resumePreload = CompletableDeferred<Unit>()
            current.viewModel.afterPreloadStateCheckForTest = {
                preloadChecked.complete(Unit)
                resumePreload.await()
            }

            // The preload sees the next chapter waiting and pauses; then the reader taps Next.
            val preload = worker.async { current.viewModel.preload(next) }
            awaitReal(5_000) { preloadChecked.await() }
            val toolbar = worker.async { current.viewModel.loadNextChapter() }
            awaitReal(5_000) { toolbarFetching.await() }
            resumePreload.complete(Unit)
            awaitReal(5_000) { preload.await() }
            releaseToolbar.complete(Unit)

            assertTrue(awaitReal(5_000) { toolbar.await() })
            val shown = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            assertEquals(SECOND_CHAPTER_ID, shown.chapter.id)
            assertTrue("published ${shown.state}", shown.state is ReaderChapter.State.Loaded)
            assertEquals(1, fetches.get())
        } finally {
            releaseToolbar.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aFailedToolbarLoadKeepsTheOpenChapterEvenWhenAPreloadRacedIt() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val toolbarFetching = CompletableDeferred<Unit>()
        val releaseToolbar = CompletableDeferred<Unit>()
        var fixture: Fixture? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val pageBefore = current.viewModel.state.value.currentPage
            val fetches = nextChapterPages(current) { call ->
                if (call == 1) {
                    toolbarFetching.complete(Unit)
                    releaseToolbar.await()
                }
                throw java.io.IOException("synthetic fetch failure $call")
            }
            val next = requireNotNull(current.viewModel.state.value.viewerChapters?.nextChapter)
            val preloadChecked = CompletableDeferred<Unit>()
            val resumePreload = CompletableDeferred<Unit>()
            current.viewModel.afterPreloadStateCheckForTest = {
                preloadChecked.complete(Unit)
                resumePreload.await()
            }

            val preload = worker.async { current.viewModel.preload(next) }
            awaitReal(5_000) { preloadChecked.await() }
            val toolbar = worker.async { current.viewModel.loadNextChapter() }
            awaitReal(5_000) { toolbarFetching.await() }
            resumePreload.complete(Unit)
            awaitReal(5_000) { preload.await() }
            releaseToolbar.complete(Unit)

            assertFalse(awaitReal(5_000) { toolbar.await() })
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.state.value.viewerChapters?.currChapter?.chapter?.id)
            assertEquals(pageBefore, current.viewModel.state.value.currentPage)
            assertFalse(current.viewModel.state.value.isLoadingAdjacentChapter)
            assertEquals(1, fetches.get())
        } finally {
            releaseToolbar.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun backDuringTheToolbarLoadKeepsTheOpenChapterWhenAPreloadRacedIt() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val toolbarFetching = CompletableDeferred<Unit>()
        var fixture: Fixture? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val pageBefore = current.viewModel.state.value.currentPage
            val fetches = nextChapterPages(current) { call ->
                if (call == 1) {
                    toolbarFetching.complete(Unit)
                    awaitCancellation()
                }
                threePages()
            }
            val next = requireNotNull(current.viewModel.state.value.viewerChapters?.nextChapter)
            val preloadChecked = CompletableDeferred<Unit>()
            val resumePreload = CompletableDeferred<Unit>()
            current.viewModel.afterPreloadStateCheckForTest = {
                preloadChecked.complete(Unit)
                resumePreload.await()
            }

            val preload = worker.async { current.viewModel.preload(next) }
            awaitReal(5_000) { preloadChecked.await() }
            val toolbar = worker.async { current.viewModel.loadNextChapter() }
            awaitReal(5_000) { toolbarFetching.await() }
            resumePreload.complete(Unit)
            awaitReal(5_000) { preload.await() }
            current.viewModel.cancelAdjacentLoad()

            assertFalse(awaitReal(5_000) { toolbar.await() })
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.state.value.viewerChapters?.currChapter?.chapter?.id)
            assertEquals(pageBefore, current.viewModel.state.value.currentPage)
            assertSame(ReaderChapter.State.Wait, next.state)
            assertEquals(null, next.pageLoader)
            assertEquals(1, fetches.get())
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun theToolbarLoadTakesOverFromAPreloadAlreadyFetchingTheNextChapter() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val preloadFetching = CompletableDeferred<Unit>()
        val releasePreload = CompletableDeferred<Unit>()
        var fixture: Fixture? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val fetches = nextChapterPages(current) { call ->
                if (call == 1) {
                    preloadFetching.complete(Unit)
                    releasePreload.await()
                }
                threePages()
            }
            val next = requireNotNull(current.viewModel.state.value.viewerChapters?.nextChapter)

            // The preload is fetching when the reader taps Next.
            val preload = worker.async { current.viewModel.preload(next) }
            awaitReal(5_000) { preloadFetching.await() }
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            val shown = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            val toolbarLoader = shown.pageLoader
            releasePreload.complete(Unit)
            awaitReal(5_000) { preload.await() }

            assertEquals(SECOND_CHAPTER_ID, shown.chapter.id)
            assertTrue(shown.state is ReaderChapter.State.Loaded)
            assertSame("the late preload replaced the shown chapter's loader", toolbarLoader, shown.pageLoader)
            assertEquals(2, fetches.get())
        } finally {
            releasePreload.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aFailedToolbarLoadAfterAPreloadStartedKeepsTheOpenChapter() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val preloadFetching = CompletableDeferred<Unit>()
        val releasePreload = CompletableDeferred<Unit>()
        var fixture: Fixture? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER)
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val pageBefore = current.viewModel.state.value.currentPage
            nextChapterPages(current) { call ->
                if (call == 1) {
                    preloadFetching.complete(Unit)
                    releasePreload.await()
                    threePages()
                } else {
                    throw java.io.IOException("synthetic toolbar failure")
                }
            }
            val next = requireNotNull(current.viewModel.state.value.viewerChapters?.nextChapter)

            val preload = worker.async { current.viewModel.preload(next) }
            awaitReal(5_000) { preloadFetching.await() }
            assertFalse(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            releasePreload.complete(Unit)
            awaitReal(5_000) { preload.await() }

            assertEquals(FIRST_CHAPTER_ID, current.viewModel.state.value.viewerChapters?.currChapter?.chapter?.id)
            assertEquals(pageBefore, current.viewModel.state.value.currentPage)
            // The stale preload's pages don't replace the newer load's outcome.
            assertTrue("next chapter ${next.state}", next.state is ReaderChapter.State.Error)
        } finally {
            releasePreload.complete(Unit)
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun theLastReadChapterLeavesAsSoonAsTheReaderMovesOnWhileTheReaderStaysOpen() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        var screen: Job? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER, pageCount = 3, updateChapter = savesProgress())
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(0)
            val removals = removalRecorder(current)
            var onScreen: ReaderChapter? = null
            screen = readerScreen(current) { onScreen }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first

            readToTheEnd(current, first)
            // Still the open chapter: nothing is removed.
            assertTrue(removals.tryReceive().isFailure)

            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            onScreen = current.viewModel.state.value.viewerChapters?.currChapter
            assertEquals(setOf(FIRST_CHAPTER_ID), awaitReal(5_000) { removals.receive() })
            val shown = requireNotNull(current.viewModel.state.value.viewerChapters)
            assertEquals(SECOND_CHAPTER_ID, shown.currChapter.chapter.id)
            assertTrue(shown.currChapter.state is ReaderChapter.State.Loaded)
            // Chapter 1's pages left the viewer before its download went, so going back opens it again.
            assertSame(first, shown.prevChapter)
            assertSame(ReaderChapter.State.Wait, first.state)
            assertEquals(null, first.pageLoader)
            assertTrue(first.chapter.read)
        } finally {
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aFinishedChapterStillOnScreenKeepsItsDownloadUntilTheReaderMovesOffIt() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        var screen: Job? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER, pageCount = 3, updateChapter = savesProgress())
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(0)
            val removals = removalRecorder(current)
            val asked = Channel<Boolean>(Channel.UNLIMITED)
            var onScreen: ReaderChapter? = null
            screen = readerScreen(current, asked) { onScreen }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first
            readToTheEnd(current, first)

            // Chapter 2 is open, but chapter 1's last page is still on screen (a webtoon strip mid-scroll).
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            assertFalse(awaitReal(5_000) { asked.receive() })
            assertTrue(removals.tryReceive().isFailure)
            assertTrue(first.state is ReaderChapter.State.Loaded)

            // Reading on moves chapter 1 off screen; the next page turn removes it.
            val second = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = second
            current.viewModel.onPageSelected(requireNotNull(second.pages)[1], "2/3", false)
            assertEquals(setOf(FIRST_CHAPTER_ID), awaitReal(5_000) { removals.receive() })
            assertSame(ReaderChapter.State.Wait, first.state)
        } finally {
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun backAfterFinishingTheNextChapterRemovesItWithTheQueuedDownloads() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        var screen: Job? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER, pageCount = 3, updateChapter = savesProgress())
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(0)
            val removals = removalRecorder(current)
            val pending = PendingDeletionFixture(current)
            var onScreen: ReaderChapter? = null
            screen = readerScreen(current) { onScreen }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first
            readToTheEnd(current, first)
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            val second = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = second
            assertEquals(setOf(FIRST_CHAPTER_ID), awaitReal(5_000) { removals.receive() })

            readToTheEnd(current, second)
            // The open chapter is never removed while it's open; Back removes it with the rest of the queue.
            assertTrue(removals.tryReceive().isFailure)
            pending.finish()
            coVerify(exactly = 1) { current.downloadManager.deletePendingChapters(null, any()) }
            coVerify(exactly = 1) { current.downloadManager.enqueueChaptersToDelete(match { it.single().id == SECOND_CHAPTER_ID }, any(), any(), any()) }
        } finally {
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun withRemovalOffNothingIsRemovedWhileReading() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        assertNothingRemovedWhileReading(slots = -1)
    }

    @Test
    fun secondToLastWaitsForBackAsBefore() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        assertNothingRemovedWhileReading(slots = 1)
    }

    @Test
    fun incognitoReadingRemovesNothing() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        assertNothingRemovedWhileReading(slots = 0, incognito = true)
    }

    @Test
    fun aChapterLeftPartwayKeepsItsDownload() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        assertNothingRemovedWhileReading(slots = 0, finishFirst = false)
    }

    /** Reads chapter 1 (to the end, or partway), moves to chapter 2 and finishes it; nothing may be removed. */
    private suspend fun assertNothingRemovedWhileReading(slots: Int, incognito: Boolean = false, finishFirst: Boolean = true) {
        var fixture: Fixture? = null
        var screen: Job? = null
        try {
            fixture = fixture(
                chapterSorting = Manga.CHAPTER_SORTING_NUMBER,
                pageCount = 3,
                updateChapter = savesProgress(),
                incognito = incognito,
            )
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(slots)
            val removals = removalRecorder(current)
            var onScreen: ReaderChapter? = null
            screen = readerScreen(current) { onScreen }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first
            if (finishFirst) readToTheEnd(current, first) else readPages(current, first, 2)
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            val second = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = second
            readToTheEnd(current, second)
            awaitReal(5_000) { delay(1_500) }
            assertTrue("removed ${removals.tryReceive().getOrNull()}", removals.tryReceive().isFailure)
            assertTrue(first.state is ReaderChapter.State.Loaded)
        } finally {
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun reopeningAFinishedChapterKeepsItsDownloadWhileReadingAndLeavesItQueuedForBack() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        var screen: Job? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER, pageCount = 3, updateChapter = savesProgress())
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(0)
            val removals = removalRecorder(current)
            val asked = Channel<Boolean>(Channel.UNLIMITED)
            var onScreen: ReaderChapter? = null
            screen = readerScreen(current, asked) { onScreen }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first
            readToTheEnd(current, first)
            // Kept while on screen, then the reader goes back into it.
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            assertFalse(awaitReal(5_000) { asked.receive() })
            assertTrue(awaitReal(5_000) { current.viewModel.loadPreviousChapter() })
            assertSame(first, current.viewModel.state.value.viewerChapters?.currChapter)
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            onScreen = current.viewModel.state.value.viewerChapters?.currChapter
            current.viewModel.onPageSelected(requireNotNull(onScreen!!.pages)[1], "2/3", false)
            awaitReal(5_000) { delay(1_500) }
            assertTrue("reopened chapter removed while reading", removals.tryReceive().isFailure)
            assertTrue(first.state is ReaderChapter.State.Loaded)
            coVerify(exactly = 1) { current.downloadManager.enqueueChaptersToDelete(match { it.single().id == FIRST_CHAPTER_ID }, any(), any(), any()) }
        } finally {
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aDelayedFinishOfAChapterOpenedAgainDoesNotMakeItRemovable() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        var screen: Job? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER, pageCount = 3, updateChapter = savesProgress())
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(0)
            val removals = removalRecorder(current)
            // The first finish is queued late, after the chapter was opened again.
            val queueing = CompletableDeferred<Unit>()
            val releaseQueue = CompletableDeferred<Unit>()
            coEvery { current.downloadManager.enqueueChaptersToDelete(any(), any(), any(), any()) } coAnswers {
                queueing.complete(Unit)
                releaseQueue.await()
                firstArg()
            }
            var onScreen: ReaderChapter? = null
            screen = readerScreen(current) { onScreen }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first
            readPages(current, first, requireNotNull(first.pages).size - 1)
            val pages = requireNotNull(first.pages)
            current.viewModel.onPageSelected(pages.last(), "${pages.size}/${pages.size}", false)
            awaitReal(5_000) { queueing.await() }
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            assertTrue(awaitReal(5_000) { current.viewModel.loadPreviousChapter() })
            assertSame(first, current.viewModel.state.value.viewerChapters?.currChapter)
            releaseQueue.complete(Unit)
            awaitReal(5_000) { delay(300) }
            // Left again without finishing it a second time.
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            onScreen = current.viewModel.state.value.viewerChapters?.currChapter
            current.viewModel.onPageSelected(requireNotNull(onScreen!!.pages)[0], "1/3", false)
            awaitReal(5_000) { delay(1_500) }
            assertTrue("reopened chapter removed by its earlier finish", removals.tryReceive().isFailure)
            assertTrue(first.state is ReaderChapter.State.Loaded)
        } finally {
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aRemovalThatCouldNotFinishIsTriedAgainOnALaterPageTurn() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        var screen: Job? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER, pageCount = 3, updateChapter = savesProgress())
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(0)
            current.viewModel.unsettledDownloadRetryIntervalMs = 0
            // Storage unavailable for the first attempt.
            val firstAttempt = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val removals = removalRecorder(current) {
                if (firstAttempt.complete(Unit)) {
                    withTimeout(5_000) { resume.await() }
                    false
                } else {
                    true
                }
            }
            var onScreen: ReaderChapter? = null
            screen = readerScreen(current) { onScreen }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first
            readToTheEnd(current, first)
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            val second = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = second
            assertEquals(setOf(FIRST_CHAPTER_ID), awaitReal(5_000) { removals.receive() })
            awaitReal(5_000) { firstAttempt.await() }
            current.viewModel.onPageSelected(requireNotNull(second.pages)[1], "2/3", false)
            resume.complete(Unit)
            assertEquals(setOf(FIRST_CHAPTER_ID), awaitReal(5_000) { removals.receive() })
            // Settled now: further page turns don't try again.
            current.viewModel.onPageSelected(requireNotNull(second.pages)[2], "3/3", false)
            awaitReal(5_000) { delay(500) }
            assertTrue(removals.tryReceive().isFailure)
        } finally {
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aFinishedChapterThatIsNotQueuedKeepsItsPagesInTheViewer() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        var screen: Job? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER, pageCount = 3, updateChapter = savesProgress())
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(0)
            val removals = removalRecorder(current)
            // Bookmarked, or in an excluded category: the download manager queues nothing.
            coEvery { current.downloadManager.enqueueChaptersToDelete(any(), any(), any(), any()) } returns emptyList()
            val asked = Channel<Boolean>(Channel.UNLIMITED)
            var onScreen: ReaderChapter? = null
            screen = readerScreen(current, asked) { onScreen }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first
            readToTheEnd(current, first)
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            onScreen = current.viewModel.state.value.viewerChapters?.currChapter
            awaitReal(5_000) { delay(1_500) }
            assertTrue(asked.tryReceive().isFailure)
            assertTrue(removals.tryReceive().isFailure)
            assertTrue(first.state is ReaderChapter.State.Loaded)
        } finally {
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aChapterBookmarkedAfterItWasFinishedKeepsItsPagesAndDownload() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        var screen: Job? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER, pageCount = 3, updateChapter = savesProgress())
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(0)
            val removals = removalRecorder(current)
            var onScreen: ReaderChapter? = null
            screen = readerScreen(current) { onScreen }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first
            readToTheEnd(current, first)
            first.chapter.bookmark = true
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            onScreen = current.viewModel.state.value.viewerChapters?.currChapter
            awaitReal(5_000) { delay(1_500) }
            assertTrue(removals.tryReceive().isFailure)
            assertTrue(first.state is ReaderChapter.State.Loaded)
        } finally {
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun turningRemovalOffWhileAPassWaitsRemovesNothing() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        var screen: Job? = null
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER, pageCount = 3, updateChapter = savesProgress())
            val current = requireNotNull(fixture)
            val slots = DownloadPreferences(current.preferenceStore).removeAfterReadSlots
            slots.set(0)
            val removals = removalRecorder(current)
            var onScreen: ReaderChapter? = null
            // The setting changes while the viewer answers.
            screen = readerScreen(current) {
                slots.set(-1)
                onScreen
            }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first
            readToTheEnd(current, first)
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            onScreen = current.viewModel.state.value.viewerChapters?.currChapter
            awaitReal(5_000) { delay(1_500) }
            assertTrue(removals.tryReceive().isFailure)
        } finally {
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aRemovalRequestTheReaderStoppedWaitingForDoesNothing() {
        val chapter = ReaderChapter(Chapter.create().copy(id = 7L, mangaId = MANGA_ID, url = "/chapter/7"))
        var asked = 0
        val event = ReaderViewModel.Event.RemoveFinishedChapters(listOf(chapter), { asked++ > -1 }, CompletableDeferred())
        assertTrue(event.abandon())
        assertFalse(event.run(mayShow = { false }, redraw = {}))
        assertEquals(0, asked)
        val answered = ReaderViewModel.Event.RemoveFinishedChapters(listOf(chapter), { true }, CompletableDeferred())
        assertTrue(answered.run(mayShow = { false }, redraw = {}))
        assertFalse("taken by the viewer already", answered.abandon())
        assertEquals(setOf(chapter), answered.done.getCompleted())
        // A viewer that fails to redraw may still hold the pages: nothing is reported removable.
        val failed = ReaderViewModel.Event.RemoveFinishedChapters(listOf(chapter), { true }, CompletableDeferred())
        assertTrue(runCatching { failed.run(mayShow = { false }, redraw = { error("redraw failed") }) }.isFailure)
        assertEquals(emptySet<ReaderChapter>(), failed.done.getCompleted())
    }

    @Test
    fun goingBackToAChapterWhileItsDownloadIsRemovedOpensItOnceTheRemovalEnds() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        var screen: Job? = null
        val releaseRemoval = CompletableDeferred<Unit>()
        try {
            fixture = fixture(chapterSorting = Manga.CHAPTER_SORTING_NUMBER, pageCount = 3, updateChapter = savesProgress())
            val current = requireNotNull(fixture)
            DownloadPreferences(current.preferenceStore).removeAfterReadSlots.set(0)
            val removing = CompletableDeferred<Unit>()
            coEvery { current.downloadManager.enqueueChaptersToDelete(any(), any(), any(), any()) } answers { firstArg() }
            coEvery { current.downloadManager.deletePendingChapters(any(), any()) } coAnswers {
                firstArg<Set<Long>?>()?.also {
                    removing.complete(Unit)
                    releaseRemoval.await()
                }.orEmpty()
            }
            val chapterOneFetches = AtomicInteger()
            coEvery { current.originSource.getPageList(any()) } coAnswers {
                val url = firstArg<SChapter>().url
                if (url == "/chapter/1") chapterOneFetches.incrementAndGet()
                List(3) { Page(it, url = "page://$url/$it") }
            }
            var onScreen: ReaderChapter? = null
            screen = readerScreen(current) { onScreen }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val first = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            onScreen = first
            readToTheEnd(current, first)
            assertTrue(awaitReal(5_000) { current.viewModel.loadNextChapter() })
            onScreen = current.viewModel.state.value.viewerChapters?.currChapter
            awaitReal(5_000) { removing.await() }

            val fetchesBefore = chapterOneFetches.get()
            val back = worker.async { current.viewModel.loadPreviousChapter() }
            awaitReal(5_000) { delay(300) }
            assertFalse("opened while its download was being removed", back.isCompleted)
            assertEquals(fetchesBefore, chapterOneFetches.get())
            releaseRemoval.complete(Unit)
            assertTrue(awaitReal(5_000) { back.await() })
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.state.value.viewerChapters?.currChapter?.chapter?.id)
            assertEquals(fetchesBefore + 1, chapterOneFetches.get())
        } finally {
            releaseRemoval.complete(Unit)
            screen?.cancel()
            closeRetainedFixture(fixture)
        }
    }

    private fun savesProgress(): UpdateChapter = mockk(relaxed = true) { coEvery { await(any()) } returns true }

    /**
     * Queues every finished chapter (no exclusions) and records the ids of each removal while reading, which
     * settles them; Back's full drain (no ids) isn't recorded.
     */
    private fun removalRecorder(current: Fixture, settles: suspend () -> Boolean = { true }): Channel<Set<Long>> {
        val removals = Channel<Set<Long>>(Channel.UNLIMITED)
        coEvery { current.downloadManager.enqueueChaptersToDelete(any(), any(), any(), any()) } answers { firstArg() }
        coEvery { current.downloadManager.deletePendingChapters(any(), any()) } coAnswers {
            val only = firstArg<Set<Long>?>() ?: return@coAnswers emptySet()
            check(removals.trySend(only).isSuccess)
            if (settles()) only else emptySet()
        }
        return removals
    }

    /**
     * Stands in for the reader screen: agrees to drop a chapter's pages only when [onScreen] isn't that chapter,
     * as the viewers do. Each answer goes to [asked].
     */
    private fun readerScreen(current: Fixture, asked: Channel<Boolean>? = null, onScreen: () -> ReaderChapter?): Job =
        worker.launch {
            current.viewModel.eventFlow.collect { event ->
                if (event is ReaderViewModel.Event.RemoveFinishedChapters) {
                    val removed = withContext(Dispatchers.Main) { event.run(mayShow = { chapter -> onScreen() === chapter }, redraw = {}) }
                    asked?.trySend(removed)
                }
            }
        }

    private suspend fun readToTheEnd(current: Fixture, chapter: ReaderChapter) =
        readPages(current, chapter, requireNotNull(chapter.pages).size)

    private suspend fun readPages(current: Fixture, chapter: ReaderChapter, count: Int) {
        val pages = requireNotNull(chapter.pages)
        repeat(count) { index ->
            val existing = scopeJobs(current)
            current.viewModel.onPageSelected(pages[index], "${index + 1}/${pages.size}", false)
            awaitNewWorkCompletion(current, existing)
        }
    }

    private val worker = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)

    private fun threePages() = List(3) { Page(it, url = "page://next/$it") }

    /** Answers the next chapter's page-list fetches with [answer] (numbered from 1); other chapters get one page. */
    private fun nextChapterPages(current: Fixture, answer: suspend (call: Int) -> List<Page>): AtomicInteger {
        val calls = AtomicInteger()
        coEvery { current.originSource.getPageList(any()) } coAnswers {
            if (firstArg<SChapter>().url == "/chapter/2") {
                answer(calls.incrementAndGet())
            } else {
                listOf(Page(index = 0, url = "page://one"))
            }
        }
        return calls
    }

    /** Holds the page saves numbered in [holds] at their start (their first preference read) until released. */
    private class FirstProgressSaveGate(private val holds: Set<Int> = setOf(1)) {
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        private val calls = AtomicInteger()

        fun preferences(store: FakePreferenceStore): SyncPreferences = spyk(SyncPreferences(store)).also { prefs ->
            every { prefs.getSyncTriggerOptions() } answers {
                val call = calls.incrementAndGet()
                if (call in holds) {
                    if (call == holds.max()) held.complete(Unit)
                    runBlocking { withTimeout(5_000) { release.await() } }
                }
                callOriginal()
            }
        }
    }

    private inner class PendingDeletionFixture(private val fixture: Fixture) {
        val queued = mutableListOf(SECOND_CHAPTER_ID)
        private val tempCleaned = Channel<Unit>(Channel.UNLIMITED)

        init {
            coEvery { fixture.downloadManager.deletePendingChapters(null, any()) } coAnswers {
                queued.clear()
                emptySet()
            }
            every { fixture.tempFileManager.deleteTempFiles() } answers { check(tempCleaned.trySend(Unit).isSuccess) }
        }

        suspend fun finish(previewRequested: Boolean = false) {
            fixture.viewModel.onActivityFinish(previewRequested)
            awaitReal(5_000) { tempCleaned.receive() }
        }
    }

    @Test
    fun failedAndCancelledCandidatesPreserveTheActivePresetUntilAWinningCommit() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            val presets = exh.reader.presets.ReaderPresets()
            val candidate = requireNotNull(current.getManga.await(CANDIDATE_MANGA_ID))
            coEvery { current.getLinks.awaitBySourceUrl(any(), any()) } returns null
            current.readerPreferences.readerTheme.set(1)
            presets.saveAs("Origin", mapOf("readerTheme" to "2"))
            presets.saveAs("Candidate", mapOf("readerTheme" to "3"))
            presets.assign(current.originManga, "Origin")
            presets.assign(candidate, "Candidate")
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            val pendingPref = current.preferenceStore.getString(
                tachiyomi.core.common.preference.Preference.appStateKey("reader_preset_pending_restore"),
                "",
            )
            val pending = pendingPref.get()
            assertEquals(2, current.readerPreferences.readerTheme.get())
            coEvery { current.getChaptersByMangaId.await(CANDIDATE_MANGA_ID, any()) } throws IllegalStateException("load failed")
            assertTrue(current.viewModel.openFromIntent(CANDIDATE_MANGA_ID, CANDIDATE_CHAPTER_ID, null).isFailure)
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertEquals(2, current.readerPreferences.readerTheme.get())
            assertEquals(pending, pendingPref.get())

            val entered = CompletableDeferred<Unit>()
            coEvery { current.getChaptersByMangaId.await(CANDIDATE_MANGA_ID, any()) } coAnswers {
                entered.complete(Unit)
                awaitCancellation()
            }
            val loading = launch { current.viewModel.openFromIntent(CANDIDATE_MANGA_ID, CANDIDATE_CHAPTER_ID, null) }
            awaitReal(5_000) { entered.await() }
            assertEquals(2, current.readerPreferences.readerTheme.get())
            // A newer route cancels the candidate; its cleanup must never overwrite the winner.
            assertTrue(current.viewModel.openFromIntent(MANGA_ID, SECOND_CHAPTER_ID, null).getOrThrow())
            loading.join()
            assertEquals(SECOND_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertEquals(2, current.readerPreferences.readerTheme.get())
            assertEquals(pending, pendingPref.get())
            presets.endSession()
            assertEquals(1, current.readerPreferences.readerTheme.get())
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun nextDiscoveryRetryKeepsTheEligibleListAndSavedMapping() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = retainedFixture(endOfSeriesMapping = true)
            val current = requireNotNull(fixture)
            // Keep the valid saved mapping. The source's number-based guess is a different chapter URL;
            // reusing chapter 1 for the end target would conflict with the fixture's earlier gap target.
            coEvery { current.candidateSource.getMangaUpdate(any(), any(), false, true) } coAnswers {
                SMangaUpdate(firstArg(), listOf(sourceChapter("/candidate/chapter/guessed", "Chapter 3", 3f)))
            }
            val saved = requireNotNull(ReaderViewModelTestBindings.getAlternateSourceBridge.await(retainedBridgeKey()))
            assertFalse(
                AlternateSourceBridgePolicy.projectConflicts(saved.mappings).any {
                    it.state == AlternateSourceBridgeMappingState.CONFLICT
                },
            )
            assertTrue(current.viewModel.init(MANGA_ID, SECOND_CHAPTER_ID, null).getOrThrow())
            assertEquals(AlternateSourceReaderPhase.PRIMARY, current.viewModel.alternateSourceReaderState.value.phase)
            assertEquals(null, current.viewModel.alternateSourceReaderState.value.session)
            awaitAheadAnswer(current)
            coEvery { current.getLinks.awaitAll() } throws IllegalStateException("discovery failed")
            current.viewModel.openLinkedVersionsAhead(SECOND_CHAPTER_ID, null)
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first { it is AlternateSourceReaderPresentation.RecoverableFailure }
            }
            coEvery { current.getLinks.awaitAll() } returns emptyList()
            current.viewModel.retryAlternateSourcePresentation()
            val chooser = awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first {
                    (it as? AlternateSourceReaderPresentation.ChoosingSource)?.content is AlternateSourceReaderLoadState.Content
                }
            } as AlternateSourceReaderPresentation.ChoosingSource
            assertTrue(chooser.continuation)
            val row = (chooser.content as AlternateSourceReaderLoadState.Content).items.single()
            assertEquals(1, row.chaptersAhead)
            assertEquals(0, current.searchCalls.get())
            current.viewModel.toggleAlternateSourceCandidate(row.token)
            current.viewModel.confirmAlternateSourceCandidate()
            confirmUntilAlternate(current) { assertFalse(it is AlternateSourceReaderPresentation.ChoosingChapter) }
            assertEquals("the saved match wins over the guessed URL after Retry", CANDIDATE_CHAPTER3_ID, current.viewModel.currentChapter?.id)
            assertEquals(saved, ReaderViewModelTestBindings.getAlternateSourceBridge.await(retainedBridgeKey()))
            coVerify(exactly = 0) { ReaderViewModelTestBindings.replaceAlternateSourceBridge.await(any()) }
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun aSavedVersionWithoutItsExtensionIsNamedAndBecomesAChoiceOnceInstalled() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            val installed = MutableStateFlow<List<Source>>(emptyList())
            every { current.sourceManager.sources } returns installed
            every { current.sourceManager.get(CANDIDATE_SOURCE_ID) } returns null
            every { current.sourceManager.getOrStub(CANDIDATE_SOURCE_ID) } returns StubSource(CANDIDATE_SOURCE_ID, "en", "Saved source")
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())

            current.viewModel.openAlternateSourceChooser(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID)
            val unavailable = awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first {
                    (it as? AlternateSourceReaderPresentation.ChoosingSource)?.missingSources?.isNotEmpty() == true
                }
            } as AlternateSourceReaderPresentation.ChoosingSource
            assertEquals(AlternateSourceReaderLoadState.Empty, unavailable.content)
            assertEquals(listOf("Saved source"), unavailable.missingSources)
            assertEquals(null, unavailable.selectedToken)

            every { current.sourceManager.get(CANDIDATE_SOURCE_ID) } returns current.candidateSource
            installed.value = listOf(current.candidateSource)
            val recovered = awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first {
                    (it as? AlternateSourceReaderPresentation.ChoosingSource)?.content is AlternateSourceReaderLoadState.Content
                }
            } as AlternateSourceReaderPresentation.ChoosingSource
            assertEquals(1, (recovered.content as AlternateSourceReaderLoadState.Content).items.size)
            assertTrue(recovered.missingSources.isEmpty())
            assertEquals("the chooser never searched by itself", 0, current.searchCalls.get())
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun installingSavedExtensionKeepsSelectedLiveResultWithSameUrlWithoutSearchingAgain() =
        checkInstalledSource(returning = false, SameMangaPreselectionMode.ALL)

    @Test
    fun installationWhilePickingAChapterUpdatesTheListOnReturnWithoutSearchingAgain() =
        checkInstalledSource(returning = true, SameMangaPreselectionMode.EXACT_NAME)

    @Test
    fun returningAfterInstallationClearsSelectionWithAll() =
        checkInstalledSource(returning = true, SameMangaPreselectionMode.ALL)

    private fun checkInstalledSource(returning: Boolean, mode: SameMangaPreselectionMode) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            SourcePreferences(current.preferenceStore).sameMangaMatchPreselectionMode().set(mode.storedValue)
            val liveId = 81_031L
            val live = httpSource(liveId, "Live")
            val installed = MutableStateFlow<List<Source>>(listOf(live))
            val calls = AtomicInteger()
            every { current.sourceManager.sources } returns installed
            every { current.sourceManager.getVisibleSources() } returns listOf(live)
            every { current.sourceManager.get(liveId) } returns live
            every { current.sourceManager.getOrStub(liveId) } returns live
            every { current.sourceManager.get(CANDIDATE_SOURCE_ID) } returns null
            every { current.sourceManager.getOrStub(CANDIDATE_SOURCE_ID) } returns StubSource(CANDIDATE_SOURCE_ID, "en", "Saved source")
            coEvery { live.getSearchManga(any(), any(), any<FilterList>()) } coAnswers {
                calls.incrementAndGet()
                val result = SManga.create().apply {
                    title = CANDIDATE_TITLE
                    url = CANDIDATE_MANGA_URL
                }
                MangasPage(listOf(result), hasNextPage = false)
            }
            val model = current.viewModel
            assertTrue(model.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            model.openAlternateSourceChooser(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID, includeLiveSearch = true)
            val before = awaitReal(5_000) {
                model.alternateSourcePresentation.first {
                    (it as? AlternateSourceReaderPresentation.ChoosingSource)?.content is AlternateSourceReaderLoadState.Content
                }
            } as AlternateSourceReaderPresentation.ChoosingSource
            assertTrue(before.missingSources.isNotEmpty())
            val row = (before.content as AlternateSourceReaderLoadState.Content).items.single()
            assertEquals(row.token, before.selectedToken)
            model.toggleAlternateSourceCandidate(row.token)
            if (returning) model.confirmAlternateSourceCandidate()

            every { current.sourceManager.get(CANDIDATE_SOURCE_ID) } returns current.candidateSource
            installed.value = listOf(live, current.candidateSource)
            if (returning) model.chooseDifferentAlternateSource()
            val after = awaitReal(5_000) {
                model.alternateSourcePresentation.first {
                    it is AlternateSourceReaderPresentation.ChoosingSource && it.missingSources.isEmpty() &&
                        it.content is AlternateSourceReaderLoadState.Content
                }
            } as AlternateSourceReaderPresentation.ChoosingSource
            val rows = (after.content as AlternateSourceReaderLoadState.Content).items
            assertEquals(2, rows.size)
            if (returning) {
                assertTrue(after.selectedToken == null)
                assertTrue(rows.any { it.secondaryLabel == "Live" })
            } else {
                assertEquals("Live", rows.single { it.token == after.selectedToken }.secondaryLabel)
            }
            assertTrue(after.searchedInstalledSources)
            assertEquals(1, calls.get())
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun publicRetryReachesSourceAfterOrdinaryChooserOpenRemainsSuppressed() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        SourceRuntimeFailureRegistry.clear(CANDIDATE_SOURCE_ID)
        try {
            fixture = fixture()
            val current = requireNotNull(fixture)
            current.releaseSearch.countDown()
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            val sourceCalls = AtomicInteger()
            coEvery { current.candidateSource.getSearchManga(any(), any(), any<FilterList>()) } coAnswers {
                if (sourceCalls.incrementAndGet() == 1) throw IllegalStateException("controlled source failure")
                MangasPage(emptyList(), hasNextPage = false)
            }

            var start = current.chapterReads.size
            current.viewModel.openAlternateSourceChooser(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID, includeLiveSearch = true)
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first {
                    (it as? AlternateSourceReaderPresentation.ChoosingSource)?.content is AlternateSourceReaderLoadState.Failed
                }
            }
            assertEquals(1, sourceCalls.get())
            assertEquals(listOf(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID), current.chapterReads.drop(start).take(2))

            start = current.chapterReads.size
            current.viewModel.openAlternateSourceChooser(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID, includeLiveSearch = true)
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first {
                    (it as? AlternateSourceReaderPresentation.ChoosingSource)?.content is AlternateSourceReaderLoadState.Failed
                }
            }
            assertEquals("ordinary chooser open must not bypass SourceRuntime suppression", 1, sourceCalls.get())
            assertEquals(listOf(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID), current.chapterReads.drop(start).take(2))

            start = current.chapterReads.size
            current.viewModel.retryAlternateSourcePresentation()
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first {
                    (it as? AlternateSourceReaderPresentation.ChoosingSource)?.content === AlternateSourceReaderLoadState.Empty
                }
            }
            assertEquals("explicit Retry must invoke the primitive source again", 2, sourceCalls.get())
            assertEquals(listOf(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID), current.chapterReads.drop(start).take(2))
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)
        } finally {
            fixture?.releaseSearch?.countDown()
            try {
                runCurrent()
                store.clear()
            } finally {
                SourceRuntimeFailureRegistry.clear(CANDIDATE_SOURCE_ID)
                ReaderViewModelTestBindings.restore()
                Dispatchers.resetMain()
            }
        }
    }

    @Test
    fun publicRetryRecoversRepositoryFailureWithSameChapterBounds() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        SourceRuntimeFailureRegistry.clear(CANDIDATE_SOURCE_ID)
        try {
            fixture = fixture()
            val current = requireNotNull(fixture)
            current.releaseSearch.countDown()
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            val linkReads = AtomicInteger()
            coEvery { current.getLinks.awaitAll() } coAnswers {
                if (linkReads.incrementAndGet() == 1) throw IllegalStateException("controlled repository failure")
                emptyList()
            }
            val sourceCalls = AtomicInteger()
            coEvery { current.candidateSource.getSearchManga(any(), any(), any<FilterList>()) } coAnswers {
                sourceCalls.incrementAndGet()
                MangasPage(emptyList(), hasNextPage = false)
            }

            var start = current.chapterReads.size
            current.viewModel.openAlternateSourceChooser(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID, includeLiveSearch = true)
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first { it is AlternateSourceReaderPresentation.RecoverableFailure }
            }
            assertEquals(1, linkReads.get())
            assertEquals(0, sourceCalls.get())
            assertEquals(listOf(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID), current.chapterReads.drop(start).take(2))

            start = current.chapterReads.size
            current.viewModel.retryAlternateSourcePresentation()
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first {
                    (it as? AlternateSourceReaderPresentation.ChoosingSource)?.content === AlternateSourceReaderLoadState.Empty
                }
            }
            assertEquals(2, linkReads.get())
            assertEquals(1, sourceCalls.get())
            assertEquals(listOf(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID), current.chapterReads.drop(start).take(2))
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)
        } finally {
            fixture?.releaseSearch?.countDown()
            try {
                runCurrent()
                store.clear()
            } finally {
                SourceRuntimeFailureRegistry.clear(CANDIDATE_SOURCE_ID)
                ReaderViewModelTestBindings.restore()
                Dispatchers.resetMain()
            }
        }
    }

    @Test
    fun dismissedChooserStaysHiddenWhenBlockedSameTitleSearchReturnsLate() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = fixture()
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            val existingJobs = current.viewModel.viewModelScope.coroutineContext[Job]!!.children.toSet()
            current.viewModel.openAlternateSourceChooser(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID, includeLiveSearch = true)
            runCurrent()
            assertTrue(awaitReal(3_000) { current.searchEntered.await(3, TimeUnit.SECONDS) })
            val oldJobs = current.viewModel.viewModelScope.coroutineContext[Job]!!.children
                .filterNot { it in existingJobs }
                .toList()
            assertTrue("dismissed chooser must own newly created work", oldJobs.isNotEmpty())

            current.viewModel.dismissAlternateSourcePresentation()
            assertSame(AlternateSourceReaderPresentation.Hidden, current.viewModel.alternateSourcePresentation.value)
            current.releaseSearch.countDown()
            assertTrue(awaitReal(3_000) { current.searchReturned.await(3, TimeUnit.SECONDS) })
            assertTrue(current.searchReturnedNormally.get())
            awaitReal(3_000) { oldJobs.joinAll() }

            assertSame(AlternateSourceReaderPresentation.Hidden, current.viewModel.alternateSourcePresentation.value)
            current.viewModel.confirmAlternateSourceCandidate()
            assertSame(AlternateSourceReaderPresentation.Hidden, current.viewModel.alternateSourcePresentation.value)
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
        } finally {
            fixture?.releaseSearch?.countDown()
            try {
                runCurrent()
            } finally {
                try {
                    store.clear()
                } finally {
                    try {
                        ReaderViewModelTestBindings.restore()
                    } finally {
                        Dispatchers.resetMain()
                    }
                }
            }
        }
    }

    @Test
    fun supersededLiveChooserCannotOverwriteCurrentEmptyChooser() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = fixture()
            val current = requireNotNull(fixture)
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            val existingJobs = current.viewModel.viewModelScope.coroutineContext[Job]!!.children.toSet()
            current.viewModel.openAlternateSourceChooser(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID, includeLiveSearch = true)
            runCurrent()
            assertTrue(awaitReal(3_000) { current.searchEntered.await(3, TimeUnit.SECONDS) })
            val oldJobs = current.viewModel.viewModelScope.coroutineContext[Job]!!.children
                .filterNot { it in existingJobs }
                .toList()
            assertTrue("blocked old chooser must own newly created work", oldJobs.isNotEmpty())

            // Keep the requests observably different: the replacement reads only known stores,
            // which are empty here, while the old live-search producer remains blocked.
            current.viewModel.openAlternateSourceChooser(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID, includeLiveSearch = false)
            runCurrent()
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first {
                    val chooser = it as? AlternateSourceReaderPresentation.ChoosingSource
                    chooser?.content === AlternateSourceReaderLoadState.Empty
                }
            }
            assertSame(
                AlternateSourceReaderLoadState.Empty,
                (current.viewModel.alternateSourcePresentation.value as AlternateSourceReaderPresentation.ChoosingSource).content,
            )
            assertEquals("old source producer is still blocked", 1L, current.searchReturned.count)

            current.releaseSearch.countDown()
            assertTrue(awaitReal(3_000) { current.searchReturned.await(3, TimeUnit.SECONDS) })
            assertTrue(current.searchReturnedNormally.get())
            awaitReal(3_000) { oldJobs.joinAll() }

            val chooser = current.viewModel.alternateSourcePresentation.value as AlternateSourceReaderPresentation.ChoosingSource
            assertSame(AlternateSourceReaderLoadState.Empty, chooser.content)
            assertEquals(1, current.searchCalls.get())
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
        } finally {
            fixture?.releaseSearch?.countDown()
            try {
                runCurrent()
            } finally {
                try {
                    store.clear()
                } finally {
                    try {
                        ReaderViewModelTestBindings.restore()
                    } finally {
                        Dispatchers.resetMain()
                    }
                }
            }
        }
    }

    @Test
    fun retainedMangaPublicRetryResetsOnlyTargetAndReusesTheSameChoice() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            val sourceCalls = AtomicInteger()
            val sourceRequests = CopyOnWriteArrayList<Triple<String, Boolean, Boolean>>()
            val linkReads = AtomicInteger()
            coEvery { current.getLinks.awaitAll() } coAnswers {
                linkReads.incrementAndGet()
                emptyList()
            }
            coEvery { current.candidateSource.getMangaUpdate(any(), any(), false, true) } coAnswers {
                sourceRequests += Triple(firstArg<SManga>().url, arg<Boolean>(2), arg<Boolean>(3))
                if (sourceCalls.incrementAndGet() == 1) throw IllegalStateException("controlled retained chapter failure")
                assertEquals(null, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
                SMangaUpdate(firstArg(), listOf(sourceChapter(CANDIDATE_CHAPTER_URL, "Chapter 1", 1f)))
            }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            val boundsStart = current.chapterReads.size
            val chooser = chooseRetainedManga(current)
            assertEquals(listOf(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID), current.chapterReads.drop(boundsStart).take(2))
            recordRetainedFailure(ORIGIN_SOURCE_ID)
            recordRetainedFailure(SENTINEL_SOURCE_ID)
            val originFailure = SourceRuntimeFailureRegistry.get(ORIGIN_SOURCE_ID)
            val sentinelFailure = SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID)

            var existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceCandidate()
            val failed = awaitChapterChoice(current)
            awaitNewWorkCompletion(current, existingJobs)
            assertTrue(failed.content is AlternateSourceReaderLoadState.Failed)
            assertEquals(chooser.selectedToken, failed.sourceToken)
            assertEquals(1, sourceCalls.get())
            val targetFailure = requireNotNull(SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))

            existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceCandidate()
            assertTrue(awaitChapterChoice(current).content is AlternateSourceReaderLoadState.Failed)
            awaitNewWorkCompletion(current, existingJobs)
            assertEquals("ordinary selection stays suppressed", 1, sourceCalls.get())
            assertEquals(targetFailure, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))

            existingJobs = scopeJobs(current)
            current.viewModel.retryAlternateSourcePresentation()
            val retried = awaitChapterChoice(current)
            awaitNewWorkCompletion(current, existingJobs)
            assertTrue(retried.content is AlternateSourceReaderLoadState.Content)
            assertEquals("Retry keeps the retained manga token", failed.sourceToken, retried.sourceToken)
            assertEquals(2, sourceCalls.get())
            assertEquals(List(2) { Triple(CANDIDATE_MANGA_URL, false, true) }, sourceRequests.toList())
            assertEquals("retained Retry must not reopen discovery", 1, linkReads.get())
            assertEquals(null, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(originFailure, SourceRuntimeFailureRegistry.get(ORIGIN_SOURCE_ID))
            assertEquals(sentinelFailure, SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID))
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertTrue(current.viewModel.state.value.viewerChapters?.currChapter?.state is ReaderChapter.State.Loaded)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun retainedMangaPublicRetryWaitsForCancelledProducerCleanupBeforeResetting() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        val chapterEntered = CountDownLatch(1)
        val cleanupEntered = CountDownLatch(1)
        val releaseCleanup = CountDownLatch(1)
        val cleanupExited = CountDownLatch(1)
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            val sourceCalls = AtomicInteger()
            coEvery { current.candidateSource.getMangaUpdate(any(), any(), false, true) } coAnswers {
                assertEquals(CANDIDATE_MANGA_URL, firstArg<SManga>().url)
                if (sourceCalls.incrementAndGet() == 1) {
                    chapterEntered.countDown()
                    try {
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) {
                            cleanupEntered.countDown()
                            try {
                                check(releaseCleanup.await(5, TimeUnit.SECONDS)) { "test did not release retained producer cleanup" }
                            } finally {
                                cleanupExited.countDown()
                            }
                        }
                    }
                }
                assertEquals(null, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
                SMangaUpdate(firstArg(), listOf(sourceChapter(CANDIDATE_CHAPTER_URL, "Chapter 1", 1f)))
            }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            val chooser = chooseRetainedManga(current)
            val existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceCandidate()
            assertTrue(awaitReal(3_000) { chapterEntered.await(3, TimeUnit.SECONDS) })
            val ownedJobs = scopeJobs(current).filterNot { it in existingJobs }
            assertEquals("the chapter discovery owns one VM producer", 1, ownedJobs.size)
            ownedJobs.forEach { it.cancel() }
            assertTrue(awaitReal(3_000) { cleanupEntered.await(3, TimeUnit.SECONDS) })
            assertTrue(ownedJobs.all { it.isCancelled && !it.isCompleted })
            recordRetainedFailure(CANDIDATE_SOURCE_ID)
            recordRetainedFailure(SENTINEL_SOURCE_ID)
            val targetFailure = SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID)
            val sentinelFailure = SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID)
            val retainedPresentation = current.viewModel.alternateSourcePresentation.value
            val retainedJobs = scopeJobs(current)

            current.viewModel.retryAlternateSourcePresentation()
            runCurrent()
            assertSame(retainedPresentation, current.viewModel.alternateSourcePresentation.value)
            assertEquals(chooser.selectedToken, (retainedPresentation as AlternateSourceReaderPresentation.ChoosingChapter).sourceToken)
            assertEquals(retainedJobs, scopeJobs(current))
            assertEquals(1, sourceCalls.get())
            assertEquals(targetFailure, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(sentinelFailure, SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID))
            assertEquals(1L, cleanupExited.count)

            releaseCleanup.countDown()
            assertTrue(awaitReal(3_000) { cleanupExited.await(3, TimeUnit.SECONDS) })
            awaitReal(3_000) { ownedJobs.joinAll() }
            assertTrue(ownedJobs.all(Job::isCompleted))
            val beforeRetry = scopeJobs(current)
            current.viewModel.retryAlternateSourcePresentation()
            val retried = awaitChapterChoice(current)
            awaitNewWorkCompletion(current, beforeRetry)
            assertTrue(retried.content is AlternateSourceReaderLoadState.Content)
            assertEquals(chooser.selectedToken, retried.sourceToken)
            assertEquals(2, sourceCalls.get())
            assertEquals(null, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(sentinelFailure, SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID))
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)
        } finally {
            releaseCleanup.countDown()
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun retainedChapterPublicRetryComposesAdmittedAlternateAndPrimarySourceResets() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            val alternatePageCalls = AtomicInteger()
            val primaryPageCalls = AtomicInteger()
            coEvery { current.candidateSource.getPageList(any()) } coAnswers {
                alternatePageCalls.incrementAndGet()
                assertEquals(null, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
                listOf(Page(index = 0, url = "page://candidate"))
            }
            coEvery { current.originSource.getPageList(any()) } coAnswers {
                primaryPageCalls.incrementAndGet()
                assertEquals(null, SourceRuntimeFailureRegistry.get(ORIGIN_SOURCE_ID))
                listOf(Page(index = 0, url = "page://origin"))
            }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            chooseRetainedManga(current)
            var existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceCandidate()
            val alternateChoice = awaitChapterChoice(current)
            awaitNewWorkCompletion(current, existingJobs)
            val alternateRow = (alternateChoice.content as AlternateSourceReaderLoadState.Content).items.single()
            current.viewModel.selectAlternateSourceChapter(alternateRow.token)
            recordRetainedFailure(CANDIDATE_SOURCE_ID)
            recordRetainedFailure(SENTINEL_SOURCE_ID)
            val alternateFailure = SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID)
            val sentinelFailure = SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID)
            // Exercise the retained chapter's public Retry directly from the selected choice.
            assertEquals(alternateFailure, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(0, alternatePageCalls.get())
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)

            existingJobs = scopeJobs(current)
            current.viewModel.retryAlternateSourcePresentation()
            awaitReal(5_000) {
                current.viewModel.alternateSourceReaderState.first { it.session?.currentRoute?.role == AlternateSourceReaderRouteRole.ALTERNATE }
            }
            awaitNewWorkCompletion(current, existingJobs)
            assertEquals(CANDIDATE_MANGA_ID, current.viewModel.manga?.id)
            assertEquals(CANDIDATE_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertEquals(1, alternatePageCalls.get())
            assertEquals(null, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(sentinelFailure, SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID))
            assertTrue(current.viewModel.state.value.viewerChapters?.currChapter?.state is ReaderChapter.State.Loaded)

            existingJobs = scopeJobs(current)
            current.viewModel.requestReturnToPrimarySource()
            val primaryChoice = awaitChapterChoice(current)
            awaitNewWorkCompletion(current, existingJobs)
            val primaryRow = (primaryChoice.content as AlternateSourceReaderLoadState.Content).items.single()
            current.viewModel.selectAlternateSourceChapter(primaryRow.token)
            recordRetainedFailure(ORIGIN_SOURCE_ID)
            recordRetainedFailure(CANDIDATE_SOURCE_ID)
            val primaryFailure = SourceRuntimeFailureRegistry.get(ORIGIN_SOURCE_ID)
            val alternateSentinel = SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID)
            coEvery { current.getChapter.await(current.originChapters[0].url, MANGA_ID) } returns null
            existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceChapterSelection()
            awaitNewWorkCompletion(current, existingJobs)
            val returnFailure = current.viewModel.alternateSourcePresentation.value as AlternateSourceReaderPresentation.RecoverableFailure
            assertEquals(AlternateSourceReaderRecoveryReason.ROUTE_UNAVAILABLE, returnFailure.reason)
            assertTrue(returnFailure.canRetry)
            assertFalse(returnFailure.invalidateTokens)
            assertEquals(primaryFailure, SourceRuntimeFailureRegistry.get(ORIGIN_SOURCE_ID))
            assertEquals(alternateSentinel, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(CANDIDATE_MANGA_ID, current.viewModel.manga?.id)

            coEvery { current.getChapter.await(current.originChapters[0].url, MANGA_ID) } returns current.originChapters[0]
            existingJobs = scopeJobs(current)
            current.viewModel.retryAlternateSourcePresentation()
            awaitReal(5_000) {
                current.viewModel.alternateSourceReaderState.first { it.session?.currentRoute?.role == AlternateSourceReaderRouteRole.PRIMARY }
            }
            awaitNewWorkCompletion(current, existingJobs)
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertEquals(2, primaryPageCalls.get())
            assertEquals(null, SourceRuntimeFailureRegistry.get(ORIGIN_SOURCE_ID))
            assertEquals(alternateSentinel, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(sentinelFailure, SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID))
            assertTrue(current.viewModel.state.value.viewerChapters?.currChapter?.state is ReaderChapter.State.Loaded)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun retainedChapterPublicRetryPreservesSuppressionWhenUnconfirmedOrStale() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            val alternatePageCalls = AtomicInteger()
            coEvery { current.candidateSource.getPageList(any()) } coAnswers {
                alternatePageCalls.incrementAndGet()
                listOf(Page(index = 0, url = "page://candidate"))
            }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            chooseRetainedManga(current)
            var existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceCandidate()
            val choice = awaitChapterChoice(current)
            awaitNewWorkCompletion(current, existingJobs)
            current.viewModel.selectAlternateSourceChapter((choice.content as AlternateSourceReaderLoadState.Content).items.single().token)
            recordRetainedFailure(CANDIDATE_SOURCE_ID)
            recordRetainedFailure(SENTINEL_SOURCE_ID)
            val targetFailure = SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID)
            val sentinelFailure = SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID)
            val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(retainedBridgeKey().primary, retainedBridgeKey().alternate)
            val confirmation = ReaderViewModelTestBindings.getIdentityDecisions.await(pair)
            coEvery { ReaderViewModelTestBindings.getIdentityDecisions.await(pair) } returns null
            existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceChapterSelection()
            awaitNewWorkCompletion(current, existingJobs)
            assertTrue(current.viewModel.alternateSourcePresentation.value is AlternateSourceReaderPresentation.ConfirmPair)
            existingJobs = scopeJobs(current)
            current.viewModel.retryAlternateSourcePresentation()
            awaitNewWorkCompletion(current, existingJobs)
            assertTrue(current.viewModel.alternateSourcePresentation.value is AlternateSourceReaderPresentation.ConfirmPair)
            assertEquals(targetFailure, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(sentinelFailure, SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID))
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)

            coEvery { ReaderViewModelTestBindings.getIdentityDecisions.await(pair) } returns confirmation
            assertEquals(SECOND_CHAPTER_ID, current.viewModel.state.value.viewerChapters?.prevChapter?.chapter?.id)
            current.viewModel.loadPreviousChapter()
            awaitReal(5_000) { current.viewModel.state.first { it.viewerChapters?.currChapter?.chapter?.id == SECOND_CHAPTER_ID } }
            assertEquals(SECOND_CHAPTER_ID, current.viewModel.currentChapter?.id)
            existingJobs = scopeJobs(current)
            current.viewModel.retryAlternateSourcePresentation()
            awaitNewWorkCompletion(current, existingJobs)
            val stale = current.viewModel.alternateSourcePresentation.value as AlternateSourceReaderPresentation.RecoverableFailure
            assertEquals(AlternateSourceReaderRecoveryReason.INVALID_SESSION, stale.reason)
            assertTrue(stale.invalidateTokens)
            assertEquals(0, alternatePageCalls.get())
            assertEquals(targetFailure, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(sentinelFailure, SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID))
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
            assertEquals(SECOND_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertTrue(current.viewModel.state.value.viewerChapters?.currChapter?.state is ReaderChapter.State.Loaded)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun retainedChapterPublicRetryRecoversPostAdmissionResolutionFailureWithSameChoice() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            val chapterResolutions = AtomicInteger()
            val pageCalls = AtomicInteger()
            coEvery { current.getChapter.await(CANDIDATE_CHAPTER_URL, CANDIDATE_MANGA_ID) } coAnswers {
                if (chapterResolutions.incrementAndGet() == 1) null else retainedCandidateChapter()
            }
            coEvery { current.candidateSource.getPageList(any()) } coAnswers {
                pageCalls.incrementAndGet()
                assertEquals(CANDIDATE_CHAPTER_URL, firstArg<SChapter>().url)
                assertEquals(null, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
                List(3) { Page(index = it, url = "page://resolved-retry/$it") }
            }
            coEvery { current.originSource.getPageList(any()) } answers {
                List(4) { Page(index = it, url = "page://origin/$it") }
            }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            val origin = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            val beforePage = scopeJobs(current)
            current.viewModel.onPageSelected(requireNotNull(origin.pages)[2], "3/4", false)
            awaitNewWorkCompletion(current, beforePage)
            assertEquals(2, origin.requestedPage)
            chooseRetainedChapter(current)
            recordRetainedFailure(CANDIDATE_SOURCE_ID)
            recordRetainedFailure(SENTINEL_SOURCE_ID)
            val targetFailure = SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID)
            val sentinelFailure = SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID)
            var existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceChapterSelection()
            awaitNewWorkCompletion(current, existingJobs)
            val failed = current.viewModel.alternateSourcePresentation.value as AlternateSourceReaderPresentation.RecoverableFailure
            assertEquals(AlternateSourceReaderRecoveryReason.ROUTE_UNAVAILABLE, failed.reason)
            assertTrue(failed.canRetry)
            assertFalse(failed.invalidateTokens)
            assertEquals(AlternateSourceReaderPhase.DEGRADED, current.viewModel.alternateSourceReaderState.value.phase)
            assertEquals(null, current.viewModel.alternateSourceReaderState.value.session)
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertTrue(current.viewModel.state.value.viewerChapters?.currChapter?.state is ReaderChapter.State.Loaded)
            assertEquals(1, chapterResolutions.get())
            assertEquals(0, pageCalls.get())
            assertEquals(targetFailure, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))

            existingJobs = scopeJobs(current)
            current.viewModel.retryAlternateSourcePresentation()
            awaitReal(5_000) {
                current.viewModel.alternateSourceReaderState.first { it.phase == AlternateSourceReaderPhase.ALTERNATE }
            }
            awaitNewWorkCompletion(current, existingJobs)
            assertEquals(2, chapterResolutions.get())
            assertEquals(1, pageCalls.get())
            assertEquals(0, current.searchCalls.get())
            assertEquals(CANDIDATE_MANGA_ID, current.viewModel.manga?.id)
            assertEquals(CANDIDATE_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertEquals(RETAINED_TARGET_ID, current.viewModel.alternateSourceReaderState.value.session?.activeTargetId)
            assertEquals(null, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(sentinelFailure, SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID))
            val alternate = requireNotNull(current.viewModel.state.value.viewerChapters).currChapter
            assertTrue(alternate.state is ReaderChapter.State.Loaded)
            runCurrent()
            assertEquals(0, alternate.requestedPage)
            assertEquals(2, current.viewModel.alternateSourceReaderState.value.session?.primaryResumeRoute?.pageIndex)

            existingJobs = scopeJobs(current)
            current.viewModel.requestReturnToPrimarySource()
            val returnChoice = awaitChapterChoice(current)
            awaitNewWorkCompletion(current, existingJobs)
            val row = (returnChoice.content as AlternateSourceReaderLoadState.Content).items.single()
            current.viewModel.selectAlternateSourceChapter(row.token)
            existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceChapterSelection()
            awaitReal(5_000) {
                current.viewModel.alternateSourceReaderState.first { it.session?.currentRoute?.role == AlternateSourceReaderRouteRole.PRIMARY }
            }
            awaitNewWorkCompletion(current, existingJobs)
            runCurrent()
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertEquals(2, current.viewModel.alternateSourceReaderState.value.session?.currentRoute?.pageIndex)
            assertEquals(2, current.viewModel.state.value.viewerChapters?.currChapter?.requestedPage)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun retainedChapterPublicRetryRecoversFailedRouteReplacementWithSameChoice() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            val pageCalls = AtomicInteger()
            val requestedChapters = CopyOnWriteArrayList<String>()
            coEvery { current.candidateSource.getPageList(any()) } coAnswers {
                requestedChapters += firstArg<SChapter>().url
                if (pageCalls.incrementAndGet() == 1) throw IllegalStateException("controlled initial route replacement failure")
                assertEquals(null, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
                listOf(Page(index = 0, url = "page://replacement-retry"))
            }
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            chooseRetainedChapter(current)
            recordRetainedFailure(SENTINEL_SOURCE_ID)
            val sentinelFailure = SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID)
            var existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceChapterSelection()
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first { it is AlternateSourceReaderPresentation.RecoverableFailure }
            }
            awaitNewWorkCompletion(current, existingJobs)
            val failed = current.viewModel.alternateSourcePresentation.value as AlternateSourceReaderPresentation.RecoverableFailure
            assertEquals(AlternateSourceReaderRecoveryReason.FAILED, failed.reason)
            assertTrue(failed.canRetry)
            assertFalse(failed.invalidateTokens)
            val safeSession = requireNotNull(current.viewModel.alternateSourceReaderState.value.session)
            assertEquals(AlternateSourceReaderPhase.DEGRADED, current.viewModel.alternateSourceReaderState.value.phase)
            assertEquals(AlternateSourceReaderRouteRole.PRIMARY, safeSession.currentRoute.role)
            assertEquals(FIRST_CHAPTER_ID, safeSession.currentRoute.chapterId)
            assertEquals(1, safeSession.failedResolutionCount)
            assertEquals(null, safeSession.pendingRouteFingerprint)
            assertEquals(MANGA_ID, current.viewModel.manga?.id)
            assertEquals(FIRST_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertTrue(current.viewModel.state.value.viewerChapters?.currChapter?.state is ReaderChapter.State.Loaded)
            assertEquals(1, pageCalls.get())
            assertTrue(SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID) != null)

            existingJobs = scopeJobs(current)
            current.viewModel.retryAlternateSourcePresentation()
            awaitReal(5_000) {
                current.viewModel.alternateSourceReaderState.first { it.phase == AlternateSourceReaderPhase.ALTERNATE }
            }
            awaitNewWorkCompletion(current, existingJobs)
            val committed = requireNotNull(current.viewModel.alternateSourceReaderState.value.session)
            assertEquals(safeSession.sessionId, committed.sessionId)
            assertEquals(RETAINED_TARGET_ID, committed.activeTargetId)
            assertEquals(0, committed.failedResolutionCount)
            assertEquals(2, pageCalls.get())
            assertEquals(List(2) { CANDIDATE_CHAPTER_URL }, requestedChapters.toList())
            assertEquals(0, current.searchCalls.get())
            assertEquals(CANDIDATE_MANGA_ID, current.viewModel.manga?.id)
            assertEquals(CANDIDATE_CHAPTER_ID, current.viewModel.currentChapter?.id)
            assertEquals(null, SourceRuntimeFailureRegistry.get(CANDIDATE_SOURCE_ID))
            assertEquals(sentinelFailure, SourceRuntimeFailureRegistry.get(SENTINEL_SOURCE_ID))
            assertTrue(current.viewModel.state.value.viewerChapters?.currChapter?.state is ReaderChapter.State.Loaded)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun bestVersionReadCarriesOnlyTheChosenPairThroughNavigation() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            coEvery { current.candidateSource.getPageList(any()) } returns listOf(Page(index = 0, url = "page://choice"))
            coEvery { current.getLinks.awaitBySourceUrl(any(), any()) } returns null
            val reader = current.viewModel
            assertTrue(reader.init(CANDIDATE_MANGA_ID, CANDIDATE_CHAPTER_ID, 0, comparisonOriginId = MANGA_ID).getOrThrow())
            assertTrue(reader.alternateSourceContextActions.value.addToLibrary)
            assertFalse(reader.alternateSourceContextActions.value.returnToPrimary)
            assertTrue(reader.alternateSourceReaderState.value.session == null)
            val choice = requireNotNull(awaitReal(5_000) { reader.mainSourceGroup.first { it != null } })
            assertTrue(choice.groupId == null)
            assertEquals(CANDIDATE_MANGA_ID, choice.session.targetId)
            assertEquals(MANGA_ID, choice.session.originId)
            assertTrue(reader.returnToLibraryAfterComparison(CANDIDATE_MANGA_ID, null))
            assertFalse(reader.returnToLibraryAfterComparison(CANDIDATE_MANGA_ID, MANGA_ID))
            assertFalse(reader.returnToLibraryAfterComparison(null, null))
            coVerify(exactly = 0) { current.updateManga.awaitUpdateFavorite(CANDIDATE_MANGA_ID, true) }
            val target = requireNotNull(current.getManga.await(CANDIDATE_MANGA_ID))
            coEvery { current.updateManga.awaitUpdateFavorite(CANDIDATE_MANGA_ID, true) } returns true
            coEvery { current.getManga.await(CANDIDATE_MANGA_ID) } returns target.copy(favorite = true)
            reader.addCurrentMangaToLibrary()
            awaitReal(5_000) { reader.addedToLibraryHere.first { CANDIDATE_MANGA_ID in it } }
            assertTrue(reader.returnToLibraryAfterComparison(null, null))
            coVerify(exactly = 1) { current.updateManga.awaitUpdateFavorite(CANDIDATE_MANGA_ID, true) }
            coVerify(exactly = 0) { current.updateManga.awaitUpdateFavorite(MANGA_ID, true) }
            assertTrue(reader.openFromIntent(MANGA_ID, FIRST_CHAPTER_ID, null).getOrThrow())
            assertFalse(reader.alternateSourceContextActions.value.addToLibrary)
            assertFalse(reader.returnToLibraryAfterComparison(CANDIDATE_MANGA_ID, null))
            reader.requestUseAsMain(choice)
            assertTrue(reader.sameMangaPrompt.value == null)
            assertTrue(reader.openFromIntent(CANDIDATE_MANGA_ID, CANDIDATE_CHAPTER_ID, 0, preview = true, comparisonOriginId = MANGA_ID).getOrThrow())
            assertFalse(reader.alternateSourceContextActions.value.addToLibrary)
            assertTrue(reader.mainSourceGroup.value == null)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun swapButtonListsSourcesFromAnAlternateAndAgainFromTheOriginal() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture()
            val current = requireNotNull(fixture)
            coEvery { current.candidateSource.getPageList(any()) } returns listOf(Page(index = 0, url = "page://swap"))
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            chooseRetainedChapter(current)
            current.viewModel.confirmAlternateSourceChapterSelection()
            awaitReal(5_000) {
                current.viewModel.alternateSourceReaderState.first { it.phase == AlternateSourceReaderPhase.ALTERNATE }
            }
            awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first { it == AlternateSourceReaderPresentation.Hidden }
            }

            repeat(2) {
                current.viewModel.openAlternateSourceChooserForCurrentChapter()
                val chooser = awaitReal(5_000) {
                    current.viewModel.alternateSourcePresentation.first {
                        (it as? AlternateSourceReaderPresentation.ChoosingSource)?.content is AlternateSourceReaderLoadState.Content
                    }
                } as AlternateSourceReaderPresentation.ChoosingSource
                assertEquals(1, (chooser.content as AlternateSourceReaderLoadState.Content).items.size)
                assertEquals(MANGA_ID, current.viewModel.manga?.id)
                current.viewModel.dismissAlternateSourcePresentation()
            }
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun chapterChooserConfirmationAcceptsProvisionalAlignmentWithoutSecondPrompt() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture(mappingState = AlternateSourceBridgeMappingState.PROVISIONAL)
            val current = requireNotNull(fixture)
            ReaderViewModelTestBindings.allowBridgeReplacement()
            assertTrue(current.viewModel.init(MANGA_ID, FIRST_CHAPTER_ID, page = null).getOrThrow())
            chooseRetainedChapter(current)
            assertTrue(current.viewModel.alternateSourcePresentation.value is AlternateSourceReaderPresentation.ChoosingChapter)

            val existingJobs = scopeJobs(current)
            current.viewModel.confirmAlternateSourceChapterSelection()
            awaitReal(5_000) {
                current.viewModel.alternateSourceReaderState.first { it.phase == AlternateSourceReaderPhase.ALTERNATE }
            }
            awaitNewWorkCompletion(current, existingJobs)

            assertEquals(AlternateSourceReaderPresentation.Hidden, current.viewModel.alternateSourcePresentation.value)
            assertEquals(AlternateSourceReaderPhase.ALTERNATE, current.viewModel.alternateSourceReaderState.value.phase)
            assertEquals(AlternateSourceReaderRouteRole.ALTERNATE, current.viewModel.alternateSourceReaderState.value.session?.currentRoute?.role)
            assertEquals(CANDIDATE_CHAPTER_ID, current.viewModel.currentChapter?.id)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    // KMK v0.8.25 -->
    @Test
    fun nextRowOnTheLastChapterAsksToConfirmTheUnconfirmedPairAndTheConfirmationActs() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture(endOfSeriesMapping = true)
            val current = requireNotNull(fixture)
            ReaderViewModelTestBindings.allowBridgeReplacement()
            forgetPairConfirmation()
            stubCandidateChapterThree(current)
            assertTrue(current.viewModel.init(MANGA_ID, SECOND_CHAPTER_ID, page = null).getOrThrow())

            current.viewModel.openLinkedVersionsAhead(SECOND_CHAPTER_ID, "$CANDIDATE_SOURCE_ID:$CANDIDATE_MANGA_URL")
            val ask = awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first { it is AlternateSourceReaderPresentation.ConfirmPair }
            }
            assertTrue("an unconfirmed pair asks before reading on", ask is AlternateSourceReaderPresentation.ConfirmPair)

            // Before the fix the selection had been cleared, so confirming did nothing and the reader sat on the question.
            current.viewModel.confirmAlternateSourcePairSelection()
            val moved = awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first { it !is AlternateSourceReaderPresentation.ConfirmPair }
            }
            assertTrue("confirming must act on the Next selection, got $moved", moved !is AlternateSourceReaderPresentation.ConfirmPair)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun nextRowKeepsTheChapterMatchTheUserAlreadySaved() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture(endOfSeriesMapping = true)
            val current = requireNotNull(fixture)
            ReaderViewModelTestBindings.allowBridgeReplacement()
            // the other edition numbers its chapters differently: by number the next chapter is another entry than the saved one
            coEvery { current.candidateSource.getMangaUpdate(any(), any(), false, true) } coAnswers {
                SMangaUpdate(firstArg(), listOf(sourceChapter("/candidate/chapter/guessed", "Chapter 3", 3f)))
            }
            assertTrue(current.viewModel.init(MANGA_ID, SECOND_CHAPTER_ID, page = null).getOrThrow())

            current.viewModel.openLinkedVersionsAhead(SECOND_CHAPTER_ID, "$CANDIDATE_SOURCE_ID:$CANDIDATE_MANGA_URL")
            confirmUntilAlternate(current)

            assertEquals("the saved match is used, not the number guess", CANDIDATE_CHAPTER3_ID, current.viewModel.currentChapter?.id)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun nextRowOnTheLastChapterReadsOnFromAConfirmedPair() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture(endOfSeriesMapping = true)
            val current = requireNotNull(fixture)
            ReaderViewModelTestBindings.allowBridgeReplacement()
            stubCandidateChapterThree(current)
            assertTrue(current.viewModel.init(MANGA_ID, SECOND_CHAPTER_ID, page = null).getOrThrow())

            current.viewModel.openLinkedVersionsAhead(SECOND_CHAPTER_ID, "$CANDIDATE_SOURCE_ID:$CANDIDATE_MANGA_URL")
            val confirmations = confirmUntilAlternate(current)

            assertTrue("a confirmed pair must not ask again, saw $confirmations", "pair" !in confirmations)
            assertEquals(CANDIDATE_CHAPTER3_ID, current.viewModel.currentChapter?.id)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun pickingAVersionFromTheNextRowListReadsOnWithoutTheChapterPicker() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture(endOfSeriesMapping = true)
            val current = requireNotNull(fixture)
            ReaderViewModelTestBindings.allowBridgeReplacement()
            stubCandidateChapterThree(current)
            assertTrue(current.viewModel.init(MANGA_ID, SECOND_CHAPTER_ID, page = null).getOrThrow())

            awaitAheadAnswer(current)
            val existingJobs = scopeJobs(current)
            current.viewModel.openLinkedVersionsAhead(SECOND_CHAPTER_ID, null)
            val chooser = awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first {
                    (it as? AlternateSourceReaderPresentation.ChoosingSource)?.content is AlternateSourceReaderLoadState.Content
                }
            } as AlternateSourceReaderPresentation.ChoosingSource
            awaitNewWorkCompletion(current, existingJobs)
            val row = (chooser.content as AlternateSourceReaderLoadState.Content).items.single()
            assertTrue("the Next row opens the short list, not the full chooser", chooser.continuation)
            assertEquals(1, row.chaptersAhead)
            assertEquals(3f, row.latestChapter)
            current.viewModel.toggleAlternateSourceCandidate(row.token)

            var sawChapterPicker = false
            current.viewModel.confirmAlternateSourceCandidate()
            val confirmations = confirmUntilAlternate(current) {
                if (it is AlternateSourceReaderPresentation.ChoosingChapter) sawChapterPicker = true
            }

            assertTrue("choosing a version from the Next row must not open the chapter picker, saw $confirmations", !sawChapterPicker)
            assertEquals(CANDIDATE_CHAPTER3_ID, current.viewModel.currentChapter?.id)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun nextRowWhoseChapterIsGoneExplainsAndNeverOffersTheFinishedChapter() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture(endOfSeriesMapping = true)
            val current = requireNotNull(fixture)
            ReaderViewModelTestBindings.allowBridgeReplacement()
            stubCandidateChapterThree(current)
            assertTrue(current.viewModel.init(MANGA_ID, SECOND_CHAPTER_ID, page = null).getOrThrow())
            awaitAheadAnswer(current)
            // between the check and the tap, the other source took its chapter 3 down
            coEvery { current.candidateSource.getMangaUpdate(any(), any(), false, true) } coAnswers {
                SMangaUpdate(firstArg(), listOf(sourceChapter("/candidate/chapter/2", "Chapter 2", 2f)))
            }

            var sawChapterPicker = false
            val job = backgroundScope.launch(kotlinx.coroutines.Dispatchers.Unconfined) {
                current.viewModel.alternateSourcePresentation.collect {
                    if (it is AlternateSourceReaderPresentation.ChoosingChapter) sawChapterPicker = true
                }
            }
            current.viewModel.openLinkedVersionsAhead(SECOND_CHAPTER_ID, "$CANDIDATE_SOURCE_ID:$CANDIDATE_MANGA_URL")
            val shown = awaitReal(5_000) {
                current.viewModel.alternateSourcePresentation.first { it is AlternateSourceReaderPresentation.RecoverableFailure }
            } as AlternateSourceReaderPresentation.RecoverableFailure
            job.cancel()

            assertEquals(AlternateSourceReaderRecoveryReason.NEXT_CHAPTER_GONE, shown.reason)
            assertTrue("Retry is offered", shown.canRetry)
            assertTrue("the chapter just finished is never offered as Next", !sawChapterPicker)
            assertEquals("the stale answer is dropped, so the Next row goes away", null, current.viewModel.linkedVersionsAhead.value)

            current.viewModel.dismissAlternateSourcePresentation()
            assertEquals("Back returns to the end of the chapter", AlternateSourceReaderPresentation.Hidden, current.viewModel.alternateSourcePresentation.value)
            assertEquals(SECOND_CHAPTER_ID, current.viewModel.currentChapter?.id)
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    @Test
    fun noLinkedVersionAheadGivesNoNextRow() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fixture: Fixture? = null
        listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
        try {
            fixture = retainedFixture(endOfSeriesMapping = true)
            val current = requireNotNull(fixture)
            coEvery { current.candidateSource.getMangaUpdate(any(), any(), false, true) } coAnswers {
                SMangaUpdate(firstArg(), listOf(sourceChapter("/candidate/chapter/2", "Chapter 2", 2f)))
            }
            assertTrue(current.viewModel.init(MANGA_ID, SECOND_CHAPTER_ID, page = null).getOrThrow())

            val answer = awaitAheadAnswer(current)

            assertEquals(AlternateSourceReaderAheadPolicy.Offer.None, answer.report.offer)
            assertEquals("report=${answer.report}", 2f, answer.report.latestByKey["$CANDIDATE_SOURCE_ID:$CANDIDATE_MANGA_URL"])
        } finally {
            closeRetainedFixture(fixture)
        }
    }

    /** What the end screen does when the last chapter's end is built: ask the linked versions, then wait for the answer. */
    private suspend fun awaitAheadAnswer(current: Fixture): AlternateSourceReaderAheadState {
        // the test machine may look like a metered connection; data saving is its own rule with its own test
        uy.kohesive.injekt.Injekt.get<eu.kanade.domain.source.service.SourcePreferences>()
            .recommendationDataSaving().set(exh.recs.ForYouDataSaving.NEVER.storedValue)
        current.viewModel.checkLinkedVersionsAhead(SECOND_CHAPTER_ID)
        return try {
            awaitReal(5_000) { current.viewModel.linkedVersionsAhead.first { it != null } }!!
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError(
                "no answer: canOffer=${current.viewModel.canOfferAlternateSourceGapAction()} " +
                    "chapter=${current.viewModel.currentChapter?.id} presentation=${current.viewModel.alternateSourcePresentation.value}",
            )
        }
    }

    private fun forgetPairConfirmation() {
        coEvery { ReaderViewModelTestBindings.getIdentityDecisions.await(any()) } returns null
        coEvery { ReaderViewModelTestBindings.getIdentityDecisions.awaitAll() } returns emptyList()
    }

    private fun stubCandidateChapterThree(current: Fixture) {
        coEvery { current.candidateSource.getMangaUpdate(any(), any(), false, true) } coAnswers {
            SMangaUpdate(firstArg(), listOf(sourceChapter(CANDIDATE_CHAPTER3_URL, "Chapter 3", 3f)))
        }
    }

    /** Taps through whatever confirmation the reader asks for, once each, until it is reading from the other source. */
    private suspend fun confirmUntilAlternate(
        current: Fixture,
        onPresentation: (AlternateSourceReaderPresentation) -> Unit = {},
    ): List<String> {
        val asked = mutableListOf<String>()
        try {
            awaitReal(10_000) {
                while (current.viewModel.alternateSourceReaderState.value.phase != AlternateSourceReaderPhase.ALTERNATE) {
                    val presentation = current.viewModel.alternateSourcePresentation.value
                    onPresentation(presentation)
                    when {
                        presentation is AlternateSourceReaderPresentation.ConfirmPair && "pair" !in asked -> {
                            asked += "pair"
                            current.viewModel.confirmAlternateSourcePairSelection()
                        }
                        presentation is AlternateSourceReaderPresentation.ConfirmProvisional && "provisional" !in asked -> {
                            asked += "provisional"
                            current.viewModel.confirmProvisionalAlternateSourceSelection()
                        }
                    }
                    kotlinx.coroutines.delay(20)
                }
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError(
                "stuck: asked=$asked presentation=${current.viewModel.alternateSourcePresentation.value} " +
                    "state=${current.viewModel.alternateSourceReaderState.value.phase} chapter=${current.viewModel.currentChapter?.id}",
            )
        }
        return asked
    }
    // KMK <--

    private suspend fun chooseRetainedChapter(current: Fixture) {
        chooseRetainedManga(current)
        val existingJobs = scopeJobs(current)
        current.viewModel.confirmAlternateSourceCandidate()
        val choice = awaitChapterChoice(current)
        awaitNewWorkCompletion(current, existingJobs)
        current.viewModel.selectAlternateSourceChapter((choice.content as AlternateSourceReaderLoadState.Content).items.single().token)
    }

    private fun retainedFixture(
        mappingState: AlternateSourceBridgeMappingState = AlternateSourceBridgeMappingState.CONFIRMED,
        // KMK v0.8.25: also save the match for the place after the last chapter (no following chapter)
        endOfSeriesMapping: Boolean = false,
    ): Fixture {
        val current = fixture()
        val candidateManga = current.originManga.copy(
            id = CANDIDATE_MANGA_ID,
            source = CANDIDATE_SOURCE_ID,
            url = CANDIDATE_MANGA_URL,
        )
        val candidateChapter = retainedCandidateChapter()
        every { current.sourceManager.getOrStub(CANDIDATE_SOURCE_ID) } returns current.candidateSource
        coEvery { current.getManga.await(CANDIDATE_MANGA_ID) } returns candidateManga
        coEvery { current.getManga.await(CANDIDATE_MANGA_URL, CANDIDATE_SOURCE_ID) } returns candidateManga
        coEvery { current.getManga.await(ORIGIN_MANGA_URL, ORIGIN_SOURCE_ID) } returns current.originManga
        coEvery { current.getChapter.await(CANDIDATE_CHAPTER_ID) } returns candidateChapter
        coEvery { current.getChapter.await(CANDIDATE_CHAPTER_URL, CANDIDATE_MANGA_ID) } returns candidateChapter
        current.originChapters.forEach { chapter ->
            coEvery { current.getChapter.await(chapter.url, MANGA_ID) } returns chapter
        }
        coEvery { current.getChaptersByMangaId.await(CANDIDATE_MANGA_ID, any()) } returns listOf(candidateChapter)
        if (endOfSeriesMapping) {
            val chapterThree = candidateChapter.copy(
                id = CANDIDATE_CHAPTER3_ID,
                sourceOrder = 0,
                url = CANDIDATE_CHAPTER3_URL,
                name = "Chapter 3",
                chapterNumber = 3.0,
            )
            coEvery { current.getChapter.await(CANDIDATE_CHAPTER3_ID) } returns chapterThree
            coEvery { current.getChapter.await(CANDIDATE_CHAPTER3_URL, CANDIDATE_MANGA_ID) } returns chapterThree
            coEvery { current.getChaptersByMangaId.await(CANDIDATE_MANGA_ID, any()) } returns listOf(candidateChapter, chapterThree)
        }
        coEvery { ReaderViewModelTestBindings.getMangaByUrlAndSourceId.await(CANDIDATE_MANGA_URL, CANDIDATE_SOURCE_ID) } returns candidateManga
        coEvery { ReaderViewModelTestBindings.getMangaByUrlAndSourceId.await(ORIGIN_MANGA_URL, ORIGIN_SOURCE_ID) } returns current.originManga

        val now = System.currentTimeMillis() - 1_000L
        val state = AlternateSourceBridgeState(
            bridge = AlternateSourceBridge(
                key = retainedBridgeKey(),
                version = AlternateSourceBridgePolicy.CURRENT_VERSION,
                continuationPrimaryChapterUrl = current.originChapters[1].url,
                returnAfterAlternateChapterUrl = CANDIDATE_CHAPTER_URL,
                createdAt = now,
                updatedAt = now,
            ),
            mappings = listOf(
                AlternateSourceBridgeMapping(
                    key = AlternateSourceBridgeMappingKey(retainedBridgeKey(), RETAINED_TARGET_ID),
                    alternateChapterUrl = CANDIDATE_CHAPTER_URL,
                    precedingPrimaryChapterUrl = current.originChapters[0].url,
                    followingPrimaryChapterUrl = current.originChapters[1].url,
                    relation = AlternateSourceBridgeMappingRelation.PRIMARY_MISSING,
                    state = mappingState,
                    version = AlternateSourceBridgePolicy.CURRENT_VERSION,
                    createdAt = now,
                    updatedAt = now,
                ),
            ) + if (endOfSeriesMapping) {
                listOf(
                    AlternateSourceBridgeMapping(
                        key = AlternateSourceBridgeMappingKey(retainedBridgeKey(), END_OF_SERIES_TARGET_ID),
                        alternateChapterUrl = CANDIDATE_CHAPTER3_URL,
                        precedingPrimaryChapterUrl = current.originChapters[1].url,
                        followingPrimaryChapterUrl = null,
                        relation = AlternateSourceBridgeMappingRelation.PRIMARY_MISSING,
                        state = AlternateSourceBridgeMappingState.CONFIRMED,
                        version = AlternateSourceBridgePolicy.CURRENT_VERSION,
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            } else {
                emptyList()
            },
        )
        coEvery { ReaderViewModelTestBindings.getAlternateSourceBridge.await(retainedBridgeKey()) } returns state
        coEvery { ReaderViewModelTestBindings.getAlternateSourceBridge.awaitAllBridges() } returns listOf(state.bridge)
        coEvery { ReaderViewModelTestBindings.getAlternateSourceBridge.awaitAllMappings() } returns state.mappings
        val confirmation = CrossSourceIdentityDecisionPolicy.userDecision(
            CrossSourceIdentityDecisionPolicy.canonicalPair(retainedBridgeKey().primary, retainedBridgeKey().alternate),
            CrossSourceIdentityDecisionValue.USER_CONFIRMED,
            previous = null,
            timestamp = now,
        )
        coEvery { ReaderViewModelTestBindings.getIdentityDecisions.await(confirmation.pair) } returns confirmation
        coEvery { ReaderViewModelTestBindings.getIdentityDecisions.awaitAll() } returns listOf(confirmation)
        coEvery { current.candidateSource.getMangaUpdate(any(), any(), false, true) } coAnswers {
            SMangaUpdate(firstArg(), listOf(sourceChapter(CANDIDATE_CHAPTER_URL, "Chapter 1", 1f)))
        }
        coEvery { current.candidateSource.getPageList(any()) } returns listOf(Page(index = 0, url = "page://candidate"))
        coEvery { current.originSource.getMangaUpdate(any(), any(), false, true) } coAnswers {
            // A distinct number keeps the public return path on the explicit chapter chooser.
            SMangaUpdate(firstArg(), listOf(sourceChapter(current.originChapters[0].url, "Return special", 3f)))
        }
        current.viewModel.viewModelScope.launch { current.viewModel.eventFlow.collect {} }
        current.releaseSearch.countDown()
        return current
    }

    private fun retainedBridgeKey() = AlternateSourceBridgeKey(
        primary = CrossSourceRecordKey(ORIGIN_SOURCE_ID, ORIGIN_MANGA_URL),
        alternate = CrossSourceRecordKey(CANDIDATE_SOURCE_ID, CANDIDATE_MANGA_URL),
    )

    private fun retainedCandidateChapter() = Chapter.create().copy(
        id = CANDIDATE_CHAPTER_ID,
        mangaId = CANDIDATE_MANGA_ID,
        sourceOrder = 1,
        url = CANDIDATE_CHAPTER_URL,
        name = "Chapter 1",
        chapterNumber = 1.0,
    )

    private fun sourceChapter(url: String, name: String, number: Float) = SChapter.create().apply {
        this.url = url
        this.name = name
        chapter_number = number
    }

    private suspend fun chooseRetainedManga(current: Fixture): AlternateSourceReaderPresentation.ChoosingSource {
        val existingJobs = scopeJobs(current)
        current.viewModel.openAlternateSourceChooser(FIRST_CHAPTER_ID, SECOND_CHAPTER_ID)
        val chooser = awaitReal(5_000) {
            current.viewModel.alternateSourcePresentation.first {
                (it as? AlternateSourceReaderPresentation.ChoosingSource)?.content is AlternateSourceReaderLoadState.Content
            }
        } as AlternateSourceReaderPresentation.ChoosingSource
        awaitNewWorkCompletion(current, existingJobs)
        val row = (chooser.content as AlternateSourceReaderLoadState.Content).items.single()
        current.viewModel.toggleAlternateSourceCandidate(row.token)
        return current.viewModel.alternateSourcePresentation.value as AlternateSourceReaderPresentation.ChoosingSource
    }

    private suspend fun awaitChapterChoice(current: Fixture): AlternateSourceReaderPresentation.ChoosingChapter =
        awaitReal(5_000) {
            current.viewModel.alternateSourcePresentation.first {
                val choice = it as? AlternateSourceReaderPresentation.ChoosingChapter
                choice != null && choice.content !== AlternateSourceReaderLoadState.Loading
            }
        } as AlternateSourceReaderPresentation.ChoosingChapter

    private fun scopeJobs(current: Fixture): Set<Job> =
        current.viewModel.viewModelScope.coroutineContext[Job]!!.children.toSet()

    private suspend fun awaitNewWorkCompletion(current: Fixture, existingJobs: Set<Job>) {
        val owned = scopeJobs(current).filterNot { it in existingJobs }
        if (owned.isNotEmpty()) awaitReal(5_000) { owned.joinAll() }
    }

    private suspend fun closeRetainedFixture(current: Fixture?) {
        current?.releaseSearch?.countDown()
        val jobs = current?.let(::scopeJobs).orEmpty().toList()
        try {
            store.clear()
            if (jobs.isNotEmpty()) awaitReal(5_000) { jobs.joinAll() }
        } finally {
            try {
                listOf(ORIGIN_SOURCE_ID, CANDIDATE_SOURCE_ID, SENTINEL_SOURCE_ID).forEach(SourceRuntimeFailureRegistry::clear)
                ReaderViewModelTestBindings.restore()
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    private fun recordRetainedFailure(sourceId: Long) {
        SourceRuntimeFailureRegistry.record(
            SourceRuntimeFailure(
                sourceId = sourceId,
                sourceName = "Retained fixture $sourceId",
                sourceLang = "en",
                operation = SourceRuntimeOperation.MangaUpdate,
                kind = SourceRuntimeFailureKind.Internal,
                throwable = IllegalStateException("controlled retained failure"),
            ),
        )
    }

    private fun fixture(
        flags: SetMangaViewerFlags = mockk(relaxed = true),
        downloadAhead: Int = 0,
        incognito: Boolean = false,
        chapterSorting: Long = Manga.CHAPTER_SORTING_SOURCE,
        viewerFlags: Long = 0,
        savedState: SavedStateHandle = SavedStateHandle(),
        updateChapter: UpdateChapter = mockk(relaxed = true),
        pageCount: Int = 1,
        syncPreferences: (FakePreferenceStore) -> SyncPreferences = ::SyncPreferences,
        getCategories: GetCategories = mockk { coEvery { await(any<Long>()) } returns emptyList() },
        prepareLibrary: (LibraryPreferences) -> Unit = {},
    ): Fixture {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val preferenceStore = FakePreferenceStore()
        val readerPreferences = ReaderPreferences(preferenceStore)
        val sourcePreferences = SourcePreferences(preferenceStore)
        val getLinks = mockk<GetCrossSourceMangaLinks>(relaxed = true)
        ReaderViewModelTestBindings.install(application, readerPreferences, sourcePreferences, preferenceStore, getLinks)
        val manga = Manga.create().copy(
            id = MANGA_ID,
            source = ORIGIN_SOURCE_ID,
            url = ORIGIN_MANGA_URL,
            ogTitle = CANDIDATE_TITLE,
            chapterFlags = chapterSorting,
            viewerFlags = viewerFlags,
        )
        val chapters = listOf(
            Chapter.create().copy(
                id = FIRST_CHAPTER_ID,
                mangaId = MANGA_ID,
                sourceOrder = 1,
                url = "/chapter/1",
                name = "Chapter 1",
                chapterNumber = 1.0,
            ),
            Chapter.create().copy(
                id = SECOND_CHAPTER_ID,
                mangaId = MANGA_ID,
                sourceOrder = 2,
                url = "/chapter/2",
                name = "Chapter 2",
                chapterNumber = 2.0,
            ),
        )
        val originSource = httpSource(ORIGIN_SOURCE_ID, "Origin")
        val candidateSource = httpSource(CANDIDATE_SOURCE_ID, "Candidate")
        val sourceManager = mockk<SourceManager>(relaxed = true) {
            every { isInitialized } returns MutableStateFlow(true)
            every { getOrStub(ORIGIN_SOURCE_ID) } returns originSource
            every { get(ORIGIN_SOURCE_ID) } returns originSource
            every { get(CANDIDATE_SOURCE_ID) } returns candidateSource
            every { getVisibleSources() } returns listOf(candidateSource)
        }
        val searchEntered = CountDownLatch(1)
        val releaseSearch = CountDownLatch(1)
        val searchReturned = CountDownLatch(1)
        val searchReturnedNormally = AtomicBoolean(false)
        val searchCalls = AtomicInteger()
        val candidate = SManga.create().apply {
            title = CANDIDATE_TITLE
            url = CANDIDATE_MANGA_URL
        }
        coEvery { candidateSource.getSearchManga(any(), any(), any<FilterList>()) } coAnswers {
            searchCalls.incrementAndGet()
            searchEntered.countDown()
            try {
                check(releaseSearch.await(5, TimeUnit.SECONDS)) { "test did not release the controlled source search" }
                val result = MangasPage(listOf(candidate), hasNextPage = false)
                searchReturnedNormally.set(true)
                result
            } finally {
                searchReturned.countDown()
            }
        }
        coEvery { originSource.getPageList(any()) } returns
            if (pageCount == 1) listOf(Page(index = 0, url = "page://one")) else List(pageCount) { Page(it, url = "page://$it") }
        val updateManga = mockk<UpdateManga>(relaxed = true)
        val getManga = mockk<GetManga>(relaxed = true)
        coEvery { getManga.await(MANGA_ID) } returns manga
        val getChapter = mockk<GetChapter>(relaxed = true)
        val chapterReads = CopyOnWriteArrayList<Long>()
        coEvery { getChapter.await(FIRST_CHAPTER_ID) } coAnswers {
            chapterReads += FIRST_CHAPTER_ID
            chapters[0]
        }
        coEvery { getChapter.await(SECOND_CHAPTER_ID) } coAnswers {
            chapterReads += SECOND_CHAPTER_ID
            chapters[1]
        }
        val getChaptersByMangaId = mockk<GetChaptersByMangaId>(relaxed = true)
        coEvery { getChaptersByMangaId.await(MANGA_ID, any()) } returns chapters
        val chapterCache = ReaderViewModelTestBindings.chapterCache
        every { chapterCache.getPageListFromCache(any()) } throws IllegalStateException("synthetic page-list cache miss")
        val upsertHistory = mockk<UpsertHistory>(relaxed = true)
        val downloadManager = mockk<DownloadManager>(relaxed = true)
        val tempFileManager = mockk<UniFileTempFileManager>(relaxed = true)
        val getNextChapters = mockk<GetNextChapters>(relaxed = true)
        val downloadPreferences = DownloadPreferences(preferenceStore)
        downloadPreferences.autoDownloadWhileReading.set(downloadAhead)
        val incognitoState = mockk<GetIncognitoState>().also { every { it.await(any()) } returns incognito }

        val downloadProvider = mockk<DownloadProvider>(relaxed = true)
        val viewModel = ReaderViewModel(
            savedState = savedState,
            sourceManager = sourceManager,
            downloadManager = downloadManager,
            downloadProvider = downloadProvider,
            tempFileManager = tempFileManager,
            imageSaver = mockk<ImageSaver>(relaxed = true),
            readerPreferences = readerPreferences,
            basePreferences = BasePreferences(application, preferenceStore),
            downloadPreferences = downloadPreferences,
            trackPreferences = TrackPreferences(preferenceStore),
            trackChapter = mockk<TrackChapter>(relaxed = true),
            recordLocalTrackedChapterProgress = mockk<RecordLocalTrackedChapterProgress>(relaxed = true),
            getManga = getManga,
            updateManga = updateManga,
            getChapter = getChapter,
            getChaptersByMangaId = getChaptersByMangaId,
            getNextChapters = getNextChapters,
            upsertHistory = upsertHistory,
            updateChapter = updateChapter,
            setMangaViewerFlags = flags,
            getIncognitoState = incognitoState,
            libraryPreferences = LibraryPreferences(preferenceStore).also(prepareLibrary),
            syncPreferences = syncPreferences(preferenceStore),
            uiPreferences = UiPreferences(preferenceStore),
            getFlatMetadataById = mockk<GetFlatMetadataById>(relaxed = true),
            getMergedMangaById = mockk<GetMergedMangaById>(relaxed = true),
            getMergedReferencesById = mockk<GetMergedReferencesById>(relaxed = true),
            getMergedChaptersByMangaId = mockk<GetMergedChaptersByMangaId>(relaxed = true),
            setMangaTasteBatch = mockk<SetMangaTasteBatch>(relaxed = true),
            getCrossSourceMangaLinks = getLinks,
            sourcePreferencesForRatingPrompt = sourcePreferences,
            getMangaTasteForRatingPrompt = mockk<GetMangaTaste>(relaxed = true),
            confirmedMangaGroupTargets = mockk<ConfirmedMangaGroupTargets>(relaxed = true),
            getCategories = getCategories,
            localTrackerRepository = mockk<LocalTrackerRepository>(relaxed = true),
            confirmedGroupLocalTrackingPropagator = mockk<ConfirmedGroupLocalTrackingPropagator>(relaxed = true),
        )
        store.put("reader", viewModel)
        return Fixture(
            viewModel,
            searchEntered,
            releaseSearch,
            searchReturned,
            searchReturnedNormally,
            searchCalls,
            candidateSource,
            chapterReads,
            getLinks,
            manga,
            chapters,
            originSource,
            updateManga,
            getManga,
            getChapter,
            getChaptersByMangaId,
            sourceManager,
            preferenceStore,
            readerPreferences,
            upsertHistory,
            downloadManager = downloadManager,
            downloadProvider = downloadProvider,
            tempFileManager = tempFileManager,
            getNextChapters = getNextChapters,
        )
    }

    private fun httpSource(id: Long, name: String): HttpSource = mockk<HttpSource>(relaxed = true).also { source ->
        every { source.id } returns id
        every { source.name } returns name
        every { source.lang } returns "en"
        every { source.supportsLatest } returns false
    }

    private suspend fun <T> awaitReal(timeoutMillis: Long, block: suspend () -> T): T =
        withContext(Dispatchers.Default) {
            withTimeout(timeoutMillis) { block() }
        }

    private data class Fixture(
        val viewModel: ReaderViewModel,
        val searchEntered: CountDownLatch,
        val releaseSearch: CountDownLatch,
        val searchReturned: CountDownLatch,
        val searchReturnedNormally: AtomicBoolean,
        val searchCalls: AtomicInteger,
        val candidateSource: HttpSource,
        val chapterReads: CopyOnWriteArrayList<Long>,
        val getLinks: GetCrossSourceMangaLinks,
        val originManga: Manga,
        val originChapters: List<Chapter>,
        val originSource: HttpSource,
        val updateManga: UpdateManga,
        val getManga: GetManga,
        val getChapter: GetChapter,
        val getChaptersByMangaId: GetChaptersByMangaId,
        val sourceManager: SourceManager,
        val preferenceStore: FakePreferenceStore,
        val readerPreferences: ReaderPreferences,
        val upsertHistory: UpsertHistory,
        val downloadManager: DownloadManager,
        val downloadProvider: DownloadProvider,
        val tempFileManager: UniFileTempFileManager,
        val getNextChapters: GetNextChapters,
    )

    private object ReaderViewModelTestBindings {
        val chapterCache = mockk<ChapterCache>(relaxed = true)
        val getAlternateSourceBridge = mockk<GetAlternateSourceBridge>(relaxed = true)
        val replaceAlternateSourceBridge = mockk<ReplaceAlternateSourceBridge>(relaxed = true)
        val getMangaByUrlAndSourceId = mockk<GetMangaByUrlAndSourceId>(relaxed = true)
        val getIdentityDecisions = mockk<GetCrossSourceIdentityDecisions>(relaxed = true)
        private val replaceIdentityDecisions = mockk<ReplaceCrossSourceIdentityDecisions>(relaxed = true)
        private val networkToLocalManga = mockk<NetworkToLocalManga>(relaxed = true)
        private val syncChaptersWithSource = mockk<SyncChaptersWithSource>(relaxed = true)
        private var previousScope: InjektScope? = null

        fun install(
            application: Application,
            readerPreferences: ReaderPreferences,
            sourcePreferences: SourcePreferences,
            preferenceStore: PreferenceStore,
            getLinks: GetCrossSourceMangaLinks,
        ) {
            check(previousScope == null) { "ReaderViewModel Injekt scope already installed" }
            clearMocks(
                getAlternateSourceBridge,
                replaceAlternateSourceBridge,
                getMangaByUrlAndSourceId,
                getIdentityDecisions,
                replaceIdentityDecisions,
                networkToLocalManga,
                syncChaptersWithSource,
                chapterCache,
            )
            previousScope = Injekt
            val isolatedScope = InjektScope(DefaultRegistrar())
            coEvery { networkToLocalManga.invoke(any<List<Manga>>(), any()) } answers { firstArg() }
            isolatedScope.importModule(
                object : InjektModule {
                    override fun InjektRegistrar.registerInjectables() {
                        addSingletonFactory<PreferenceStore> { preferenceStore }
                        addSingletonFactory<GetCrossSourceMangaLinks> { getLinks }
                        addSingletonFactory<Application> { application }
                        addSingletonFactory<GetCustomMangaInfo> {
                            val customInfo = mockk<GetCustomMangaInfo>()
                            every { customInfo.get(any()) } returns null
                            customInfo
                        }
                        addSingletonFactory<ChapterCache> { chapterCache }
                        addSingletonFactory<GetAlternateSourceBridge> { getAlternateSourceBridge }
                        addSingletonFactory<ReplaceAlternateSourceBridge> { replaceAlternateSourceBridge }
                        addSingletonFactory<GetMangaByUrlAndSourceId> { getMangaByUrlAndSourceId }
                        addSingletonFactory<GetCrossSourceIdentityDecisions> { getIdentityDecisions }
                        addSingletonFactory<ReplaceCrossSourceIdentityDecisions> { replaceIdentityDecisions }
                        addSingletonFactory<NetworkToLocalManga> { networkToLocalManga }
                        addSingletonFactory<SyncChaptersWithSource> { syncChaptersWithSource }
                        addSingletonFactory<ReaderPreferences> { readerPreferences }
                        addSingletonFactory<SourcePreferences> { sourcePreferences }
                    }
                },
            )
            Injekt = isolatedScope
        }

        fun restore() {
            val original = previousScope ?: return
            try {
                Injekt = original
            } finally {
                previousScope = null
            }
        }

        fun allowBridgeReplacement() {
            coEvery { replaceAlternateSourceBridge.await(any()) } returns true
        }
    }

    private companion object {
        const val MANGA_ID = 81_021L
        const val FIRST_CHAPTER_ID = 81_022L
        const val SECOND_CHAPTER_ID = 81_023L
        const val ORIGIN_SOURCE_ID = 81_024L
        const val CANDIDATE_SOURCE_ID = 81_025L
        const val CANDIDATE_TITLE = "Controlled Reader Candidate"
        const val ORIGIN_MANGA_URL = "/origin-reader"
        const val CANDIDATE_MANGA_URL = "/candidate-reader"
        const val CANDIDATE_MANGA_ID = 81_026L
        const val CANDIDATE_CHAPTER_ID = 81_027L
        const val SENTINEL_SOURCE_ID = 81_028L
        const val CANDIDATE_CHAPTER_URL = "/candidate/chapter/1"
        const val RETAINED_TARGET_ID = "223e4567-e89b-42d3-a456-426614174000"
        const val END_OF_SERIES_TARGET_ID = "323e4567-e89b-42d3-a456-426614174000"
        const val CANDIDATE_CHAPTER3_ID = 81_029L
        const val CANDIDATE_CHAPTER3_URL = "/candidate/chapter/3"
    }
}

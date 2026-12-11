package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.text.TextUtils
import com.hippo.unifile.UniFile
import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import mihon.domain.source.interactor.UpdateMangaFromRemote
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StorageManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.io.File
import java.io.IOException

class DownloadFolderOwnershipTest {
    @TempDir lateinit var downloads: File
    private lateinit var originalInjekt: InjektScope

    @BeforeEach
    fun setUp() {
        originalInjekt = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply { addSingleton<Json>(Json) }
        mockkStatic(TextUtils::class)
        every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(TextUtils::class)
        Injekt = originalInjekt
    }

    @Test
    fun failedOwnershipStaysUnavailableUntilRegistrationDurablyResavesEveryClaim() {
        val store = FakePreferenceStore()
        val ownership = DownloadFolderOwnership(store)
        val first = DownloadFolderOwnership.SourceFolder(1L, "Source")
        val second = DownloadFolderOwnership.SourceFolder(2L, "Source")
        val owner = DownloadFolderOwnership.MangaOwner(10L, "/title")
        assertTrue(ownership.recordSources(listOf(first), emptyList()))
        store.failWrites = true
        assertNull(ownership.recordTitle(1L, "Title", setOf(owner)))
        assertNull(ownership.snapshot())
        assertFalse(ownership.recordSources(listOf(first), emptyList()))
        store.failWrites = false
        assertNull(ownership.snapshot())
        assertNull(ownership.cleanUnclaimedTitle(1L, "Title") { error("unverified deletion") })
        assertTrue(ownership.recordSources(listOf(second), emptyList()))
        val restored = checkNotNull(DownloadFolderOwnership(store).snapshot())
        assertEquals(setOf(1L, 2L), restored.sourceClaimants("Source"))
        assertEquals(setOf(owner), restored.titleOwners(1L, "Title"))
    }

    @Test
    fun orphanCleanupDoesNotLetAnUnclaimedPathBeClaimedMidDelete() {
        val ownership = DownloadFolderOwnership(FakePreferenceStore())
        val owner = DownloadFolderOwnership.MangaOwner(10L, "/title")

        val deleted = ownership.cleanUnclaimedTitle(2L, "Title") {
            assertNull(ownership.recordTitle(2L, "title", setOf(owner)))
            true
        }
        assertEquals(true, deleted)
        assertTrue(requireNotNull(ownership.recordTitle(2L, "Title", setOf(owner))).isTitleClaimed(2L, "title"))
        assertNull(ownership.cleanUnclaimedTitle<Boolean>(2L, "title") { error("Claimed folder must be kept") })
    }

    @Test
    fun `equal stub still records the actual live source key before it changes`() = runBlocking<Unit> {
        val alpha = FixtureSource(1, "Stub Label", "Live: Alpha (EN)")
        val stableStub = StubSource.from(alpha)
        val manga = row(7, "/alpha", "Title")
        val first = Fixture(alpha, manga)
        assertTrue(first.provider.recordSourceFolders(listOf(alpha), listOf(stableStub)))
        val oldRoot = File(downloads, first.provider.getSourceDirName(alpha))
        writeChapter(oldRoot.resolve("Title"), "Chapter 4", "alpha")

        val changed = FixtureSource(1, "Stub Label", "New folder (EN)")
        val reopened = Fixture(changed, manga, prefs = first.reopenedPreferences())
        assertTrue(reopened.provider.recordSourceFolders(listOf(changed), listOf(stableStub)))
        assertEquals("alpha", reopened.chapter(manga, "Chapter 4"))
        assertFalse(File(downloads, reopened.provider.getSourceDirName(changed)).exists())

        val contender = FixtureSource(2, "Beta", "Live? Alpha (EN)")
        assertTrue(reopened.provider.recordSourceFolders(listOf(changed, contender), listOf(stableStub)))
        assertNull(reopened.chapter(manga, "Chapter 4"))
        assertNull(reopened.provider.findOwnedChapterDir("Chapter 4", null, "/chapter/4", row(8, "/beta", "Title", 2), contender))
        assertEquals("alpha", oldRoot.resolve("Title/Chapter 4.cbz").readText())
    }

    @Test
    fun `two title refreshes retain the old path for late writes and keep other owners separate`() = runBlocking<Unit> {
        val source = FixtureSource(1, "Fixture", "Fixture (EN)")
        val queued = row(7, "/queued", "Old: Title")
        val peer = row(8, "/peer", "Peer Title")
        val third = row(9, "/third", "Newest")
        val first = Fixture(source, queued, peer, third)
        first.register()
        val root = downloads.resolve(first.provider.getSourceDirName(source))
        writeChapter(root.resolve(first.provider.getMangaDirName(peer.ogTitle)), "Chapter 4", "peer")
        writeChapter(root.resolve(first.provider.getMangaDirName(queued.ogTitle)), "Chapter 1", "before refresh")
        writeChapter(root.resolve("Newest"), "Chapter 4", "unowned")

        first.refresh(queued, "Middle")
        first.refresh(first.rows.getValue(queued.id), "Newest")
        // Another URL now uses the old sanitized name. Its real chapter belongs to Peer Title.
        first.refresh(peer, "Old? Title")
        val reopened = Fixture(source, *first.rows.values.toTypedArray(), prefs = first.reopenedPreferences())
        reopened.register()
        val oldFolder = reopened.provider.getMangaDir(queued, source).getOrThrow()
        assertEquals(first.provider.getMangaDirName(queued.ogTitle), oldFolder.name)
        writeChapter(File(requireNotNull(oldFolder.filePath)), "Chapter 4", "late")
        writeChapter(File(requireNotNull(oldFolder.filePath)), "Chapter 8", "late only")

        val newest = reopened.rows.getValue(queued.id)
        val renamedPeer = reopened.rows.getValue(peer.id)
        assertEquals("late", reopened.chapter(newest, "Chapter 4"))
        assertEquals("peer", reopened.chapter(renamedPeer, "Chapter 4"))
        assertNull(reopened.chapter(renamedPeer, "Chapter 8"))
        assertEquals("late only", reopened.chapter(newest, "Chapter 8"))
        assertNull(reopened.chapter(third, "Chapter 4"))
    }

    @Test
    fun `a queued title with no old folder writes to its current title after refresh`() = runBlocking<Unit> {
        val source = FixtureSource(1, "Fixture", "Fixture (EN)")
        val queued = row(7, "/queued", "Old")
        val fixture = Fixture(source, queued)
        fixture.register()

        fixture.refresh(queued, "Middle")
        fixture.refresh(fixture.rows.getValue(queued.id), "Newest")
        fixture.rows[8] = row(8, "/peer", "Old")

        val folder = fixture.provider.getMangaDir(queued, source).getOrThrow()
        assertEquals("Newest", folder.name)
        assertNull(requireNotNull(folder.parentFile).findFile("Old"))
        writeChapter(File(requireNotNull(folder.filePath)), "Chapter 4", "late")
        assertEquals("late", fixture.chapter(fixture.rows.getValue(queued.id), "Chapter 4"))
        assertNull(fixture.chapter(fixture.rows.getValue(8), "Chapter 4"))
    }

    @Test
    fun `legacy bytes with two known current claimants remain in place and unreadable as either title`() = runBlocking<Unit> {
        val source = FixtureSource(1, "Fixture", "Fixture (EN)")
        val a = row(7, "/a", "Same: Title")
        val b = row(8, "/b", "Same? Title")
        val fixture = Fixture(source, a, b)
        fixture.register()
        val shared = downloads.resolve(fixture.provider.getSourceDirName(source)).resolve(fixture.provider.getMangaDirName(a.ogTitle))
        writeChapter(shared, "Chapter 4", "unknown")

        assertNull(fixture.chapter(a, "Chapter 4"))
        fixture.refresh(a, "Renamed")
        assertNull(fixture.chapter(b, "Chapter 4"))
        assertNull(fixture.chapter(fixture.rows.getValue(a.id), "Chapter 4"))
        assertEquals("unknown", shared.resolve("Chapter 4.cbz").readText())
    }

    @Test
    fun `case changes keep original path addressable with no provider staging`() = runBlocking<Unit> {
        val source = FixtureSource(1, "Fixture", "Fixture (EN)")
        val manga = row(7, "/a", "Original")
        val fixture = Fixture(source, manga)
        fixture.register()
        val root = downloads.resolve(fixture.provider.getSourceDirName(source))
        writeChapter(root.resolve("Original"), "Chapter 4", "original")
        fixture.refresh(manga, "original")
        assertEquals("original", fixture.chapter(fixture.rows.getValue(manga.id), "Chapter 4"))
        assertEquals(listOf("Original"), root.list()!!.toList())
    }

    @Test
    fun `new row reusing an old id does not inherit that URL's downloads`() = runBlocking<Unit> {
        val source = FixtureSource(1, "Fixture", "Fixture (EN)")
        val old = row(7, "/old", "Original")
        val fixture = Fixture(source, old)
        fixture.register()
        val root = downloads.resolve(fixture.provider.getSourceDirName(source))
        writeChapter(root.resolve("Original"), "Chapter 4", "old")
        fixture.refresh(old, "Departed")
        val replacement = row(7, "/new", "Original")
        fixture.rows[replacement.id] = replacement
        assertNull(fixture.chapter(replacement, "Chapter 4"))
    }

    @Test
    fun `allocation requires the current registration before and after a suspended lookup`() = runBlocking<Unit> {
        val source = FixtureSource(1, "Source", "Source (EN)")
        val manga = row(7, "/manga", "Cached title")
        val fixture = Fixture(source, manga)
        assertTrue(fixture.provider.getMangaDir(manga, source).isFailure)
        assertFalse(fixture.provider.retainMangaFolder(manga, source, "Remote rename"))
        verify(exactly = 0) { fixture.storage.getDownloadsDirectory() }

        fixture.register()
        val token = requireNotNull(fixture.provider.currentSourceFolderRegistration)
        val before = fixture.reopenedPreferences().getAll()
        val resumeRead = CompletableDeferred<Unit>()
        fixture.beforeMangaRead = { resumeRead.await() }
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            fixture.provider.getMangaDir(manga, source, token)
        }
        assertFalse(pending.isCompleted)
        fixture.provider.beginSourceRegistration()
        fixture.register()
        resumeRead.complete(Unit)
        assertTrue(pending.await().isFailure)
        assertTrue(downloads.listFiles().orEmpty().isEmpty())
        assertEquals(before, fixture.reopenedPreferences().getAll())

        val current = requireNotNull(fixture.provider.currentSourceFolderRegistration)
        val directory = fixture.provider.getMangaDir(manga, source, current).getOrThrow()
        assertEquals(manga.ogTitle, directory.name)
        assertThrows(IOException::class.java) {
            fixture.provider.writeToCurrentDestination(token, directory) { error("Stale destination was used") }
        }
        assertEquals(directory, fixture.provider.writeToCurrentDestination(current, directory) { directory })
    }

    @Test
    fun `existing chapter completion cannot mark a chapter from a superseded root or registration`() = runBlocking<Unit> {
        val source = FixtureSource(1, "Source", "Source (EN)")
        val manga = row(7, "/manga", "Cached title")
        val fixture = Fixture(source, manga)
        fixture.register()
        val token = requireNotNull(fixture.provider.currentSourceFolderRegistration)
        val folder = fixture.provider.getMangaDir(manga, source, token).getOrThrow()
        val statuses = mutableListOf<String>()

        val alternate = downloads.resolve("replacement").apply { mkdir() }
        every { fixture.storage.getDownloadsDirectory() } returns UniFile.fromFile(alternate)
        assertNull(fixture.provider.withCurrentDownloadFolder(token, folder) { statuses.add("old root") })
        every { fixture.storage.getDownloadsDirectory() } returns UniFile.fromFile(downloads)

        fixture.register()
        assertNull(fixture.provider.withCurrentDownloadFolder(token, folder) { statuses.add("old token") })
        val current = requireNotNull(fixture.provider.currentSourceFolderRegistration)
        assertEquals(true, fixture.provider.withCurrentDownloadFolder(current, folder) { statuses.add("downloaded") })
        assertEquals(listOf("downloaded"), statuses)
    }

    private fun row(id: Long, url: String, title: String, source: Long = 1) =
        Manga.create().copy(id = id, source = source, url = url, ogTitle = title)

    private fun writeChapter(folder: File, name: String, contents: String) {
        folder.mkdirs()
        File(folder, "$name.cbz").writeText(contents)
    }

    private class FixtureSource(id: Long, name: String, private val display: String) : Source by StubSource(id, "en", name) {
        lateinit var remoteTitle: String

        override fun toString(): String = display

        override suspend fun getMangaUpdate(
            manga: SManga,
            chapters: List<SChapter>,
            fetchDetails: Boolean,
            fetchChapters: Boolean,
        ) = SMangaUpdate(manga.apply { title = remoteTitle }, emptyList())
    }

    private inner class Fixture(
        private val source: FixtureSource,
        vararg manga: Manga,
        private val prefs: FakePreferenceStore = FakePreferenceStore(),
    ) {
        val rows = manga.associateBy { it.id }.toMutableMap()
        private val context = mockk<Context> {
            every { getSharedPreferences(any(), any()) } returns mockk()
            every { resources } returns mockk(relaxed = true)
            every { getString(any<Int>()) } returns "Download folder unavailable"
        }
        var beforeMangaRead: suspend () -> Unit = {}
        private val mangaRepository = mockk<MangaRepository> {
            coEvery { getMangaBySourceId(any()) } coAnswers { rows.values.filter { it.source == firstArg<Long>() } }
            coEvery { getMangaById(any()) } coAnswers {
                beforeMangaRead()
                rows.getValue(firstArg())
            }
            coEvery { update(any()) } coAnswers {
                val update = firstArg<MangaUpdate>()
                val before = rows.getValue(update.id)
                rows[update.id] = before.copy(ogTitle = update.title ?: before.ogTitle)
                true
            }
        }
        private val libraryPreferences = LibraryPreferences(prefs)
        private val downloadPreferences = DownloadPreferences(prefs)
        val storage = mockk<StorageManager> { every { getDownloadsDirectory() } returns UniFile.fromFile(downloads) }
        val provider = DownloadProvider(
            context,
            storage,
            libraryPreferences,
            downloadPreferences,
            mangaRepository,
            prefs,
        )
        private val sourceManager = mockk<SourceManager> { every { getOrStub(source.id) } returns source }
        private val manager = DownloadManager(
            context,
            provider,
            mockk(),
            mockk(),
            sourceManager,
            downloadPreferences,
            eu.kanade.domain.source.service.SourcePreferences(prefs),
            mockk(),
        )
        private val remote = UpdateMangaFromRemote(
            sourceManager,
            mockk<ChapterRepository> { coEvery { getChapterByMangaId(any(), any()) } returns emptyList() },
            mangaRepository,
            mockk<SyncChaptersWithSource>(),
            mockk(),
            libraryPreferences,
            manager,
        )

        suspend fun register() {
            assertTrue(provider.recordSourceFolders(listOf(source), listOf(StubSource.from(source))))
        }

        fun reopenedPreferences(): FakePreferenceStore = FakePreferenceStore().apply {
            for ((key, value) in prefs.getAll()) {
                if (value is Set<*>) assertTrue(getStringSet(key).commit(value.filterIsInstance<String>().toSet()))
            }
        }

        suspend fun refresh(manga: Manga, title: String) {
            source.remoteTitle = title
            assertEquals(title, remote(manga, fetchDetails = true).getOrThrow().manga.ogTitle)
        }

        suspend fun chapter(manga: Manga, name: String): String? =
            provider.findOwnedChapterDir(name, null, "/fixture-chapter", manga, source)?.openInputStream()?.bufferedReader()?.use { it.readText() }
    }
}

package eu.kanade.tachiyomi.data.download

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.extension.SourceOwnerIndex
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.storage.FolderProvider
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.domain.storage.service.StoragePreferences
import java.io.File
import java.lang.reflect.Proxy
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class DownloadStorageRegressionInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val temporaryFolder = TemporaryFolder.builder().parentFolder(context.cacheDir).assureDeletion().build()

    @Test
    fun outsideLibraryCleanupCountsVerifiedDownloadsAndKeepsOtherFiles() = runBlocking {
        val fixture = Fixture(temporaryFolder.root)
        val directory = fixture.chapter(1)
        val archive = fixture.chapter(2)
        val wrongAddress = fixture.chapter(3)
        val unknown = fixture.chapter(4)
        val wrongSeries = fixture.chapter(5)
        val oldDomain = fixture.chapter(6)
        val validDirectory = fixture.writeDirectory(directory, fixture.web(directory))
        val validArchive = fixture.writeArchive(archive, fixture.web(archive))
        val preserved = listOf(
            fixture.writeDirectory(wrongAddress, fixture.web(directory)),
            fixture.writeArchive(unknown),
            fixture.writeDirectory(wrongSeries, fixture.web(wrongSeries), series = "Another series"),
            fixture.writeArchive(oldDomain, "https://old.fixture.invalid${oldDomain.url}"),
            fixture.titleFolder.resolve("notes.txt").apply { writeText("Keep this file") },
        )
        val chapters = listOf(directory, archive, wrongAddress, unknown, wrongSeries, oldDomain)
        fixture.register()
        val folder = checkNotNull(fixture.provider.findMangaDir(fixture.manga, fixture.source))
        val lookup = checkNotNull(fixture.provider.chapterStatusLookup())
        assertTrue(lookup.ownsCleanupFolder(folder, fixture.manga))
        val names = unambiguousDownloadNames(chapters, chapters.mapTo(hashSetOf()) { it.id }, fixture.provider)

        suspend fun scan(counts: CleanupCounts) {
            counts.deleteKnownDownloads(folder, names.keys, outsideLibrary = { !fixture.manga.favorite }) { name, file ->
                fixture.provider.matchesCleanupChapter(file, folder, fixture.source, names.getValue(name)) &&
                    lookup.ownsCleanupFolder(folder, fixture.manga)
            }
        }

        val preview = CleanupCounts(countOnly = true)
        scan(preview)
        assertEquals(2, preview.downloads)
        assertEquals(2, preview.found.size)
        assertFalse(preview.incomplete)
        (preserved + validDirectory + validArchive).forEach { assertTrue(it.name, it.exists()) }

        val cleanup = CleanupCounts(only = preview.found)
        scan(cleanup)
        assertEquals(2, cleanup.downloads)
        assertFalse(cleanup.incomplete)
        assertFalse(validDirectory.exists())
        assertFalse(validArchive.exists())
        preserved.forEach { assertTrue(it.name, it.exists()) }
    }

    @Test
    fun customComicInfoTitleStillRequiresExactChapterUrl() = runBlocking {
        val fixture = Fixture(temporaryFolder.root)
        val chapter = fixture.chapter(1)
        val customTitle = "Renamed series"
        val archive = fixture.writeArchive(chapter, fixture.web(chapter), series = customTitle)
        fixture.register()
        val folder = checkNotNull(fixture.provider.findMangaDir(fixture.manga, fixture.source))
        val ownership = checkNotNull(fixture.provider.chapterStatusLookup())
        val listed = checkNotNull(folder.findFile(archive.name))

        assertTrue(ownership.ownsCleanupFolder(folder, fixture.manga))
        assertFalse(fixture.provider.matchesCleanupChapter(listed, folder, fixture.source, chapter))
        assertTrue(fixture.provider.matchesCleanupChapter(listed, folder, fixture.source, chapter, customTitle))
        assertFalse(
            fixture.provider.matchesCleanupChapter(listed, folder, fixture.source, chapter.copy(url = "/another"), customTitle),
        )
    }

    @Test
    fun downloadSpaceAcceptsPreviousCustomTitleOnlyForAUniqueExactChapterUrl() = runBlocking {
        val fixture = Fixture(temporaryFolder.root)
        val chapter = fixture.chapter(1)
        val wrong = fixture.chapter(2)
        val ambiguous = fixture.chapter(3)
        val other = fixture.chapter(4)
        val previousTitle = "Previous custom title"
        fixture.source.chapterUrlAliases[other.url] = ambiguous.url
        val renamed = fixture.writeArchive(chapter, fixture.web(chapter), series = previousTitle)
        val wrongUrl = fixture.writeArchive(wrong, fixture.web(chapter), series = previousTitle)
        val ambiguousUrl = fixture.writeArchive(ambiguous, fixture.web(ambiguous), series = previousTitle)
        fixture.register()

        suspend fun scan(counts: CleanupCounts) = scanDownloadSpace(
            fixture.provider,
            fixture.manga,
            fixture.source,
            listOf(chapter, wrong, ambiguous, other),
            counts,
            stillEligible = { true },
            withChapter = { _, delete -> delete() },
        )
        // The title has been reset so only the exact chapter URL can identify the old download.
        val preview = CleanupCounts(countOnly = true, isolateDirectories = true)
        scan(preview)
        assertEquals(1, preview.downloads)

        val cleanup = CleanupCounts(only = preview.found, isolateDirectories = true)
        scan(cleanup)
        assertEquals(1, cleanup.downloads)
        assertFalse(renamed.exists())
        assertTrue(wrongUrl.isFile)
        assertTrue(ambiguousUrl.isFile)
    }

    @Test
    fun downloadSpaceDeletesOnlyConfirmedUnambiguousChaptersAndKeepsNewlyQueuedOnes() = runBlocking {
        val fixture = Fixture(temporaryFolder.root)
        val directory = fixture.chapter(1)
        val archive = fixture.chapter(2)
        val changed = fixture.chapter(3)
        val queued = fixture.chapter(4)
        val ambiguous = fixture.chapter(5)
        val mixed = fixture.chapter(6)
        val late = fixture.chapter(7)
        val validDirectory = fixture.writeDirectory(directory, fixture.web(directory))
        val validArchive = fixture.writeArchive(archive, fixture.web(archive))
        val changedArchive = fixture.writeArchive(changed, fixture.web(changed))
        val queuedArchive = fixture.writeArchive(queued, fixture.web(queued))
        val ambiguousDirectory = fixture.writeDirectory(ambiguous, fixture.web(ambiguous))
        val ambiguousArchive = fixture.writeArchive(ambiguous, fixture.web(ambiguous))
        val mixedDirectory = fixture.writeDirectory(mixed, fixture.web(mixed))
        val nestedNote = mixedDirectory.resolve("notes.txt").apply { writeText("Keep") }
        val titleNote = fixture.titleFolder.resolve("notes.txt").apply { writeText("Keep") }
        fixture.register()
        val chapters = listOf(directory, archive, changed, queued, ambiguous, mixed, late)

        val preview = CleanupCounts(countOnly = true, isolateDirectories = true)
        scanDownloadSpace(
            fixture.provider,
            fixture.manga,
            fixture.source,
            chapters,
            preview,
            stillEligible = { true },
            withChapter = { _, delete -> delete() },
        )
        assertEquals(4, preview.downloads)
        assertEquals(
            validDirectory.listFiles()!!.sumOf { it.length() } + validArchive.length() + changedArchive.length() + queuedArchive.length(),
            preview.bytes,
        )
        assertTrue(validDirectory.isDirectory && validArchive.isFile)

        changedArchive.appendText("changed after confirmation")
        val lateArchive = fixture.writeArchive(late, fixture.web(late))
        val cleanup = CleanupCounts(only = preview.found, isolateDirectories = true)
        scanDownloadSpace(
            fixture.provider,
            fixture.manga,
            fixture.source,
            chapters,
            cleanup,
            stillEligible = { true },
            withChapter = { chapter, delete -> if (chapter == queued) null else delete() },
        )
        assertEquals(2, cleanup.downloads)
        assertFalse(validDirectory.exists())
        assertFalse(validArchive.exists())
        listOf(changedArchive, queuedArchive, ambiguousDirectory, ambiguousArchive, nestedNote, titleNote, lateArchive).forEach {
            assertTrue(it.name, it.exists())
        }
        assertTrue(fixture.titleFolder.isDirectory)
    }

    @Test
    fun downloadSpaceKeepsAChapterIfAnotherMatchingDownloadAppearsBeforeConfirmation() = runBlocking {
        val fixture = Fixture(temporaryFolder.root)
        val chapter = fixture.chapter(1)
        val archive = fixture.writeArchive(chapter, fixture.web(chapter))
        fixture.register()
        val preview = CleanupCounts(countOnly = true)
        scanDownloadSpace(
            fixture.provider,
            fixture.manga,
            fixture.source,
            listOf(chapter),
            preview,
            stillEligible = { true },
            withChapter = { _, delete -> delete() },
        )
        assertEquals(1, preview.downloads)

        val directory = fixture.writeDirectory(chapter, fixture.web(chapter))
        val cleanup = CleanupCounts(only = preview.found)
        scanDownloadSpace(
            fixture.provider,
            fixture.manga,
            fixture.source,
            listOf(chapter),
            cleanup,
            stillEligible = { true },
            withChapter = { _, delete -> delete() },
        )
        assertEquals(0, cleanup.downloads)
        assertTrue(archive.isFile)
        assertTrue(directory.isDirectory)
    }

    @Test
    fun coldAndWarmChapterDetectionAgreeOnCompletedDownloads() = runBlocking {
        val fixture = Fixture(temporaryFolder.root)
        val directory = fixture.chapter(1)
        val archive = fixture.chapter(2)
        val bare = fixture.chapter(3)
        val partial = fixture.chapter(4).let { it.copy(name = it.name + Downloader.TMP_DIR_SUFFIX) }
        val absent = fixture.chapter(5)
        fixture.writeDirectory(directory, fixture.web(directory))
        fixture.writeArchive(archive, fixture.web(archive))
        fixture.titleFolder.resolve(bare.name).writeText("Bare file")
        fixture.writeDirectory(partial)
        fixture.register()
        val chapters = listOf(directory, archive, bare, partial, absent)
        val expected = setOf(directory.id, archive.id)
        val lookup = checkNotNull(fixture.provider.chapterStatusLookup())

        assertEquals(expected, lookup.downloadedIds(fixture.manga, fixture.source, chapters) { _, _, _ -> null })

        // Use the same directory listing as the download index for the warm lookup.
        val indexedNames = fixture.titleFolder.asUniFile().listChapterNames(context, requireComplete = true)
        assertEquals(setOf(directory.name, archive.name), indexedNames)
        var indexHits = 0
        val warm = lookup.downloadedIds(fixture.manga, fixture.source, chapters) { sourceName, titleName, relevant ->
            assertEquals(fixture.titleFolder.parentFile?.name, sourceName)
            assertEquals(fixture.titleFolder.name, titleName)
            indexHits++
            indexedNames.intersect(relevant)
        }

        assertEquals(1, indexHits)
        assertEquals(expected, warm)
        assertTrue(lookup.isCurrent())
    }

    @Test
    fun unavailableRootRejectsNewLookupsAndInvalidatesAnExistingLookup() = runBlocking {
        val fixture = Fixture(temporaryFolder.root)
        val chapter = fixture.chapter(1)
        val download = fixture.writeDirectory(chapter, fixture.web(chapter))
        fixture.register()
        val folder = checkNotNull(fixture.provider.findMangaDir(fixture.manga, fixture.source))
        val lookup = checkNotNull(fixture.provider.chapterStatusLookup())
        assertTrue(lookup.ownsCleanupFolder(folder, fixture.manga))
        val downloaded = lookup.downloadedIds(fixture.manga, fixture.source, listOf(chapter)) { _, _, _ -> null }
        assertEquals(setOf(chapter.id), downloaded)

        fixture.statusRoot = temporaryFolder.root.resolve("absent").asUniFile()

        assertNull(fixture.provider.chapterStatusLookup())
        assertFalse(lookup.isCurrent())
        assertFalse(lookup.ownsCleanupFolder(folder, fixture.manga))
        assertTrue(download.isDirectory)
    }

    @Test
    fun changedExtensionAndUninstallInvalidateVisibleIcons() {
        val source = FixtureSource()
        val index = SourceOwnerIndex()
        fun installed(version: Long, color: Int) = Extension.Installed(
            name = "Example",
            pkgName = "example.test.sample",
            versionName = version.toString(),
            versionCode = version,
            libVersion = 1.0,
            lang = "en",
            isNsfw = false,
            signatureHash = "",
            pkgFactory = null,
            sources = listOf(source),
            icon = ColorDrawable(color),
            isShared = false,
        )
        val first = installed(1, Color.BLUE)
        val changed = installed(2, Color.RED)
        var packages = mapOf(first.pkgName to first)
        fun icon() = index.lookup(packages, source.id)?.icon as? ColorDrawable
        assertEquals(Color.BLUE, icon()?.color)
        repeat(100) { assertTrue(icon() === first.icon) }
        packages = mapOf(changed.pkgName to changed)
        assertEquals(Color.RED, icon()?.color)
        packages = emptyMap()
        assertNull(icon())
        packages = mapOf(first.pkgName to first)
        assertEquals(Color.BLUE, icon()?.color)
    }

    @Test
    fun refreshDiscoversANewArchiveAndOpensItsPageWithoutNetwork() = runBlocking {
        val fixture = Fixture(temporaryFolder.root)
        fixture.register()
        val chapter = fixture.chapter(15)
        val chapters = listOf(chapter)
        suspend fun badges() = checkNotNull(fixture.provider.chapterStatusLookup())
            .downloadedIds(fixture.manga, fixture.source, chapters) { _, _, _ -> null }
        assertTrue(badges().isEmpty())
        val archive = fixture.writeArchive(chapter, fixture.web(chapter))
        assertEquals(setOf(chapter.id), badges())
        val restored = Fixture(temporaryFolder.root, mangaId = 77L)
        restored.register()
        val provider = restored.provider
        assertTrue(provider.findChapterDirs(chapters, restored.manga, restored.source).second.isEmpty())
        val restoredChapters = listOf(restored.chapter(15))
        val opened = provider.findChapterDirs(restoredChapters, restored.manga, restored.source).second.single().second
        assertEquals(archive.name, opened.name)
        ZipInputStream(checkNotNull(opened.openInputStream())).use { stream ->
            assertEquals("001.jpg", stream.nextEntry.name)
            assertTrue(stream.readBytes().contentEquals(byteArrayOf(1, 2, 3)))
        }
        // Only the disposable test fixture changes. An unfinished name must not count.
        assertTrue(archive.renameTo(File(archive.parentFile, "unrelated.bin")))
        assertTrue(badges().isEmpty())
    }

    private inner class Fixture(base: File, mangaId: Long = 1L) {
        val source = FixtureSource()
        val manga = Manga.create().copy(id = mangaId, source = source.id, url = "/series", ogTitle = "Sample title")
        private val preferences = FixturePreferences()
        private val folders = object : FolderProvider {
            override fun directory() = base
            override fun path() = base.asUniFile().uri.toString()
        }
        private val storage = StorageManager(context, StoragePreferences(folders, preferences))
        private val root = checkNotNull(storage.getDownloadsDirectory())
        var statusRoot = root
        val provider = DownloadProvider(
            context = context,
            storageManager = storage,
            libraryPreferences = LibraryPreferences(preferences),
            downloadPreferences = DownloadPreferences(preferences),
            mangaRepository = fixtureRepository(manga),
            ownershipPreferences = preferences,
            mangaDatabase = { error("Fixture must never open a database") },
            mangaSqlDriver = { error("Fixture must never open a SQL driver") },
            chapterStatusRoot = { statusRoot },
        )
        val titleFolder = File(checkNotNull(root.uri.path))
            .resolve(provider.getSourceDirName(source))
            .resolve(provider.getMangaDirName(manga.ogTitle))
            .apply { check(isDirectory || mkdirs()) }

        suspend fun register() {
            assertTrue(provider.recordSourceFolders(listOf(source), emptyList()))
        }

        fun chapter(number: Int) = Chapter.create().copy(
            id = number.toLong(),
            mangaId = manga.id,
            name = "Chapter $number",
            url = "${manga.url}/chapter-$number",
        )

        fun web(chapter: Chapter) = source.baseUrl + chapter.url

        fun writeDirectory(chapter: Chapter, web: String? = null, series: String = manga.ogTitle): File =
            titleFolder.resolve(chapter.name).apply {
                check(mkdir())
                resolve("001.jpg").writeBytes(byteArrayOf(1, 2, 3))
                if (web != null) resolve(COMIC_INFO_FILE).writeText(comicInfo(series, web))
            }

        fun writeArchive(chapter: Chapter, web: String? = null, series: String = manga.ogTitle): File =
            titleFolder.resolve("${chapter.name}.cbz").apply {
                ZipOutputStream(outputStream()).use { zip ->
                    zip.putNextEntry(ZipEntry("001.jpg"))
                    zip.write(byteArrayOf(1, 2, 3))
                    zip.closeEntry()
                    if (web != null) {
                        zip.putNextEntry(ZipEntry(COMIC_INFO_FILE))
                        zip.write(comicInfo(series, web).encodeToByteArray())
                        zip.closeEntry()
                    }
                }
            }
    }

    private class FixtureSource : HttpSource() {
        override val id = 42L
        override val name = "Download test fixture"
        override val baseUrl = "https://download.fixture.invalid"
        override val lang = "en"
        override val supportsLatest = false

        val chapterUrlAliases = mutableMapOf<String, String>()

        override fun getChapterUrl(chapter: SChapter): String = baseUrl + (chapterUrlAliases[chapter.url] ?: chapter.url)
    }

    // The production in-memory store does not implement sets, which hold the folder claims.
    private class FixturePreferences : PreferenceStore by InMemoryPreferenceStore() {
        private val sets = mutableMapOf<String, InMemoryPreference<Set<String>>>()

        override fun getStringSet(key: String, defaultValue: Set<String>) =
            sets.getOrPut(key) { InMemoryPreference(key, null, defaultValue) }
    }

    private companion object {
        fun File.asUniFile(): UniFile = checkNotNull(UniFile.fromFile(this))

        fun comicInfo(series: String, web: String) = "<ComicInfo><Series>$series</Series><Web>$web</Web></ComicInfo>"

        fun fixtureRepository(manga: Manga): MangaRepository {
            val type = MangaRepository::class.java
            return type.cast(
                Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
                    check(method.name == "getMangaBySourceId") { "Unexpected fixture repository call: ${method.name}" }
                    if (args?.firstOrNull() == manga.source) listOf(manga) else emptyList<Manga>()
                },
            )
        }
    }
}

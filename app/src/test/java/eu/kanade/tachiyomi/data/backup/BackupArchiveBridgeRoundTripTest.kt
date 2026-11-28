package eu.kanade.tachiyomi.data.backup

import android.app.Application
import android.content.Context
import android.net.Uri
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backup.create.BackupCreator
import eu.kanade.tachiyomi.data.backup.create.BackupFileWriter
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.SourcesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.TasteBackupCreator
import eu.kanade.tachiyomi.data.backup.create.writeBackupFile
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupMangaSourceQualitySignal
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreOutcome
import eu.kanade.tachiyomi.data.backup.restore.BackupRestorer
import eu.kanade.tachiyomi.data.backup.restore.RestoreOptions
import eu.kanade.tachiyomi.data.backup.restore.restorers.CategoriesRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.ExtensionStoreRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.FeedRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.SavedSearchRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.TasteRestorer
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.preferenceKey
import exh.ocr.OcrIndexRepository
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tachiyomi.core.common.preference.AndroidPreferenceStore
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
import tachiyomi.data.openInMemoryTestDriver
import tachiyomi.data.taste.AlternateSourceBridgeRepositoryImpl
import tachiyomi.data.taste.MangaSourceQualitySignalRepositoryImpl
import tachiyomi.data.taste.TasteRepositoryImpl
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMergedManga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaSourceQualitySignals
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.model.AlternateSourceBridgePolicy
import tachiyomi.domain.taste.model.AlternateSourceBridgeState
import tachiyomi.domain.taste.model.AlternateSourceBridgeTargetResolution
import tachiyomi.domain.taste.model.MangaSourceQualitySignal
import tachiyomi.domain.taste.model.bridge
import tachiyomi.domain.taste.model.bridgeMapping
import tachiyomi.domain.taste.repository.AlternateSourceBridgeRepository
import tachiyomi.domain.taste.repository.TasteRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addFactory
import uy.kohesive.injekt.api.addSingletonFactory
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class BackupArchiveBridgeRoundTripTest {

    @Test
    fun `automatic rotation waits for validation and manual failure preserves the partial output`() = runTest {
        bindArchiveDecoderAndValidationDependencies()
        val context = RuntimeEnvironment.getApplication() as Context
        val directory = Files.createTempDirectory("backup-file-lifecycle").toFile()
        try {
            val prefix = BackupCreator.getFilename().substringBeforeLast('_').substringBeforeLast('_')
            val previous = (1..4).map { day ->
                File(directory, "${prefix}_2020-01-0${day}_00-00.tachibk").apply { writeText("old-$day") }
            }
            val options = backupOptions().copy(tasteProfile = false, appSettings = true)
            val invalidWriter = BackupFileWriter { file, _ ->
                file.openOutputStream().use { it.write(1) }
            }
            val invalid = runCatching {
                fileLifecycleCreator(context, true, invalidWriter).backup(Uri.fromFile(directory), options)
            }
            assertTrue(invalid.isFailure)
            assertEquals(previous.map { it.name }.toSet(), directory.listFiles().orEmpty().map { it.name }.toSet())
            assertEquals(listOf("old-1", "old-2", "old-3", "old-4"), previous.map { it.readText() })

            val replacement = fileLifecycleCreator(context, true).backup(Uri.fromFile(directory), options)
            val decoded = BackupDecoder(context, ProtoBuf).decode(Uri.parse(replacement))
            assertEquals("fixture", (decoded.backupPreferences.single().value as StringPreferenceValue).value)
            assertFalse(previous.first().exists())
            assertEquals(4, directory.listFiles().orEmpty().size)

            val manual = File(directory, "manual.tachibk").apply { createNewFile() }
            val failed = runCatching {
                fileLifecycleCreator(context, false, invalidWriter).backup(Uri.fromFile(manual), options)
            }
            assertTrue(failed.isFailure)
            assertEquals(1L, manual.length())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `settings write failures from both sections produce a partial restore outcome`() = runTest {
        bindArchiveDecoderAndValidationDependencies()
        val context = RuntimeEnvironment.getApplication() as Context
        val file = Files.createTempFile("backup-settings-outcome", ".tachibk").toFile()
        try {
            val uri = Uri.fromFile(file)
            val appStore = FakePreferenceStore().apply {
                getString("fixture_setting").set("fixture")
                getBoolean("fixture_toggle").set(true)
            }
            val source = mockk<ConfigurableSource>()
            every { source.id } returns 990_123L
            val sourceManager = mockk<SourceManager>()
            every { sourceManager.getAll() } returns listOf(source)
            val sourceKey = source.preferenceKey()
            val sourceSetting = BackupPreference("fixture_source_setting", StringPreferenceValue("source fixture"))
            val sourceStore = context.getSharedPreferences(sourceKey, Context.MODE_PRIVATE)
            assertTrue(sourceStore.edit().putString(sourceSetting.key, "source fixture").commit())

            val options = backupOptions().copy(tasteProfile = false, appSettings = true, sourceSettings = true)
            fileLifecycleCreator(
                context,
                auto = false,
                preferenceCreator = PreferenceBackupCreator(sourceManager, appStore),
            ).backup(uri, options)

            val decoded = BackupDecoder(context, ProtoBuf).decode(uri)
            assertEquals(2, decoded.backupPreferences.size)
            assertEquals(
                setOf(
                    BackupPreference("fixture_setting", StringPreferenceValue("fixture")),
                    BackupPreference("fixture_toggle", BooleanPreferenceValue(true)),
                ),
                decoded.backupPreferences.toSet(),
            )
            assertEquals(listOf(BackupSourcePreferences(sourceKey, listOf(sourceSetting))), decoded.backupSourcePreferences)

            val preferenceRestorer = mockk<PreferenceRestorer>()
            coEvery { preferenceRestorer.restoreApp(decoded.backupPreferences, null) } returns 2
            coEvery { preferenceRestorer.restoreSource(decoded.backupSourcePreferences) } returns 1
            val notifier = mockk<BackupNotifier>(relaxed = true)
            val restorer = BackupRestorer(
                context = context,
                notifier = notifier,
                isSync = false,
                categoriesRestorer = mockk(relaxed = true),
                preferenceRestorer = preferenceRestorer,
                extensionStoreRestorer = mockk(relaxed = true),
                mangaRestorer = mockk(relaxed = true),
                savedSearchRestorer = mockk(relaxed = true),
                feedRestorer = mockk(relaxed = true),
                tasteRestorer = mockk(relaxed = true),
                localTrackerBackupRestorer = mockk(relaxed = true),
                ocrIndexRepository = mockk(relaxed = true),
            )
            val outcome = restorer.restore(uri, restoreOptions().copy(tasteProfile = false, appSettings = true, sourceSettings = true))
            assertEquals(BackupRestoreOutcome.PartialSuccess(restoredCount = 2, errorCount = 3), outcome)
            coVerify(exactly = 1) { preferenceRestorer.restoreApp(decoded.backupPreferences, null) }
            coVerify(exactly = 1) { preferenceRestorer.restoreSource(decoded.backupSourcePreferences) }
            verify { notifier.showRestoreComplete(any(), 3, any(), any(), false) }
        } finally {
            file.delete()
        }
    }

    private fun fileLifecycleCreator(
        context: Context,
        auto: Boolean,
        writer: BackupFileWriter = BackupFileWriter(::writeBackupFile),
        tasteCreator: TasteBackupCreator = mockk(relaxed = true),
        preferenceCreator: PreferenceBackupCreator = PreferenceBackupCreator(
            mockk(relaxed = true),
            FakePreferenceStore().apply { getString("fixture_setting").set("fixture") },
        ),
    ): BackupCreator {
        val favorites = mockk<GetFavorites>()
        coEvery { favorites.await() } returns emptyList()
        val mergedManga = mockk<GetMergedManga>()
        coEvery { mergedManga.await() } returns emptyList()
        return BackupCreator(
            context = context,
            isAutoBackup = auto,
            parser = ProtoBuf,
            getFavorites = favorites,
            backupPreferences = mockk(relaxed = true),
            mangaRepository = mockk(relaxed = true),
            categoriesBackupCreator = mockk(relaxed = true),
            mangaBackupCreator = mockk(relaxed = true),
            preferenceBackupCreator = preferenceCreator,
            extensionStoresBackupCreator = mockk(relaxed = true),
            sourcesBackupCreator = mockk(relaxed = true),
            feedBackupCreator = mockk(relaxed = true),
            tasteBackupCreator = tasteCreator,
            localTrackerBackupCreator = mockk(relaxed = true),
            savedSearchBackupCreator = mockk(relaxed = true),
            getMergedManga = mergedManga,
            fileWriter = writer,
        )
    }

    private data class Repositories(
        val driver: JdbcSqliteDriver,
        val taste: TasteRepositoryImpl,
        val manga: MangaRepositoryImpl,
        val bridge: AlternateSourceBridgeRepositoryImpl,
        val qualitySignals: MangaSourceQualitySignalRepositoryImpl,
    )

    private fun freshRepositories(): Repositories {
        val driver = openInMemoryTestDriver()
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
            driver = driver,
            taste = TasteRepositoryImpl(handler),
            manga = MangaRepositoryImpl(handler),
            bridge = AlternateSourceBridgeRepositoryImpl(handler),
            qualitySignals = MangaSourceQualitySignalRepositoryImpl(handler),
        )
    }

    private fun tasteBackupCreator(
        tasteRepository: TasteRepository,
        bridgeRepository: AlternateSourceBridgeRepository,
        sourcePreferences: SourcePreferences,
        qualitySignals: GetMangaSourceQualitySignals = mockk(relaxed = true),
    ) = TasteBackupCreator(
        tasteRepository = tasteRepository,
        alternateSourceBridgeRepository = bridgeRepository,
        getMangaTaste = GetMangaTaste(tasteRepository),
        getTagTaste = mockk(relaxed = true),
        getTagAliases = mockk(relaxed = true),
        getDisabledSources = mockk(relaxed = true),
        getCrossSourceMangaLinks = GetCrossSourceMangaLinks(tasteRepository),
        getCrossSourceGroupPrimary = GetCrossSourceGroupPrimary(tasteRepository),
        getMangaSourceQualitySignals = qualitySignals,
        sourcePreferences = sourcePreferences,
    )

    private fun tasteRestorer(
        tasteRepository: TasteRepository,
        mangaRepository: MangaRepository,
        bridgeRepository: AlternateSourceBridgeRepository,
        sourcePreferences: SourcePreferences,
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
        upsertCrossSourceMangaLinks =
        tachiyomi.domain.taste.interactor.UpsertCrossSourceMangaLinks(tasteRepository),
        getCrossSourceGroupPrimary = GetCrossSourceGroupPrimary(tasteRepository),
        getMangaSourceQualitySignals = mockk(relaxed = true),
        upsertMangaSourceQualitySignal = mockk(relaxed = true),
        sourcePreferences = sourcePreferences,
    )

    @Test
    fun `populated bridge archive round trips through creation decode and full restore`() = runTest {
        bindArchiveDecoderAndValidationDependencies()

        val source = freshRepositories()
        val target = freshRepositories()
        val archiveDirectory = Files.createTempDirectory("bridge-archive-round-trip").toFile()
        val archiveFile = File(archiveDirectory, "populated-bridge.tachibk").apply { createNewFile() }
        val context = RuntimeEnvironment.getApplication() as Context
        val sourcePreferences = SourcePreferences(
            AndroidPreferenceStore(
                context,
                context.getSharedPreferences("bridge-archive-source-preferences", Context.MODE_PRIVATE),
            ),
        )
        val targetPreferences = SourcePreferences(
            AndroidPreferenceStore(
                context,
                context.getSharedPreferences("bridge-archive-target-preferences", Context.MODE_PRIVATE),
            ),
        )

        try {
            val route = bridge(
                continuationUrl = "/chapter/next",
                returnAfterUrl = "/chapter/alternate",
                automaticReturn = true,
            )
            val mapping = bridgeMapping()
            source.bridge.upsert(AlternateSourceBridgeState(route, listOf(mapping)))

            val getFavorites = mockk<GetFavorites>()
            coEvery { getFavorites.await() } returns emptyList()
            val getMergedManga = mockk<GetMergedManga>()
            coEvery { getMergedManga.await() } returns emptyList()
            val sourceManager = mockk<SourceManager>(relaxed = true)
            val creator = BackupCreator(
                context = context,
                isAutoBackup = false,
                parser = ProtoBuf,
                getFavorites = getFavorites,
                backupPreferences = mockk(relaxed = true),
                mangaRepository = mockk(relaxed = true),
                categoriesBackupCreator = mockk(relaxed = true),
                mangaBackupCreator = mockk(relaxed = true),
                preferenceBackupCreator = mockk(relaxed = true),
                extensionStoresBackupCreator = mockk(relaxed = true),
                sourcesBackupCreator = SourcesBackupCreator(sourceManager),
                feedBackupCreator = mockk(relaxed = true),
                tasteBackupCreator = tasteBackupCreator(source.taste, source.bridge, sourcePreferences),
                localTrackerBackupCreator = mockk(relaxed = true),
                savedSearchBackupCreator = mockk(relaxed = true),
                getMergedManga = getMergedManga,
            )
            val uri = Uri.fromFile(archiveFile)
            val createdUri = creator.backup(uri, backupOptions())

            assertEquals(uri.toString(), createdUri)
            val prefix = Files.newInputStream(archiveFile.toPath()).use { input ->
                byteArrayOf(input.read().toByte(), input.read().toByte())
            }
            assertEquals("BackupCreator must write gzip bytes", 0x1f, prefix[0].toInt() and 0xff)
            assertEquals("BackupCreator must write gzip bytes", 0x8b, prefix[1].toInt() and 0xff)

            val archived = BackupDecoder(context, ProtoBuf).decode(uri)
            assertEquals(1, archived.backupAlternateSourceBridges.size)
            assertEquals(1, archived.backupAlternateSourceBridgeMappings.size)

            val restored = BackupRestorer(
                context = context,
                notifier = mockk(relaxed = true),
                isSync = false,
                categoriesRestorer = mockk<CategoriesRestorer>(relaxed = true),
                preferenceRestorer = mockk<PreferenceRestorer>(relaxed = true),
                extensionStoreRestorer = mockk<ExtensionStoreRestorer>(relaxed = true),
                mangaRestorer = mockk<MangaRestorer>(relaxed = true),
                savedSearchRestorer = mockk<SavedSearchRestorer>(relaxed = true),
                feedRestorer = mockk<FeedRestorer>(relaxed = true),
                tasteRestorer = tasteRestorer(target.taste, target.manga, target.bridge, targetPreferences),
                localTrackerBackupRestorer = mockk(relaxed = true),
                ocrIndexRepository = mockk<OcrIndexRepository>(relaxed = true),
            ).restore(uri, restoreOptions())

            assertEquals(BackupRestoreOutcome.Success(restoredCount = 1), restored)
            assertTrue("source and target repositories must be independent", source.bridge !== target.bridge)
            val restoredState = requireNotNull(target.bridge.get(route.key))
            assertEquals(route, restoredState.bridge)
            assertEquals(listOf(mapping), restoredState.mappings)
            assertEquals(
                AlternateSourceBridgeTargetResolution.Target(
                    "/chapter/alternate",
                    mapping.state,
                    mapping.relation,
                ),
                AlternateSourceBridgePolicy.resolveAnchoredGapTarget(
                    restoredState.bridge,
                    restoredState.mappings,
                    "/chapter/before",
                    "/chapter/after",
                ),
            )
        } finally {
            source.driver.close()
            target.driver.close()
            archiveDirectory.deleteRecursively()
        }
    }

    @Test
    fun `file export includes Best Version quality signals only with taste profile selected`() = runTest {
        bindArchiveDecoderAndValidationDependencies()
        val context = RuntimeEnvironment.getApplication() as Context
        val directory = Files.createTempDirectory("backup-quality-signals").toFile()
        val repositories = freshRepositories()
        try {
            repositories.qualitySignals.insert(
                MangaSourceQualitySignal(
                    id = 0,
                    originSourceId = 101,
                    originUrl = "/original",
                    originTitle = "Original edition",
                    selectedSourceId = 202,
                    selectedUrl = "/preferred",
                    selectedTitle = "Preferred edition",
                    selectedSourceName = "Preferred source",
                    comparedCandidatesJson = "[]",
                    chapterNumber = 12.5,
                    chapterName = "Chapter 12.5",
                    sampleSize = 2,
                    sampledPagesJson = "[]",
                    selectedAt = 1234,
                    qualitySignalVersion = 1,
                ),
            )
            val creator = fileLifecycleCreator(
                context,
                auto = false,
                tasteCreator = tasteBackupCreator(
                    repositories.taste,
                    repositories.bridge,
                    SourcePreferences(FakePreferenceStore()),
                    GetMangaSourceQualitySignals(repositories.qualitySignals),
                ),
            )
            val decoder = BackupDecoder(context, ProtoBuf)
            val options = backupOptions().copy(appSettings = true)
            val withTaste = File(directory, "with-taste.tachibk").apply { createNewFile() }
            val withoutTaste = File(directory, "without-taste.tachibk").apply { createNewFile() }

            val included = decoder.decode(Uri.parse(creator.backup(Uri.fromFile(withTaste), options)))
            val excludedUri = creator.backup(Uri.fromFile(withoutTaste), options.copy(tasteProfile = false))
            val excluded = decoder.decode(Uri.parse(excludedUri))

            assertEquals(
                listOf(
                    BackupMangaSourceQualitySignal(
                        originSourceId = 101,
                        originUrl = "/original",
                        originTitle = "Original edition",
                        selectedSourceId = 202,
                        selectedUrl = "/preferred",
                        selectedTitle = "Preferred edition",
                        selectedSourceName = "Preferred source",
                        chapterNumber = 12.5,
                        chapterName = "Chapter 12.5",
                        selectedAt = 1234,
                        qualitySignalVersion = 1,
                    ),
                ),
                included.backupMangaSourceQualitySignals,
            )
            assertTrue(excluded.backupMangaSourceQualitySignals.isEmpty())
            assertEquals(listOf(BackupPreference("fixture_setting", StringPreferenceValue("fixture"))), excluded.backupPreferences)
        } finally {
            repositories.driver.close()
            directory.deleteRecursively()
        }
    }

    private fun backupOptions() = BackupOptions(
        libraryEntries = false,
        categories = false,
        chapters = false,
        tracking = false,
        history = false,
        readEntries = false,
        appSettings = false,
        extensionStores = false,
        sourceSettings = false,
        privateSettings = false,
        customInfo = false,
        savedSearchesFeeds = false,
        tasteProfile = true,
        localTracker = false,
    )

    private fun restoreOptions() = RestoreOptions(
        libraryEntries = false,
        categories = false,
        appSettings = false,
        extensionStores = false,
        sourceSettings = false,
        savedSearchesFeeds = false,
        tasteProfile = true,
        localTracker = false,
    )

    private fun bindArchiveDecoderAndValidationDependencies() = archiveDependencies.value

    private companion object {
        val archiveDependencies = lazy {
            Injekt.importModule(
                object : InjektModule {
                    override fun InjektRegistrar.registerInjectables() {
                        addFactory<Application> { RuntimeEnvironment.getApplication() }
                        addSingletonFactory<ProtoBuf> { ProtoBuf }
                        addSingletonFactory<SourceManager> { mockk(relaxed = true) }
                        addSingletonFactory { mockk<TrackerManager>(relaxed = true) }
                    }
                },
            )
        }
    }
}

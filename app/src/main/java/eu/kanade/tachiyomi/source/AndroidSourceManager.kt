@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.source

import android.content.Context
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.BackupRestoreStatus
import eu.kanade.tachiyomi.data.SyncStatus
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.all.EHentai
import eu.kanade.tachiyomi.source.online.all.Lanraragi
import eu.kanade.tachiyomi.source.online.all.MangaDex
import eu.kanade.tachiyomi.source.online.all.MergedSource
import eu.kanade.tachiyomi.source.online.all.NHentai
import eu.kanade.tachiyomi.source.online.all.Pururin
import eu.kanade.tachiyomi.source.online.english.EightMuses
import exh.log.xLogD
import exh.log.xLogE
import exh.recs.ForYouDebugFixture
import exh.recs.links.CrossSourcePrimaryFailover
import exh.recs.links.GroupPrimaryFailoverEvents
import exh.recs.links.PreferenceDisplacedGroupPrimaries
import exh.recs.links.PrimarySourceAvailability
import exh.recs.links.groupPrimaryDiscoveryReady
import exh.source.BlacklistedSources
import exh.source.DelegatedHttpSource
import exh.source.EHENTAI_EXT_SOURCES
import exh.source.EIGHTMUSES_IDS
import exh.source.EIGHTMUSES_SOURCE_ID
import exh.source.EXHENTAI_EXT_SOURCES
import exh.source.EnhancedHttpSource
import exh.source.ExhPreferences
import exh.source.ExplicitSourceClassifier
import exh.source.LANRARAGI_IDS
import exh.source.MANGADEX_IDS
import exh.source.MERGED_SOURCE_ID
import exh.source.NHENTAI_IDS
import exh.source.PURURIN_IDS
import exh.source.handleSourceLibrary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import tachiyomi.domain.manga.interactor.GetMergedReferencesById
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.repository.StubSourceRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.repository.TasteRepository
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass

internal class SourceDiscoveryException(cause: Exception) : Exception(cause)

class AndroidSourceManager(
    private val context: Context,
    private val extensionManager: ExtensionManager,
    private val sourceRepository: StubSourceRepository,
    tasteRepository: Lazy<TasteRepository>? = null,
    private val backupRestoreStatus: BackupRestoreStatus? = null,
    private val syncStatus: SyncStatus? = null,
) : SourceManager, GroupPrimaryFailoverEvents {

    private val primaryFailoverRevision = MutableStateFlow(0L)
    override val groupPrimaryFailoverRevision = primaryFailoverRevision.asStateFlow()

    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val _isSourceMapReady = MutableStateFlow(false)
    override val isSourceMapReady: StateFlow<Boolean> = _isSourceMapReady.asStateFlow()

    override suspend fun awaitInitialization() {
        try {
            extensionManager.awaitInitialization()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SourceDiscoveryException(e)
        }
        super<SourceManager>.awaitInitialization()
    }

    private val downloadProvider: DownloadProvider by injectLazy()

    private val scope = CoroutineScope(Job() + Dispatchers.IO)

    private val sourcesMapFlow = MutableStateFlow(ConcurrentHashMap<Long, Source>())

    private val stubSourcesMap = ConcurrentHashMap<Long, StubSource>()

    override val sources: Flow<List<Source>> = sourcesMapFlow.map { it.values.toList() }

    // SY -->
    private val exhPreferences: ExhPreferences by injectLazy()
    private val sourcePreferences: SourcePreferences by injectLazy()
    // SY <--
    // KMK -->
    private val getMergedReferencesById: GetMergedReferencesById by injectLazy()
    // KMK <--

    init {
        scope.launch {
            extensionManager.installedExtensionsForSourceRegistration
                // SY -->
                .combine(exhPreferences.enableExhentai.changes()) { extensions, enableExhentai ->
                    extensions to enableExhentai
                }
                // KMK -->
                .combine(
                    exhPreferences.isHentaiEnabled.changes(),
                ) { (a, b), c -> Triple(a, b, c) }
                .combine(sourcePreferences.browseFixtureFailureMode().changes()) { state, browseFixtureMode ->
                    state to browseFixtureMode
                }
                // KMK <--
                // SY <--
                .collectLatest { (state, browseFixtureMode) ->
                    val (extensions, enableExhentai, isHentaiEnabled) = state
                    val localSource = LocalSource(
                        context,
                        Injekt.get(),
                        Injekt.get(),
                        // SY -->
                        sourcePreferences.allowLocalSourceHiddenFolders::get,
                        // SY <--
                    )
                    val mutableMap = ConcurrentHashMap<Long, Source>(
                        mapOf(
                            LocalSource.ID to localSource,
                        ),
                    ).apply {
                        if (shouldExposeDebugBrowseFixture(BuildConfig.DEBUG, browseFixtureMode)) {
                            put(DebugBrowseFixtureSource.ID, DebugBrowseFixtureSource())
                        }
                        // KMK -->
                        if (isHentaiEnabled) {
                            EHENTAI_EXT_SOURCES.forEach { (id, lang) ->
                                put(id, EHentai(id, false, context, lang))
                            }
                            if (enableExhentai) {
                                EXHENTAI_EXT_SOURCES.forEach { (id, lang) ->
                                    put(id, EHentai(id, true, context, lang))
                                }
                            }
                        }
                        // KMK <--
                        // SY -->
                        put(MERGED_SOURCE_ID, MergedSource())
                        // SY <--
                    }
                    val incoming = mutableMapOf<Long, Source>()
                    // KMK -->
                    val delegated = mutableMapOf<Long, DelegatedSource>()
                    // KMK <--
                    extensions.forEach { extension ->
                        extension.sources.mapNotNull {
                            // KMK -->
                            try {
                                // KMK <--
                                it.toInternalSource(/* KMK --> */isHentaiEnabled, delegated/* KMK <-- */)
                                // KMK -->
                            } catch (e: Throwable) {
                                // Delegating a source builds Komikku's version of it, which reads the extension (its
                                // client, its headers). A failure there, such as an Error (TODO(), a class missing
                                // from the app), crashed the app on every start: keep the extension's own source.
                                this@AndroidSourceManager.xLogE("Failed to delegate source ${it.name} (${it.id})", e)
                                it
                            }
                            // KMK <--
                        }.forEach {
                            // ID 0 is reserved for the built-in Local source. An installed
                            // extension must never replace that route in the source registry.
                            if (it.id != LocalSource.ID) {
                                mutableMap[it.id] = it
                                incoming[it.id] = it
                            }
                        }
                    }
                    // KMK -->
                    // Replaced, not added to, so an uninstalled extension's sources stop being delegated
                    replaceDelegatedSources(delegated)
                    // KMK <--
                    val folderAttempt = downloadProvider.beginSourceRegistration()
                    sourcesMapFlow.value = mutableMap
                    _isSourceMapReady.value = true
                    try {
                        val stored = sourceRepository.subscribeAll().first()
                        if (downloadProvider.recordSourceFolders(mutableMap.values, stored, folderAttempt)) {
                            val previous = stored.associateBy { it.id }
                            for (source in incoming.values) {
                                val stub = previous[source.id]
                                if (stub?.name != source.name || stub.lang != source.lang) {
                                    sourceRepository.upsertStubSource(source.id, source.lang, source.name)
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Source identities are already published. Folder access remains gated if registration failed.
                        xLogD("Download folder registration did not finish")
                    } finally {
                        downloadProvider.refuseSourceRegistration(folderAttempt)
                    }
                    _isInitialized.value = true
                }
        }

        if (tasteRepository != null) {
            scope.launch {
                try {
                    observeGroupPrimaryAvailability(
                        CrossSourcePrimaryFailover(
                            tasteRepository.value,
                            // KMK v0.9.0: switch back to the chosen main when its source returns
                            PreferenceDisplacedGroupPrimaries(
                                read = { sourcePreferences.groupPrimaryDisplaced().get() },
                                write = { sourcePreferences.groupPrimaryDisplaced().set(it) },
                            ),
                        ),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    xLogD("Group primary failover observer could not start or continue")
                }
            }
        }

        scope.launch {
            sourceRepository.subscribeAll()
                .collectLatest { sources ->
                    sources.forEach {
                        stubSourcesMap[it.id] = it
                    }
                }
        }
    }

    private class GroupPrimaryOwnership(
        val packagesBySource: Map<Long, Set<String>>,
        val catalogue: Map<String, Extension.Available>,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun observeGroupPrimaryAvailability(failover: CrossSourcePrimaryFailover) {
        val preference = sourcePreferences.groupPrimaryExtensionOwners()
        val restoring = backupRestoreStatus?.isActive ?: MutableStateFlow(false)
        val syncing = syncStatus?.isActive ?: MutableStateFlow(false)
        extensionManager.installedExtensionsForSourceRegistration
            .map { extensions ->
                // Keep package ownership when a source is uninstalled or the app restarts.
                val observed = extensions.flatMap { extension ->
                    extension.sources.map { source -> "${source.id}:${extension.pkgName}" }
                }
                val previous = preference.get()
                val remembered = previous + observed
                if (remembered != previous) preference.set(remembered)
                remembered.mapNotNull { entry ->
                    entry.substringBefore(':').toLongOrNull()?.let { it to entry.substringAfter(':') }
                }.groupBy({ it.first }, { it.second })
            }
            .combine(extensionManager.extensionCatalogueForSourceOwnership) { observed, catalogue ->
                val listed = catalogue.values.flatMap { extension ->
                    extension.sources.map { it.id to extension.pkgName }
                }.groupBy({ it.first }, { it.second })
                val owners = (listed.keys + observed.keys).associateWith { id ->
                    (listed[id].orEmpty() + observed[id].orEmpty()).toSet()
                }
                GroupPrimaryOwnership(owners, catalogue)
            }
            .combine(sourcesMapFlow) { owners, sources -> owners to sources.keys.toSet() }
            .distinctUntilChanged()
            .combine(groupPrimaryDiscoveryReady(extensionManager.isInitialized, isSourceMapReady, restoring, syncing)) { discovery, ready ->
                discovery.takeIf { ready }
            }
            .flatMapLatest { discovery ->
                if (discovery == null ||
                    discovery.second.isEmpty() || discovery.first.packagesBySource.keys.all { it in discovery.second }
                ) {
                    emptyFlow()
                } else {
                    failover.linkedSourceIds.map { sourceIds -> discovery to sourceIds }
                }
            }
            .collectLatest { (discovery, sourceIds) ->
                val (owners, available) = discovery
                try {
                    failover.reconcile(sourceIds, onCommitted = { primaryFailoverRevision.update { it + 1 } }) { source ->
                        if (restoring.value || syncing.value ||
                            owners.catalogue !== extensionManager.extensionCatalogueForSourceOwnership.value
                        ) {
                            return@reconcile PrimarySourceAvailability.UNKNOWN
                        }
                        val live = get(source)
                        val packages = owners.packagesBySource[source]
                        val builtIn = source == LocalSource.ID || source == MERGED_SOURCE_ID ||
                            source in EHENTAI_EXT_SOURCES || source in EXHENTAI_EXT_SOURCES
                        val extensionDiscovered = extensionManager.isSourceDiscovered(source)
                        when {
                            source in available && live != null && (builtIn || extensionDiscovered) -> PrimarySourceAvailability.AVAILABLE
                            source in available || live != null || builtIn || packages.isNullOrEmpty() ||
                                extensionDiscovered -> PrimarySourceAvailability.UNKNOWN
                            packages.all(extensionManager::isPackageDefinitelyAbsent) -> PrimarySourceAvailability.ABSENT
                            else -> PrimarySourceAvailability.UNKNOWN
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    xLogD("Group primary failover did not finish")
                }
            }
    }

    private fun Source.toInternalSource(
        // KMK -->
        isHentaiEnabled: Boolean,
        delegated: MutableMap<Long, DelegatedSource>,
        // KMK <--
    ): Source? {
        // EXH -->
        // Match by source ID: extensions may obfuscate their class names.
        val delegate = findDelegate(id)
        val newSource = if (this is HttpSource && delegate != null) {
            xLogD("Delegating source")
            val enhancedSource = EnhancedHttpSource(
                this,
                delegate.newSourceClass.constructors.find { it.parameters.size == 2 }!!.call(this, context),
            )

            delegated[enhancedSource.originalSource.id] = DelegatedSource(
                enhancedSource.originalSource.name,
                enhancedSource.originalSource.id,
                // KMK -->
                setOf(enhancedSource.originalSource.id),
                // KMK <--
                (enhancedSource.enhancedSource as DelegatedHttpSource)::class,
            )
            enhancedSource
        } else {
            this
        }

        return if (
            // KMK -->
            isHentaiEnabled &&
            // KMK <--
            id in BlacklistedSources.BLACKLISTED_EXT_SOURCES
        ) {
            xLogD("Removing blacklisted source")
            null
        } else {
            newSource
        }
        // EXH <--
    }

    override fun get(sourceKey: Long): Source? {
        return sourcesMapFlow.value[sourceKey]
    }

    override fun getOrStub(sourceKey: Long): Source {
        return sourcesMapFlow.value[sourceKey]
            ?: resolveDebugBrowseFixture(
                sourceKey = sourceKey,
                isDebugBuild = BuildConfig.DEBUG,
                mode = sourcePreferences.browseFixtureFailureMode().get(),
            )
            ?: ForYouDebugFixture.browseSource(
                sourceKey = sourceKey,
                fixtureBuildEnabled = BuildConfig.DEBUG || BuildConfig.KMK_BENCHMARK_FIXTURE,
                preferenceValue = sourcePreferences.forYouFixtureMode().get(),
            )
            ?: stubSourcesMap.getOrPut(sourceKey) {
                runBlocking { createStubSource(sourceKey) }
            }
    }

    override fun getAll() = sourcesMapFlow.value.values.toList()

    internal fun cachedExtensionSourceName(id: Long): String? = extensionManager.getSourceData(id)?.name

    override fun getOnlineSources() = sourcesMapFlow.value.values.filterIsInstance<HttpSource>()

    override fun getStubSources(): List<StubSource> {
        val onlineSourceIds = getOnlineSources().map { it.id }
        return stubSourcesMap.values.filterNot { it.id in onlineSourceIds }
    }

    // SY -->
    override fun getVisibleOnlineSources(): List<HttpSource> {
        // KMK -->
        val blockExplicit = sourcePreferences.blockExplicitPornHentaiSources().get()
        // KMK <--
        return sourcesMapFlow.value.values
            .filterIsInstance<HttpSource>()
            .filter {
                it.id !in BlacklistedSources.HIDDEN_SOURCES &&
                    // KMK -->
                    !(blockExplicit && ExplicitSourceClassifier.isExplicitCatalogueSource(it))
                // KMK <--
            }
    }

    override fun getVisibleSources(): List<Source> {
        // KMK -->
        val blockExplicit = sourcePreferences.blockExplicitPornHentaiSources().get()
        // KMK <--
        return sourcesMapFlow.value.values
            .filter {
                it.id !in BlacklistedSources.HIDDEN_SOURCES &&
                    // KMK -->
                    !(blockExplicit && ExplicitSourceClassifier.isExplicitCatalogueSource(it))
                // KMK <--
            }
    }

    fun getDelegatedSources() = sourcesMapFlow.value.values
        .filterIsInstance<EnhancedHttpSource>()
        .mapNotNull { enhancedHttpSource ->
            enhancedHttpSource.enhancedSource as? DelegatedHttpSource
        }
    // SY <--

    // KMK -->
    override suspend fun getMergedSources(mangaId: Long): List<Source> {
        val sources = getMergedReferencesById.await(mangaId)
        return sources.distinctBy { it.mangaSourceId }
            .map { getOrStub(it.mangaSourceId) }
    }
    // KMK <--

    private fun registerStubSource(source: StubSource) {
        scope.launch {
            val dbSource = sourceRepository.getStubSource(source.id)
            if (dbSource == null) sourceRepository.upsertStubSource(source.id, source.lang, source.name)
        }
    }

    private suspend fun createStubSource(id: Long): StubSource {
        sourceRepository.getStubSource(id)?.let {
            return it
        }
        extensionManager.getSourceData(id)?.let {
            registerStubSource(it)
            return it
        }
        return StubSource(id = id, lang = "", name = "")
    }

    // SY -->
    companion object {
        private const val fillInSourceId = Long.MAX_VALUE

        // KMK -->
        /*
         * Extension sources are matched by their source IDs, as extensions may obfuscate their class names.
         */
        val DELEGATED_SOURCES = listOf(
            DelegatedSource(
                "Pururin",
                fillInSourceId,
                PURURIN_IDS,
                Pururin::class,
            ),
            DelegatedSource(
                "MangaDex",
                fillInSourceId,
                MANGADEX_IDS,
                MangaDex::class,
            ),
            DelegatedSource(
                "8Muses",
                EIGHTMUSES_SOURCE_ID,
                EIGHTMUSES_IDS,
                EightMuses::class,
            ),
            DelegatedSource(
                "NHentai",
                fillInSourceId,
                NHENTAI_IDS,
                NHentai::class,
            ),
            DelegatedSource(
                "LANraragi",
                fillInSourceId,
                LANRARAGI_IDS,
                Lanraragi::class,
            ),
        )
        // KMK <--

        internal fun findDelegate(sourceId: Long): DelegatedSource? =
            DELEGATED_SOURCES.firstOrNull { sourceId in it.originalSourceIds }

        val currentDelegatedSources: MutableMap<Long, DelegatedSource> =
            ListenMutableMap(mutableMapOf(), ::handleSourceLibrary)

        // KMK -->
        /** Makes [sources] the delegated sources, updating the ID lists of [handleSourceLibrary] once. */
        internal fun replaceDelegatedSources(sources: Map<Long, DelegatedSource>) {
            (currentDelegatedSources as ListenMutableMap).replaceWith(sources)
        }
        // KMK <--

        data class DelegatedSource(
            val sourceName: String,
            val sourceId: Long,
            // KMK -->
            val originalSourceIds: Set<Long>,
            // KMK <--
            val newSourceClass: KClass<out DelegatedHttpSource>,
        )
    }

    private class ListenMutableMap<K, V>(
        private val internalMap: MutableMap<K, V>,
        private val listener: () -> Unit,
    ) : MutableMap<K, V> by internalMap {
        override fun clear() {
            val clearResult = internalMap.clear()
            listener()
            return clearResult
        }

        override fun put(key: K, value: V): V? {
            val putResult = internalMap.put(key, value)
            if (putResult == null) {
                listener()
            }
            return putResult
        }

        override fun putAll(from: Map<out K, V>) {
            internalMap.putAll(from)
            listener()
        }

        // KMK -->
        fun replaceWith(from: Map<out K, V>) {
            synchronized(internalMap) {
                internalMap.clear()
                internalMap.putAll(from)
            }
            listener()
        }
        // KMK <--

        override fun remove(key: K): V? {
            val removeResult = internalMap.remove(key)
            if (removeResult != null) {
                listener()
            }
            return removeResult
        }
    }

    // SY <--
}

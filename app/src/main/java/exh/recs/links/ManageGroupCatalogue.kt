package exh.recs.links

import eu.kanade.tachiyomi.source.AndroidSourceManager
import eu.kanade.tachiyomi.source.Source
import exh.util.EvaluationModeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.manga.interactor.GetCustomMangaInfo
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale

internal const val GROUP_PAGE_SIZE = 32

/** Read persisted names once per snapshot. Installed names take precedence. */
internal suspend fun SourceManager.managedSourceNames(
    db: DatabaseHandler,
    installed: List<Source> = getAll(),
): Map<Long, String> {
    val persisted = try {
        db.awaitList { sourcesQueries.findAll { id, _, name -> id to name } }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }
    return buildMap {
        for ((id, name) in persisted) {
            name.displaySourceName(id)?.let { put(id, it) }
        }
        for (source in installed) {
            source.name.displaySourceName(source.id)?.let { put(source.id, it) }
        }
    }
}

internal fun SourceManager.cachedManagedSourceName(id: Long): String? =
    (this as? AndroidSourceManager)?.cachedExtensionSourceName(id)?.displaySourceName(id)

internal fun Map<Long, String>.withCachedSourceNames(
    ids: Iterable<Long>,
    cachedName: (Long) -> String?,
): Map<Long, String> = buildMap {
    putAll(this@withCachedSourceNames)
    for (id in ids) {
        if (id !in this) cachedName(id)?.displaySourceName(id)?.let { put(id, it) }
    }
}

internal data class CatalogueName(
    val groupId: String,
    val sortKey: String,
    val hasDestinations: Boolean,
    val title: String?,
    val primary: ManagedEdition,
    val preview: CataloguePreview,
    val rank: Int,
    val collides: Boolean,
    val sharedSourceName: Boolean,
    val sharedSourceId: Boolean,
    val includes: String?,
) {
    fun caption(masked: Boolean): ManagedGroupCaption {
        if (!collides) return ManagedGroupCaption(title)
        if (masked && !sharedSourceId) return ManagedGroupCaption(title, primarySource = EvaluationModeFormatter.sourceLabel(primary.key.source))
        if (!masked && primary.sourceName != null && !sharedSourceName) return ManagedGroupCaption(title, primarySource = primary.sourceName)
        return if (includes != null) ManagedGroupCaption(title, includes = includes) else ManagedGroupCaption(title, number = rank)
    }
}

internal class CatalogueInputs(val titles: String, val sources: String, private val overrideWords: Collection<String>) {
    @Volatile private var pageCorrections: String? = null

    fun corrections(driver: app.cash.sqldelight.db.SqlDriver, focused: Boolean, scopedIds: String?): String {
        // A selected destination can outlive the page that supplied it. Read its current titles
        // in the focus transaction, including when the peer probe falls back to an unscoped read.
        if (focused) return driver.catalogueCorrections(overrideWords, scopedIds)
        return pageCorrections ?: driver.catalogueCorrections(overrideWords, null).also { pageCorrections = it }
    }
}
class CatalogueDirectory internal constructor(
    internal val inputs: CatalogueInputs,
    internal val groups: List<CatalogueName>,
    internal val hasMore: Boolean,
    internal val initialListing: Boolean,
) {
    internal val byId = groups.associateBy { it.groupId }
}

internal data class CataloguePreview(
    val count: Int,
    val ordinal: Int?,
    val maskedOrdinal: Int?,
    val cover: MangaCover?,
    // KMK v0.9.0: what the group shares, shown on its row and at the top of the group
    val rating: Int? = null,
    val status: tachiyomi.domain.tracker.model.LocalTrackedWorkStatus? = null,
    val chapter: Double? = null,
    // KMK v0.9.0: other sources' saved covers, tried in order when [cover] fails to load
    val fallbackCovers: List<MangaCover> = emptyList(),
    // Installed editions in hydration order, with the Main first when installed.
    val coverSources: List<CrossSourceRecordKey> = emptyList(),
)

internal class ManageGroupCatalogue(
    private val mangas: MangaRepository,
    private val sources: SourceManager,
    private val db: DatabaseHandler = Injekt.get(),
    private val customInfo: GetCustomMangaInfo = Injekt.get(),
    private val driver: app.cash.sqldelight.db.SqlDriver = Injekt.get(),
    private val customCoverPath: (Long) -> String? = { null },
) {
    private fun display(id: Long?, original: String?, favorite: Boolean?) =
        if (favorite == true && id != null) customInfo.get(id)?.title ?: original else original

    suspend fun directory(focusedId: String? = null): CatalogueDirectory = withIOContext {
        val overrides = customInfo.titleOverrides()
        val linkedSources = db.awaitList { manga_cross_source_linkQueries.linkedSourceIds() }
        val installed = sources.getAll().filterNot { it is StubSource }
        val installedIds = installed.mapTo(mutableSetOf()) { it.id }
        val sourceNames = sources.managedSourceNames(db, installed).withCachedSourceNames(linkedSources, sources::cachedManagedSourceName)
        val inputs = CatalogueInputs(
            overrideWords = overrides.values,
            titles = buildJsonObject { overrides.forEach { (id, title) -> put(id.toString(), title) } }.toString(),
            sources = buildJsonObject {
                for (id in sourceNames.keys + installedIds) {
                    val name = sourceNames[id]
                    put(
                        id.toString(),
                        buildJsonObject {
                            if (id in installedIds) put("installed", true)
                            if (name != null) {
                                put("name", name)
                                put("key", name.collisionKey())
                                put("sort", name.lowercase(Locale.ROOT))
                            }
                        },
                    )
                }
            }.toString(),
        )
        window(inputs, only = focusedId)
    }

    suspend fun window(
        inputs: CatalogueInputs,
        term: String = "",
        after: CatalogueName? = null,
        only: String? = null,
        exclude: String? = null,
        ordered: TrackedGroupOrder? = null,
    ): CatalogueDirectory = db.await(inTransaction = only != null && driver.currentTransaction() == null) {
        driver.readCatalogueWindow(inputs, term, after, only, exclude, customInfo, customCoverPath, ordered)
    }

    suspend fun searchEntries(inputs: CatalogueInputs): List<TrackedGroupSearchEntry> =
        db.await { driver.readTrackedGroupSearchEntries(inputs) }

    suspend fun reviewDestination(inputs: CatalogueInputs, id: String, links: GetCrossSourceMangaLinks): ReviewedDestination? =
        db.await(inTransaction = true) {
            val name = window(inputs, only = id).groups.singleOrNull() ?: return@await null
            val members = links.awaitByGroupId(id).mapTo(mutableSetOf()) { CrossSourceRecordKey(it.source, it.url) }
            ReviewedDestination(name, members)
        }

    private suspend fun mangaById(ids: Collection<Long>): Map<Long, Manga> =
        ids.distinct().chunked(900).flatMap { mangas.getMangaByIds(it) }.associateBy { it.id }

    suspend fun detail(
        id: String,
        linksReader: GetCrossSourceMangaLinks,
        primaryReader: GetCrossSourceGroupPrimary,
        sourceNames: Map<Long, String>? = null,
    ): LinkGroup? =
        db.await(inTransaction = true) {
            val links = linksReader.awaitByGroupId(id)
            if (links.isEmpty()) return@await null
            val manga = memberManga(id)
            val names = sourceNames ?: sources.managedSourceNames(db)
            val chapters = mainSourceEntries(listOf(id)).associate { it.key to it.savedChapters }
            val members = links.map {
                val name = names[it.source] ?: sources.cachedManagedSourceName(it.source)
                val key = CrossSourceRecordKey(it.source, it.url)
                LinkGroupMember(it, manga[key], name.orEmpty(), chapters[key] ?: 0)
            }
            orderedLinkGroup(id, links, members, primaryReader.awaitByGroupId(id))
        }

    suspend fun mainSourceEntries(groupIds: Collection<String>): List<MainSourceEntry> = groupIds.distinct().chunked(900).flatMap { chunk ->
        db.awaitList {
            manga_cross_source_linkQueries.mainSourceEntries(chunk) { group, source, url, addedAt, favorite, chapters ->
                MainSourceEntry(group, CrossSourceRecordKey(source, url), favorite == true, chapters, addedAt)
            }
        }
    }

    suspend fun sourceCount(groupIds: Collection<String>): Int = groupIds.distinct().chunked(900).flatMap { chunk ->
        db.awaitList { manga_cross_source_linkQueries.distinctSourcesInGroups(chunk) }
    }.distinct().size

    private suspend fun memberManga(groupId: String): Map<CrossSourceRecordKey, Manga> {
        val keys = db.awaitList {
            manga_cross_source_linkQueries.catalogueMemberIds(groupId) { source, url, id -> CrossSourceRecordKey(source, url) to id }
        }
        val byId = mangaById(keys.mapNotNull { it.second })
        return keys.mapNotNull { (key, id) -> byId[id]?.let { key to it } }.toMap()
    }

    suspend fun candidates(): List<LinkGroupCandidate> = withIOContext {
        db.await(inTransaction = true) {
            val ids = manga_cross_source_linkQueries.catalogueCandidateIds().executeAsList()
            val sourceNames = sources.managedSourceNames(db)
            mangaById(ids).values.sortedBy { it.title.lowercase(Locale.ROOT) }.map {
                LinkGroupCandidate(it, (sourceNames[it.source] ?: sources.cachedManagedSourceName(it.source)).orEmpty())
            }
        }
    }

    suspend fun groupedIds(ids: List<Long>): Set<Long> = ids.chunked(900).flatMap { chunk ->
        db.awaitList { manga_cross_source_linkQueries.catalogueGroupedMangaIds(chunk) }
    }.toSet()

    suspend fun standalone(): List<StandaloneTrackedManga> = withIOContext {
        val sourceNames = sources.managedSourceNames(db)
        db.awaitList {
            manga_cross_source_linkQueries.catalogueStandalone(LocalSource.ID) { id, source, url, original, favorite, status, rating ->
                val title = requireNotNull(display(id, original, favorite))
                val name = sourceNames[source] ?: sources.cachedManagedSourceName(source)
                val edition = ManagedEdition(CrossSourceRecordKey(source, url), title.takeIf { it.isDisplayTitle(url) }, name)
                StandaloneTrackedManga(id, title, edition, LocalTrackedWorkStatus.valueOf(status), rating?.toInt())
            }
        }.sortedBy { it.title.lowercase(Locale.ROOT) }
    }
}

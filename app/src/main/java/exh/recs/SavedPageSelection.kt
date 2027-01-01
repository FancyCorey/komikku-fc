package exh.recs

import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.sync.SyncManager
import eu.kanade.tachiyomi.data.sync.optional.SavedPages
import eu.kanade.tachiyomi.data.sync.optional.SavedPick
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.isIncognitoModeEnabled
import exh.source.ExplicitSourceClassifier
import exh.util.EvaluationModeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetDisabledRecommendationSources
import tachiyomi.domain.taste.interactor.GetTagAliases
import tachiyomi.domain.taste.interactor.GetTagTaste
import tachiyomi.domain.taste.interactor.buildRecommendationTagAliasMap
import tachiyomi.domain.taste.interactor.resolveRecommendationTagGroup
import tachiyomi.domain.taste.model.TagPreference
import tachiyomi.domain.taste.model.normalizeTag
import tachiyomi.domain.taste.repository.TasteRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.net.URI

internal const val SAVED_PAGE_TOP_PICKS = "top_picks"
internal const val SAVED_PAGE_SOURCE_ROW = "source"

internal data class SavedPageDraft(
    val accountScope: String,
    val cards: List<Pair<Any, PersonalRecommendation>>,
    val picks: List<SavedPick>,
)

internal fun SavedPick.key() = MangaTasteKey(source, url)

internal fun selectSavedPicks(
    picks: Sequence<SavedPick>,
    allowed: (SavedPick) -> Boolean,
): List<SavedPick> = picks
    .filter { SavedPages.valid(it) && isSavedPageAddress(it.url) && allowed(it) }
    .distinctBy(SavedPick::key)
    .take(SavedPages.MAX_PICKS)
    .toList()

// Never transfer query strings, fragments, credentials or local/opaque addresses.
internal fun isSavedPageAddress(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    if (uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null) return false
    val path = uri.path ?: return false
    if (!path.startsWith("/") || path.startsWith("//") || path.any { it.isISOControl() || it == '\\' }) return false
    if (path.split('/').any { it == "." || it == ".." }) return false
    return !uri.isAbsolute && uri.rawAuthority == null && url.startsWith("/") &&
        path.none { it == '%' || it == '?' || it == '#' || it == ':' }
}

internal class SavedPageRestrictions(
    private val sources: Set<Long>,
    private val hidden: Set<MangaTasteKey>,
    private val blockedGroups: Set<String>,
    private val aliases: Map<String, String>,
    private val requireKnownGenres: Boolean,
) {
    fun permits(pick: SavedPick, manga: Manga?): Boolean {
        if (pick.source !in sources || pick.key() in hidden || ExplicitSourceClassifier.isExplicitName(pick.title)) return false
        if (manga != null && ExplicitSourceClassifier.isExplicitName(manga.title)) return false
        if (manga?.genre.isNullOrEmpty() && (requireKnownGenres || blockedGroups.isNotEmpty())) return false
        return manga?.genre.orEmpty().none { genre ->
            genre.normalizeTag() in adultGenres || ExplicitSourceClassifier.isExplicitName(genre) ||
                resolveRecommendationTagGroup(genre, aliases) in blockedGroups
        }
    }

    private companion object {
        val adultGenres = setOf("adult", "adult content", "explicit", "hentai", "mature", "nsfw", "porn", "pornographic", "smut", "erotica")
    }
}

internal class SavedPageAccess(
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val basePreferences: BasePreferences = Injekt.get(),
    private val syncPreferences: SyncPreferences = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val extensions: ExtensionManager = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val localize: NetworkToLocalManga = Injekt.get(),
    private val coverCache: CoverCache = Injekt.get(),
) {
    fun configured(): Boolean = with(syncPreferences) {
        when (SyncManager.SyncService.fromInt(syncService.get())) {
            SyncManager.SyncService.GOOGLE_DRIVE -> !BuildConfig.KMK_DRIVE_READ_ONLY && googleDriveAccount.get().isNotBlank()
            SyncManager.SyncService.WEB_DAV -> webDavUrl.get().isNotBlank() &&
                webDavUsername.get().isNotBlank() && webDavPassword.get().isNotBlank()
            SyncManager.SyncService.SYNCYOMI -> clientHost.get().isNotBlank() && clientAPIKey.get().isNotBlank()
            else -> false
        }
    }

    fun enabled() = configured() && syncPreferences.savedPagesSyncEnabled().get()

    fun connection(): Pair<Boolean, String?> {
        val configured = configured()
        return configured to if (configured) SavedPages.scope() else null
    }

    fun connectionChanges() = with(syncPreferences) {
        combine(
            listOf<Flow<Any>>(
                syncService.changes(),
                googleDriveAccount.changes(),
                webDavUrl.changes(),
                webDavFolder.changes(),
                webDavUsername.changes(),
                webDavPassword.changes(),
                clientHost.changes(),
                clientAPIKey.changes(),
                savedPagesSyncEnabled().changes(),
            ),
        ) { connection() }.distinctUntilChanged()
    }

    fun restrictionChanges(): Flow<List<Any>> {
        val taste = Injekt.get<TasteRepository>()
        val aliases = Injekt.get<DatabaseHandler>().subscribeToList { tag_aliasQueries.getAll() }
        return combine(
            listOf<Flow<Any>>(
                forYouExclusionReader(sourcePreferences).updates,
                taste.getAllTagTastesAsFlow(),
                taste.getAllDisabledSourceIdsAsFlow(),
                aliases,
                sourcePreferences.disabledSources.changes(),
                sourcePreferences.incognitoExtensions.changes(),
                sourcePreferences.recommendationSourceLanguages().changes(),
                sourcePreferences.showNsfwSource.changes(),
                sourcePreferences.blockExplicitPornHentaiSources().changes(),
                sourcePreferences.evaluationMode().changes(),
                sourceManager.sources,
                extensions.installedExtensionsFlow,
            ),
        ) { it.toList() }.catch { failure ->
            if (failure is CancellationException || failure !is Exception) throw failure
            emit(emptyList())
        }
    }

    fun incognito() = basePreferences.incognitoMode.get()

    fun incognitoChanges() = basePreferences.incognitoMode.changes()

    private suspend fun allowedSources(): Map<Long, Source> {
        sourceManager.awaitInitialization()
        extensions.awaitInitialization()
        val disabled = Injekt.get<GetDisabledRecommendationSources>().await().toSet()
        val hidden = sourcePreferences.disabledSources.get()
        val privateExtensions = sourcePreferences.incognitoExtensions.get()
        return RecommendationSourceFilter.filterForRecommendations(
            sourceManager.getVisibleOnlineSources(),
            sourcePreferences.recommendationSourceLanguages().get(),
        ).filter { source ->
            val owner = extensions.installedExtensionForSource(source.id)
            owner != null && !owner.isNsfw && !ExplicitSourceClassifier.isExplicitExtension(owner) &&
                source.id !in disabled && source.id.toString() !in hidden &&
                !source.isIncognitoModeEnabled(privateExtensions) && !ExplicitSourceClassifier.isExplicitCatalogueSource(source)
        }.associateBy { it.id }
    }

    private suspend fun restrictions(sources: Set<Long>): SavedPageRestrictions {
        val aliases = buildRecommendationTagAliasMap(Injekt.get<GetTagAliases>().awaitAll())
        val blocked = Injekt.get<GetTagTaste>().awaitAll()
            .filter { it.preference == TagPreference.BLOCK.value }
            .mapNotNullTo(HashSet()) { resolveRecommendationTagGroup(it.normalizedTag, aliases) }
        val hidden = forYouExclusionReader(sourcePreferences).updates.first { it !is ForYouExclusionRead.Loading }.keys
            ?: error("For You restrictions are unavailable")
        return SavedPageRestrictions(
            sources,
            hidden,
            blocked,
            aliases,
            requireKnownGenres = !sourcePreferences.showNsfwSource.get() ||
                sourcePreferences.blockExplicitPornHentaiSources().get(),
        )
    }

    suspend fun capture(cards: List<Pair<Any, PersonalRecommendation>>): List<SavedPick> = withContext(Dispatchers.IO) {
        if (cards.isEmpty() || !enabled() || incognito()) return@withContext emptyList()
        val sources = allowedSources()
        val restrictions = restrictions(sources.keys)
        val manga = mutableMapOf<MangaTasteKey, Manga>()
        val picks = cards.mapNotNull { (row, card) ->
            val entry = card.manga
            val source = sources[entry.source] ?: return@mapNotNull null
            val key = MangaTasteKey(entry.source, entry.url)
            manga.getOrPut(key) { getManga.await(entry.url, entry.source) ?: entry }
            SavedPick(
                entry.source,
                entry.url,
                entry.title,
                source.name,
                if (row == SAVED_PAGE_TOP_PICKS) SAVED_PAGE_TOP_PICKS else SAVED_PAGE_SOURCE_ROW,
            )
        }
        selectSavedPicks(picks.asSequence()) { restrictions.permits(it, manga[it.key()]) }
    }

    data class Preview(val pick: SavedPick, val sourceLabel: String, val cover: File?)

    suspend fun preview(picks: List<SavedPick>): List<Preview?> = withContext(Dispatchers.IO) {
        val allowed = allowedSources()
        val restrictions = restrictions(allowed.keys)
        picks.take(SavedPages.MAX_PICKS).map { pick ->
            if (!SavedPages.valid(pick) || !isSavedPageAddress(pick.url) || pick.source !in allowed) return@map null
            val local = getManga.await(pick.url, pick.source)
            if (!restrictions.permits(pick, local)) return@map null
            val source = allowed.getValue(pick.source)
            val label = if (sourcePreferences.evaluationMode().get()) {
                EvaluationModeFormatter.sourceLabel(source.id)
            } else {
                source.name
            }
            val cover = local?.let {
                coverCache.getCustomCoverFile(it.id).takeIf(File::isFile)
                    ?: coverCache.getCoverFile(it.thumbnailUrl)?.takeIf(File::isFile)
            }
            Preview(pick, label, cover)
        }
    }

    /** Only a deliberate tap can create a local browse entry and open normal manga details. */
    suspend fun open(pick: SavedPick, expectedScope: String): Long? = withContext(Dispatchers.IO) {
        if (!enabled() || incognito() || SavedPages.scope() != expectedScope ||
            !SavedPages.valid(pick) || !isSavedPageAddress(pick.url)
        ) {
            return@withContext null
        }
        val sources = allowedSources()
        if (pick.source !in sources) return@withContext null
        val local = getManga.await(pick.url, pick.source)
        if (!restrictions(sources.keys).permits(pick, local) || !enabled() || incognito() || SavedPages.scope() != expectedScope) {
            return@withContext null
        }
        if (local != null) return@withContext local.id
        localize(Manga.create().copy(source = pick.source, url = pick.url, ogTitle = pick.title), updateInfo = false).id
    }
}

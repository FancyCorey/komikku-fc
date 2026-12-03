package exh.recs.links

import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.manga.model.toDomainManga
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Keep one instance per screen so visible rows share recent artwork results. */
internal class GroupEditionRecovery(
    repository: () -> MangaRepository = { Injekt.get() },
    sources: () -> SourceManager = { Injekt.get() },
    database: () -> DatabaseHandler = { Injekt.get() },
    private val hasCustomArtwork: (Manga) -> Boolean = { it.hasCustomCover() },
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private val repository by lazy(repository)
    private val sources by lazy(sources)
    private val database by lazy(database)
    private val artworkFailures = LinkedHashMap<CrossSourceRecordKey, TimeMark>(16, 0.75f, true)

    /** Resolve the exact stored edition or fetch its details when its local row is missing. */
    suspend fun recover(key: CrossSourceRecordKey, title: String?, manga: Manga? = null): Manga? =
        resolve(key, title, manga, artworkOnly = false)

    /** Use after unsuccessful recovery to distinguish an unavailable source from a failed request. */
    fun sourceAvailable(key: Long): Boolean = try {
        installedSource(key) != null
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** Call from an actually visible row's cancellable effect. */
    suspend fun hydrateCover(
        key: CrossSourceRecordKey,
        title: String?,
        manga: Manga? = null,
        masked: Boolean,
    ): Manga? {
        if (masked || !sourceAvailable(key.source)) return null
        // Let a fast scroll settle before claiming a network slot.
        delay(ARTWORK_VISIBILITY_DELAY_MS)
        return artworkSlots.withPermit { resolve(key, title, manga, artworkOnly = true) }
    }

    private suspend fun resolve(
        key: CrossSourceRecordKey,
        title: String?,
        manga: Manga?,
        artworkOnly: Boolean,
    ): Manga? {
        if (key.url.isBlank()) return null
        return try {
            withIOContext {
                val caller = currentCoroutineContext()[Job]
                // A fixed set of locks coordinates identical keys across screens without retaining keys.
                editionLocks[(key.hashCode() and Int.MAX_VALUE) % editionLocks.size].withLock {
                    val current = find(key)
                    if (current != null && (!artworkOnly || current.hasArtwork())) return@withLock current
                    if (key.source == LocalSource.ID || (artworkOnly && recentArtworkFailure(key))) return@withLock null
                    val source = installedSource(key.source) ?: return@withLock null
                    val seed = current ?: manga?.takeIf { it.source == key.source && it.url == key.url }
                    val knownTitle = seed?.ogTitle?.takeIf { it.isDisplayTitle(key.url) }
                        ?: title?.takeIf { it.isDisplayTitle(key.url) }
                    val fetched = fetch(source, key, knownTitle, seed)
                    val result = when {
                        fetched == null || (artworkOnly && fetched.ogThumbnailUrl.isNullOrBlank()) ->
                            find(key)?.takeIf { !artworkOnly || it.hasArtwork() }
                        else -> persist(key, knownTitle, current, fetched, artworkOnly, caller)
                    }
                    caller?.ensureActive()
                    if (artworkOnly && result == null) rememberArtworkFailure(key)
                    result
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The caller keeps its fallback if storage or a dependency is unavailable.
            currentCoroutineContext().ensureActive()
            null
        }
    }

    private fun installedSource(key: Long): Source? =
        sources.get(key)?.takeUnless { it is StubSource || it.id != key }

    private suspend fun fetch(source: Source, key: CrossSourceRecordKey, knownTitle: String?, seed: Manga?): Manga? {
        val input = seed?.toSManga() ?: SManga.create().apply { url = key.url }
        if (!input.title.isDisplayTitle(key.url)) input.title = knownTitle.orEmpty()
        val details = withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
            SourceRuntime.run(source, SourceRuntimeOperation.MangaUpdate) {
                getMangaUpdate(input, emptyList(), fetchDetails = true, fetchChapters = false).manga
            }.getOrNull()
        } ?: return null

        // Some detail parsers leave the URL unset. Reject a different supplied URL.
        val returnedUrl = try {
            details.url
        } catch (_: UninitializedPropertyAccessException) {
            null
        }
        if (!returnedUrl.isNullOrBlank() && returnedUrl != key.url) return null
        if (returnedUrl.isNullOrBlank()) details.url = key.url
        return details.toDomainManga(key.source)
    }

    private suspend fun persist(
        key: CrossSourceRecordKey,
        knownTitle: String?,
        beforeFetch: Manga?,
        fetched: Manga,
        artworkOnly: Boolean,
        caller: Job?,
    ): Manga? {
        val cover = fetched.ogThumbnailUrl?.takeUnless { it.isBlank() }
        val recoveredTitle = fetched.ogTitle.takeIf { it.isDisplayTitle(key.url) } ?: knownTitle
        caller?.ensureActive()
        return database.await(inTransaction = true) {
            caller?.ensureActive()
            val latest = find(key)
            val stored = when {
                latest != null && artworkOnly && !latest.hasArtwork() && cover != null -> {
                    repository.update(MangaUpdate(id = latest.id, thumbnailUrl = cover))
                    find(key)
                }
                latest != null -> latest
                // The row was removed during the request.
                beforeFetch != null || recoveredTitle == null -> null
                else -> repository.insertNetworkManga(
                    listOf(fetched.copy(ogTitle = recoveredTitle, ogThumbnailUrl = cover)),
                    updateInfo = false,
                ).single()
            }
            caller?.ensureActive()
            stored?.takeIf { !artworkOnly || it.hasArtwork() }
        }
    }

    private suspend fun find(key: CrossSourceRecordKey): Manga? = repository.getMangaByUrlAndSourceId(key.url, key.source)

    private fun Manga.hasArtwork(): Boolean = !thumbnailUrl.isNullOrBlank() || hasCustomArtwork(this)

    private fun recentArtworkFailure(key: CrossSourceRecordKey): Boolean = synchronized(artworkFailures) {
        val failedAt = artworkFailures[key] ?: return@synchronized false
        if (failedAt.elapsedNow() < ARTWORK_FAILURE_RETRY_DELAY) return@synchronized true
        artworkFailures.remove(key)
        false
    }

    private fun rememberArtworkFailure(key: CrossSourceRecordKey) = synchronized(artworkFailures) {
        artworkFailures[key] = timeSource.markNow()
        if (artworkFailures.size > RECENT_ARTWORK_LIMIT) {
            val oldest = artworkFailures.keys.iterator()
            oldest.next()
            oldest.remove()
        }
    }

    private companion object {
        const val RECENT_ARTWORK_LIMIT = 64
        val ARTWORK_FAILURE_RETRY_DELAY = 30.seconds
        const val ARTWORK_VISIBILITY_DELAY_MS = 200L
        const val DETAIL_TIMEOUT_MS = 10_000L
        val artworkSlots = Semaphore(2)
        val editionLocks = List(32) { Mutex() }
    }
}

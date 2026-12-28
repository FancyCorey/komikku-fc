package eu.kanade.tachiyomi.data.coil

// KMK --> v0.9.7: bounded one-shot repair for expired source cover URLs
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository

/** A bounded, source-only repair for covers whose URL has expired at the CDN. */
internal object MangaCoverUrlRepair {
    const val COOLDOWN_MS = 15 * 60 * 1000L

    private const val MAX_COOLDOWN_ENTRIES = 2_048
    private val attemptedAt = LinkedHashMap<Long, Long>()
    private val claimMutex = Mutex()

    internal suspend fun repair(
        cover: MangaCover,
        failedUrl: String,
        source: Source?,
        mangaRepository: MangaRepository,
        networkAllowed: Boolean,
        online: Boolean,
        now: Long = System.currentTimeMillis(),
    ): String? {
        if (!networkAllowed || !online || source == null || !isHttpUrl(failedUrl)) return null

        val manga = mangaRepository.getMangaById(cover.mangaId)
        // Never replace a custom cover, and never repair a stale failure for an already changed URL.
        if (manga.source != cover.sourceId || manga.ogThumbnailUrl != failedUrl ||
            manga.thumbnailUrl != manga.ogThumbnailUrl || manga.hasCustomCover()
        ) {
            return null
        }
        if (!claim(cover.mangaId, now)) return null

        return try {
            val refreshed = SourceRuntime.run(source, SourceRuntimeOperation.MangaUpdate) {
                getMangaUpdate(
                    manga = manga.toSManga(),
                    chapters = emptyList(),
                    fetchDetails = true,
                    fetchChapters = false,
                ).manga.thumbnail_url
            }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: return null
            if (!isHttpUrl(refreshed) || refreshed == failedUrl) return null

            // The source call can race a manual refresh or custom-cover change. Never apply a stale
            // repair result over newer user/source state.
            val current = mangaRepository.getMangaById(cover.mangaId)
            if (!isSourceCoverRepairable(
                    mangaSourceId = current.source,
                    coverSourceId = cover.sourceId,
                    currentSourceUrl = current.ogThumbnailUrl,
                    currentShownUrl = current.thumbnailUrl,
                    failedUrl = failedUrl,
                ) || current.hasCustomCover()
            ) {
                return null
            }

            refreshed.takeIf { mangaRepository.update(buildUpdate(current, refreshed, now)) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    internal fun buildUpdate(manga: Manga, refreshedUrl: String, now: Long): MangaUpdate {
        return MangaUpdate(
            id = manga.id,
            thumbnailUrl = refreshedUrl,
            coverLastModified = maxOf(now, manga.coverLastModified + 1),
        )
    }

    internal fun isSourceCoverRepairable(
        mangaSourceId: Long,
        coverSourceId: Long,
        currentSourceUrl: String?,
        currentShownUrl: String?,
        failedUrl: String,
    ): Boolean {
        return mangaSourceId == coverSourceId && currentSourceUrl == failedUrl &&
            currentShownUrl == currentSourceUrl
    }

    internal suspend fun claim(mangaId: Long, now: Long): Boolean = claimMutex.withLock {
        val previous = attemptedAt[mangaId]
        if (previous != null && now - previous in 0 until COOLDOWN_MS) return@withLock false
        if (attemptedAt.size >= MAX_COOLDOWN_ENTRIES && mangaId !in attemptedAt) {
            attemptedAt.remove(attemptedAt.keys.first())
        }
        attemptedAt[mangaId] = now
        true
    }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)

    internal fun clearForTests() {
        attemptedAt.clear()
    }
}
// KMK <--

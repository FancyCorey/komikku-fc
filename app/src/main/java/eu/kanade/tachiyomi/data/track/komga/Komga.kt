package eu.kanade.tachiyomi.data.track.komga

import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import exh.source.KOMGA_IDS
import exh.source.MERGED_SOURCE_ID
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMergedReferencesById
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import uy.kohesive.injekt.injectLazy
import tachiyomi.domain.track.model.Track as DomainTrack

class Komga(id: Long) : BaseTracker(id, "Komga"), EnhancedTracker {
    // KMK -->
    private val getManga: Lazy<GetManga> = injectLazy()
    private val getMergedReferencesById: Lazy<GetMergedReferencesById> = injectLazy()
    private val sourceManager: Lazy<SourceManager> = injectLazy()
    // KMK <--

    companion object {
        const val UNREAD = 1L
        const val READING = 2L
        const val COMPLETED = 3L
    }

    val api by lazy { KomgaApi(id) }

    override fun getLogo() = R.drawable.brand_komga

    override fun getStatusList(): List<Long> = listOf(UNREAD, READING, COMPLETED)

    override fun getStatus(status: Long): StringResource? = when (status) {
        UNREAD -> MR.strings.unread
        READING -> MR.strings.reading
        COMPLETED -> MR.strings.completed
        else -> null
    }

    override fun getReadingStatus(): Long = READING

    override fun getRereadingStatus(): Long = -1

    override fun getCompletionStatus(): Long = COMPLETED

    override fun getScoreList(): ImmutableList<String> = persistentListOf()

    override fun displayScore(track: DomainTrack): String = ""

    override suspend fun update(track: Track, didReadChapter: Boolean): Track {
        if (track.status != COMPLETED) {
            if (didReadChapter) {
                if (track.last_chapter_read.toLong() == track.total_chapters && track.total_chapters > 0) {
                    track.status = COMPLETED
                } else {
                    track.status = READING
                }
            }
        }

        return api.updateProgress(getSource(track), track)
    }

    override suspend fun bind(track: Track, hasReadChapters: Boolean): Track {
        return track
    }

    override suspend fun search(query: String): List<TrackSearch> {
        TODO("Not yet implemented: search")
    }

    override suspend fun refresh(track: Track): Track {
        val remoteTrack = api.getTrackSearch(getSource(track), track.tracking_url)
        track.copyPersonalFrom(remoteTrack)
        track.total_chapters = remoteTrack.total_chapters
        return track
    }

    override suspend fun login(username: String, password: String) {
        saveCredentials("user", "pass")
    }

    // [Tracker].isLogged works by checking that credentials are saved.
    // By saving dummy, unused credentials, we can activate the tracker simply by login/logout
    override fun loginNoop() {
        saveCredentials("user", "pass")
    }

    // KMK -->
    override fun getAcceptedSources() = KOMGA_IDS
    // KMK <--

    override suspend fun match(manga: Manga): TrackSearch? =
        try {
            api.getTrackSearch(getSource(manga.source), manga.url)
        } catch (e: CancellationException) {
            throw e
            // KMK -->
            // Throwable, not Exception: matching reads the extension (its client, its headers), where an Error
            // (TODO(), a class missing from the app) would crash the app when adding a title to the library
        } catch (e: Throwable) {
            // KMK <--
            null
        }

    override fun isTrackFrom(track: DomainTrack, manga: Manga, source: Source?): Boolean =
        track.trackerId == id &&
            track.remoteUrl.komgaPath()?.let { it == manga.url.komgaPath() } == true &&
            source?.let { accept(it) } == true

    override fun migrateTrack(track: DomainTrack, manga: Manga, newSource: Source): DomainTrack? =
        if (accept(newSource) && manga.url.komgaPath() != null) {
            track.copy(remoteUrl = manga.url)
        } else {
            null
        }

    // KMK -->
    override fun hasNotStartedReading(status: Long): Boolean = status == UNREAD
    // KMK <--

    private suspend fun getSource(track: Track): HttpSource {
        val manga = getManga.value.await(track.manga_id) ?: error("Komga tracked entry is missing")
        if (manga.source != MERGED_SOURCE_ID) return getSource(manga.source)

        val trackingUrl = track.tracking_url
        val path = trackingUrl.komgaPath() ?: error("Invalid Komga tracking URL")
        val references = getMergedReferencesById.value.await(track.manga_id)
            .filter { it.mangaUrl.komgaPath() == path }
        sourceManager.value.awaitInitialization()
        val sourceIds = references.map { it.mangaSourceId }.distinct()
        val historical = references.filter { it.mangaUrl == trackingUrl }.map { it.mangaSourceId }
        val current = sourceIds.filter { id ->
            val source = sourceManager.value.get(id) as? HttpSource
            source != null && accept(source) && trackingUrl.matchesKomgaEndpoint(source.baseUrl, path)
        }
        val sourceId = (historical + current).distinct().singleOrNull()
            ?: error("No unique Komga source matches this track")
        return getMergedKomgaSource(sourceId)
    }

    private suspend fun getMergedKomgaSource(sourceId: Long): HttpSource =
        getSource(sourceId).also { check(accept(it)) { "Komga extension not installed" } }

    // Requests go through the source so they carry the extension's authentication
    private suspend fun getSource(sourceId: Long): HttpSource {
        sourceManager.value.awaitInitialization()
        return sourceManager.value.get(sourceId) as? HttpSource ?: error("Komga extension not installed")
    }
}

package exh.mangabaka

import eu.kanade.domain.source.interactor.GetEnabledSources
import eu.kanade.domain.track.interactor.unreadUpTo
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import exh.recs.share.RecommendationBundleLibraryAdder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import logcat.LogPriority
import mihon.domain.manga.model.toDomainManga
import mihon.domain.source.interactor.UpdateMangaFromRemote
import mihon.feature.migration.list.search.SmartSourceSearchEngine
import tachiyomi.core.common.util.QuerySanitizer.sanitize
import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.Pin
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.TrackerChapterProgressMappingPolicy
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Finds a title from a MangaBaka library in the user's sources and adds it, with what the file says about it. */
class ImportMangaBakaTitle(
    private val getEnabledSources: GetEnabledSources = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val getFavorites: GetFavorites = Injekt.get(),
    private val getTracks: GetTracks = Injekt.get(),
    private val libraryAdder: RecommendationBundleLibraryAdder = RecommendationBundleLibraryAdder(),
    private val updateMangaFromRemote: UpdateMangaFromRemote = Injekt.get(),
    private val getChapters: GetChaptersByMangaId = Injekt.get(),
    private val updateChapter: UpdateChapter = Injekt.get(),
    private val insertTrack: InsertTrack = Injekt.get(),
    private val search: suspend (Source, String) -> List<SManga> = { source, query ->
        SmartSourceSearchEngine(null).makeSearchAction(source)(query.sanitize())
    },
) {
    sealed interface Found {
        data class In(val manga: Manga, val source: Source) : Found
        data object Nowhere : Found

        /** Not one source answered. */
        data object NoAnswer : Found
    }

    enum class Added { WITH_CHAPTERS, WITHOUT_CHAPTERS, FAILED }

    class Sources(val pinned: Boolean, val list: List<Source>) {
        /** How often each source failed in a row. One that keeps failing isn't asked for every other title too. */
        internal val failures = ConcurrentHashMap<Long, Int>()
    }

    suspend fun sources(): Sources {
        val enabled = getEnabledSources.subscribe().first().distinctBy { it.id }.filterNot { it.isLocal() }
        val pinned = enabled.filter { Pin.Pinned in it.pin }
        return Sources(pinned.isNotEmpty(), pinned.ifEmpty { enabled }.mapNotNull { sourceManager.get(it.id) })
    }

    /** Which of [titles] the library already has, as their position and the manga. */
    suspend fun inLibrary(titles: List<MangaBakaTitle>): Map<Int, Long> {
        val favorites = getFavorites.await()
        val ids = favorites.mapTo(hashSetOf()) { it.id }
        val byName = buildMap {
            favorites.forEach { manga -> listOf(manga.title, manga.ogTitle).forEach { putIfAbsent(key(it), manga.id) } }
            remove("")
        }
        return buildMap {
            titles.forEachIndexed { index, title ->
                val copy = title.names.firstNotNullOfOrNull { byName[key(it)] }
                    ?: title.id?.let { id -> getTracks.awaitByRemoteId(TrackerManager.MANGABAKA, id).firstOrNull { it.mangaId in ids }?.mangaId }
                if (copy != null) put(index, copy)
            }
        }
    }

    /** Only the very same name counts: a sequel or a look-alike must not be added by itself. */
    suspend fun find(title: MangaBakaTitle, sources: Sources): Found {
        val keys = title.names.mapTo(hashSetOf(), ::key) - ""
        val queries = title.names.take(2)
        var answered = false
        for (source in sources.list) {
            if ((sources.failures[source.id] ?: 0) >= MAX_FAILURES) continue
            try {
                val match = queries.firstNotNullOfOrNull { query ->
                    search(source, query).firstOrNull { key(it.title) in keys }
                }
                sources.failures.remove(source.id)
                answered = true
                if (match != null) return Found.In(networkToLocalManga(match.toDomainManga(source.id)), source)
            } catch (e: CancellationException) {
                throw e
                // Throwable: a broken extension can fail with an Error
            } catch (e: Throwable) {
                sources.failures.merge(source.id, 1, Int::plus)
                logcat(LogPriority.WARN) { "MangaBaka import: a source didn't answer: ${e::class.simpleName}" }
            }
        }
        return if (answered || sources.list.isEmpty()) Found.Nowhere else Found.NoAnswer
    }

    /** Nothing is sent to MangaBaka or any other tracker. A title that was started is finished even when the page is left. */
    suspend fun add(title: MangaBakaTitle, manga: Manga): Added = withNonCancellableContext {
        val outcome = libraryAdder.addToLibrary(manga, skipDuplicates = true).outcome
        if (outcome is RecommendationBundleLibraryAdder.Outcome.Error) return@withNonCancellableContext Added.FAILED
        try {
            title.id?.let { insertTrack.insertIfAbsent(title.toTrack(manga.id, it)) }
            val source = sourceManager.getOrStub(manga.source)
            updateMangaFromRemote(source = source, manga = manga, fetchDetails = true, fetchChapters = true).getOrThrow()
            markRead(manga.id, title)
            Added.WITH_CHAPTERS
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.WARN) { "MangaBaka import: no chapters for an added title: ${e::class.simpleName}" }
            Added.WITHOUT_CHAPTERS
        }
    }

    private suspend fun markRead(mangaId: Long, title: MangaBakaTitle) {
        val chapters = getChapters.await(mangaId).filter { it.isRecognizedNumber }.sortedByDescending { it.sourceOrder }
        // A few sources return the oldest upload first. Reverse only a wholly descending
        // sequence so the shared progress guard still stops on mixed or restarted numbering.
        val ordered = if (chapters.size > 1 && chapters.first().chapterNumber > chapters.last().chapterNumber &&
            (1 until chapters.size).all { chapters[it - 1].chapterNumber >= chapters[it].chapterNumber }
        ) {
            chapters.asReversed()
        } else {
            chapters
        }
        val target = TrackerChapterProgressMappingPolicy.resolve(ordered, title.chapter) ?: return
        updateChapter.awaitAll(ordered.unreadUpTo(target).map { ChapterUpdate(id = it.id, read = true) })
    }

    private fun MangaBakaTitle.toTrack(mangaId: Long, remoteId: Long) = Track(
        id = -1,
        mangaId = mangaId,
        trackerId = TrackerManager.MANGABAKA,
        remoteId = remoteId,
        libraryId = null,
        title = names.first(),
        lastChapterRead = chapter,
        totalChapters = totalChapters,
        status = status,
        score = score,
        remoteUrl = "https://mangabaka.org/$remoteId",
        startDate = startDate,
        finishDate = finishDate,
        private = private,
    )

    private fun key(name: String): String {
        val plain = name.replace(BRACKETS, " ").letters()
        return plain.ifEmpty { name.letters() }
    }

    private fun String.letters() = lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private companion object {
        const val MAX_FAILURES = 3

        // Sources add things like "[Official]" to a name
        val BRACKETS = Regex("""\([^)]*\)|\[[^]]*]""")
    }
}

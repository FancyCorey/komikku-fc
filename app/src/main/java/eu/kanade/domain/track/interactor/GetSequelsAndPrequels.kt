package eu.kanade.domain.track.interactor

import eu.kanade.tachiyomi.data.track.StoryRelation
import eu.kanade.tachiyomi.data.track.StoryRelationType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.track.interactor.GetTracks
import kotlin.time.Duration.Companion.days
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** KMK: @param mangaId the copy in the library, or null without one. */
data class RelatedStory(val title: String, val type: StoryRelationType, val mangaId: Long?)

/** KMK: sequels, prequels and side stories of a manga linked to a tracker that knows them. Asked once a day at most. */
class GetSequelsAndPrequels(
    private val getTracks: GetTracks,
    private val getFavorites: GetFavorites,
    private val trackerId: Long,
    private val isLoggedIn: () -> Boolean,
    private val time: TimeSource = TimeSource.Monotonic,
    private val load: suspend (remoteId: Long) -> List<StoryRelation>,
) {
    private class Answer(val at: TimeMark, val relations: List<StoryRelation>)

    private val answers = LinkedHashMap<Long, Answer>()
    private val lock = Mutex()

    /** Empty when nothing is known, also when the tracker couldn't be asked: the page works without it. */
    suspend fun await(mangaId: Long): List<RelatedStory> {
        if (!isLoggedIn()) return emptyList()
        val remoteId = getTracks.await(mangaId).firstOrNull { it.trackerId == trackerId }?.remoteId ?: return emptyList()
        val relations = relationsOf(remoteId)
        if (relations.isEmpty()) return emptyList()

        val library = getFavorites.await()
        val libraryIds = library.mapTo(hashSetOf()) { it.id }
        return relations.map { relation ->
            val copy = getTracks.awaitByRemoteId(trackerId, relation.remoteId).map { it.mangaId }
                .firstOrNull { it in libraryIds }
                ?: library.filter { it.title.equals(relation.title, ignoreCase = true) }.singleOrNull()?.id
            RelatedStory(relation.title, relation.type, copy.takeIf { it != mangaId })
        }
    }

    private suspend fun relationsOf(remoteId: Long): List<StoryRelation> {
        lock.withLock {
            answers[remoteId]?.takeIf { it.at.elapsedNow() < 1.days }?.let { return it.relations }
        }
        val relations = try {
            load(remoteId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN) { "Couldn't load sequels and prequels: ${e::class.simpleName}" }
            return emptyList()
        }
        lock.withLock {
            answers.remove(remoteId)
            answers[remoteId] = Answer(time.markNow(), relations)
            if (answers.size > MAX_ANSWERS) answers.remove(answers.keys.first())
        }
        return relations
    }

    private companion object {
        const val MAX_ANSWERS = 200
    }
}

package eu.kanade.domain.track.store

import android.content.Context
import androidx.core.content.edit
import eu.kanade.tachiyomi.util.lang.Hash
import tachiyomi.domain.track.model.Track

class DelayedTrackingStore(context: Context) {

    private val preferences = context.getSharedPreferences("tracking_queue", Context.MODE_PRIVATE)

    fun add(track: Track, lastChapterRead: Double) {
        synchronized(preferences) {
            val key = bindingKey(track)
            if (lastChapterRead > preferences.getFloat(key, 0F)) {
                preferences.edit { putFloat(key, lastChapterRead.toFloat()) }
            }
        }
    }

    fun getTarget(track: Track): Double? = synchronized(preferences) {
        val key = bindingKey(track)
        if (preferences.contains(key)) preferences.getFloat(key, 0F).toDouble() else null
    }

    internal fun remove(item: DelayedTrackingItem) {
        synchronized(preferences) {
            preferences.edit { remove(item.key) }
        }
    }

    /** A different binding or a newer target must survive an older completion. */
    fun removeIfAtMost(track: Track, satisfiedThrough: Double) {
        synchronized(preferences) {
            val key = bindingKey(track)
            if (preferences.contains(key) && preferences.getFloat(key, 0F) <= satisfiedThrough) {
                preferences.edit { remove(key) }
            }
        }
    }

    internal fun getItems(): List<DelayedTrackingItem> = synchronized(preferences) {
        val entries = preferences.all
        // A legacy numeric key cannot prove which binding originally queued the upload.
        val legacyKeys = entries.keys.filter { it.toLongOrNull() != null }
        if (legacyKeys.isNotEmpty()) preferences.edit { legacyKeys.forEach { remove(it) } }
        entries.mapNotNull { (key, value) ->
            val separator = key.indexOf(':')
            if (separator < 0 || value !is Float) return@mapNotNull null
            val trackId = key.substring(0, separator).toLongOrNull() ?: return@mapNotNull null
            DelayedTrackingItem(trackId, value, key)
        }
    }

    internal data class DelayedTrackingItem(val trackId: Long, val lastChapterRead: Float, val key: String) {
        constructor(track: Track, lastChapterRead: Float) : this(track.id, lastChapterRead, bindingKey(track))

        fun matches(track: Track): Boolean = key == bindingKey(track)
    }

    private companion object {
        fun bindingKey(track: Track): String {
            val sourceUrl = track.remoteUrl.takeIf { track.remoteId <= 0 }.orEmpty()
            val libraryId = track.libraryId?.takeIf { it > 0 } ?: 0
            val identity = "${track.mangaId}:${track.trackerId}:${track.remoteId}:$libraryId:$sourceUrl"
            return "${track.id}:${Hash.sha256(identity)}"
        }
    }
}

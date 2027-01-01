@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.data.database.models

import java.io.Serializable

interface Track : Serializable {

    var id: Long?

    var manga_id: Long

    var tracker_id: Long

    var remote_id: Long

    var library_id: Long?

    var title: String

    var last_chapter_read: Double

    var total_chapters: Long

    var score: Double

    var status: Long

    var started_reading_date: Long

    var finished_reading_date: Long

    // KMK --> Not saved. Trackers keep their own dates unless one was deliberately changed here.
    /** The start date was set, filled in or cleared here and must be sent. */
    var start_date_changed: Boolean

    /** The finish date was set, filled in or cleared here and must be sent. */
    var finish_date_changed: Boolean

    /** The tracker has a start date without a day or month, which reads as blank here. */
    var start_date_partial: Boolean

    /** The tracker has a finish date without a day or month, which reads as blank here. */
    var finish_date_partial: Boolean
    // KMK <--

    var tracking_url: String

    var private: Boolean

    fun copyPersonalFrom(other: Track, copyRemotePrivate: Boolean = true) {
        last_chapter_read = other.last_chapter_read
        score = other.score
        status = other.status
        started_reading_date = other.started_reading_date
        finished_reading_date = other.finished_reading_date
        // KMK -->
        start_date_partial = other.start_date_partial
        finish_date_partial = other.finish_date_partial
        start_date_changed = false
        finish_date_changed = false
        // KMK <--
        if (copyRemotePrivate) private = other.private
    }

    companion object {
        fun create(serviceId: Long): Track = TrackImpl().apply {
            tracker_id = serviceId
        }
    }
}

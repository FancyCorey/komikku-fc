// KMK --> v0.9.6: Comick tracker ported from Mihon (mihonapp/mihon, Apache-2.0) and adapted to Komikku.
package eu.kanade.tachiyomi.data.track.comick.dto

import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.comick.asHidToLong
import eu.kanade.tachiyomi.data.track.comick.fromApiListStatus
import kotlinx.serialization.Serializable

@Serializable
data class ComickLibraryEntry(
    val data: ComickLibraryEntryItem,
) {
    fun toTrack(trackerId: Long): Track {
        return Track.create(trackerId).apply {
            remote_id = data.hid.asHidToLong()
            title = data.title
            status = data.status.fromApiListStatus()
            // Progress is a chapter number as text. Missing or non-numeric progress reads as 0.
            last_chapter_read = data.progress?.number?.toDoubleOrNull() ?: 0.0
            // Ratings are 1 to 10. An imported decimal score is kept as it is until the user picks a new one.
            score = data.rating ?: 0.0
        }
    }
}

@Serializable
data class ComickLibraryEntryItem(
    val hid: String,
    val title: String,
    val status: Long,
    val progress: ComickLibraryEntryProgress? = null,
    val rating: Double? = null,
)

@Serializable
data class ComickLibraryEntryProgress(
    val number: String? = null,
)
// KMK <--

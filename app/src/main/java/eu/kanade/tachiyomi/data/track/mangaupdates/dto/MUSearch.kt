package eu.kanade.tachiyomi.data.track.mangaupdates.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MUSearchResult(
    val results: List<MUSearchResultItem>,
    @SerialName("total_hits") val totalHits: Int? = null,
)

@Serializable
data class MUSearchResultItem(
    val record: MURecord,
    @SerialName("hit_title") val hitTitle: String? = null,
)

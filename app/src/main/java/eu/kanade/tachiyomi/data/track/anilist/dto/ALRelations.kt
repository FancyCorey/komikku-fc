package eu.kanade.tachiyomi.data.track.anilist.dto

import eu.kanade.tachiyomi.data.track.StoryRelation
import eu.kanade.tachiyomi.data.track.StoryRelationType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ALRelations(val data: ALRelationsData)

@Serializable
data class ALRelationsData(
    @SerialName("Media")
    val media: ALRelationsMedia? = null,
)

@Serializable
data class ALRelationsMedia(val relations: ALRelationEdges? = null)

@Serializable
data class ALRelationEdges(val edges: List<ALRelationEdge?> = emptyList())

@Serializable
data class ALRelationEdge(val relationType: String? = null, val node: ALRelationNode? = null)

@Serializable
data class ALRelationNode(
    val id: Long,
    val type: String? = null,
    val format: String? = null,
    val title: ALRelationTitle? = null,
)

@Serializable
data class ALRelationTitle(val userPreferred: String? = null)

/** Only manga: AniList files light novels under the same type, and its anime have IDs of their own. */
fun ALRelations.toStoryRelations(): List<StoryRelation> =
    data.media?.relations?.edges.orEmpty().mapNotNull { edge ->
        val node = edge?.node?.takeIf { it.type == "MANGA" && it.format != "NOVEL" } ?: return@mapNotNull null
        val title = node.title?.userPreferred?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val type = when (edge.relationType) {
            "PREQUEL" -> StoryRelationType.PREQUEL
            "PARENT" -> StoryRelationType.MAIN_STORY
            "SEQUEL" -> StoryRelationType.SEQUEL
            "SIDE_STORY" -> StoryRelationType.SIDE_STORY
            "SPIN_OFF" -> StoryRelationType.SPIN_OFF
            else -> return@mapNotNull null
        }
        StoryRelation(node.id, title, type)
    }
        .distinctBy { it.remoteId }
        .sortedBy { it.type }

package exh.recs.matching

import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import java.util.UUID

internal enum class MatchGroupWrite { SAVED, ALREADY_JOINED, MERGE_REQUIRED, REVIEW_REQUIRED, STALE, REJECTED, FAILED }

internal fun Manga.recordKey() = CrossSourceRecordKey(source, url)
internal fun CrossSourceMangaLink.recordKey() = CrossSourceRecordKey(source, url)

/** Only local membership and identity reads/writes belong under the non-reentrant membership lock. */
internal class CrossExtensionGroupSelection(
    private val links: GetCrossSourceMangaLinks,
    private val identity: CrossSourceIdentityDecisionController,
    private val save: suspend (List<CrossSourceMangaLink>) -> Unit,
) {
    suspend fun apply(origin: Manga, selected: List<Manga>, targets: List<Manga>): MatchGroupWrite =
        GroupTrackingMembershipCoordinator.withMembershipLock {
            val current = (selected + origin).associate { it.recordKey() to links.awaitBySourceUrl(it.source, it.url) }
            if (current.values.mapNotNull { it?.groupId }.distinct().size > 1) {
                return@withMembershipLock MatchGroupWrite.MERGE_REQUIRED
            }
            if (targets.isEmpty()) return@withMembershipLock MatchGroupWrite.SAVED
            val participants = (listOf(origin) + targets).distinctBy { it.recordKey() }
            // Already-rated candidates remain excluded from both the writes and the destination choice.
            val existingId = participants.firstNotNullOfOrNull { current[it.recordKey()]?.groupId }
            val members = existingId?.let { links.awaitByGroupId(it) }.orEmpty()
            if (identity.hasRejectedPair(members.map { it.recordKey() } + participants.map { it.recordKey() })) {
                return@withMembershipLock MatchGroupWrite.REJECTED
            }
            if (!identity.selectionCovers(members, participants.map { it.recordKey() })) {
                return@withMembershipLock MatchGroupWrite.REVIEW_REQUIRED
            }
            confirm(origin.recordKey(), targets.map { it.recordKey() })?.let { return@withMembershipLock it }

            val id = existingId ?: UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val additions = participants.filter { current[it.recordKey()] == null }
                .map { CrossSourceMangaLink(it.source, it.url, id, it.title, now, now) }
            if (additions.isNotEmpty()) save(additions)
            MatchGroupWrite.SAVED
        }

    suspend fun joinSuggested(origin: Manga, groupId: String, shown: List<CrossSourceRecordKey>): MatchGroupWrite =
        GroupTrackingMembershipCoordinator.withMembershipLock {
            val current = links.awaitBySourceUrl(origin.source, origin.url)
            if (current?.groupId == groupId) return@withMembershipLock MatchGroupWrite.ALREADY_JOINED
            if (current != null) return@withMembershipLock MatchGroupWrite.STALE
            val members = links.awaitByGroupId(groupId)
            val keys = members.map { it.recordKey() }
            if (shown.isEmpty() || keys.toSet() != shown.toSet()) return@withMembershipLock MatchGroupWrite.STALE
            if (identity.hasRejectedPair(keys + origin.recordKey())) {
                return@withMembershipLock MatchGroupWrite.REJECTED
            }
            // Choosing a group authorizes one attachment. Its other members need a confirmed path to the anchor.
            val anchor = shown.first()
            if (!identity.selectionCovers(members, listOf(anchor))) return@withMembershipLock MatchGroupWrite.REVIEW_REQUIRED
            confirm(origin.recordKey(), listOf(anchor))?.let { return@withMembershipLock it }
            val now = System.currentTimeMillis()
            save(listOf(CrossSourceMangaLink(origin.source, origin.url, groupId, origin.title, now, now)))
            MatchGroupWrite.SAVED
        }

    private suspend fun confirm(origin: CrossSourceRecordKey, targets: List<CrossSourceRecordKey>): MatchGroupWrite? {
        val pairs = targets.map { CrossSourceIdentityDecisionPolicy.canonicalPair(origin, it) }
        val confirmation = identity.confirmUnlessRejected(pairs)
        return when {
            confirmation.rejected.isNotEmpty() -> MatchGroupWrite.REJECTED
            confirmation.result == CrossSourceIdentityMutationResult.CONFLICT ||
                confirmation.result == CrossSourceIdentityMutationResult.FAILED -> MatchGroupWrite.FAILED
            else -> null
        }
    }
}

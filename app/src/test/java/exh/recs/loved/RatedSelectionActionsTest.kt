package exh.recs.loved

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.MangaTaste

class RatedSelectionActionsTest {

    private fun item(key: RatedMangaKey, groupId: String? = null, confirmed: Boolean = false) = LovedDisplayItem(
        taste = MangaTaste(key.source, key.source, key.url, key.url, 2, 0L, 0L),
        manga = null,
        versionCount = 1,
        confirmedGroupId = groupId,
        memberKeys = listOf(key),
        hasConfirmedGroup = confirmed,
    )

    @Test
    fun `overflow and More share the same applicable action model`() {
        val selected = listOf(
            item(RatedMangaKey(1L, "/a"), groupId = "group-a", confirmed = true),
            item(RatedMangaKey(2L, "/b"), groupId = "group-a", confirmed = true),
        )

        val overflow = ratedSelectionActions(selected, selectedCount = 2, selectedGroupId = "group-a", isBulkRatingActionInProgress = false)
        val more = ratedSelectionActions(selected, selectedCount = 2, selectedGroupId = "group-a", isBulkRatingActionInProgress = false)

        assertEquals(overflow, more)
        assertTrue(RatedSelectionActionKind.MergeGroups in overflow.map { it.kind })
    }

    @Test
    fun `merge action is absent until at least two entries are selected`() {
        val actions = ratedSelectionActions(
            selectedItems = listOf(item(RatedMangaKey(1L, "/a"))),
            selectedCount = 1,
            selectedGroupId = null,
            isBulkRatingActionInProgress = false,
        )

        assertTrue(RatedSelectionActionKind.MergeGroups !in actions.map { it.kind })
    }

    @Test
    fun `finding versions and adding them to the library have distinct availability`() {
        val standalone = item(RatedMangaKey(1L, "/a"))
        val grouped = item(RatedMangaKey(2L, "/b"), groupId = "group-a", confirmed = true)

        val standaloneActions = ratedSelectionActions(listOf(standalone), 1, null, false).map { it.kind }
        val groupedActions = ratedSelectionActions(listOf(grouped), 1, "group-a", false).map { it.kind }
        val multipleActions = ratedSelectionActions(listOf(standalone, grouped), 2, null, false).map { it.kind }

        assertTrue(RatedSelectionActionKind.FindOtherVersions in standaloneActions)
        assertTrue(RatedSelectionActionKind.FavoriteOtherVersions !in standaloneActions)
        assertTrue(RatedSelectionActionKind.FindOtherVersions in groupedActions)
        assertTrue(RatedSelectionActionKind.FavoriteOtherVersions in groupedActions)
        assertTrue(RatedSelectionActionKind.FindOtherVersions !in multipleActions)
        assertTrue(RatedSelectionActionKind.FavoriteOtherVersions !in multipleActions)
    }

    // KMK v0.9.0
    @Test
    fun `Track locally is offered for one or several selected manga`() {
        val one = listOf(item(RatedMangaKey(1L, "/a")))
        val two = one + item(RatedMangaKey(2L, "/b"))
        assertTrue(RatedSelectionActionKind.TrackLocally in ratedSelectionActions(one, 1, null, false).map { it.kind })
        assertTrue(RatedSelectionActionKind.TrackLocally in ratedSelectionActions(two, 2, null, false).map { it.kind })
    }
}

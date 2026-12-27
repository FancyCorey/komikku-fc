package exh.recs.links

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class LinkGroupManagementScreenContractTest {
    private val screen = File("src/main/java/exh/recs/links/LinkGroupManagementScreen.kt").readText()

    @Test
    fun `merge requires every selected group after a failed page and retry`() = runBlocking {
        fun group(id: String) = mockk<CatalogueName> { every { groupId } returns id }
        val first = group("a")
        val second = group("b")
        val last = group("c")
        val picked = listOf("c", "a", "b")
        val initial = CatalogueDirectory(mockk(), listOf(first, second), hasMore = true, initialListing = true)
        var fail = true
        val window = CatalogueWindow(initial, this) {
            if (fail) error("Page unavailable")
            CatalogueDirectory(initial.inputs, listOf(last), hasMore = false, initialListing = false)
        }

        assertFalse(window.loadAll())
        assertNull(selectedGroupsForMerge(window.groups, picked))
        assertEquals(listOf("c", "a", "b"), picked)
        fail = false
        assertTrue(window.loadAll())
        assertEquals(listOf(last, first, second), selectedGroupsForMerge(window.groups, picked))
        assertNull(selectedGroupsForMerge(window.groups, listOf("a", "b", "missing")))
    }

    private val dialog = File("src/main/java/exh/recs/links/ManageGroupDialog.kt").readText()

    @Test
    fun `add and create dialogs retain checked candidates and review the add batch before saving`() {
        assertTrue(dialog.contains("Checkbox(checked, onCheckedChange = null)"))
        assertTrue(dialog.contains("candidate.manga.asMangaCover()"))
        assertTrue(dialog.contains("managedEditionLabels("))
        assertTrue(dialog.contains("model.createGroup(selectedManga, result)"))
        assertTrue(dialog.contains("model.addMangaToGroup(dialog.groupId, selectedManga, result)"))
        val confirmButton = dialog.substringAfter("confirmButton = {").substringBefore("dismissButton =")
        assertTrue(confirmButton.contains("if (dialog is GroupDialog.Add && !reviewingAdd)"))
        assertTrue(confirmButton.indexOf("reviewingAdd = true") in 0 until confirmButton.indexOf("apply()"))
    }

    @Test
    fun `destination taps open review before a move or merge is applied`() {
        val body = dialog.substringAfter("text = {").substringBefore("confirmButton =")
        assertTrue(body.contains("R.string.manage_group_move_summary"))
        assertTrue(body.contains("R.string.manage_group_merge_into"))
        assertFalse(body.contains("apply()"))
        assertFalse(body.contains("::apply"))
        assertFalse(body.contains("model.moveMember"))
        assertFalse(body.contains("model.mergeGroups"))
    }

    @Test
    fun `member and group removal remain separate explicit actions`() {
        assertTrue(screen.contains("GroupDialog.ConfirmRemove(member)"))
        assertTrue(screen.contains("GroupDialog.ConfirmUngroup"))
        assertTrue(dialog.contains("R.string.manage_group_remove_question"))
        assertTrue(dialog.contains("R.string.manage_group_ungroup_question"))
        assertTrue(dialog.contains("model.ungroupMember(link.source, link.url, expectedGroupId = link.groupId, onResult = result)"))
        assertTrue(dialog.contains("model.ungroupGroup(dialog.group.groupId, result)"))
    }

    @Test
    fun `linked versions opens the focused manager and owns no group writes`() {
        val list = File("src/main/java/exh/recs/links/LinkedVersionListScreen.kt").readText()
        val model = File("src/main/java/exh/recs/links/LinkedVersionListScreenModel.kt").readText()

        assertTrue(list.contains("LinkGroupManagementScreen(focusedGroupId = groupId)"))
        assertTrue(screen.contains("var selectedId by rememberSaveable { mutableStateOf(focusedGroupId) }"))
        assertFalse(list.contains("screenModel.ungroup("))
        assertFalse(model.contains("DeleteCrossSourceMangaLink"))
        assertFalse(model.contains("SetCrossSourceGroupPrimary"))
    }
}

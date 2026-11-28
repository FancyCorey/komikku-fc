package exh.recs.links

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class LinkGroupManagementScreenContractTest {
    private val screen = File("src/main/java/exh/recs/links/LinkGroupManagementScreen.kt").readText()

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

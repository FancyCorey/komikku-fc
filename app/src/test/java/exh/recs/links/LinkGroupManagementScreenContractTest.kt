package exh.recs.links

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class LinkGroupManagementScreenContractTest {
    private val screen = File("src/main/java/exh/recs/links/LinkGroupManagementScreen.kt").readText()

    @Test
    fun `add and create dialogs persist all checked candidates with identifying details`() {
        assertTrue(screen.contains("dialog.candidates.map { it.manga }.filter { (it.source to it.url) in selected }"))
        assertTrue(screen.contains("Checkbox(checked"))
        assertTrue(screen.contains("candidate.manga.asMangaCover()"))
        assertTrue(screen.contains("candidate.manga.title"))
        assertTrue(screen.contains("candidate.sourceName"))
    }

    @Test
    fun `member and group removal remain separate explicit actions`() {
        assertTrue(screen.contains("GroupDialog.ConfirmRemove(member)"))
        assertTrue(screen.contains("model.ungroupMember(link.source, link.url, expectedGroupId = link.groupId)"))
        // v0.8.25: the group-level action is in the group menu and still asks first
        assertTrue(screen.contains("model.ungroupGroup(dialog.group.groupId)"))
        assertTrue(screen.contains("GroupDialog.ConfirmUngroup"))
    }

    @Test
    fun `linked versions opens the focused manager and owns no group writes`() {
        val list = File("src/main/java/exh/recs/links/LinkedVersionListScreen.kt").readText()
        val model = File("src/main/java/exh/recs/links/LinkedVersionListScreenModel.kt").readText()

        assertTrue(list.contains("LinkGroupManagementScreen(focusedGroupId = groupId)"))
        assertTrue(screen.contains("initiallyExpanded = focusedGroupId != null"))
        assertFalse(list.contains("screenModel.ungroup("))
        assertFalse(model.contains("DeleteCrossSourceMangaLink"))
        assertFalse(model.contains("SetCrossSourceGroupPrimary"))
    }
}

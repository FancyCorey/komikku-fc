package eu.kanade.tachiyomi.data.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter

class ScanlatorBranchPolicyTest {
    private var nextId = 1L

    private fun ch(number: Double, scanlator: String?, read: Boolean = false) =
        Chapter.create().copy(id = nextId++, chapterNumber = number, scanlator = scanlator, read = read)

    @Test
    fun `one copy of each chapter number, from the preferred branch when it has one`() {
        val v1 = ch(1.0, "Vortex")
        val r1 = ch(1.0, "Reset")
        val r2 = ch(2.0, "Reset")
        val all = listOf(r1, v1, r2)

        val picked = ScanlatorBranchPolicy.oneCopyPerNumber(all, all, emptySet(), preferred = "Vortex")

        assertEquals(listOf(v1, r2), picked)
    }

    @Test
    fun `a number already read, downloaded or queued in any branch is skipped`() {
        val readVortex = ch(1.0, "Vortex", read = true)
        val reset1 = ch(1.0, "Reset")
        val downloadedAlpha = ch(2.0, "Alpha")
        val reset2 = ch(2.0, "Reset")
        val reset3 = ch(3.0, "Reset")
        val all = listOf(readVortex, reset1, downloadedAlpha, reset2, reset3)

        val picked = ScanlatorBranchPolicy.oneCopyPerNumber(
            listOf(reset1, reset2, reset3),
            all,
            present = setOf(downloadedAlpha.id),
            preferred = "Vortex",
        )

        assertEquals(listOf(reset3), picked)
    }

    @Test
    fun `chapters without a recognised number are kept and order is kept`() {
        val extra = ch(-1.0, "Reset")
        val a3 = ch(3.0, "Alpha")
        val a2 = ch(2.0, "Alpha")
        val b2 = ch(2.0, "Beta")
        val candidates = listOf(a3, extra, a2, b2)

        val picked = ScanlatorBranchPolicy.oneCopyPerNumber(candidates, candidates, emptySet(), preferred = null)

        assertEquals(listOf(a3, extra, a2), picked)
    }

    @Test
    fun `a single branch is left as it was`() {
        val one = listOf(ch(1.0, "Vortex"), ch(1.0, "Vortex"))
        assertFalse(ScanlatorBranchPolicy.hasSeveralBranches(one))
        assertEquals(one, ScanlatorBranchPolicy.oneCopyPerNumber(one, one, emptySet(), "Vortex"))
    }

    @Test
    fun `the preferred branch is the one read most recently, then the one read most`() {
        val v = ch(5.0, "Vortex", read = true)
        val r1 = ch(1.0, "Reset", read = true)
        val r2 = ch(2.0, "Reset", read = true)
        val all = listOf(v, r1, r2)

        assertEquals("Vortex", ScanlatorBranchPolicy.preferredBranch(all, mapOf(v.id to 200L, r1.id to 100L)))
        assertEquals("Reset", ScanlatorBranchPolicy.preferredBranch(all, emptyMap()))
        assertNull(ScanlatorBranchPolicy.preferredBranch(listOf(ch(1.0, "A")), emptyMap()))
    }

    @Test
    fun `branches count what is left, and one branch's chapters are picked`() {
        val v1 = ch(1.0, "Vortex", read = true)
        val v2 = ch(2.0, "Vortex")
        val v3 = ch(3.0, "Vortex")
        val r1 = ch(1.0, "Reset")
        val all = listOf(v1, v2, v3, r1)

        val branches = ScanlatorBranchPolicy.branches(all, present = setOf(v3.id))
        assertEquals(
            listOf(Triple("Reset", 1, 1), Triple("Vortex", 1, 2)),
            branches.map { Triple(it.name, it.unreadLeft, it.allLeft) },
        )
        assertEquals(listOf(v2), ScanlatorBranchPolicy.chaptersOf("Vortex", all, setOf(v3.id), unreadOnly = true))
        assertEquals(listOf(v1, v2), ScanlatorBranchPolicy.chaptersOf("Vortex", all, setOf(v3.id), unreadOnly = false))
        assertTrue(ScanlatorBranchPolicy.hasSeveralBranches(all))
    }

    @Test
    fun `the dialog lists the read scanlator first, then by chapters left, empty ones last`() {
        val branches = listOf(
            ScanlatorBranchPolicy.Branch("Alpha", 0, 3),
            ScanlatorBranchPolicy.Branch("Delta", 26, 26),
            ScanlatorBranchPolicy.Branch("Vortex", 0, 0, readByUser = true),
            ScanlatorBranchPolicy.Branch("Reset", 9, 9),
        )
        assertEquals(
            listOf("Vortex", "Delta", "Reset", "Alpha"),
            ScanlatorBranchPolicy.ordered(branches, unreadOnly = true).map { it.name },
        )
        assertEquals(
            listOf("Vortex", "Delta", "Reset", "Alpha"),
            ScanlatorBranchPolicy.ordered(branches, unreadOnly = false).map { it.name },
        )
    }

    @Test
    fun `each scanlator shows the chapter range left`() {
        val all = listOf(ch(89.0, "Delta"), ch(114.0, "Delta"), ch(-1.0, "Delta"), ch(1.0, "Delta", read = true))
        val delta = ScanlatorBranchPolicy.branches(all, emptySet(), preferred = "Vortex").single()
        assertEquals(89.0..114.0, delta.unreadRange)
        assertEquals(1.0..114.0, delta.allRange)
        assertFalse(delta.readByUser)
    }

    @Test
    fun `branch switches preserve raw keys and unrelated exclusions`() {
        val available = setOf("A", " A ", "B", "", " \t")
        assertTrue(ScanlatorBranchPolicy.hasSeveralBranchNames(setOf("A", "")))
        assertFalse(ScanlatorBranchPolicy.hasSeveralBranchNames(setOf("A", " A ")))
        val onlyA = ScanlatorBranchPolicy.excludeOtherBranches(available, setOf("missing", " A "), "A")
        assertEquals(setOf("B", "", " \t", "missing"), onlyA)
        assertEquals("A", ScanlatorBranchPolicy.onlyShownBranch(available, onlyA))
        val unnamed = ScanlatorBranchPolicy.excludeOtherBranches(available, onlyA, "")
        assertEquals(setOf("A", " A ", "B", "missing"), unnamed)
        assertEquals("", ScanlatorBranchPolicy.onlyShownBranch(available, unnamed))
        assertNull(ScanlatorBranchPolicy.onlyShownBranch(available, setOf("B")))
        assertNull(ScanlatorBranchPolicy.onlyShownBranch(available, emptySet()))
    }
}

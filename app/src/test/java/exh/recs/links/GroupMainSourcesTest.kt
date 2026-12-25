package exh.recs.links

import exh.util.GroupUndoJournal
import exh.util.GroupUndoResult
import exh.util.GroupUndoService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

class GroupMainSourcesTest {
    @BeforeEach
    @AfterEach
    fun clearJournal() = GroupUndoJournal.clear()

    private fun entry(
        group: String,
        source: Long,
        url: String = "/$group/$source",
        library: Boolean = false,
        chapters: Long = 0,
        added: Long = 1,
    ) = MainSourceEntry(group, CrossSourceRecordKey(source, url), library, chapters, added)

    private fun primary(group: String, source: Long, url: String = "/$group/$source") = CrossSourceGroupPrimary(group, source, url, 5L)

    private fun choices(entries: List<MainSourceEntry>, stored: List<CrossSourceGroupPrimary>, installed: Set<Long>) =
        MainSourceChoices(
            mainSourceGroups(entries, stored),
            installed,
            names = mapOf(GONE to "Gone", B to "Beta", C to "Alpha", 40L to "Same", 41L to "same"),
            languages = mapOf(B to "en", 40L to "en", 41L to "es"),
        )

    private val sample = choices(
        entries = listOf(
            entry("one", GONE), entry("one", B), entry("one", C),
            entry("two", GONE), entry("two", C),
            entry("three", GONE), entry("three", B),
            // no stored choice: the first entry is the main the app shows
            entry("four", B), entry("four", GONE),
            // the stored choice is no longer in the group
            entry("five", C), entry("five", B),
        ),
        stored = listOf(primary("one", GONE), primary("two", GONE), primary("three", GONE), primary("five", 99L)),
        installed = setOf(B, C),
    )

    @Test
    fun `current mains are counted as shown and include sources that are not installed`() {
        assertEquals(listOf(MainSourceCount(GONE, 3), MainSourceCount(C, 1), MainSourceCount(B, 1)), sample.mains)
        assertEquals(5, sample.scope(null).size)
    }

    @Test
    fun `only installed sources already in the chosen groups are offered`() {
        assertEquals(listOf(MainSourceCount(B, 4), MainSourceCount(C, 3)), sample.targets(null))
        assertEquals(listOf(MainSourceCount(C, 2), MainSourceCount(B, 2)), sample.targets(GONE))
        assertEquals(emptyList<MainSourceCount>(), sample.targets(C).filter { it.source == C || it.source == GONE })
    }

    @Test
    fun `a plan touches only the groups with the old main and says what stays`() {
        val plan = sample.plan(GONE, B)
        assertEquals(listOf("one", "three"), plan.changes.map { it.groupId })
        assertEquals(listOf("two"), plan.without)
        assertEquals(0, plan.already)

        val any = sample.plan(null, B)
        assertEquals(listOf("one", "three", "five"), any.changes.map { it.groupId })
        assertEquals(1, any.already)
        assertEquals(listOf("two"), any.without)
    }

    @Test
    fun `repeats of one source prefer the library then saved chapters then the newest`() {
        fun chosen(vararg repeats: MainSourceEntry) =
            choices(listOf(entry("g", GONE)) + repeats, emptyList(), setOf(B)).plan(null, B).changes.single().to.url

        assertEquals("lib", chosen(entry("g", B, "many", chapters = 90, added = 9), entry("g", B, "lib", library = true)))
        assertEquals("many", chosen(entry("g", B, "new", added = 9), entry("g", B, "many", chapters = 2)))
        assertEquals("new", chosen(entry("g", B, "old"), entry("g", B, "new", added = 9)))
        // A source counts once however often the group lists it.
        val repeated = choices(listOf(entry("g", GONE), entry("g", B, "x"), entry("g", B, "y")), emptyList(), setOf(B))
        assertEquals(listOf(MainSourceCount(B, 1)), repeated.targets(null))
    }

    @Test
    fun `a language is added only to sources that share a name`() {
        val shared = choices(listOf(entry("g", 40), entry("g", 41), entry("g", B), entry("g", 77)), emptyList(), setOf(40, 41, B))
        assertEquals(listOf("Same (en)", "same (es)", "Beta", null), listOf(40L, 41L, B, 77L).map(shared::name))
    }

    private inner class Saved(entries: List<MainSourceEntry>, val rows: MutableMap<String, CrossSourceGroupPrimary>) {
        val live = entries.toMutableList()
        val primaries = mockk<GetCrossSourceGroupPrimary>().also { reader ->
            coEvery { reader.awaitAll() } answers { rows.values.toList() }
            coEvery { reader.awaitByGroupId(any()) } answers { rows[firstArg()] }
        }
        val write = mockk<RestoreCrossSourceGroupState>().also { writer ->
            coEvery { writer.await(any(), any(), any(), any()) } answers {
                thirdArg<List<CrossSourceGroupPrimary>>().forEach { rows[it.groupId] = it }
                arg<List<String>>(3).forEach(rows::remove)
            }
        }

        fun save(plan: MainSourcePlan) = runBlocking {
            saveGroupMainSources(plan.changes, primaries, write) { ids, stored -> mainSourceGroups(live.filter { it.groupId in ids }, stored) }
        }
    }

    @Test
    fun `every group is saved in one write and one undo puts each main back`() {
        val entries = listOf(entry("a", GONE), entry("a", B), entry("b", GONE), entry("b", B), entry("c", GONE), entry("c", C))
        val stored = primary("a", GONE)
        val saved = Saved(entries, mutableMapOf("a" to stored, "c" to primary("c", GONE)))
        val plan = choices(entries, saved.rows.values.toList(), setOf(B, C)).plan(GONE, B)

        val result = saved.save(plan)

        assertTrue(result.succeeded)
        assertEquals(mapOf("a" to B, "b" to B, "c" to GONE), saved.rows.mapValues { it.value.source })
        coVerify(exactly = 1) { saved.write.await(any(), any(), any(), any()) }
        val journal = GroupUndoJournal.snapshot().single()
        assertEquals(result.undoEntryId, journal.id)
        assertEquals(setOf("a", "b"), journal.touchedGroupIds)

        val undo = GroupUndoService(mockk<GetCrossSourceMangaLinks>(), saved.primaries, saved.write, inTransaction = { it() })
        assertEquals(GroupUndoResult.RESTORED, runBlocking { undo.restore(journal.id) }.result)
        // "b" had no stored choice, so it has none again
        assertEquals(mapOf("a" to stored, "c" to primary("c", GONE)), saved.rows)
    }

    @Test
    fun `nothing is saved when one group changed after the review`() {
        val entries = listOf(entry("a", GONE), entry("a", B), entry("b", GONE), entry("b", B))
        val plan = choices(entries, emptyList(), setOf(B)).plan(GONE, B)

        val moved = Saved(entries, mutableMapOf()).apply { live.removeAll { it.groupId == "b" && it.key.source == B } }
        val otherMain = Saved(entries, mutableMapOf("b" to primary("b", B)))
        for (saved in listOf(moved, otherMain)) {
            val before = saved.rows.toMap()
            val result = saved.save(plan)
            assertFalse(result.succeeded)
            assertTrue(result.stale)
            assertEquals(before, saved.rows)
            coVerify(exactly = 0) { saved.write.await(any(), any(), any(), any()) }
        }
        assertTrue(GroupUndoJournal.snapshot().isEmpty())
    }

    @Test
    fun `a failed write leaves no undo`() {
        val entries = listOf(entry("a", GONE), entry("a", B))
        val saved = Saved(entries, mutableMapOf())
        coEvery { saved.write.await(any(), any(), any(), any()) } throws IllegalStateException("disk full")
        assertThrows(IllegalStateException::class.java) { saved.save(choices(entries, emptyList(), setOf(B)).plan(null, B)) }
        assertTrue(GroupUndoJournal.snapshot().isEmpty())
    }

    @Test
    fun `a group page shows each source once with the main or the best entry in front`() {
        fun member(source: Long, url: String, chapters: Long = 0, favorite: Boolean = false) = LinkGroupMember(
            CrossSourceMangaLink(source, url, "g", url, 1L, 1L),
            mockk<Manga> { every { this@mockk.favorite } returns favorite },
            "Source $source",
            chapters,
        )
        val main = member(B, "main")
        val best = member(C, "chapters", chapters = 12)
        val members = listOf(main, member(B, "library", favorite = true), member(C, "empty"), best, member(GONE, "alone"))

        val rows = LinkGroup("g", members.map { it.link }, members, primary = main).bySource()

        assertEquals(listOf("main", "chapters", "alone"), rows.map { it.shown.link.url })
        assertEquals(listOf(listOf("library"), listOf("empty"), emptyList()), rows.map { row -> row.repeats.map { it.link.url } })
    }

    private companion object {
        const val GONE = 1L
        const val B = 2L
        const val C = 3L
    }
}

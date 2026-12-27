package exh.reader.presets

import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceMangaLink

// KMK v0.8.25 -->
/** Choosing Usual settings means no preset for the series, on every confirmed version of it. */
class ReaderPresetsAssignmentTest {

    private fun link(source: Long, url: String) = CrossSourceMangaLink(source, url, "group", "T", 0L, 0L)

    private val a = Manga.create().copy(id = 1L, source = 1L, url = "/a")
    private val b = Manga.create().copy(id = 2L, source = 2L, url = "/b")
    private val members = listOf(link(1L, "/a"), link(2L, "/b"))

    private fun presets(store: PreferenceStore = FakePreferenceStore()): ReaderPresets {
        val links = mockk<GetCrossSourceMangaLinks>()
        coEvery { links.awaitBySourceUrl(any(), any()) } coAnswers { members.first { it.source == firstArg<Long>() } }
        coEvery { links.awaitByGroupId("group") } returns members
        val resolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { resolver.confirmedGroupMembers(any(), any(), any()) } returns members
        return ReaderPresets(ReaderPreferences(store), store, links, resolver)
    }

    @Test
    fun `saving a new preset never replaces an existing series preset by accident`() = runTest {
        val presets = presets()
        val original = mapOf("readerTheme" to "1")
        val replacement = mapOf("readerTheme" to "2")
        assertEquals(ReaderPresets.SaveResult.Saved, presets.saveAndAssign(a, "Webtoon", original))
        val existing = ReaderPreset("Webtoon", original)
        assertEquals(ReaderPresets.SaveResult.Duplicate(existing), presets.saveAndAssign(a, " Webtoon ", replacement))
        assertEquals(original, presets.presets().single().values)
        assertEquals("Webtoon", presets.presetNameFor(b))
        assertEquals(ReaderPresets.SaveResult.Saved, presets.saveAndAssign(a, "Webtoon", replacement, expected = existing))
        assertEquals(replacement, presets.presets().single().values)
    }

    @Test
    fun `replacement cannot overwrite a newer edit after confirmation was shown`() = runTest {
        val presets = presets()
        val first = presets.saveAs("Day", mapOf("readerTheme" to "1"))
        val newer = presets.saveAs("Day", mapOf("readerTheme" to "2"))
        assertEquals(ReaderPresets.SaveResult.Duplicate(newer), presets.saveAndAssign(a, first.name, first.values, first))
        assertEquals(newer, presets.presets().single())
        assertNull(presets.presetNameFor(a))
    }

    @Test
    fun `assignment failure restores both the previous preset and its series assignments`() = runTest {
        val backing = FakePreferenceStore()
        var failAssignment = false
        val store = object : PreferenceStore by backing {
            override fun commitStrings(values: Map<String, String>): Boolean {
                val saved = backing.commitStrings(values)
                if (!failAssignment) return saved
                failAssignment = false
                return false
            }
        }
        val presets = presets(store)
        val first = presets.saveAs("Day", mapOf("readerTheme" to "1"))
        failAssignment = true
        val failure = runCatching { presets.saveAndAssign(a, first.name, mapOf("readerTheme" to "2"), first) }
        assertEquals(true, failure.isFailure)
        assertEquals(first, presets.presets().single())
        assertNull(presets.presetNameFor(a))
        assertNull(presets.presetNameFor(b))
    }

    @Test
    fun `a preset follows the series to its other versions`() = runTest {
        val presets = presets()
        presets.assign(a, "Webtoon")
        assertEquals("Webtoon", presets.presetNameFor(b))
    }

    @Test
    fun `Usual settings on a version that only inherited the preset really stops using it`() = runTest {
        val presets = presets()
        presets.assign(a, "Webtoon")

        presets.assign(b, null)

        assertNull(presets.presetNameFor(b), "the sibling's preset must not come straight back")
        assertNull(presets.presetNameFor(a))
    }

    @Test
    fun `choosing a preset on any version sets it for the whole series and says how many versions that is`() = runTest {
        val presets = presets()
        presets.assign(a, "Webtoon")
        presets.assign(b, "Paged")

        assertEquals("Paged", presets.presetNameFor(a), "both actions reach every version, not only the one being read")
        assertEquals("Paged", presets.presetNameFor(b))
        assertEquals(1, presets.linkedVersionCount(a))
        assertEquals(ReaderPresets.Selection("Paged", 1), presets.selectionFor(a))
    }

    @Test
    fun `app start puts back settings a closed reader left behind, and loads nothing when there are none`() {
        val store = FakePreferenceStore()
        val theme = ReaderPreferences(store).readerTheme
        theme.set(1)
        ReaderPresets.restorePendingAtStart(store) { error("nothing to put back") }

        presets(store).applyValues(mapOf("readerTheme" to "2"))
        assertEquals(2, theme.get())
        ReaderPresets.restorePendingAtStart(store) { presets(store) }
        assertEquals(1, theme.get())
        ReaderPresets.restorePendingAtStart(store) { error("already put back") }
    }

    @Test
    fun `Usual settings with no preset anywhere changes nothing`() = runTest {
        val presets = presets()
        presets.assign(a, null)
        assertNull(presets.presetNameFor(a))
    }
}
// KMK <--

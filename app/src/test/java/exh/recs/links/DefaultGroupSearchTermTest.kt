package exh.recs.links

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// KMK v0.9.0: Move and Merge start their search from the first meaningful word of the title
class DefaultGroupSearchTermTest {

    @Test
    fun `leading articles and punctuation are skipped`() {
        assertEquals("Kidnapped", defaultGroupSearchTerm("The Kidnapped Dragons"))
        assertEquals("Returner", defaultGroupSearchTerm("A Returner's Magic Should Be Special"))
        assertEquals("Returner", defaultGroupSearchTerm("A Returner’s Magic Should be Special"))
        assertEquals("Mountain", defaultGroupSearchTerm("  an  Mountain of Corpses"))
        assertEquals("Nano", defaultGroupSearchTerm("[Nano] Machine"))
    }

    @Test
    fun `a title that is only an article or empty still gives a usable term`() {
        assertEquals("The", defaultGroupSearchTerm("The"))
        assertEquals("", defaultGroupSearchTerm(null))
        assertEquals("", defaultGroupSearchTerm("  ...  "))
    }
}

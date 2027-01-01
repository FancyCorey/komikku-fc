package eu.kanade.tachiyomi.ui.reader

import eu.kanade.tachiyomi.ui.reader.viewer.resolvePageWebViewUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ReaderPageWebViewActionTest {
    @Test
    fun `a safe image URL still opens directly`() {
        val imageUrl = "https://images.example.invalid/page.png"
        assertEquals(
            imageUrl,
            resolvePageWebViewUrl(imageUrl, siteCheck = true, { error("chapter lookup") }, { error("source lookup") }),
        )
    }

    @Test
    fun `site checks before image resolution open the chapter`() {
        val chapterUrl = "https://source.example.invalid/chapter"
        assertEquals(
            chapterUrl,
            resolvePageWebViewUrl(null, siteCheck = true, { chapterUrl }, { error("source lookup") }),
        )
    }

    @Test
    fun `an unsafe image and chapter URL fall back to the source for a site check`() {
        val sourceUrl = "https://source.example.invalid/"
        assertEquals(
            sourceUrl,
            resolvePageWebViewUrl("file:///page.png", siteCheck = true, { "httpsx://source.example.invalid/" }, { sourceUrl }),
        )
    }

    @Test
    fun `no action is available when every route is unusable`() {
        assertNull(
            resolvePageWebViewUrl("content://pages/1", siteCheck = true, { null }, { "https://user@source.example.invalid/" }),
        )
    }

    @Test
    fun `ordinary errors never use the site check fallback`() {
        assertNull(
            resolvePageWebViewUrl(null, siteCheck = false, { error("chapter lookup") }, { error("source lookup") }),
        )
    }
}

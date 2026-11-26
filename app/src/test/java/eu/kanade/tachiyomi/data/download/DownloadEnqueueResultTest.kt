package eu.kanade.tachiyomi.data.download

import android.content.Context
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.online.HttpSource
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga

class DownloadEnqueueResultTest {
    @Test
    fun `a chapter already in the live queue and repeated ids in the batch are not admitted`() {
        val source = mockk<HttpSource>()
        val manga = mockk<Manga>()
        fun chapter(id: Long) = Download(source, manga, Chapter.create().copy(id = id))

        val alreadyQueued = chapter(1)
        val firstNew = chapter(2)
        val lastNew = chapter(3)
        val admitted = newQueueEntries(
            current = listOf(alreadyQueued),
            candidates = listOf(chapter(1), firstNew, chapter(2), lastNew),
        )

        assertEquals(listOf(firstNew, lastNew), admitted)
    }

    @Test
    fun `partial feedback uses the count admitted across source batches`() {
        val context = mockk<Context> {
            every { resources.getQuantityString(R.plurals.kmk_enqueue_partial, 3, 2, 3) } returns "Queued 2 of 3 chapters."
        }
        val admission = DownloadEnqueueResult(requested = 2, queued = 2) +
            DownloadEnqueueResult(requested = 1, unavailable = 1)

        assertEquals("Queued 2 of 3 chapters.", admission.enqueueMessage(context))
    }

    @Test
    fun `zero admissions distinguish one copy selection duplicates and unavailable sources`() {
        val context = mockk<Context> {
            every { getString(R.string.kmk_enqueue_one_copy_empty) } returns "one copy"
            every { getString(R.string.kmk_enqueue_duplicate_empty) } returns "already present"
            every { getString(R.string.kmk_enqueue_source_empty) } returns "unavailable"
            every { getString(R.string.kmk_enqueue_selection_empty) } returns "no matching chapters"
        }

        assertEquals("no matching chapters", DownloadEnqueueResult().enqueueMessage(context))
        assertEquals("one copy", DownloadEnqueueResult().enqueueMessage(context, R.string.kmk_enqueue_one_copy_empty))
        assertEquals("already present", DownloadEnqueueResult(requested = 2).enqueueMessage(context))
        assertEquals("unavailable", DownloadEnqueueResult(requested = 2, unavailable = 2).enqueueMessage(context))
    }
}

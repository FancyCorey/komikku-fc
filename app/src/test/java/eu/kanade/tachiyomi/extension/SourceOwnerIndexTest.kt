package eu.kanade.tachiyomi.extension

import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.source.Source
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class SourceOwnerIndexTest {
    @Test
    fun firstOwnerWinsUntilTheInstalledMapChanges() {
        val source = mockk<Source>()
        every { source.id } returns 42L
        val first = mockk<Extension.Installed>()
        val second = mockk<Extension.Installed>()
        every { first.sources } returns listOf(source)
        every { second.sources } returns listOf(source)
        val installed = mapOf("first" to first, "second" to second)
        val index = SourceOwnerIndex()
        repeat(100) { assertSame(first, index.lookup(installed, 42)) }
        assertNull(index.lookup(installed, 77))
        verify(exactly = 1) { first.sources }
        assertSame(second, index.lookup(installed - "first", 42))
        assertNull(index.lookup(emptyMap(), 42))
    }
}

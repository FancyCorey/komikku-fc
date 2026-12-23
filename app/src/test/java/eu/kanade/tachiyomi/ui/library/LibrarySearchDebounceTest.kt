package eu.kanade.tachiyomi.ui.library

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibrarySearchDebounceTest {

    @Test
    fun `first query is published at once and typing is still debounced`() = runTest {
        val query = MutableStateFlow<String?>("restored")
        val seen = mutableListOf<String?>()
        val job = launch { query.debounceAfterFirst(250L).toList(seen) }

        runCurrent()
        seen shouldBe listOf("restored")

        query.value = "a"
        advanceTimeBy(100L)
        query.value = "ab"
        advanceTimeBy(200L)
        runCurrent()
        seen shouldBe listOf("restored")

        advanceTimeBy(100L)
        runCurrent()
        seen shouldBe listOf("restored", "ab")
        job.cancel()
    }

    @Test
    fun `each collection gets its own immediate first value`() = runTest {
        val flow = MutableStateFlow("x").debounceAfterFirst(250L)
        repeat(2) {
            val seen = mutableListOf<String>()
            val job = launch { flow.toList(seen) }
            runCurrent()
            seen shouldBe listOf("x")
            job.cancel()
        }
    }
}

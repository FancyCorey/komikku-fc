package tachiyomi.presentation.core.util

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ThrottleLatestTest {

    @Test
    fun `nothing runs while no value arrives`() = runTest {
        val source = MutableSharedFlow<Int>(extraBufferCapacity = 1)
        val seen = mutableListOf<Int>()
        val job = launch { source.throttleLatest(100).collect(seen::add) }

        // A repeating timer would keep the scheduler busy and never let this return.
        advanceUntilIdle()
        assertEquals(0L, testScheduler.currentTime)

        source.tryEmit(1)
        runCurrent()
        assertEquals(listOf(1), seen)
        advanceUntilIdle()
        assertEquals(100L, testScheduler.currentTime)
        job.cancel()
    }

    @Test
    fun `a burst passes on the first value, then the latest one per period`() = runTest {
        val seen = mutableListOf<Pair<Long, Int>>()
        flow {
            repeat(25) {
                emit(it)
                delay(10)
            }
        }.throttleLatest(100).collect { seen += testScheduler.currentTime to it }

        assertEquals(0, seen.first().second)
        assertEquals(24, seen.last().second)
        seen.zipWithNext { a, b -> assertEquals(true, b.first - a.first >= 100) }
    }

    @Test
    fun `scroll bars do not keep a timer running`() {
        listOf("components/VerticalFastScroller.kt", "util/Scrollbar.kt").forEach { name ->
            val file = listOf("..", ".")
                .map { File(it, "presentation-core/src/main/java/tachiyomi/presentation/core/$name") }
                .first(File::exists)
            assertEquals(false, ".sample(" in file.readText(), name)
        }
    }
}

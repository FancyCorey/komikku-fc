package exh.recs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * v0.8.25: For You's first load runs off the main thread, so Browse's own first composition is not held up by it. Source-level
 * guard: the tab passes the background dispatcher, the model uses it for [load], and host tests keep the screen scope's.
 */
class ForYouStartupSourceTest {

    @Test
    fun viewportOutlivesTemporaryEligibilityAndLoadingBranches() {
        val content = tab.substringAfter("internal fun PersonalRecommendationsContent(")
        val beforeLoading = content.substringBefore("derived == null")
        assertTrue(beforeLoading.contains("val feedListState = androidx.compose.foundation.lazy.rememberLazyListState()"))
        assertTrue(beforeLoading.contains("var feedScrolledByUser by rememberSaveable"))
        assertTrue(Regex("""LazyColumn\(\s*state = feedListState,""").containsMatchIn(content))
    }

    private val model = File("src/main/java/exh/recs/BrowsePersonalRecommendationsScreenModel.kt").readText()
    private val tab = File("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt").readText()

    @Test
    fun `the production tab runs the load on a background dispatcher`() {
        assertTrue(tab.contains("loadDispatcher = kotlinx.coroutines.Dispatchers.Default"))
    }

    @Test
    fun `the model starts load on its load dispatcher and defaults to the screen scope for host tests`() {
        assertTrue(model.contains("private val loadDispatcher: kotlinx.coroutines.CoroutineDispatcher? = null"))
        // The feed load, the quick-return check and the comparison after settings all run on the load dispatcher.
        assertTrue(model.contains("loadJob = screenModelScope.launch(loadDispatcher ?: kotlin.coroutines.EmptyCoroutineContext)"))
        assertTrue(model.contains("returnCheck = screenModelScope.launch(loadDispatcher ?: kotlin.coroutines.EmptyCoroutineContext)"))
        assertTrue(model.contains("inputsCheck = screenModelScope.launch(loadDispatcher ?: kotlin.coroutines.EmptyCoroutineContext)"))
        assertEquals(
            3,
            Regex("screenModelScope\\.launch\\(loadDispatcher \\?: kotlin\\.coroutines\\.EmptyCoroutineContext\\)").findAll(model).count(),
        )
    }

    @Test
    fun `the start-up trace logs only in debug builds`() {
        val trace = File("src/main/java/exh/recs/ForYouStartupTrace.kt").readText()

        assertEquals(2, Regex("if \\(!BuildConfig\\.DEBUG\\) return").findAll(trace).count())
    }
}

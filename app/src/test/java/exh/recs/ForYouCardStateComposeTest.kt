package exh.recs

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.manga.model.Manga

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class ForYouCardStateComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun replacingCardAtSamePositionUpdatesClickSubscriptionAndVisibility() {
        val first = Manga.create().copy(id = 1, url = "/a")
        val next = first.copy(id = 2, url = "/b")
        var card by mutableStateOf(first)
        var generation by mutableLongStateOf(1)
        val shown = mutableListOf<Pair<Long, Long>>()
        val subscriptions = mutableListOf<String>()
        var opened = 0L
        compose.setContent {
            val displayed by forYouCardState(
                card,
                generation,
                onShown = { manga, owner -> shown += manga.id to owner },
                subscribe = { url, _ ->
                    subscriptions += url
                    emptyFlow()
                },
            )
            BasicText(displayed.url, Modifier.clickable { opened = displayed.id })
        }
        compose.runOnIdle { card = next }
        compose.onNodeWithText("/b").performClick()
        compose.runOnIdle { generation++ }
        compose.runOnIdle {
            assertEquals(2L, opened)
            assertEquals(listOf("/a", "/b"), subscriptions)
            assertEquals(listOf(1L to 1L, 2L to 1L, 2L to 2L), shown)
        }
    }

    @Test
    fun cardInARowBuiltAheadIsShownOnceTheRowIsOnScreen() {
        val card = Manga.create().copy(id = 1, url = "/a")
        val onScreen = MutableStateFlow(false)
        val shown = mutableListOf<Long>()
        var watching = 0
        val updates = flow<Manga?> {
            watching++
            try {
                awaitCancellation()
            } finally {
                watching--
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalForYouRowOnScreen provides onScreen) {
                forYouCardState(card, 1L, onShown = { manga, _ -> shown += manga.id }, subscribe = { _, _ -> updates })
            }
        }
        compose.runOnIdle {
            assertEquals(emptyList<Long>(), shown)
            assertEquals(0, watching)
            onScreen.value = true
        }
        compose.runOnIdle {
            assertEquals(1, watching)
            onScreen.value = false
        }
        compose.runOnIdle {
            assertEquals("A row kept out of view asks the database nothing", 0, watching)
            onScreen.value = true
        }
        compose.runOnIdle {
            assertEquals(1, watching)
            assertEquals("Coming back is not a new showing", listOf(1L), shown)
        }
    }
}

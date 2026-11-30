package exh.recs.links

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.presentation.util.Screen
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30])
class OpenTrackedMangaGroupComposeTest {
    private val compose = createComposeRule()
    private val getManga = mockk<GetManga>()
    private val getLinks = mockk<GetCrossSourceMangaLinks>()
    private val manga = Manga.create().copy(id = 42L, source = 79L, url = "/series/edition", ogTitle = "Fixture series")
    private val membership = CrossSourceMangaLink(
        source = manga.source,
        url = manga.url,
        groupId = "c7bc7b46-ad48-4c8e-9928-542e8f483c1a",
        title = manga.title,
        createdAt = 1L,
        updatedAt = 1L,
    )
    private val home = FixtureScreen()
    private val tracking = FixtureScreen()
    private lateinit var navigator: Navigator
    private lateinit var backDispatcher: OnBackPressedDispatcher

    private val bindings = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val previous = Injekt
                Injekt = InjektScope(DefaultRegistrar()).apply {
                    addSingleton(getManga)
                    addSingleton(getLinks)
                }
                try {
                    base.evaluate()
                } finally {
                    Injekt = previous
                }
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(bindings).around(compose)

    @Test
    fun savedMembershipOpensFocusedGroupDirectlyAndBackReturnsToTracking() {
        coEvery { getManga.await(manga.id) } returns manga
        coEvery { getLinks.awaitBySourceUrl(manga.source, manga.url) } returns membership

        openTracking()
        coVerify(exactly = 0) { getManga.await(any<Long>()) }
        coVerify(exactly = 0) { getLinks.awaitBySourceUrl(any(), any()) }

        compose.onNodeWithText("Tracked manga groups").performClick()
        assertDestination(LinkGroupManagementScreen::class.java, "focusedGroupId", membership.groupId)

        pressBack()
        compose.onNodeWithText("Tracked manga groups").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(home, tracking), navigator.items) }
    }

    @Test
    fun ungroupedMangaOpensItsGroupActions() {
        coEvery { getManga.await(manga.id) } returns manga
        coEvery { getLinks.awaitBySourceUrl(manga.source, manga.url) } returns null

        openTracking()
        compose.onNodeWithText("Tracked manga groups").performClick()

        assertDestination(TrackedMangaGroupActionsScreen::class.java, "mangaId", manga.id)
    }

    @Test
    fun missingMangaOpensItsGroupActionsWithoutLookingUpMembership() {
        coEvery { getManga.await(manga.id) } returns null

        openTracking()
        compose.onNodeWithText("Tracked manga groups").performClick()

        assertDestination(TrackedMangaGroupActionsScreen::class.java, "mangaId", manga.id)
        coVerify(exactly = 0) { getLinks.awaitBySourceUrl(any(), any()) }
    }

    @Test
    fun failedMembershipLookupOpensGroupActions() {
        coEvery { getManga.await(manga.id) } returns manga
        coEvery { getLinks.awaitBySourceUrl(manga.source, manga.url) } throws IllegalStateException("Lookup failed")

        openTracking()
        compose.onNodeWithText("Tracked manga groups").performClick()

        assertDestination(TrackedMangaGroupActionsScreen::class.java, "mangaId", manga.id)
    }

    @Test
    fun fastTapsPushOnlyOneDestination() {
        val lookupStarted = CompletableDeferred<Unit>()
        val lookupResult = CompletableDeferred<CrossSourceMangaLink>()
        coEvery { getManga.await(manga.id) } returns manga
        coEvery { getLinks.awaitBySourceUrl(manga.source, manga.url) } coAnswers {
            lookupStarted.complete(Unit)
            lookupResult.await()
        }

        openTracking()
        compose.onNodeWithText("Tracked manga groups").performSemanticsAction(SemanticsActions.OnClick) { click ->
            click()
            click()
        }
        compose.waitUntil(timeoutMillis = 5_000) { lookupStarted.isCompleted }
        lookupResult.complete(membership)

        assertDestination(LinkGroupManagementScreen::class.java, "focusedGroupId", membership.groupId)
        coVerify(exactly = 1) { getManga.await(manga.id) }
        coVerify(exactly = 1) { getLinks.awaitBySourceUrl(manga.source, manga.url) }
    }

    @Test
    fun leavingTrackingDuringLookupDoesNotPushADestination() {
        val lookupStarted = CompletableDeferred<Unit>()
        val lookupResult = CompletableDeferred<CrossSourceMangaLink>()
        val lookupFinished = CompletableDeferred<Unit>()
        coEvery { getManga.await(manga.id) } returns manga
        coEvery { getLinks.awaitBySourceUrl(manga.source, manga.url) } coAnswers {
            lookupStarted.complete(Unit)
            try {
                lookupResult.await()
            } finally {
                lookupFinished.complete(Unit)
            }
        }

        openTracking()
        compose.onNodeWithText("Tracked manga groups").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { lookupStarted.isCompleted }

        pressBack()
        compose.onNodeWithText("Tracking").assertIsDisplayed()
        lookupResult.complete(membership)
        compose.waitUntil(timeoutMillis = 5_000) { lookupFinished.isCompleted }
        compose.runOnIdle { assertEquals(listOf(home), navigator.items) }
    }

    private fun openTracking() {
        compose.setContent {
            val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            Navigator(home) { stack ->
                SideEffect {
                    navigator = stack
                    backDispatcher = dispatcher
                }
                when (stack.lastItem) {
                    home -> TextButton(onClick = { stack.push(tracking) }) { Text("Tracking") }
                    tracking -> {
                        val openGroups = rememberOpenTrackedMangaGroup(manga.id, stack)
                        TextButton(onClick = openGroups) { Text("Tracked manga groups") }
                    }
                    // The real destination stays on the stack. Its content would start unrelated screen models.
                    else -> Text("Group destination")
                }
            }
        }
        compose.onNodeWithText("Tracking").performClick()
        compose.onNodeWithText("Tracked manga groups").assertIsDisplayed()
    }

    private fun pressBack() {
        compose.runOnIdle { backDispatcher.onBackPressed() }
    }

    private fun assertDestination(type: Class<out Screen>, argument: String, expected: Any) {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasText("Group destination")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle {
            val stack = navigator.items
            assertEquals(3, stack.size)
            assertSame(home, stack[0])
            assertSame(tracking, stack[1])
            val destination = stack[2]
            assertEquals(type, destination.javaClass)
            // These screens keep their navigation arguments private.
            val field = type.getDeclaredField(argument).apply { isAccessible = true }
            assertEquals(expected, field.get(destination))
        }
    }

    private class FixtureScreen : Screen() {
        @Composable
        override fun Content() = Unit
    }
}

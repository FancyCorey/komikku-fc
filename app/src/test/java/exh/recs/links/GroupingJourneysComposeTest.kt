package exh.recs.links

import android.app.Application
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.ScreenModelStore
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.source.Source
import exh.debug.DebugToggles
import exh.recs.matching.ConfirmedGroupJoinSynchronizer
import exh.recs.matching.CrossExtensionMatchMode
import exh.recs.matching.CrossExtensionMatchScreen
import exh.recs.matching.CrossExtensionMatchScreenModel
import exh.recs.matching.CrossSourceIdentityDecisionController
import exh.recs.matching.GroupJoinConfirmations
import exh.recs.matching.GroupTrackingLifecycle
import exh.recs.matching.MatchItemResult
import exh.util.ActionHistoryDiagnosticTrace
import exh.util.DispatcherHandle
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import exh.util.GroupUndoJournal
import exh.util.GroupUndoService
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.interactor.SetMangaTasteBatch
import tachiyomi.domain.taste.interactor.UpsertCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.util.UUID

@OptIn(InternalVoyagerApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "en-rUS-w360dp-h800dp-xxhdpi",
    instrumentedPackages = ["exh.debug"],
    shadows = [GroupingFixtureCoverShadow::class],
)
class GroupingJourneysComposeTest {
    private val compose = createComposeRule()
    private val repo = FakeTasteRepository()
    private val preferenceStore = FakePreferenceStore()
    private val preferences = SourcePreferences(preferenceStore)
    private val links = GetCrossSourceMangaLinks(repo)
    private val decisions = GetCrossSourceIdentityDecisions(repo)
    private val tracker = mockk<LocalTrackerRepository>(relaxed = true)
    private val tag = UUID.randomUUID().toString()
    private val groupIds = setOf("a-$tag", "b-$tag")
    private val undoIds = mutableSetOf<String>()

    // Wrap the Compose rule so its activity and navigator are disposed before restoring Injekt.
    private val bindings = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val previous = Injekt
                val isolated = InjektScope(DefaultRegistrar()).apply {
                    addSingleton(preferences)
                    addSingleton(UiPreferences(preferenceStore))
                    addSingleton(GetMangaTaste(repo))
                    addSingleton(decisions)
                    addSingleton<LocalTrackerRepository>(tracker)
                }
                Injekt = isolated
                try {
                    base.evaluate()
                } finally {
                    try {
                        GroupUndoJournal.snapshot()
                            .filter { entry -> entry.expectedPostLinks.values.any { it?.groupId in groupIds } }
                            .forEach { undoIds += it.id }
                        undoIds.forEach { id ->
                            GroupUndoJournal.removeById(id)
                            ActionHistoryDiagnosticTrace.removeByRowKey(id)
                        }
                    } finally {
                        Injekt = previous
                    }
                }
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(bindings).around(compose)

    @Test
    fun pickerCanOpenSameNameReviewWithoutTrackingOrChoosingEitherGroup() {
        val groups = listOf("a", "b").map { GroupChoice(it, "Hero", listOf("Hero"), 1, null, null, false) }
        var reviews = 0
        compose.setContent {
            GroupPickerDialog(
                mangaTitle = "Hero",
                sourceLabel = null,
                matches = GroupMatches(groups, emptyList(), groups, null),
                onAddToGroup = { error("Unexpected group write") },
                onTrackOnItsOwn = { error("Unexpected tracking write") },
                onFindOtherVersions = null,
                onDismiss = {},
                onReviewGroups = { reviews++ },
                chooseForBatch = true,
            )
        }
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithText("Review groups with this name").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, reviews) }
    }

    @Test
    fun sameDisplayNameMergeThenUndoRestoresTheTwoOriginalGroups() {
        val before = seedLinks()
        val primaries = GetCrossSourceGroupPrimary(repo)
        val restore = RestoreCrossSourceGroupState(repo)
        val confirmations = mockk<GroupJoinConfirmations>(relaxed = true)
        val join = mockk<ConfirmedGroupJoinSynchronizer>()
        coEvery { join.join(any(), any(), any()) } returns ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        coEvery { join.resumeUndo(any(), any(), any(), any()) } returns ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        val manga = mockk<MangaRepository>(relaxed = true)
        coEvery { manga.getMangaByUrlAndSourceId(any(), any()) } returns null
        coEvery { manga.getFavorites() } returns emptyList()
        val sources = mockk<SourceManager>()
        every { sources.get(any()) } returns null

        mount(SameNameGroupsScreen(), tag = "same_name_groups") {
            LinkGroupManagementScreenModel(
                getCrossSourceMangaLinks = links,
                mangaRepository = manga,
                sourceManager = sources,
                getCrossSourceGroupPrimary = primaries,
                restoreCrossSourceGroupState = restore,
                groupUndoService = GroupUndoService(links, primaries, restore, inTransaction = { it() }),
                joinSynchronizer = lazy { join },
                groupConfirmations = lazy { confirmations },
                trackingLifecycle = lazy { GroupTrackingLifecycle(links, primaries, lazy { join }, lazy { tracker }) { 42L } },
            )
        }
        waitFor("Merge 1")
        compose.onNodeWithText("Merge 1").assertIsEnabled().performClick()
        waitFor("Undo")
        val entryId = GroupUndoJournal.snapshot().single { entry ->
            entry.expectedPostLinks.values.any { it?.groupId in groupIds }
        }.id
        undoIds += entryId
        val merged = runBlocking { links.awaitAll() }
        assertEquals(1, merged.map { it.groupId }.distinct().size)
        assertEquals(before.map { it.url }.toSet(), merged.map { it.url }.toSet())

        compose.onNodeWithText("Undo").assertIsDisplayed().performClick()
        waitFor("Merge 1")
        compose.onNodeWithText("Undo").assertDoesNotExist()
        assertEquals(before.toSet(), runBlocking { links.awaitAll() }.toSet())
        assertTrue(GroupUndoJournal.snapshot().none { it.id == entryId })
    }

    @Test
    fun trackOtherVersionsRefusesMixedGroupsAndOffersManagement() {
        val before = seedLinks()
        val origin = Manga.create().copy(id = 3L, source = 3L, url = "/$tag/origin", ogTitle = "Fixture series")
        val targets = before.mapIndexed { index, link -> manga(link).copy(ogTitle = "Fixture candidate ${index + 1}") }
        val get = mockk<GetManga>()
        coEvery { get.await(origin.id) } returns null // Keep the discovery coroutine idle.
        targets.forEach { target -> coEvery { get.await(target.url, target.source) } returns target }
        every { get.subscribe(any<String>(), any<Long>()) } returns emptyFlow()
        val resultSource = mockk<Source>()
        every { resultSource.id } returns 99L
        every { resultSource.name } returns "Fixture source"
        every { resultSource.lang } returns "en"
        val tracking = mockk<LocalTrackerRepository>()
        val rating = mockk<SetMangaTasteBatch>()
        val update = mockk<UpdateManga>()
        val categories = mockk<SetMangaCategories>()
        val mode = CrossExtensionMatchMode.LocalTracking(LocalTrackedWorkStatus.PLANNED)

        mount(CrossExtensionMatchScreen.fromMode(origin.id, mode), tag = null) {
            CrossExtensionMatchScreenModel(
                originMangaId = origin.id,
                mode = mode,
                sourcePreferences = preferences,
                sourceManager = mockk(),
                networkToLocalManga = mockk(),
                dispatcherHandle = DispatcherHandle(Dispatchers.Main),
                getMangaInteractor = get,
                setMangaTasteBatch = rating,
                getMangaTaste = GetMangaTaste(repo),
                updateManga = update,
                getCategories = mockk(),
                setMangaCategories = categories,
                libraryPreferences = mockk(),
                upsertCrossSourceMangaLinks = UpsertCrossSourceMangaLinks(repo),
                getCrossSourceMangaLinks = links,
                getCrossSourceIdentityDecisions = decisions,
                identityController = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(repo)),
                localTrackerRepository = tracking,
                confirmedGroupLocalTrackingPropagator = mockk(),
                confirmedGroupTasteRatingActions = mockk(),
                getHistory = mockk(),
                getChapter = mockk(),
            ).also { seedResults(it, origin, resultSource, targets) }
        }

        targets.forEach { target -> compose.onNode(hasText(target.title) and hasClickAction()).performClick() }
        compose.onNodeWithText("Track 2 other versions").assertIsEnabled().performClick()
        val refusal = "These versions belong to different groups."
        waitFor(refusal, substring = true)
        compose.onNodeWithText(refusal, substring = true).assertIsDisplayed()
        compose.onNodeWithText("Manage linked manga versions").assertIsEnabled().assertIsDisplayed()
        compose.onNodeWithText("Track other versions").assertIsDisplayed()
        assertEquals(before.toSet(), runBlocking { links.awaitAll() }.toSet())
        assertTrue(runBlocking { decisions.awaitAll() }.isEmpty())
        verify { listOf(rating, update, categories, tracking) wasNot Called }
    }

    private inline fun <reified T : ScreenModel> mount(screen: Screen, tag: String?, noinline model: () -> T) {
        compose.setContent {
            remember(screen, tag) { ScreenModelStore.getOrPut<T>(holderKey = screen.key, tag = tag, factory = model) }
            Navigator(screen)
        }
    }

    private fun seedLinks(): List<CrossSourceMangaLink> = listOf(
        CrossSourceMangaLink(1L, "/$tag/a", "a-$tag", "Same displayed title", 1L, 1L),
        CrossSourceMangaLink(2L, "/$tag/b", "b-$tag", "Same displayed title", 2L, 2L),
    ).also { runBlocking { repo.upsertCrossSourceMangaLinks(it) } }

    private fun manga(link: CrossSourceMangaLink) =
        Manga.create().copy(id = link.source, source = link.source, url = link.url, ogTitle = link.title)

    private fun seedResults(
        model: CrossExtensionMatchScreenModel,
        origin: Manga,
        source: Source,
        targets: List<Manga>,
    ) {
        // Same boundary as MatchApplyConflictTest, with an empty selection for the real cards.
        model.javaClass.getDeclaredField("originManga").apply { isAccessible = true }.set(model, origin)
        @Suppress("UNCHECKED_CAST")
        val state = StateScreenModel::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
            .get(model) as MutableStateFlow<CrossExtensionMatchScreenModel.State>
        state.value = state.value.copy(items = persistentMapOf(source to MatchItemResult.Success(targets)))
    }

    private fun waitFor(text: String, substring: Boolean = false) {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}

/** Use the production placeholder path without initializing the process-cached debug preference. */
@Implements(DebugToggles::class, isInAndroidSdk = false)
class GroupingFixtureCoverShadow {
    @RealObject
    private lateinit var toggle: DebugToggles

    @Implementation
    protected fun getEnabled(): Boolean = toggle == DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR || toggle.default
}

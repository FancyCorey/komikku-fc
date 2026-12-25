package exh.recs.links

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.ScreenModelStore
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.CurrentScreen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.EventListener
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.ImageRequest
import coil3.request.Options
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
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
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.asMangaCover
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
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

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
    // The v2 rule runs effects on the test's main thread, as the app does. The original rule resumed them on worker
    // threads, where state writes could race layout.
    private val compose = createComposeRule()
    private val repo = FakeTasteRepository()
    private val preferenceStore = FakePreferenceStore()
    private val preferences = SourcePreferences(preferenceStore)
    private val links = GetCrossSourceMangaLinks(repo)
    private val decisions = GetCrossSourceIdentityDecisions(repo)
    private val tracker = mockk<LocalTrackerRepository>(relaxed = true)
    private val tag = UUID.randomUUID().toString()
    private val groupIds = setOf("a-$tag", "b-$tag", "c-$tag", "d-$tag")
    private val undoIds = mutableSetOf<String>()
    private val mergeJob = SupervisorJob()
    private val mergeRunner = SameNameMergeRunner(CoroutineScope(mergeJob + Dispatchers.IO))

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
                        runBlocking { mergeJob.cancelAndJoin() }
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

    // 320 dp wide: a wider window measures the dialog at two widths, and the search field then never settles for the test
    @Test
    @Config(qualifiers = "en-rUS-w320dp-h760dp-mdpi")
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
    @Config(qualifiers = "en-rUS-w320dp-h420dp-mdpi", fontScale = 2f)
    fun shortPhonePickerKeepsSearchAndApplyReachable() {
        val group = GroupChoice("a", "Hero", listOf("Hero"), 1, null, null, false)
        var applied: GroupChoice? = null
        compose.setContent {
            GroupPickerDialog(
                mangaTitle = "A Longer Manga Title That Wraps",
                sourceLabel = "Other source",
                matches = GroupMatches(listOf(group), emptyList(), listOf(group), group.groupId),
                onAddToGroup = { applied = it },
                onTrackOnItsOwn = { error("Unexpected tracking write") },
                onFindOtherVersions = {},
                onDismiss = {},
                chooseForBatch = true,
            )
        }

        val search = compose.onNodeWithText("Search your groups")
        search.assertIsDisplayed().performClick().performTextInput("Hero")
        compose.onNodeWithText("Apply").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(group, applied) }
    }

    // 320 dp wide: a wider window measures the dialog at two widths, and the search field then never settles for the test
    @Test
    @Config(qualifiers = "en-rUS-w320dp-h760dp-mdpi", fontScale = 2f)
    fun roomyPhoneKeepsGroupSearchPinnedWhileScrollingResults() = checkGroupSearchPinning(pinned = true)

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h420dp-mdpi", fontScale = 2f)
    fun shortPhoneLetsGroupSearchScrollAwayToMakeRoomForResults() = checkGroupSearchPinning(pinned = false)

    private fun checkGroupSearchPinning(pinned: Boolean) {
        val groups = (1..20).map { index ->
            val label = "Group choice $index"
            GroupChoice("group-$index", label, listOf(label), 1, null, null, false)
        }
        compose.setContent {
            GroupPickerDialog(
                mangaTitle = "Fixture manga",
                sourceLabel = null,
                matches = GroupMatches(groups, emptyList(), groups, null),
                onAddToGroup = {},
                onTrackOnItsOwn = {},
                onFindOtherVersions = null,
                onDismiss = {},
                chooseForBatch = true,
            )
        }

        compose.onNode(hasScrollAction()).performScrollToKey("e-group-20")
        compose.onNodeWithText("Group choice 20").assertIsDisplayed()
        val search = compose.onNodeWithText("Search your groups")
        if (pinned) search.assertIsDisplayed() else search.assertIsNotDisplayed()
    }

    @Test
    fun sameDisplayNameMergeThenUndoRestoresTheTwoOriginalGroups() {
        val before = seedLinks()
        mountSameNameGroups()
        waitFor("Merge 1")
        compose.onNodeWithText("Titles merged:", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Undo").assertDoesNotExist()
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
    fun rateOtherVersionsRespectsAnExplicitSeparationBeforeAnyWrite() {
        val before = seedLinks()
        preferences.sameNameGroupsKeptApart().set(setOf(SameNameGroupPlanner.setKey(before.map { it.groupId })))
        val origin = Manga.create().copy(id = 3L, source = 3L, url = "/$tag/origin", ogTitle = "Fixture series")
        val targets = before.mapIndexed { index, link -> manga(link).copy(ogTitle = "Fixture candidate ${index + 1}") }
        val get = mockk<GetManga>()
        coEvery { get.await(origin.id) } returns null // Keep the discovery coroutine idle.
        coEvery { get.await(origin.url, origin.source) } returns origin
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
        val mode = CrossExtensionMatchMode.Rating(tachiyomi.domain.taste.model.MangaRating.LOVE)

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
                groupRepository = { repo },
                inGroupTransaction = { it() },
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
        compose.onNodeWithText("Apply Love to 2 sources").assertIsEnabled().performClick()
        val refusal = "You chose to keep these groups apart."
        waitFor(refusal, substring = true)
        compose.onNodeWithText(refusal, substring = true).assertIsDisplayed()
        compose.onNodeWithText("Apply Love to 2 sources").assertIsEnabled()
        compose.onNodeWithText("Love it on other sources").assertIsDisplayed()
        assertEquals(before.toSet(), runBlocking { links.awaitAll() }.toSet())
        assertTrue(runBlocking { decisions.awaitAll() }.isEmpty())
        verify { listOf(rating, update, categories, tracking) wasNot Called }
    }

    @Test
    fun bulkMergeAsksFirstMergesExactTitlesAndLeavesAliasMatchesForTheirCards() {
        val firstPair = seedLinks()
        val otherEditions = listOf(
            CrossSourceMangaLink(3L, "/$tag/c", "c-$tag", "Another title", 3L, 3L),
            CrossSourceMangaLink(4L, "/$tag/alias", "c-$tag", "Alternate edition name", 4L, 4L),
            CrossSourceMangaLink(5L, "/$tag/d", "d-$tag", "Alternate edition name", 5L, 5L),
        )
        runBlocking { repo.upsertCrossSourceMangaLinks(otherEditions) }
        mountSameNameGroups()

        val action = "Merge 1 matching title"
        waitFor(action)
        assertEquals((firstPair + otherEditions).toSet(), runBlocking { links.awaitAll() }.toSet())
        compose.onNodeWithText("1 match uses another name. Merge it on its own card.").assertIsDisplayed()
        compose.onNodeWithText("Undo").assertDoesNotExist()
        confirmBulkMerge(action)
        val undoButtons = compose.onAllNodes(hasText("Undo") and hasClickAction())
        compose.waitUntil(timeoutMillis = 5_000) { undoButtons.fetchSemanticsNodes().size == 1 }
        undoButtons[0].assertIsDisplayed().assertIsEnabled()

        // only the exact-title pair merged; the alias match keeps its two groups until merged on its own card
        val expected = (firstPair + otherEditions).associate { link ->
            (link.source to link.url) to if (link in firstPair) firstPair.first().groupId else link.groupId
        }
        val merged = runBlocking { links.awaitAll() }
        assertEquals(expected.size, merged.size)
        assertEquals(expected, merged.associate { (it.source to it.url) to it.groupId })
    }

    @Test
    fun cardMergesOnlyTheCheckedTitleVariants() {
        val editions = listOf(
            CrossSourceMangaLink(1L, "/$tag/a", "a-$tag", "Shared title", 1L, 1L),
            CrossSourceMangaLink(2L, "/$tag/b", "b-$tag", "The Shared title", 2L, 2L),
            CrossSourceMangaLink(3L, "/$tag/c", "c-$tag", "Shared-title", 3L, 3L),
        )
        runBlocking { repo.upsertCrossSourceMangaLinks(editions) }
        mountSameNameGroups()

        val action = "Merge all matching groups"
        waitFor(action)
        val list = compose.onNode(hasScrollAction())
        val thirdEdition = hasText("Shared-title (Group 3)") and hasClickAction()
        list.performScrollToNode(thirdEdition)
        compose.onNode(thirdEdition).assertIsOn().performClick()
        compose.onNode(thirdEdition).assertIsOff()
        list.performScrollToNode(hasText("Merge 1"))
        // name variants are not part of the one-tap merge; the card merges them
        compose.onNodeWithText(action).assertIsNotEnabled()
        compose.onNodeWithText("Merge 1").assertIsDisplayed().assertIsEnabled().performClick()
        waitFor("Titles merged: 1 / Still separate: 0")
        val actual = runBlocking { links.awaitAll() }.associate { it.url to it.groupId }
        assertEquals(editions.associate { it.url to if (it == editions[1]) editions.first().groupId else it.groupId }, actual)
    }

    @Test
    fun mergeRowsUseStoredPrimaryCoversAndRespectBothArtworkSettings() {
        val (first, missing) = seedLinks()
        val primary = first.copy(source = 3L, url = "/$tag/primary")
        val candidate = first.copy(source = 4L, url = "/$tag/c", groupId = "c-$tag")
        runBlocking {
            repo.upsertCrossSourceMangaLinks(listOf(primary, candidate))
            repo.upsertCrossSourceGroupPrimary(CrossSourceGroupPrimary(first.groupId, primary.source, primary.url, 1L))
        }
        val artwork = listOf(first, primary, candidate).associate { link ->
            (link.source to link.url) to manga(link).copy(ogThumbnailUrl = "/covers/${link.source}.png")
        }
        val keptCover = artwork.getValue(primary.source to primary.url).asMangaCover()
        val candidateCover = artwork.getValue(candidate.source to candidate.url).asMangaCover()
        val neutral = hasTestTag("manage-group-neutral-cover")
        fun neutralFor(label: String) = compose.onNode(
            neutral and hasAnyAncestor(hasClickAction() and hasAnyDescendant(hasText(label))),
            useUnmergedTree = true,
        )

        withCoverRequests(hideArtwork = true) { requests ->
            mount(SameNameGroupsScreen(), tag = "same_name_groups") { sameNameModel(artwork) }
            val keptLabel = "Kept: ${first.title} (Group 1)"
            val missingLabel = "${missing.title} (Group 2)"
            waitFor(keptLabel)
            neutralFor(keptLabel).assertIsDisplayed()
            assertTrue(requests.isEmpty())

            compose.runOnIdle {
                GroupingFixtureCoverShadow.hideArtwork = false
                preferences.evaluationMode().set(true)
            }
            neutralFor(keptLabel).assertIsDisplayed()
            assertTrue(requests.isEmpty())

            compose.runOnIdle { preferences.evaluationMode().set(false) }
            compose.waitUntil(5_000) { keptCover in requests }
            neutralFor(keptLabel).assertDoesNotExist()
            compose.onNode(hasScrollAction()).performScrollToNode(hasText(missingLabel))
            neutralFor(missingLabel).assertIsDisplayed()
            val candidateLabel = "${candidate.title} (Group 3)"
            compose.onNode(hasScrollAction()).performScrollToNode(hasText(candidateLabel))
            compose.waitUntil(5_000) { candidateCover in requests }
            assertEquals(setOf(keptCover, candidateCover), requests.toSet())
        }
    }

    @Test
    fun largeMergeSetLoadsVisibleCoversAndKeepsScrollAndChecksOnReturn() {
        val entries = (1..80).map { index ->
            val id = index.toString().padStart(2, '0')
            CrossSourceMangaLink(index.toLong(), "/$tag/$id", "g$id-$tag", "Shared", index.toLong(), 1L)
        }
        runBlocking { repo.upsertCrossSourceMangaLinks(entries) }
        val artwork = entries.associate { link ->
            (link.source to link.url) to manga(link).copy(ogThumbnailUrl = "/covers/${link.source}.png")
        }
        val screen = SameNameGroupsScreen()
        withCoverRequests(hideArtwork = false) { requests ->
            compose.setContent {
                remember(screen) {
                    ScreenModelStore.getOrPut(holderKey = screen.key, tag = "same_name_groups") { sameNameModel(artwork) }
                }
                Navigator(screen) { navigator ->
                    if (navigator.lastItem is LinkGroupManagementScreen) {
                        TextButton(onClick = { navigator.pop() }) { Text("Back to merge") }
                    } else {
                        CurrentScreen()
                    }
                }
            }
            waitFor("Kept: Shared (Group 1)")
            compose.waitUntil(5_000) { requests.any { it.mangaId == 1L } }
            val lastLabel = "Shared (Group 80)"
            compose.onNodeWithText(lastLabel).assertDoesNotExist()
            assertTrue(requests.none { it.mangaId >= 40L })

            // Jump to the end without visiting the middle editions.
            val list = compose.onNode(hasScrollAction())
            list.performScrollToIndex(entries.size)
            list.performScrollToNode(hasText(lastLabel))
            val last = compose.onNode(hasText(lastLabel) and hasClickAction())
            last.assertIsDisplayed().assertIsOn().performClick()
            last.assertIsOff()
            compose.waitUntil(5_000) { requests.any { it.mangaId == 80L } }
            assertTrue(requests.none { it.mangaId == 40L })

            list.performScrollToNode(hasText("Merge 78"))
            val open = compose.onAllNodes(hasText("Open group") and hasClickAction())
            open[open.fetchSemanticsNodes().lastIndex].assertIsDisplayed().performClick()
            compose.onNodeWithText("Back to merge").performClick()
            waitFor(lastLabel)
            last.assertIsDisplayed().assertIsOff()
            compose.onNodeWithText("Merge 78").assertIsEnabled()
            compose.onNodeWithText("Merge 1 matching title").assertIsDisplayed().assertIsEnabled()
            assertEquals(entries.toSet(), runBlocking { links.awaitAll() }.toSet())
        }
    }

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    private fun withCoverRequests(hideArtwork: Boolean, check: (List<MangaCover>) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val previous = SingletonImageLoader.get(context)
        val previousHide = GroupingFixtureCoverShadow.hideArtwork
        val requests = CopyOnWriteArrayList<MangaCover>()
        val loader = ImageLoader.Builder(context)
            .components {
                add(object : Fetcher.Factory<MangaCover> {
                    override fun create(data: MangaCover, options: Options, imageLoader: ImageLoader) = Fetcher {
                        ImageFetchResult(Bitmap.createBitmap(2, 3, Bitmap.Config.ARGB_8888).asImage(), false, DataSource.MEMORY)
                    }
                })
            }
            .eventListener(object : EventListener() {
                override fun onStart(request: ImageRequest) {
                    requests += request.data as MangaCover
                }
            })
            .build()
        try {
            GroupingFixtureCoverShadow.hideArtwork = hideArtwork
            SingletonImageLoader.setUnsafe(loader)
            check(requests)
        } finally {
            SingletonImageLoader.setUnsafe(previous)
            GroupingFixtureCoverShadow.hideArtwork = previousHide
            loader.shutdown()
        }
    }

    @Test
    fun reviewAgainNamesAndReleasesTheOriginalPairInsideALargerMatch() {
        val pair = seedLinks()
        val saved = SameNameGroupPlanner.setKey(pair.map { it.groupId })
        val otherDecision = "x-$tag,y-$tag"
        preferences.sameNameGroupsKeptApart().set(setOf(saved, otherDecision))
        val third = CrossSourceMangaLink(3L, "/$tag/third", "ab-$tag", pair.first().title, 3L, 3L)
        runBlocking { repo.upsertCrossSourceMangaLinks(listOf(third)) }
        mountSameNameGroups()

        val action = "Merge all matching groups"
        waitFor(action)
        compose.onNodeWithText(action).assertIsNotEnabled()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Review again"))
        compose.onNode(hasText("Same displayed title (Group 1)") and hasText("Same displayed title (Group 3)")).assertIsDisplayed()
        compose.onNodeWithText("Review again").assertIsDisplayed().performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasText("Merge 1 matching title") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(setOf(otherDecision), preferences.sameNameGroupsKeptApart().get())
        assertEquals((pair + third).toSet(), runBlocking { links.awaitAll() }.toSet())
    }

    @Test
    fun pinnedMergeExplainsWhenAllMatchesWereKeptApart() {
        val pair = seedLinks()
        preferences.sameNameGroupsKeptApart().set(setOf(SameNameGroupPlanner.setKey(pair.map { it.groupId })))
        mountSameNameGroups()

        val reason = "You chose to keep some of these groups apart."
        waitFor(reason)
        compose.onNodeWithText(reason).assertIsDisplayed()
        compose.onNodeWithText("Merge all matching groups").assertIsDisplayed().assertIsNotEnabled()
        assertEquals(pair.toSet(), runBlocking { links.awaitAll() }.toSet())
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun narrowPhoneRefreshesAndReopensTheRunningBatch() {
        val firstStarted = CompletableDeferred<Unit>()
        val finishFirst = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        val finishSecond = CompletableDeferred<Unit>()
        val caller = SameNameReviewCaller {
            sameNameModel { destination ->
                when (destination) {
                    "c-$tag" -> {
                        firstStarted.complete(Unit)
                        finishFirst.await()
                    }
                    "a-$tag" -> {
                        secondStarted.complete(Unit)
                        finishSecond.await()
                    }
                    else -> error("Unexpected merge destination: $destination")
                }
            }
        }
        compose.setContent { Navigator(caller) }
        compose.onNodeWithText("Open review").performClick()
        waitFor("No matching groups are waiting for review here.")
        val (firstPair, secondPair) = seedTwoTitlePairs()
        val refresh = compose.onNodeWithContentDescription("Refresh")
        refresh.assertIsDisplayed().assertHasClickAction().assertIsEnabled().performClick()

        val action = "Merge 2 matching titles"
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasText(action) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        val layouts = mutableListOf<TextLayoutResult>()
        val mergeAll = compose.onNodeWithText(action)
        mergeAll.assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText(action, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue("Full merge action label should fit", !layouts.single().hasVisualOverflow)
        val toolbarTitle = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Same names", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(toolbarTitle) }
        capturePhone("same-name-review-320dp")
        val measuredTitle = toolbarTitle.single()
        // A fractional glyph advance may round beyond the integer layout width. Check what the reader sees.
        assertEquals(1, measuredTitle.lineCount)
        assertEquals("Same names".length, measuredTitle.getLineEnd(0, visibleEnd = true))
        assertTrue("The entire toolbar title must be visible", !measuredTitle.isLineEllipsized(0) && !measuredTitle.didOverflowHeight)
        assertTrue("The final glyph must fit the toolbar", measuredTitle.getBoundingBox("Same names".lastIndex).right <= measuredTitle.size.width + 1f)
        val reviewList = compose.onNode(hasScrollAction())
        val firstTitle = compose.onNodeWithText("Another title")
        firstTitle.assertIsDisplayed()
        // Scroll past the first card to the second duplicate title before tapping the pinned action.
        reviewList.performScrollToNode(hasText("Same displayed title"))
        compose.onNodeWithText("Same displayed title").assertIsDisplayed()
        firstTitle.assertIsNotDisplayed()
        try {
            mergeAll.assertIsDisplayed().assertIsEnabled().performTouchInput { click() }
            compose.onNode(hasText("Merge") and hasAnyAncestor(isDialog())).performClick()
            compose.onNode(isDialog()).assertDoesNotExist()
            compose.waitUntil(timeoutMillis = 5_000) { firstStarted.isCompleted }
            assertActiveMerge("Merging title 1 of 2", "Another title")
            capturePhone("same-name-merging-320dp")

            compose.onNodeWithContentDescription("Navigate up").assertIsEnabled().performClick()
            val openReview = compose.onNodeWithText("Open review")
            openReview.assertIsDisplayed()
            finishFirst.complete(Unit)
            compose.waitUntil(timeoutMillis = 5_000) { secondStarted.isCompleted }
            openReview.performClick()
            assertActiveMerge("Merging title 2 of 2", "Same displayed title")
        } finally {
            finishFirst.complete(Unit)
            finishSecond.complete(Unit)
        }
        waitFor("Titles merged: 2 / Still separate: 0")
        val merged = runBlocking { links.awaitAll() }
        for (pair in listOf(firstPair, secondPair)) {
            val members = merged.filter { it.groupId == pair.first().groupId }
            assertEquals(pair.map { it.url }.toSet(), members.map { it.url }.toSet())
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
    fun resultsNameTheTitleKeptApartAndShowWhy() {
        val (separate, merged) = seedTwoTitlePairs()
        mount(SameNameGroupsScreen(), tag = "same_name_groups") {
            sameNameModel { destination ->
                if (destination == merged.first().groupId) {
                    preferences.sameNameGroupsKeptApart().set(setOf(SameNameGroupPlanner.setKey(separate.map { it.groupId })))
                }
            }
        }
        val action = "Merge 2 matching titles"
        waitFor(action)
        confirmBulkMerge(action)
        waitFor("Titles merged: 1 / Still separate: 1")
        compose.onNodeWithText("Same displayed title stayed separate because you chose Keep apart.").assertIsDisplayed()
        capturePhone("same-name-results-320dp")
        val actual = runBlocking { links.awaitAll() }.associate { it.url to it.groupId }
        separate.forEach { assertEquals(it.groupId, actual[it.url]) }
        merged.forEach { assertEquals(merged.first().groupId, actual[it.url]) }
    }

    /** The one-tap merge asks first; this confirms it. */
    private fun confirmBulkMerge(label: String) {
        compose.onNodeWithText(label).assertIsEnabled().performClick()
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.onNode(hasText("Merge") and hasAnyAncestor(isDialog())).performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    private class SameNameReviewCaller(private val newModel: () -> LinkGroupManagementScreenModel) : Screen {
        @Composable
        override fun Content() {
            val navigator = LocalNavigator.currentOrThrow
            TextButton(onClick = {
                val screen = SameNameGroupsScreen()
                ScreenModelStore.getOrPut(holderKey = screen.key, tag = "same_name_groups", factory = newModel)
                navigator.push(screen)
            }) { Text("Open review") }
        }
    }

    private fun assertActiveMerge(progress: String, title: String) {
        waitFor(progress)
        compose.onNodeWithText(progress).assertIsDisplayed()
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.onNodeWithText("Merging continues while Komikku is running.").assertIsDisplayed()
    }

    private fun capturePhone(name: String) {
        compose.runOnIdle {
            val window = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 && it.height > 0 }
            val bitmap = Bitmap.createBitmap(window.width, window.height, Bitmap.Config.ARGB_8888)
            window.draw(Canvas(bitmap))
            val directory = File("build/reports/roborazzi").apply { mkdirs() }
            File(directory, "$name.png").outputStream().use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
        }
    }

    private fun seedTwoTitlePairs(): Pair<List<CrossSourceMangaLink>, List<CrossSourceMangaLink>> {
        val firstPair = seedLinks()
        val secondPair = listOf(
            CrossSourceMangaLink(3L, "/$tag/c", "c-$tag", "Another title", 3L, 3L),
            CrossSourceMangaLink(4L, "/$tag/d", "d-$tag", "Another title", 4L, 4L),
        )
        runBlocking { repo.upsertCrossSourceMangaLinks(secondPair) }
        return firstPair to secondPair
    }

    private fun mountSameNameGroups() {
        mount(SameNameGroupsScreen(), tag = "same_name_groups") { sameNameModel() }
    }

    private fun sameNameModel(
        artwork: Map<Pair<Long, String>, Manga> = emptyMap(),
        onJoin: suspend (String) -> Unit = {},
    ): LinkGroupManagementScreenModel {
        val primaries = GetCrossSourceGroupPrimary(repo)
        val restore = RestoreCrossSourceGroupState(repo)
        val confirmations = mockk<GroupJoinConfirmations>(relaxed = true)
        val join = mockk<ConfirmedGroupJoinSynchronizer>()
        coEvery { join.join(any(), any(), any()) } coAnswers {
            onJoin(firstArg<String>())
            ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        }
        coEvery { join.resumeUndo(any(), any(), any(), any()) } returns ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        val manga = mockk<MangaRepository>(relaxed = true)
        coEvery { manga.getMangaByUrlAndSourceId(any(), any()) } answers { artwork[secondArg<Long>() to firstArg<String>()] }
        coEvery { manga.getFavorites() } returns emptyList()
        val sources = mockk<SourceManager>()
        every { sources.get(any()) } returns null

        return LinkGroupManagementScreenModel(
            sameNameMergeRunner = mergeRunner,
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

/** Control the artwork setting without initializing the process-cached debug preference. */
@Implements(DebugToggles::class, isInAndroidSdk = false)
class GroupingFixtureCoverShadow {
    @RealObject
    private lateinit var toggle: DebugToggles

    @Implementation
    protected fun getEnabled(): Boolean = if (toggle == DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR) hideArtwork else toggle.default

    companion object {
        @Volatile
        var hideArtwork = true
    }
}

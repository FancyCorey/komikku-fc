package exh.recs.links

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModelStore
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
import coil3.request.SuccessResult
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import exh.debug.DebugToggles
import exh.recs.matching.ConfirmedGroupJoinSynchronizer
import exh.recs.matching.GroupJoinConfirmations
import exh.recs.matching.GroupTrackingLifecycle
import exh.util.ActionHistoryDiagnosticTrace
import exh.util.EvaluationModeFormatter
import exh.util.FakePreferenceStore
import exh.util.GroupUndoJournal
import exh.util.GroupUndoService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.openInMemoryTestDriver
import tachiyomi.data.taste.TasteRepositoryImpl
import tachiyomi.domain.manga.interactor.GetCustomMangaInfo
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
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
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h800dp-xxhdpi")
class ManageGroupScreenComposeTest {
    // The v2 rule runs effects on the test's main thread, as the app does. The original rule resumed them on the
    // worker that finished a database read, where the picker's state writes raced its layout and left it empty.
    private val compose = createComposeRule()
    private val driver = openInMemoryTestDriver()
    private val handler = AndroidDatabaseHandler(catalogueTestDatabase(driver), driver)
    private val repo = TasteRepositoryImpl(handler)
    private val links = GetCrossSourceMangaLinks(repo)
    private val preferenceStore = FakePreferenceStore()
    private val preferences = SourcePreferences(preferenceStore)
    private val groupId = UUID.randomUUID().toString()
    private val primary = link(1L, groupId, "The silver city")
    private val edition = link(2L, groupId, "Community edition")
    private val otherGroup = link(3L, "other-$groupId", "Far shore")
    private val originalLinks = setOf(primary, edition, otherGroup)
    private val editionSourceName = "Community source"
    private val editionRow = hasText(edition.title, substring = true) and hasClickAction()
    private val tracker = mockk<LocalTrackerRepository>(relaxed = true).also {
        every { it.getAllWorksAsFlow() } returns flowOf(emptyList())
    }
    private val mangaRepository = mockk<MangaRepository>().also {
        coEvery { it.getMangaByUrlAndSourceId(any(), any()) } returns null
        coEvery { it.getFavorites() } returns emptyList()
    }
    private val sources = mockk<SourceManager>().also { manager ->
        val editionSource = mockk<Source>()
        every { editionSource.name } returns editionSourceName
        every { editionSource.lang } returns "en"
        every { manager.get(any()) } returns null
        every { editionSource.id } returns edition.source
        every { manager.getAll() } answers { listOfNotNull(manager.get(primary.source), manager.get(edition.source)).distinctBy { it.id } }
        every { manager.get(edition.source) } returns editionSource
    }
    private val undoIds = mutableSetOf<String>()

    private val bindings = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val previous = Injekt
                Injekt = InjektScope(DefaultRegistrar()).apply {
                    addSingleton<app.cash.sqldelight.db.SqlDriver>(driver)
                    addSingleton<DatabaseHandler>(handler)
                    val customInfo = mockk<GetCustomMangaInfo>()
                    every { customInfo.get(any()) } returns null
                    every { customInfo.titleOverrides() } returns emptyMap()
                    addSingleton(customInfo)
                    addSingleton<PreferenceStore>(preferenceStore)
                    addSingleton(preferences)
                    addSingleton(tracker)
                    addSingleton(mangaRepository)
                    addSingleton(sources)
                }
                try {
                    runBlocking { repo.upsertCrossSourceMangaLinks(originalLinks.toList()) }
                    // These tests read the list rows; the cover grid has its own test
                    preferences.mangaGroupsGridView().set(false)
                    base.evaluate()
                } finally {
                    try {
                        GroupUndoJournal.snapshot()
                            .filter { entry -> entry.previousLinks.values.any { it?.groupId == groupId } }
                            .forEach { undoIds += it.id }
                        undoIds.forEach { id ->
                            GroupUndoJournal.removeById(id)
                            ActionHistoryDiagnosticTrace.removeByRowKey(id)
                        }
                    } finally {
                        Injekt = previous
                        driver.close()
                    }
                }
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(bindings).around(compose)

    @Test
    fun conflictLabelsShowRememberedSourcesForUngroupedEndpointsAndMaskThem() {
        val left = CrossSourceRecordKey(81, "/stored-left")
        val right = CrossSourceRecordKey(82, "/stored-right")
        val conflict = LinkGroupConflict(CrossSourceIdentityPair(left, right), "First edition", "Second edition")
        val names = mapOf(left.source to "Remembered source", right.source to "Cached source")
        compose.setContent {
            Text(managedGroupConflictDescription(conflict, listOf(conflict), emptyList(), names))
        }

        names.values.forEach { compose.onNodeWithText(it, substring = true).assertIsDisplayed() }
        compose.runOnIdle { preferences.evaluationMode().set(true) }
        names.values.forEach { compose.onNodeWithText(it, substring = true).assertDoesNotExist() }
        listOf(left, right).forEach { key ->
            compose.onNodeWithText(EvaluationModeFormatter.sourceLabel(key.source), substring = true).assertIsDisplayed()
        }
    }

    @Test
    fun backRestoresFilteredSecondPageAndInvokingRow() {
        runBlocking {
            for (n in 0 until 48) {
                val id = "paged-" + n.toString().padStart(2, '0')
                val head = CrossSourceMangaLink(7L, "/$id", id, "Group $id", 1L, 1L)
                val alias = CrossSourceMangaLink(8L, "/$id/other", id, "Searchable edition", 1L, 1L)
                repo.upsertCrossSourceMangaLinks(listOf(head, alias))
            }
        }
        mount()
        val search = openSearch()
        search.performTextReplacement("searchable")
        waitFor(hasText("Group paged-00") and hasClickAction())
        val list = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
        list.performScrollToIndex(GROUP_PAGE_SIZE)
        // The lookahead is composed here. Wait for the next window before jumping farther.
        list.performScrollToIndex(GROUP_PAGE_SIZE + 1)
        waitFor(hasText("Group paged-32") and hasClickAction())
        list.performScrollToIndex(42)
        val origin = hasText("Group paged-41") and hasClickAction()
        waitFor(origin)
        compose.onNode(origin).performClick()
        waitFor(hasText("2 sources in this group"))
        compose.onNodeWithContentDescription("Navigate up").performClick()
        waitFor(origin)
        compose.onNode(origin).assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("searchable")).assertIsDisplayed()
        compose.onNodeWithText("Group paged-00").assertDoesNotExist()
    }

    // KMK v0.9.0: landscape tablets showed half the screen as "Choose a group to see its sources" before any group was open
    @Test
    @Config(qualifiers = "en-rUS-w1000dp-h600dp-xxhdpi")
    fun wideScreenUsesTheFullWidthUntilAGroupIsOpenThenShowsItBeside() {
        runBlocking {
            repo.upsertCrossSourceMangaLinks(
                listOf(
                    CrossSourceMangaLink(7L, "/wide", "wide", "Wide group", 1L, 1L),
                    CrossSourceMangaLink(8L, "/wide/other", "wide", "Wide other", 1L, 1L),
                ),
            )
        }
        mount()
        val row = hasText("Wide group") and hasClickAction()
        waitFor(row)
        compose.onNodeWithText("Choose a group to see its sources.").assertDoesNotExist()

        compose.onNode(row).performClick()
        waitFor(hasText("2 sources in this group"))
        // The list stays beside the open group: its row and the group's own header both show the name.
        compose.onAllNodes(row).onFirst().assertIsDisplayed()
        org.junit.Assert.assertTrue(compose.onAllNodes(row).fetchSemanticsNodes().size >= 2)
    }

    // KMK 0.9.6: with the new-group form beside the list, the list keeps one search field (not the toolbar's as well)
    @Test
    @Config(qualifiers = "en-rUS-w1000dp-h600dp-xxhdpi")
    fun wideScreenNewGroupKeepsASingleSearchField() {
        mount()
        waitFor(hasText(primary.title) and hasClickAction())
        openSearch().performTextReplacement(primary.title)
        compose.onNodeWithText("New group", useUnmergedTree = true).performClick()
        val listSearch = hasSetTextAction() and hasText("Search titles and aliases")
        waitFor(listSearch)
        compose.onNode(listSearch).assertIsDisplayed()
        assertEquals(1, compose.onAllNodes(hasSetTextAction() and hasText(primary.title)).fetchSemanticsNodes().size)
    }

    @Test
    fun catalogueSearchFindsANonPrimaryEditionAndBackRestoresTheFilter() {
        mount()
        val groupRow = hasText(primary.title) and hasClickAction()
        waitFor(groupRow)
        compose.onNodeWithText(otherGroup.title).assertIsDisplayed()

        val search = openSearch()
        search.performTextReplacement("No fixture title matches this")
        waitFor(hasText("No matching groups"))
        compose.onNodeWithText("No matching groups").assertIsDisplayed()

        search.performTextReplacement(edition.title)
        waitFor(groupRow)
        compose.onNodeWithText(otherGroup.title).assertDoesNotExist()
        compose.onNode(groupRow).performClick()
        waitFor(editionRow)

        compose.onNodeWithText("Manage group").assertIsDisplayed()
        compose.onNode(hasText(primary.title) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
        compose.onNodeWithText("2 sources in this group").assertIsDisplayed()
        compose.onNode(editionRow).assertIsDisplayed()
        compose.onNodeWithContentDescription("Navigate up").performClick()
        waitFor(groupRow)

        // The toolbar search stays open with the query after returning from the group.
        compose.onNode(hasSetTextAction() and hasText(edition.title)).assertIsDisplayed()
        compose.onNode(groupRow).assertIsDisplayed()
        compose.onNodeWithText(otherGroup.title).assertDoesNotExist()
    }

    @Test
    fun focusedEntryOpensOnlyItsDetailAndNavigateUpReturnsToCaller() {
        mount(focusedGroupId = groupId)
        compose.onNodeWithText("Open focused group").performClick()
        waitFor(editionRow)
        compose.onNodeWithText("Manage group").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText(otherGroup.title).assertDoesNotExist()

        compose.onNodeWithContentDescription("Navigate up").performClick()
        compose.onNodeWithText("Open focused group").assertIsDisplayed()
        compose.onNodeWithText("Tracked manga groups").assertDoesNotExist()
    }

    @Test
    fun savedEditionOverflowKeepsTheGroupAndOpenMangaReturnsToTheChosenGroupOnBack() {
        val savedEdition = savedManga(edition, 212L)
        seedManga(savedManga(primary, 109L), savedEdition)
        val storedPrimary = CrossSourceGroupPrimary(groupId, primary.source, primary.url, updatedAt = 1L)
        runBlocking { repo.upsertCrossSourceGroupPrimary(storedPrimary) }

        lateinit var navigator: Navigator
        lateinit var pressBack: () -> Unit
        mount { stack ->
            val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            SideEffect {
                navigator = stack
                pressBack = dispatcher::onBackPressed
            }
            if (stack.lastItem is MangaScreen) Text("Edition details") else CurrentScreen()
        }
        val groupRow = hasText(primary.title) and hasClickAction()
        waitFor(groupRow)
        compose.onNode(groupRow).performClick()
        waitFor(editionRow)
        val groupStack = compose.runOnIdle { navigator.items.toList() }
        val label = "${edition.title} · $editionSourceName"
        val member = compose.onNode(editionRow)
        assertEquals("Open manga", member.fetchSemanticsNode().config[SemanticsActions.OnClick].label)

        compose.onNodeWithContentDescription("Actions for $label").performClick()
        compose.onNode(hasText(label) and !hasClickAction()).assertIsDisplayed()
        compose.onNodeWithText("Use as main").assertIsDisplayed()
        compose.onNodeWithText("Remove from group").assertIsDisplayed()
        compose.onNodeWithText("Manga details are unavailable on this device.").assertDoesNotExist()
        compose.runOnIdle { assertEquals(groupStack, navigator.items) }
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(originalLinks, persistedLinks())
        assertEquals(listOf(storedPrimary), runBlocking { repo.getAllCrossSourceGroupPrimaries() })

        member.performClick()
        compose.onNodeWithText("Edition details").assertIsDisplayed()
        compose.runOnIdle {
            val destination = navigator.lastItem as MangaScreen
            assertEquals(groupStack + destination, navigator.items)
            // Inspect the real destination arguments without starting the manga detail screen model.
            val id = MangaScreen::class.java.getDeclaredField("mangaId").apply { isAccessible = true }
            val exact = MangaScreen::class.java.getDeclaredField("inspectExactEdition").apply { isAccessible = true }
            assertEquals(savedEdition.id, id.getLong(destination))
            assertEquals(true, destination.fromSource)
            assertEquals(true, exact.getBoolean(destination))
            pressBack()
        }
        waitFor(editionRow)
        compose.onNode(hasText(primary.title) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
        member.assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.runOnIdle { assertEquals(groupStack, navigator.items) }
    }

    @Test
    fun openingALinkOnlyRowUsesTheExactMangaRecoveredBySourceAndUrl() {
        // The catalogue has only the link. The ordinary manga lookup can now resolve this edition.
        val recovered = savedManga(edition, 312L)
        coEvery { mangaRepository.getMangaByUrlAndSourceId(edition.url, edition.source) } returns recovered
        mount(focusedGroupId = groupId) { stack ->
            if (stack.lastItem is MangaScreen) {
                val id = MangaScreen::class.java.getDeclaredField("mangaId").apply { isAccessible = true }
                Text("Opened edition " + id.getLong(stack.lastItem))
            } else {
                CurrentScreen()
            }
        }
        compose.onNodeWithText("Open focused group").performClick()
        waitFor(editionRow)
        compose.onNode(editionRow).performClick()
        waitFor(hasText("Opened edition 312"))
        assertEquals(originalLinks, persistedLinks())
    }

    @Test
    fun memberCoverUsesTheSavedEditionWhileMissingAndHiddenArtworkStaysNeutral() {
        val savedEdition = savedManga(edition, 212L)
        seedManga(savedEdition)
        // The selected primary has a saved link but no local manga. Only the secondary has artwork.
        runBlocking {
            repo.upsertCrossSourceGroupPrimary(CrossSourceGroupPrimary(groupId, primary.source, primary.url, 1L))
        }
        fun neutralCover(link: CrossSourceMangaLink) = compose.onNode(
            hasTestTag("manage-group-neutral-cover") and
                hasAnyAncestor(hasClickAction() and hasAnyDescendant(hasText(link.title, substring = true))),
            useUnmergedTree = true,
        )
        val hideCovers = DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR
        val previous = hideCovers.enabled
        try {
            hideCovers.enabled = true
            withRecordedCovers { starts, successes ->
                mount()
                val groupRow = hasText(primary.title) and hasClickAction()
                waitFor(groupRow)
                compose.onNode(groupRow).performClick()
                waitFor(editionRow)
                neutralCover(edition).assertIsDisplayed()
                neutralCover(primary).assertIsDisplayed()
                assertEquals(emptyList<MangaCover>(), starts.toList())

                compose.onNodeWithContentDescription("Navigate up").performClick()
                waitFor(groupRow)
                compose.runOnIdle {
                    hideCovers.enabled = false
                    preferences.evaluationMode().set(true)
                }
                compose.onNode(groupRow).performClick()
                waitFor(editionRow)
                neutralCover(edition).assertIsDisplayed()
                assertEquals(emptyList<MangaCover>(), starts.toList())

                compose.runOnIdle { preferences.evaluationMode().set(false) }
                val expected = savedEdition.asMangaCover()
                compose.waitUntil(5_000) { expected in successes }
                neutralCover(edition).assertDoesNotExist()
                neutralCover(primary).assertIsDisplayed()
                assertEquals(setOf(expected), starts.toSet())
            }
        } finally {
            hideCovers.enabled = previous
        }
    }

    @Test
    fun memberRemovalNeedsConfirmationAndUndoRestoresOnlyTheAffectedMembership() {
        mount()
        waitFor(hasText(primary.title) and hasClickAction())
        compose.onNode(hasText(primary.title) and hasClickAction()).performClick()

        val groupActions = androidx.compose.ui.test.hasContentDescription("Group actions") and hasClickAction()
        waitFor(groupActions)
        compose.onNode(groupActions).performClick()
        compose.onNodeWithText("Split up group").performClick()
        compose.onNodeWithText("Split up this group?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(originalLinks, persistedLinks())

        val member = compose.onNode(editionRow)
        val semantics = member.fetchSemanticsNode().config
        assertEquals(Role.Button, semantics[SemanticsProperties.Role])
        val displayedLabel = rowLabel(semantics[SemanticsProperties.Text].map { it.text })
        assertEquals(edition.title + " · " + editionSourceName, displayedLabel)
        assertEquals("Open manga", semantics[SemanticsActions.OnClick].label)
        compose.onNodeWithContentDescription("Actions for $displayedLabel").performClick()
        compose.onNodeWithText("Remove from group").performClick()
        compose.onNodeWithText("Remove from group?").assertIsDisplayed()
        assertEquals(originalLinks, persistedLinks())

        compose.onNodeWithText("Remove from group").performClick()
        waitFor(hasText("Undo removal") and hasClickAction())
        val entry = GroupUndoJournal.snapshot().single { it.previousLinks.values.any { link -> link?.groupId == groupId } }
        undoIds += entry.id
        assertEquals(originalLinks - edition, persistedLinks())
        // The undo journal can notify before the membership query emits its new list.
        compose.waitUntil(conditionDescription = "Removed edition leaves the list", timeoutMillis = 15_000) {
            compose.onAllNodes(editionRow).fetchSemanticsNodes().isEmpty()
        }
        compose.onNode(editionRow).assertDoesNotExist()

        compose.onNodeWithText("Undo removal").performClick()
        waitFor(hasText("Grouping restored"))
        waitFor(editionRow)
        compose.onNodeWithText("Manage group").assertIsDisplayed()
        compose.onNode(editionRow).assertIsDisplayed()
        compose.onNodeWithText("Undo removal").assertDoesNotExist()
        assertEquals(originalLinks, persistedLinks())
    }

    @Test
    fun phoneCatalogueUsesThePrimaryCoverAndRespectsHiddenArtwork() {
        val destination = pickerDestination()
        seedManga(destination)
        withRecordedCovers { starts, successes ->
            val neutral = hasTestTag("manage-group-neutral-cover")
            preferences.evaluationMode().set(true)
            mount()
            waitFor(hasText(otherGroup.title) and hasClickAction())
            val coverRow = hasAnyAncestor(hasAnyDescendant(hasText(otherGroup.title)) and hasClickAction())
            compose.onNode(neutral and coverRow, useUnmergedTree = true).assertIsDisplayed()
            assertEquals(emptyList<MangaCover>(), starts.toList())
            compose.runOnIdle { preferences.evaluationMode().set(false) }
            compose.waitUntil(5_000) { destination.asMangaCover() in successes }
            compose.onNode(neutral and coverRow, useUnmergedTree = true).assertDoesNotExist()
            compose.onNode(neutral and hasAnyAncestor(hasAnyDescendant(hasText(primary.title)) and hasClickAction()), useUnmergedTree = true)
                .assertIsDisplayed()
            assertEquals(setOf(destination.asMangaCover()), starts.toSet())
            captureGroupScreen("manage-groups-phone-covers")
        }
    }

    @Test
    fun newGroupPickerUsesTheCandidateCoverAndRespectsHiddenArtwork() {
        val candidate = pickerCandidate()
        verifyPickerArtwork("New group", candidate, fullScreen = true) {
            mount()
            waitFor(hasText(primary.title) and hasClickAction())
            compose.onNodeWithText("New group", useUnmergedTree = true).performClick()
        }
    }

    @Test
    fun addSourcePickerUsesTheCandidateCoverAndRespectsHiddenArtwork() {
        val candidate = pickerCandidate()
        verifyPickerArtwork("Add sources", candidate) {
            mount(focusedGroupId = groupId)
            compose.onNodeWithText("Open focused group").performClick()
            waitFor(hasText("Add a source") and hasClickAction())
            compose.onNodeWithText("Add a source").performClick()
        }
    }

    @Test
    fun movePickerUsesTheDestinationPrimaryCoverAndRespectsHiddenArtwork() {
        val destination = pickerDestination()
        verifyPickerArtwork("Move to another group", destination) {
            mount(focusedGroupId = groupId)
            compose.onNodeWithText("Open focused group").performClick()
            waitFor(editionRow)
            openEditionActions(editionRow)
            compose.onNodeWithText("Move to another group").performClick()
        }
    }

    @Test
    fun mergePickerUsesTheDestinationPrimaryCoverAndRespectsHiddenArtwork() {
        val destination = pickerDestination()
        verifyPickerArtwork("Merge groups", destination) {
            mount(focusedGroupId = groupId)
            compose.onNodeWithText("Open focused group").performClick()
            waitFor(hasClickAction() and hasContentDescription("Group actions"))
            compose.onNodeWithContentDescription("Group actions").performClick()
            compose.onNodeWithText("Merge with another group").performClick()
        }
    }

    private fun verifyPickerArtwork(title: String, manga: Manga, fullScreen: Boolean = false, openPicker: () -> Unit) {
        seedManga(manga)
        preferences.evaluationMode().set(true)
        withRecordedCovers { starts, successes ->
            openPicker()
            val neutral = hasTestTag("manage-group-neutral-cover")
            val picker = isDialog() and hasAnyDescendant(hasText(title))
            val inPicker = if (fullScreen) hasAnyAncestor(hasAnyDescendant(hasText("Ungrouped library titles"))) else hasAnyAncestor(picker)
            val titleText = hasText(manga.title, substring = true)
            val maskedSource = hasText(EvaluationModeFormatter.sourceLabel(manga.source), substring = true)
            val row = inPicker and hasClickAction() and hasAnyDescendant(titleText)
            val placeholderMatcher = neutral and hasAnyAncestor(row)
            val placeholder = compose.onNode(placeholderMatcher, useUnmergedTree = true)

            // Candidates and destination pages arrive from background database reads.
            waitFor(row and hasAnyDescendant(maskedSource), "$title: masked row for ${manga.title}", unmerged = true)
            waitFor(placeholderMatcher, "$title: hidden cover for ${manga.title}", unmerged = true)
            val coverWidth = if (fullScreen) 48.dp else 32.dp
            val coverHeight = if (fullScreen) 72.dp else 48.dp
            placeholder.assertIsDisplayed().assertWidthIsEqualTo(coverWidth).assertHeightIsEqualTo(coverHeight)
            compose.onNode(row, useUnmergedTree = true)
                .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(56.dp)
            assertEquals(emptyList<MangaCover>(), starts.toList())

            val cover = manga.asMangaCover()
            compose.runOnIdle { preferences.evaluationMode().set(false) }
            compose.waitUntil(conditionDescription = "$title: loaded cover for ${manga.title}", timeoutMillis = 15_000) {
                cover in successes
            }
            placeholder.assertDoesNotExist()
            assertEquals(setOf(cover), starts.toSet())

            compose.runOnIdle { preferences.evaluationMode().set(true) }
            waitFor(placeholderMatcher, "$title: cover hidden again for ${manga.title}", unmerged = true)
            placeholder.assertIsDisplayed()
            val cancel = hasText("Cancel") and hasClickAction()
            compose.onNode(if (fullScreen) cancel else inPicker and cancel).performClick()
            compose.waitUntil(conditionDescription = "$title: dialog closed", timeoutMillis = 15_000) {
                compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()
            }
        }
    }

    private fun pickerCandidate() = Manga.create().copy(
        id = 101L,
        source = 17L,
        url = "/ungrouped",
        ogTitle = "Ungrouped edition",
        favorite = true,
        ogThumbnailUrl = "/candidate-branded-cover.png",
    )

    private fun pickerDestination() = Manga.create().copy(
        id = 102L,
        source = otherGroup.source,
        url = otherGroup.url,
        ogTitle = otherGroup.title,
        ogThumbnailUrl = "/destination-branded-cover.png",
    )

    @Test
    fun maskedSameTitleMembersAndGroupsRemainDistinctThroughMoveAndMergeReview() {
        preferences.evaluationMode().set(true)
        val sharedSource = mockk<Source>()
        every { sharedSource.id } returns primary.source
        every { sharedSource.name } returns "Shared source"
        every { sources.get(primary.source) } returns sharedSource

        val secondVersion = primary.copy(url = primary.url + "/alternate")
        val otherPrimary = primary.copy(groupId = otherGroup.groupId, url = primary.url + "/other")
        // These two destinations have identical titles, primary sources and member titles.
        val firstNeutral = primary.copy(groupId = "neutral-a-$groupId", url = primary.url + "/neutral-a")
        val secondNeutral = primary.copy(groupId = "neutral-b-$groupId", url = primary.url + "/neutral-b")
        val expectedLinks = originalLinks + listOf(secondVersion, otherPrimary, firstNeutral, secondNeutral)
        val expectedPrimaries = listOf(primary, otherPrimary, firstNeutral, secondNeutral).map {
            CrossSourceGroupPrimary(it.groupId, it.source, it.url, updatedAt = 1L)
        }.toSet()
        runBlocking {
            repo.upsertCrossSourceMangaLinks(expectedLinks.toList())
            expectedPrimaries.forEach { repo.upsertCrossSourceGroupPrimary(it) }
        }

        val title = primary.title
        val masked = EvaluationModeFormatter.sourceLabel(primary.source)
        val primaryCue = "$masked · Entry 1"
        val secondRow = hasText("Entry 2") and hasClickAction()
        val secondEdition = "$title · $masked · Entry 2"
        val from = "$title · Includes ${edition.title}"
        val destination = "$title · Includes ${otherGroup.title}"
        // The full catalogue sorts the UUID first, then neutral-a, neutral-b, and other.
        val neutralA = "$title · Group 2"
        val neutralB = "$title · Group 3"

        fun assertUnchanged() {
            assertEquals(expectedLinks, persistedLinks())
            assertEquals(expectedPrimaries, runBlocking { repo.getAllCrossSourceGroupPrimaries().toSet() })
        }

        mount(focusedGroupId = groupId)
        compose.onNodeWithText("Open focused group").performClick()
        val more = hasText("1 more from $masked") and hasClickAction()
        waitFor(more)
        compose.onNodeWithText(from).assertIsDisplayed()
        compose.onNodeWithText("2 sources in this group").assertIsDisplayed()
        compose.onNode(secondRow).assertDoesNotExist()
        compose.onNode(more).performClick()
        waitFor(secondRow)
        captureGroupScreen("manage-group-repeats-masked")
        compose.onNodeWithText("Shared source", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Actions for $secondEdition").performClick()
        compose.onNodeWithText("Move to another group").performClick()
        compose.onNodeWithText("Choose a group for $secondEdition.").assertIsDisplayed()
        val maskedPrimary = hasText("$masked (main)", substring = true)
        // The picker reads its groups in the background; wait for them before checking they are shown
        waitFor(hasText(neutralB) and maskedPrimary and hasClickAction())
        compose.onNode(hasText(destination) and maskedPrimary and hasClickAction()).assertIsDisplayed()
        compose.onNode(hasText(neutralA) and maskedPrimary and hasClickAction()).assertIsDisplayed()
        compose.onNode(hasText(neutralB) and maskedPrimary and hasClickAction()).performClick()

        waitFor(hasText("Move") and hasClickAction())
        compose.onNodeWithText("Move to another group?").assertIsDisplayed()
        val fromReference = "$from · $primaryCue (main)"
        compose.onNodeWithText(
            listOf(
                "Manga: $secondEdition",
                "From: $fromReference",
                "To: $neutralB · $masked (main)",
            ).joinToString("\n"),
        ).assertIsDisplayed()
        captureGroupScreen("manage-group-move-review")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Move to another group?").assertDoesNotExist()
        assertUnchanged()

        compose.onNodeWithContentDescription("Group actions").performClick()
        compose.onNodeWithText("Merge with another group").performClick()
        waitFor(hasText(destination) and maskedPrimary and hasClickAction())
        compose.onNode(hasText(destination) and maskedPrimary and hasClickAction()).performClick()
        waitFor(hasText("Merge groups") and hasClickAction())
        compose.onNodeWithText("Merge groups?").assertIsDisplayed()
        compose.onNodeWithText("From: $fromReference").assertIsDisplayed()
        compose.onNodeWithText("Group that stays: $destination · $masked (main)").assertIsDisplayed()
        compose.onNodeWithText("The group will have 3 sources.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Merge groups?").assertDoesNotExist()
        assertUnchanged()
    }

    @Test
    fun moveRefusesAPrimaryChangedAfterReview() {
        val alternate = link(4L, otherGroup.groupId, "Alternate primary")
        val original = CrossSourceGroupPrimary(otherGroup.groupId, otherGroup.source, otherGroup.url, 1L)
        val changed = original.copy(source = alternate.source, url = alternate.url)
        runBlocking {
            repo.upsertCrossSourceMangaLinks(listOf(alternate))
            repo.upsertCrossSourceGroupPrimary(original)
        }

        mount(focusedGroupId = groupId)
        compose.onNodeWithText("Open focused group").performClick()
        waitFor(editionRow)
        openEditionActions(editionRow)
        compose.onNodeWithText("Move to another group").performClick()
        val pickerRow = hasText(otherGroup.title) and hasClickAction()
        waitFor(pickerRow)
        runBlocking { repo.upsertCrossSourceGroupPrimary(changed) }
        compose.onNode(pickerRow).performClick()
        waitFor(hasText("To: ${alternate.title}", substring = true))
        compose.onNodeWithText("Move to another group?").assertIsDisplayed()
        assertEquals(originalLinks + alternate, persistedLinks())
        assertEquals(listOf(changed), runBlocking { repo.getAllCrossSourceGroupPrimaries() })
        runBlocking { repo.upsertCrossSourceGroupPrimary(original) }
        compose.onNodeWithText("Move").performClick()

        waitFor(hasText("Couldn’t save the change. Try again."))
        assertEquals(originalLinks + alternate, persistedLinks())
        assertEquals(listOf(original), runBlocking { repo.getAllCrossSourceGroupPrimaries() })
        io.mockk.coVerify(exactly = 0) { tracker.separateSources(any(), any()) }
        compose.onNodeWithText("Undo move").assertDoesNotExist()
    }

    @Test
    fun mergeRefusesASameCountReplacementAfterReviewAndAcceptsAFreshReview() {
        val before = link(4L, otherGroup.groupId, "Other edition")
        val after = before.copy(url = before.url + "/replacement")
        val keptPrimary = CrossSourceGroupPrimary(otherGroup.groupId, otherGroup.source, otherGroup.url, 1L)
        runBlocking {
            repo.upsertCrossSourceMangaLinks(listOf(before))
            repo.upsertCrossSourceGroupPrimary(keptPrimary)
        }

        mount(focusedGroupId = groupId)
        compose.onNodeWithText("Open focused group").performClick()
        fun reviewMerge() {
            waitFor(editionRow)
            compose.onNodeWithContentDescription("Group actions").performClick()
            compose.onNodeWithText("Merge with another group").performClick()
            chooseDestination(otherGroup.title)
            waitFor(hasText("The group will have 4 sources."))
        }

        reviewMerge()
        assertEquals(originalLinks + before, persistedLinks())
        assertEquals(listOf(keptPrimary), runBlocking { repo.getAllCrossSourceGroupPrimaries() })
        runBlocking {
            repo.restoreCrossSourceGroupState(listOf(after), listOf(before.source to before.url), emptyList(), emptyList())
        }
        compose.onNodeWithText("Merge groups").performClick()
        waitFor(hasText("Couldn’t save the change. Try again."))
        assertEquals(originalLinks + after, persistedLinks())
        assertEquals(listOf(keptPrimary), runBlocking { repo.getAllCrossSourceGroupPrimaries() })
        compose.onNodeWithText("Undo merge").assertDoesNotExist()

        reviewMerge()
        compose.onNodeWithText("Merge groups").performClick()
        waitFor(hasText("Undo merge") and hasClickAction())
        assertEquals(
            (originalLinks + after).map { Triple(otherGroup.groupId, it.source, it.url) }.toSet(),
            persistedLinks().map { Triple(it.groupId, it.source, it.url) }.toSet(),
        )
    }

    private fun chooseDestination(title: String) {
        val row = hasText(title) and hasClickAction()
        waitFor(row)
        compose.onNode(row).performClick()
    }

    @Test
    fun uniqueGroupNamesKeepTheirMaskedPrimaryInTheMergeReview() {
        preferences.evaluationMode().set(true)
        val fromPrimary = EvaluationModeFormatter.sourceLabel(primary.source)
        val keptPrimary = EvaluationModeFormatter.sourceLabel(otherGroup.source)
        mount(focusedGroupId = groupId)
        compose.onNodeWithText("Open focused group").performClick()
        waitFor(editionRow)
        compose.onNodeWithContentDescription("Group actions").performClick()
        compose.onNodeWithText("Merge with another group").performClick()
        val destination = hasText(otherGroup.title) and hasText("$keptPrimary (main)", substring = true) and hasClickAction()
        waitFor(destination)
        compose.onNode(destination).performClick()
        waitFor(hasText("Merge groups") and hasClickAction())
        compose.onNodeWithText("Merge groups?").assertIsDisplayed()
        compose.onNodeWithText("From: ${primary.title} · $fromPrimary (main)").assertIsDisplayed()
        compose.onNodeWithText("Group that stays: ${otherGroup.title} · $keptPrimary (main)").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Merge groups?").assertDoesNotExist()
        assertEquals(originalLinks, persistedLinks())
    }

    private fun openEditionActions(row: SemanticsMatcher) {
        val label = rowLabel(compose.onNode(row).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
        compose.onNodeWithContentDescription("Actions for $label").performClick()
    }

    /** A source row shows the title, then the source (with its number when needed), then the Main badge. */
    private fun rowLabel(texts: List<String>): String = texts.filter { it != "Main" }.joinToString(" · ")

    private fun savedManga(link: CrossSourceMangaLink, id: Long) = Manga.create().copy(
        id = id,
        source = link.source,
        url = link.url,
        ogTitle = link.title,
        ogThumbnailUrl = "/covers/$id.png",
    )

    private fun seedManga(vararg mangas: Manga) {
        val rows = mangas.associateBy { it.id }
        for (manga in rows.values) {
            driver.execute(
                null,
                """
                INSERT INTO mangas(_id, source, url, title, favorite, thumbnail_url, status, initialized, viewer,
                                  chapter_flags, cover_last_modified, date_added)
                VALUES (?, ?, ?, ?, ?, ?, 0, 1, 0, 0, 0, 0)
                """.trimIndent(),
                6,
            ) {
                bindLong(0, manga.id)
                bindLong(1, manga.source)
                bindString(2, manga.url)
                bindString(3, manga.ogTitle)
                bindLong(4, if (manga.favorite) 1L else 0L)
                bindString(5, manga.ogThumbnailUrl)
            }
        }
        coEvery { mangaRepository.getMangaByIds(any()) } answers {
            firstArg<Collection<Long>>().map(rows::getValue)
        }
    }

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    private fun withRecordedCovers(check: (MutableList<MangaCover>, MutableList<MangaCover>) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val previousLoader = SingletonImageLoader.get(context)
        val starts = CopyOnWriteArrayList<MangaCover>()
        val successes = CopyOnWriteArrayList<MangaCover>()
        val loader = ImageLoader.Builder(context)
            .components {
                add(object : Fetcher.Factory<MangaCover> {
                    override fun create(data: MangaCover, options: Options, imageLoader: ImageLoader) = Fetcher {
                        val bitmap = Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.rgb(29, 102, 120))
                        val paint = android.graphics.Paint().apply { color = android.graphics.Color.rgb(254, 210, 116) }
                        Canvas(bitmap).drawCircle(16f, 18f, 8f, paint)
                        ImageFetchResult(bitmap.asImage(), false, DataSource.MEMORY)
                    }
                })
            }
            .eventListener(object : EventListener() {
                override fun onStart(request: ImageRequest) {
                    starts += request.data as MangaCover
                }
                override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                    successes += request.data as MangaCover
                }
            })
            .build()
        SingletonImageLoader.setUnsafe(loader)
        try {
            check(starts, successes)
        } finally {
            SingletonImageLoader.setUnsafe(previousLoader)
            loader.shutdown()
        }
    }

    private fun captureGroupScreen(name: String) {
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

    private fun mount(
        focusedGroupId: String? = null,
        content: @Composable (Navigator) -> Unit = { CurrentScreen() },
    ) {
        val screen = LinkGroupManagementScreen(focusedGroupId)
        val tag = "link_group_management_" + focusedGroupId.orEmpty()
        compose.setContent {
            remember(screen, tag) {
                ScreenModelStore.getOrPut(holderKey = screen.key, tag = tag) { model(focusedGroupId) }
            }
            // A real dialog window with a text field never settles under Robolectric; the picker search has its own test
            androidx.compose.runtime.CompositionLocalProvider(LocalGroupPickerSearch provides false) {
                Navigator(if (focusedGroupId == null) screen else FocusedGroupCaller(screen), content = content)
            }
        }
    }

    private fun model(focusedGroupId: String?): LinkGroupManagementScreenModel {
        val primaries = GetCrossSourceGroupPrimary(repo)
        val restore = RestoreCrossSourceGroupState(repo)
        val join = mockk<ConfirmedGroupJoinSynchronizer>()
        coEvery { join.join(any(), any(), any()) } returns ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        coEvery { join.resumeUndo(any(), any(), any(), any()) } returns ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        return LinkGroupManagementScreenModel(
            focusedGroupId = focusedGroupId,
            catalogueMode = true,
            getCrossSourceMangaLinks = links,
            mangaRepository = mangaRepository,
            sourceManager = sources,
            getCrossSourceGroupPrimary = primaries,
            restoreCrossSourceGroupState = restore,
            groupUndoService = GroupUndoService(links, primaries, restore, inTransaction = { it() }),
            joinSynchronizer = lazy { join },
            groupConfirmations = lazy { mockk<GroupJoinConfirmations>(relaxed = true) },
            setCrossSourceGroupPrimary = lazy { tachiyomi.domain.taste.interactor.SetCrossSourceGroupPrimary(repo) },
            sourcePreferences = lazy { preferences },
            trackingLifecycle = lazy { GroupTrackingLifecycle(links, primaries, lazy { join }, lazy { tracker }) },
        )
    }

    private fun link(source: Long, id: String, title: String) =
        CrossSourceMangaLink(source, "/$groupId/$source", id, title, 1L, 1L)

    // KMK v0.9.0: the cover grid, long-press to select, and Merge from the top bar
    @Test
    fun gridLongPressSelectsGroupsAndMergeKeepsTheLargerGroup() {
        preferences.mangaGroupsGridView().set(true)
        mount()
        val silver = hasText(primary.title, substring = true) and hasClickAction()
        val farShore = hasText(otherGroup.title, substring = true) and hasClickAction()
        waitFor(silver)
        waitFor(farShore)
        compose.onNode(silver).performTouchInput { longClick() }
        compose.onNode(farShore).performClick()
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNode(hasText("Merge") and hasClickAction() and !hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Merge groups?").assertIsDisplayed()
        compose.onNodeWithText("Choose the group that stays. The others move into it.").assertIsDisplayed()
        compose.onNode(hasText("Merge") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitFor(hasText("Undo merge") and hasClickAction())
        assertEquals(setOf(groupId), persistedLinks().map { it.groupId }.toSet())
        assertEquals(originalLinks.map { it.source to it.url }.toSet(), persistedLinks().map { it.source to it.url }.toSet())
    }

    // KMK 0.9.6: one main source for many groups. Source 7 is gone, source 2 is installed.
    private fun seedOldMains(groups: Int = 45, withoutNew: Set<Int> = setOf(3, 40)): Set<String> {
        val ids = (0 until groups).map { "bulk-$groupId-" + it.toString().padStart(2, '0') }
        runBlocking {
            handler.await { sourcesQueries.upsert(7L, "en", "Old source") }
            repo.upsertCrossSourceMangaLinks(
                ids.flatMapIndexed { n, id ->
                    listOfNotNull(
                        CrossSourceMangaLink(7L, "/$id/7", id, "Bulk ${n.toString().padStart(2, '0')}", 1L, 1L),
                        CrossSourceMangaLink(8L, "/$id/8", id, "Bulk ${n.toString().padStart(2, '0')}", 1L, 1L),
                        CrossSourceMangaLink(2L, "/$id/2", id, "Bulk ${n.toString().padStart(2, '0')}", 1L, 1L).takeIf { n !in withoutNew },
                    )
                },
            )
            ids.forEach { repo.upsertCrossSourceGroupPrimary(CrossSourceGroupPrimary(it, 7L, "/$it/7", 1L)) }
        }
        return ids.toSet()
    }

    private fun mains(ids: Set<String>): Map<String, Long> = runBlocking {
        repo.getAllCrossSourceGroupPrimaries().filter { it.groupId in ids }.associate { it.groupId to it.source }
    }

    private fun selectAllGroups(first: String, expected: Int) {
        val row = hasText(first) and hasClickAction()
        waitFor(row)
        compose.onNode(row).performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Select all").performClick()
        waitFor(hasText(expected.toString()))
    }

    private fun openChangeMain() {
        compose.onNodeWithContentDescription("Change main source").assertIsDisplayed().performClick()
        waitFor(hasText("New main source") or hasText("None of these groups has another installed source."))
    }

    @Test
    fun selectAllReachesUnloadedGroupsAndOneUndoReversesTheirNewMainSource() {
        val ids = seedOldMains()
        mount()
        // 45 seeded groups and the fixture's two
        selectAllGroups("Bulk 00", expected = 47)
        captureGroupScreen("main-source-selected")
        openChangeMain()
        compose.onNodeWithText("47 groups selected").assertIsDisplayed()
        compose.onNode(hasText("Change") and hasClickAction()).assertIsNotEnabled()
        compose.onNode(hasText("Any source") and hasClickAction()).performClick()
        waitFor(hasText("45 groups · Not installed"))
        compose.onNodeWithText("Old source").assertIsDisplayed()
        captureGroupScreen("main-source-from")
        compose.onNodeWithText("45 groups · Not installed").performClick()
        val community = hasText(editionSourceName) and hasClickAction()
        waitFor(community and hasText("In 43 of these 45 groups"))
        compose.onNode(community).performClick()
        compose.onNodeWithText("43 groups will change", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("2 don’t have $editionSourceName and stay as they are.", useUnmergedTree = true).assertIsDisplayed()
        captureGroupScreen("main-source-dialog")
        compose.onNodeWithText("Change 43").performClick()

        waitFor(hasText("Main source changed in 43 groups. 2 groups without $editionSourceName are still selected."))
        compose.onNodeWithText("2").assertIsDisplayed()
        captureGroupScreen("main-source-changed")
        assertEquals(mapOf(2L to 43, 7L to 2), mains(ids).values.groupingBy { it }.eachCount())

        compose.onNodeWithText("Undo main change").performClick()
        waitFor(hasText("Grouping restored"))
        assertEquals(setOf(7L), mains(ids).values.toSet())
        compose.onNodeWithText("Main source changed in 43 groups.", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Undo main change").assertDoesNotExist()
    }

    @Test
    fun selectAllTakesOnlyWhatTheSearchShowsAndTheMergeSaysHowManyBecomeOne() {
        val ids = seedOldMains()
        mount()
        openSearch().performTextReplacement("Bulk 1")
        waitFor(hasText("Bulk 10") and hasClickAction())
        compose.onNodeWithText("Bulk 00").assertDoesNotExist()
        compose.onNode(hasText("Bulk 10") and hasClickAction()).performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Select all").performClick()
        waitFor(hasText("10"))
        compose.onNode(hasText("Merge") and hasClickAction()).performClick()
        waitFor(hasText("10 groups will become one."))
        // Sources 2, 7 and 8, however many of the groups list them
        waitFor(hasText("The group will have 3 sources."))
        captureGroupScreen("main-source-merge")
        compose.onNode(hasText("Cancel") and hasClickAction()).performClick()
        assertEquals(ids, persistedLinks().map { it.groupId }.filter { it in ids }.toSet())
    }

    @Test
    fun largeTextKeepsEverySelectionActionWithMergeInTheMenu() {
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        seedOldMains(groups = 4, withoutNew = setOf(3))
        mount()
        selectAllGroups("Bulk 00", expected = 6)
        compose.onNodeWithContentDescription("Set categories").assertIsDisplayed()
        compose.onNode(hasText("Merge")).assertDoesNotExist()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNode(hasText("Merge") and hasClickAction()).assertIsDisplayed()
        compose.onNodeWithText("Change main source").assertDoesNotExist()
        captureGroupScreen("main-source-large-menu")
        compose.onNodeWithText("Merge").performClick()
        waitFor(hasText("Merge groups?"))
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h800dp-xxhdpi")
    fun narrowSelectionKeepsCategoriesAndMergeReachable() {
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        seedOldMains(groups = 4, withoutNew = setOf(3))
        mount()
        selectAllGroups("Bulk 00", expected = 6)
        compose.onNodeWithContentDescription("Change main source").assertIsDisplayed()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Set categories").assertIsDisplayed()
        compose.onNodeWithText("Merge").assertIsDisplayed()
    }

    @Test
    fun largeTextChangeMainDismissesWithoutRevertingOrClearingSelection() {
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        val ids = seedOldMains(groups = 4, withoutNew = setOf(3))
        mount()
        selectAllGroups("Bulk 00", expected = 6)
        openChangeMain()
        val community = hasText(editionSourceName) and hasClickAction()
        waitFor(community)
        compose.onNode(community).performScrollTo().performClick()
        compose.onNodeWithText("Groups stay separate. Your library, ratings and progress stay the same.", useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed()
        captureGroupScreen("main-source-large-dialog")
        // three seeded groups and the fixture group whose main is source 1
        compose.onNodeWithText("Change 4").assertIsDisplayed().performClick()
        waitFor(hasText("Main source changed in 4 groups.", substring = true))
        compose.onNodeWithText("Undo main change").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").assertIsDisplayed().performClick()
        compose.onNodeWithText("Main source changed in 4 groups.", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Undo main change").assertDoesNotExist()
        compose.onNodeWithText("2").assertIsDisplayed()
        assertEquals(3, mains(ids).values.count { it == 2L })
    }

    @Test
    fun changeMainSourceHidesNamesInEvaluationModeAndExplainsWhenNothingFits() {
        preferences.evaluationMode().set(true)
        mount()
        val community = EvaluationModeFormatter.sourceLabel(edition.source)
        val row = hasText(primary.title) and hasClickAction()
        waitFor(row)
        compose.onNode(row).performTouchInput { longClick() }
        openChangeMain()
        compose.onNode(hasText(community) and hasClickAction()).performClick()
        compose.onNodeWithText("1 group will change", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText(editionSourceName, substring = true).assertDoesNotExist()
        compose.onNodeWithText("Cancel").performClick()

        // Only the group without an installed source
        compose.onNode(hasText(otherGroup.title) and hasClickAction()).performClick()
        compose.onNode(row).performClick()
        openChangeMain()
        compose.onNodeWithText("None of these groups has another installed source.").assertIsDisplayed()
        compose.onNodeWithText("Change").assertDoesNotExist()
        captureGroupScreen("main-source-none")
    }

    @Test
    fun repeatedEntriesFoldUnderOneSourceAndKeepTheirActions() {
        val first = edition.copy(url = "/title/old-address")
        val second = edition.copy(url = "/title/new-address", createdAt = 9L)
        runBlocking { repo.upsertCrossSourceMangaLinks(listOf(first, second)) }
        mount(focusedGroupId = groupId)
        compose.onNodeWithText("Open focused group").performClick()
        val more = hasText("2 more from $editionSourceName") and hasClickAction()
        waitFor(more)
        compose.onNodeWithText("2 sources in this group").assertIsDisplayed()
        compose.onNodeWithText("Address", substring = true).assertDoesNotExist()
        captureGroupScreen("group-repeats-folded")

        compose.onNode(more).assertHeightIsAtLeast(48.dp).performClick()
        waitFor(hasText("Address old-address") and hasClickAction())
        compose.onAllNodes(hasText("No chapters saved")).assertCountEquals(2)
        captureGroupScreen("group-repeats-open")
        compose.onNodeWithContentDescription("Actions for ${edition.title} · $editionSourceName · Address old-address").performClick()
        listOf("Use as main", "Move to another group", "Remove from group").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("Use as main").performClick()
        waitFor(hasText("Undo main change") and hasClickAction())
        assertEquals(first.url, runBlocking { repo.getCrossSourceGroupPrimary(groupId) }?.url)
    }

    private fun persistedLinks(): Set<CrossSourceMangaLink> = runBlocking { links.awaitAll().toSet() }

    // KMK 0.9.6: the catalogue searches from its toolbar, as the library does.
    private fun openSearch(): androidx.compose.ui.test.SemanticsNodeInteraction {
        val button = hasContentDescription("Search") and hasClickAction()
        waitFor(button)
        compose.onAllNodes(button).onFirst().performClick()
        waitFor(hasSetTextAction())
        return compose.onNode(hasSetTextAction())
    }

    private fun waitFor(matcher: SemanticsMatcher, description: String = matcher.description, unmerged: Boolean = false) {
        // Under a full test run the background reads here can take several seconds.
        compose.waitUntil(conditionDescription = description, timeoutMillis = 15_000) {
            compose.onAllNodes(matcher, useUnmergedTree = unmerged).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private class FocusedGroupCaller(private val destination: LinkGroupManagementScreen) : Screen {
        @Composable
        override fun Content() {
            val navigator = LocalNavigator.currentOrThrow
            TextButton(onClick = { navigator.push(destination) }) { Text("Open focused group") }
        }
    }
}

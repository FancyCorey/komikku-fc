package eu.kanade.tachiyomi.ui.reader

import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderPhase
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderPresentation
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.repository.TasteRepository
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * KMK 0.9.6: the in-reader switch to a linked edition, on a disposable emulator with the two synthetic fixture
 * sources (pages are drawn on the device; no network or account). Covers the real switch path
 * (chooser -> acceptAlternateSourceSearchResult -> coordinator -> route switcher), restore after process death, and the
 * library heart's confirmation.
 */
class ReaderAlternateSwitchDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Before
    fun guard() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolatedReader") == "true")
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(context.packageName == "app.komikku.dev")
        val name = android.provider.Settings.Global.getString(context.contentResolver, "device_name")
        assumeTrue(name == "KFC-Reader-Disposable")
        // Asked for explicitly, so a missing fixture source fails instead of skipping.
        val sources = Injekt.get<SourceManager>()
        // Extensions load in the background when the app process starts.
        runBlocking { withTimeoutOrNull(60_000) { while (sources.get(ALPHA) !is HttpSource || sources.get(BETA) !is HttpSource) delay(200) } }
        listOf(ALPHA to "alpha", BETA to "beta").forEach { (id, flavor) ->
            if (sources.get(id) !is HttpSource) {
                // Say why the extension did not load, without changing anything.
                val result = runBlocking {
                    eu.kanade.tachiyomi.extension.util.ExtensionLoader
                        .loadExtensionFromPkgName(context, "app.komikku.fixture.sources.$flavor")
                }
                throw AssertionError("Fixture source $flavor missing: $result")
            }
        }
    }

    @Test
    fun switchingToTheLinkedEditionInTheReaderSurvivesProcessDeathAndTheHeartConfirmsTheSave() {
        val (a, aChapters) = fixtureManga(ALPHA, ORIGIN, "Fixture Pair A", 3, favorite = true)
        val (b, bChapters) = fixtureManga(BETA, TARGET, "Fixture Pair B", 4, favorite = false)
        confirmPair()
        val intent = ReaderActivity.newIntent(context, a.id, aChapters[0].id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val device = UiDevice.getInstance(instrumentation)

        ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
            var vm: ReaderViewModel? = null
            scenario.onActivity { vm = it.viewModel }
            waitFor("reader opens A chapter 1", vm) { vm!!.currentIds() == a.id to aChapters[0].id }

            // The reader's own chooser: open it for the current chapter, then pick chapter 2 of the linked
            // edition, as a tap on that result does.
            scenario.onActivity { vm!!.openAlternateSourceChooserForCurrentChapter() }
            waitFor("chooser opens", vm) {
                vm!!.alternateSourcePresentation.value is AlternateSourceReaderPresentation.ChoosingSource
            }
            scenario.onActivity { vm!!.acceptAlternateSourceSearchResult(b.id, "$TARGET/chapter-2") }
            waitFor("switch shows B chapter 2", vm) { vm!!.currentIds() == b.id to bChapters[1].id }
            waitFor("session settles on the linked edition", vm) {
                vm!!.alternateSourceReaderState.value.phase == AlternateSourceReaderPhase.ALTERNATE
            }

            // Process death: a new ViewModel gets only the saved state and the original intent (edition A).
            val saved = vm!!.savedSnapshot()
            assertEquals("Saved edition", b.id, saved["reader_route_manga_id"])
            val restored = runBlocking {
                val fresh = ReaderViewModel(SavedStateHandle(saved))
                fresh.init(a.id, aChapters[0].id, null) to fresh
            }
            assertEquals(Result.success(true), restored.first)
            waitFor("restored reader shows B chapter 2", restored.second) { restored.second.currentIds() == b.id to bChapters[1].id }

            // The heart is shown only while edition B is outside the library. Tapping it confirms the save.
            device.waitForIdle()
            val addLabel = context.stringResource(MR.strings.add_to_library)
            // A centre tap toggles the reader menu; tap again if the first one closed a menu that was open.
            var heart: androidx.test.uiautomator.UiObject2? = null
            repeat(2) {
                if (heart == null) {
                    device.click(device.displayWidth / 2, device.displayHeight / 2)
                    heart = device.wait(Until.findObject(By.desc(addLabel)), 5_000)
                }
            }
            if (heart == null) {
                val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
                android.util.Log.e(TAG, "No heart. favorite=${vm!!.state.value.manga?.favorite} screen=$dump")
            }
            assertTrue("Add to library heart missing", heart != null)
            val added = context.stringResource(MR.strings.manga_added_library)
            instrumentation.uiAutomation.executeAndWaitForEvent(
                { heart!!.click() },
                { event ->
                    event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED &&
                        event.text.any { it?.toString() == added }
                },
                10_000,
            )
            waitFor("edition B saved to the library") { runBlocking { Injekt.get<MangaRepository>().getMangaById(b.id).favorite } }
            assertTrue("Heart still shown after saving", device.wait(Until.gone(By.desc(addLabel)), 5_000))
            // A repeat request for a saved edition does nothing and leaves edition A untouched. Toasts are not in
            // the view hierarchy, so listen for the same accessibility event that confirmed the first save.
            val repeatToast = try {
                instrumentation.uiAutomation.executeAndWaitForEvent(
                    { vm!!.addCurrentMangaToLibrary() },
                    { event ->
                        event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED &&
                            event.text.any { it?.toString() == added }
                    },
                    4_000,
                )
                true
            } catch (_: java.util.concurrent.TimeoutException) {
                false
            }
            assertFalse("Second confirmation for an edition already saved", repeatToast)
            assertTrue(runBlocking { Injekt.get<MangaRepository>().getMangaById(a.id).favorite })

            // KMK 0.9.6: a title saved from the reader keeps a filled heart, and a second tap removes it again.
            val removeLabel = context.stringResource(MR.strings.remove_from_library)
            val filled = device.wait(Until.findObject(By.desc(removeLabel)), 5_000)
            assertTrue("Remove from library heart missing", filled != null)
            val removed = context.stringResource(MR.strings.manga_removed_library)
            instrumentation.uiAutomation.executeAndWaitForEvent(
                { filled!!.click() },
                { event ->
                    event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED &&
                        event.text.any { it?.toString() == removed }
                },
                10_000,
            )
            waitFor("edition B removed again") { runBlocking { !Injekt.get<MangaRepository>().getMangaById(b.id).favorite } }
            assertTrue("Add heart back after removing", device.wait(Until.hasObject(By.desc(addLabel)), 5_000))
            assertTrue("Edition A untouched", runBlocking { Injekt.get<MangaRepository>().getMangaById(a.id).favorite })
        }
    }

    @Test
    fun rotatingWhileTheSwitchIsPendingKeepsTheLinkedEditionAndLeavesProgressAlone() {
        val (a, aChapters) = fixtureManga(ALPHA, ORIGIN, "Fixture Pair A", 3, favorite = true)
        val (b, bChapters) = fixtureManga(BETA, TARGET, "Fixture Pair B", 4, favorite = false)
        confirmPair()
        val intent = ReaderActivity.newIntent(context, a.id, aChapters[0].id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
            var vm: ReaderViewModel? = null
            scenario.onActivity { vm = it.viewModel }
            waitFor("reader opens A chapter 1", vm) { vm!!.currentIds() == a.id to aChapters[0].id }
            scenario.onActivity { vm!!.openAlternateSourceChooserForCurrentChapter() }
            waitFor("chooser opens", vm) {
                vm!!.alternateSourcePresentation.value is AlternateSourceReaderPresentation.ChoosingSource
            }

            // Pick the linked edition and recreate the Activity in the same main-thread step, as a rotation
            // does, so the switch is still pending while the old Activity goes away.
            var oldActivity: ReaderActivity? = null
            scenario.onActivity {
                oldActivity = it
                vm!!.acceptAlternateSourceSearchResult(b.id, "$TARGET/chapter-2")
                it.recreate()
            }
            var current: ReaderActivity? = null
            waitFor("a new Activity replaces the old one") {
                scenario.onActivity { current = it }
                current != null && current !== oldActivity
            }
            assertSame("The ViewModel survives the rotation", vm, current!!.viewModel)

            waitFor("switch shows B chapter 2 after the rotation", vm) { vm!!.currentIds() == b.id to bChapters[1].id }
            waitFor("session settles on the linked edition", vm) {
                vm!!.alternateSourceReaderState.value.phase == AlternateSourceReaderPhase.ALTERNATE
            }
            waitFor("the new Activity shows B chapter 2's pages", vm) {
                var shown = false
                scenario.onActivity {
                    val state = it.viewModel.state.value
                    shown = state.viewer != null && state.viewerChapters?.currChapter?.state is ReaderChapter.State.Loaded
                }
                shown
            }
            assertEquals(Lifecycle.State.RESUMED, scenario.state)

            // Switching editions marks nothing read; the origin chapter keeps its place.
            val chapters = Injekt.get<ChapterRepository>()
            val origin = runBlocking { chapters.getChapterById(aChapters[0].id) }!!
            val target = runBlocking { chapters.getChapterById(bChapters[1].id) }!!
            assertFalse("Origin chapter marked read", origin.read)
            assertFalse("Target chapter marked read", target.read)
            assertEquals(aChapters[0].lastPageRead, origin.lastPageRead)
        }
    }

    private fun fixtureManga(source: Long, url: String, title: String, chapters: Int, favorite: Boolean): Pair<Manga, List<Chapter>> =
        runBlocking {
            val mangaRepository = Injekt.get<MangaRepository>()
            val chapterRepository = Injekt.get<ChapterRepository>()
            val manga = mangaRepository.getMangaByUrlAndSourceId(url, source)
                ?: mangaRepository.insertNetworkManga(
                    listOf(Manga.create().copy(source = source, ogTitle = title, url = url, initialized = true)),
                ).single()
            mangaRepository.update(MangaUpdate(id = manga.id, favorite = favorite))
            val missing = (1..chapters).filter { chapterRepository.getChapterByUrlAndMangaId("$url/chapter-$it", manga.id) == null }
            chapterRepository.addAll(
                missing.map { number ->
                    Chapter.create().copy(
                        mangaId = manga.id,
                        name = "Chapter $number",
                        url = "$url/chapter-$number",
                        chapterNumber = number.toDouble(),
                        sourceOrder = (chapters - number).toLong(),
                    )
                },
            )
            val saved = chapterRepository.getChapterByMangaId(manga.id).sortedBy { it.chapterNumber }
            assertEquals(chapters, saved.size)
            mangaRepository.getMangaById(manga.id) to saved
        }

    private fun confirmPair() = runBlocking {
        val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(
            CrossSourceRecordKey(ALPHA, ORIGIN),
            CrossSourceRecordKey(BETA, TARGET),
        )
        Injekt.get<TasteRepository>().upsertCrossSourceIdentityDecisions(
            listOf(
                CrossSourceIdentityDecisionPolicy.userDecision(
                    pair,
                    CrossSourceIdentityDecisionValue.USER_CONFIRMED,
                    previous = null,
                    timestamp = System.currentTimeMillis(),
                ),
            ),
        )
    }

    private fun ReaderViewModel.savedSnapshot(): Map<String, Any?> {
        val field = ReaderViewModel::class.java.getDeclaredField("savedState").apply { isAccessible = true }
        val handle = field.get(this) as SavedStateHandle
        return handle.keys().associateWith { handle.get<Any?>(it) }
    }

    private fun ReaderViewModel.currentIds() = state.value.manga?.id to state.value.viewerChapters?.currChapter?.chapter?.id

    private fun waitFor(step: String, vm: ReaderViewModel? = null, timeoutMs: Long = 30_000, condition: () -> Boolean) {
        android.util.Log.i(TAG, "waiting: $step")
        val met = runBlocking { withTimeoutOrNull(timeoutMs) { while (!condition()) delay(100) } } != null
        if (!met) {
            val state = vm?.state?.value
            throw AssertionError(
                "Timed out: $step; manga=${state?.manga?.id} chapter=${state?.viewerChapters?.currChapter?.chapter?.id} " +
                    "state=${state?.viewerChapters?.currChapter?.state} phase=${vm?.alternateSourceReaderState?.value?.phase}",
            )
        }
    }

    private companion object {
        const val TAG = "ReaderAlternateSwitchTest"
        const val ALPHA = 910000000000000001L
        const val BETA = 910000000000000002L
        const val ORIGIN = "/kmk-fixture/f2/origin"
        const val TARGET = "/kmk-fixture/f2/target"
    }
}

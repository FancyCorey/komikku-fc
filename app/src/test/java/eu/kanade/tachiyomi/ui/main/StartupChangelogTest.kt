package eu.kanade.tachiyomi.ui.main

import eu.kanade.presentation.more.settings.screen.about.KmkRecsWhatsNewPolicy
import exh.util.FakePreferenceStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference

class StartupChangelogTest {

    @Test
    fun `clean install skips update notices even when initial migrations run`() {
        val preferences = FakePreferenceStore()
        val startup = startup(preferences, previous = 0)
        startup.recordReleaseMigrationSuccess()

        assertNull(startup.releaseNotice(didMigration = true))
        assertNull(startup(preferences, previous = 790).releaseNotice())
        assertNull(startup.previewNotice())
        assertFalse(startup.hasUnseenKmkChangelog())
    }

    @Test
    fun `newer builds retrying initial migrations preserve both first install baselines`() {
        val preferences = FakePreferenceStore()
        startup(preferences, previous = 0)

        val retry = startup(preferences, previous = 0, version = 791, preview = 101)
        assertNull(retry.releaseNotice())
        assertNull(retry.previewNotice())
        assertFalse(retry.hasUnseenKmkChangelog())

        val original = startup(preferences, previous = 790)
        assertNull(original.releaseNotice())
        assertNull(original.previewNotice())
        assertFalse(original.hasUnseenKmkChangelog())

        val afterRetry = startup(preferences, previous = 791, version = 791, preview = 101)
        assertEquals(StartupChangelog.Notice.PREVIEW, afterRetry.previewNotice())
        assertTrue(afterRetry.hasUnseenKmkChangelog())
    }

    @Test
    fun `stable B queues a notice after completing initial migrations interrupted on stable A`() {
        val preferences = FakePreferenceStore()
        startup(preferences, previous = 0)

        // The other notice versions are unchanged. Stable compares the installed app versions.
        val buildB = StartupChangelog(
            preferences,
            previousAppVersion = 0,
            currentAppVersion = 791,
            currentPreviewVersion = 100,
            currentKmkVersion = 790,
        )
        assertNull(buildB.releaseNotice())
        val pending = requireNotNull(buildB.releaseNotice(didMigration = true))
        assertEquals(StartupChangelog.Notice.RELEASE, pending)

        buildB.acknowledgeKomikkuChangelog(pending)
        buildB.recordReleaseMigrationSuccess()
        assertNull(buildB.releaseNotice())
        assertNull(startup(preferences, previous = 791, version = 791).releaseNotice())
    }

    @Test
    fun `stable migration completion queues the notice before any activity starts`() {
        val preferences = FakePreferenceStore()
        val lastAppVersion = preferences.getInt(Preference.appStateKey("eh_last_version_code"))
        lastAppVersion.set(789)
        val upgrade = startup(preferences, previous = lastAppVersion.get())

        // App's successful migration callback runs without creating an activity.
        upgrade.recordReleaseMigrationSuccess()
        lastAppVersion.set(790)

        val relaunched = startup(preferences, previous = lastAppVersion.get())
        val pending = requireNotNull(relaunched.releaseNotice())
        assertEquals(StartupChangelog.Notice.RELEASE, pending)
        relaunched.acknowledgeKomikkuChangelog(pending)
        assertNull(startup(preferences, previous = lastAppVersion.get()).releaseNotice())
    }

    @Test
    fun `release failures leave the upstream notice pending across relaunch before the KMK notice`() = runBlocking {
        val preferences = FakePreferenceStore()
        val upgrade = startup(preferences, previous = 789)
        val notice = requireNotNull(upgrade.releaseNotice(didMigration = true))
        val prompt = StartupChangelogPrompt { upgrade.acknowledgeKomikkuChangelog(notice) }
        val exception = IllegalStateException("fetch failed")

        val failure = runCatching {
            prompt.open(fetch = { throw exception }, navigate = { _: String -> error("unexpected navigation") }) {}
        }
        assertSame(exception, failure.exceptionOrNull())
        assertEquals(StartupChangelogPrompt.State.PENDING, prompt.state.value)

        var unavailable = 0
        prompt.open(fetch = { null }, navigate = { _: String -> error("unexpected navigation") }) { unavailable++ }
        assertEquals(1, unavailable)
        assertEquals(StartupChangelogPrompt.State.PENDING, prompt.state.value)
        assertFalse(
            KmkRecsWhatsNewPolicy.shouldShowKmkDialog(
                komikkuChangelogShowing = prompt.state.value != StartupChangelogPrompt.State.CLOSED,
                hasUnseenKmkChangelog = upgrade.hasUnseenKmkChangelog(),
            ),
        )

        val relaunch = startup(preferences, previous = 790)
        val pending = requireNotNull(relaunch.releaseNotice())
        val retry = StartupChangelogPrompt { relaunch.acknowledgeKomikkuChangelog(pending) }
        retry.open(fetch = { "notes" }, navigate = { it == "notes" }) { error("unexpected failure") }

        assertEquals(StartupChangelogPrompt.State.CLOSED, retry.state.value)
        assertNull(startup(preferences, previous = 790).releaseNotice())
        assertTrue(
            KmkRecsWhatsNewPolicy.shouldShowKmkDialog(
                komikkuChangelogShowing = retry.state.value != StartupChangelogPrompt.State.CLOSED,
                hasUnseenKmkChangelog = relaunch.hasUnseenKmkChangelog(),
            ),
        )
    }

    @Test
    fun `dismissal during loading consumes the notice once and ignores the late response`() = runBlocking {
        val preferences = FakePreferenceStore()
        val upgrade = startup(preferences, previous = 789)
        val notice = requireNotNull(upgrade.releaseNotice(didMigration = true))
        var acknowledgements = 0
        val prompt = StartupChangelogPrompt {
            acknowledgements++
            upgrade.acknowledgeKomikkuChangelog(notice)
        }
        val notes = CompletableDeferred<String>()
        val opening = launch(start = CoroutineStart.UNDISPATCHED) {
            prompt.open(fetch = { notes.await() }, navigate = { error("dismissed result navigated") }) {}
        }
        assertEquals(StartupChangelogPrompt.State.LOADING, prompt.state.value)
        prompt.open(fetch = { error("duplicate fetch") }, navigate = { _: String -> false }) {}
        prompt.dismiss()
        prompt.dismiss()
        notes.complete("late")
        opening.join()

        assertEquals(1, acknowledgements)
        assertEquals(StartupChangelogPrompt.State.CLOSED, prompt.state.value)
        assertNull(startup(preferences, previous = 790).releaseNotice())
    }

    @Test
    fun `cancelled preview fetch can be retried on relaunch and dismissed normally`() = runBlocking {
        val preferences = FakePreferenceStore()
        val upgrade = startup(preferences, previous = 789)
        val notice = requireNotNull(upgrade.previewNotice())
        val prompt = StartupChangelogPrompt { upgrade.acknowledgeKomikkuChangelog(notice) }
        val response = CompletableDeferred<String>()
        val opening = launch(start = CoroutineStart.UNDISPATCHED) {
            prompt.open(fetch = { response.await() }, navigate = { error("cancelled result navigated") }) {}
        }
        opening.cancelAndJoin()

        assertEquals(StartupChangelogPrompt.State.PENDING, prompt.state.value)
        val relaunch = startup(preferences, previous = 790)
        val pending = requireNotNull(relaunch.previewNotice())
        StartupChangelogPrompt { relaunch.acknowledgeKomikkuChangelog(pending) }.dismiss()
        assertNull(startup(preferences, previous = 790).previewNotice())
        assertTrue(relaunch.hasUnseenKmkChangelog())
    }

    private fun startup(
        preferences: FakePreferenceStore,
        previous: Int,
        version: Int = 790,
        preview: Int = 100,
    ) = StartupChangelog(
        preferences,
        previousAppVersion = previous,
        currentAppVersion = version,
        currentPreviewVersion = preview,
        currentKmkVersion = version,
    )

    private fun StartupChangelog.releaseNotice(didMigration: Boolean = false) =
        pendingKomikkuChangelog(isRelease = true, isPreview = false, didMigration = didMigration)

    private fun StartupChangelog.previewNotice() =
        pendingKomikkuChangelog(isRelease = false, isPreview = true, didMigration = false)
}

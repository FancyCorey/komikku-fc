package eu.kanade.tachiyomi.ui.main

import eu.kanade.presentation.more.settings.screen.about.KmkRecsWhatsNewPolicy
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

internal class StartupChangelog(
    preferenceStore: PreferenceStore,
    previousAppVersion: Int,
    private val currentAppVersion: Int,
    private val currentPreviewVersion: Int,
    private val currentKmkVersion: Int,
) {
    private val isFreshInstall = previousAppVersion == 0
    private val releaseUpgradeFrom: Int
    private var releaseMigrationRecorded = false
    private val pendingReleaseVersion = preferenceStore.getInt(Preference.appStateKey("pending_release_changelog_version"))
    private val previewLastVersion = preferenceStore.getInt(Preference.appStateKey("preview_last_version_code"))
    private val kmkLastSeenVersion = preferenceStore.getInt(Preference.appStateKey("kmk_recs_last_seen_version_code"))

    init {
        val firstAppVersion = preferenceStore.getInt(Preference.appStateKey("first_installed_app_version"))
        if (isFreshInstall) {
            // A later build can retry initial migrations while the previous app version is still zero.
            // Keep any baseline already established by the first build.
            if (!firstAppVersion.isSet()) firstAppVersion.set(currentAppVersion)
            if (!previewLastVersion.isSet()) previewLastVersion.set(currentPreviewVersion)
            if (!kmkLastSeenVersion.isSet()) kmkLastSeenVersion.set(currentKmkVersion)
        }
        releaseUpgradeFrom = if (isFreshInstall) firstAppVersion.get() else previousAppVersion
    }

    enum class Notice { RELEASE, PREVIEW }

    @Synchronized
    fun recordReleaseMigrationSuccess() {
        // The activity can observe migration success before the completion callback runs.
        // Register once so a late callback cannot requeue an acknowledged notice.
        if (releaseMigrationRecorded || releaseUpgradeFrom !in 1 until currentAppVersion) return
        pendingReleaseVersion.set(currentAppVersion)
        releaseMigrationRecorded = true
    }

    fun pendingKomikkuChangelog(isRelease: Boolean, isPreview: Boolean, didMigration: Boolean): Notice? {
        if (isRelease) {
            if (didMigration) recordReleaseMigrationSuccess()
            if (pendingReleaseVersion.get() == currentAppVersion) return Notice.RELEASE
        }
        if (!isFreshInstall && isPreview && currentPreviewVersion > previewLastVersion.get()) return Notice.PREVIEW
        return null
    }

    fun acknowledgeKomikkuChangelog(notice: Notice) {
        when (notice) {
            Notice.RELEASE -> pendingReleaseVersion.delete()
            Notice.PREVIEW -> previewLastVersion.set(currentPreviewVersion)
        }
    }

    fun hasUnseenKmkChangelog(): Boolean =
        !isFreshInstall && KmkRecsWhatsNewPolicy.hasUnseenChangelog(currentKmkVersion, kmkLastSeenVersion.get())

    fun acknowledgeKmkChangelog() {
        kmkLastSeenVersion.set(KmkRecsWhatsNewPolicy.seenVersionCodeOnAcknowledge(currentKmkVersion))
    }
}

internal class StartupChangelogPrompt(private val acknowledge: () -> Unit) {

    enum class State { PENDING, LOADING, CLOSED }

    private val mutableState = MutableStateFlow(State.PENDING)
    val state = mutableState.asStateFlow()

    fun dismiss() {
        if (mutableState.value == State.CLOSED) return
        acknowledge()
        mutableState.value = State.CLOSED
    }

    suspend fun <T : Any> open(
        fetch: suspend () -> T?,
        navigate: (T) -> Boolean,
        onUnavailable: () -> Unit,
    ) {
        if (!mutableState.compareAndSet(State.PENDING, State.LOADING)) return
        try {
            val notes = fetch()
            currentCoroutineContext().ensureActive()
            if (mutableState.value == State.LOADING) {
                if (notes != null && navigate(notes)) dismiss() else onUnavailable()
            }
        } finally {
            mutableState.compareAndSet(State.LOADING, State.PENDING)
        }
    }
}

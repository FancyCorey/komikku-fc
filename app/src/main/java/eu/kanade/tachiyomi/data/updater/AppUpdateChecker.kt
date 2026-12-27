package eu.kanade.tachiyomi.data.updater

import android.content.Context
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.util.system.isFossBuildType
import eu.kanade.tachiyomi.util.system.isPreviewBuildType
import exh.recs.KmkRecsReleaseNotes
import exh.source.ExhPreferences
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.release.interactor.GetApplicationRelease
import tachiyomi.domain.release.model.Release
import tachiyomi.domain.release.service.AppUpdatePolicy
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

class AppUpdateChecker(
    // KMK -->
    private val peekIntoPreview: Boolean = false,
    // KMK <--
) {

    private val getApplicationRelease: GetApplicationRelease by injectLazy()

    // KMK -->
    private val exhPreferences by lazy { Injekt.get<ExhPreferences>() }
    // KMK <--

    suspend fun checkForUpdate(
        context: Context,
        forceCheck: Boolean = false,
        // KMK -->
        autoUpdate: Boolean = AppUpdatePolicy.DISABLE_AUTO_DOWNLOAD !in exhPreferences.appShouldAutoUpdate.get(),
        // KMK <--
    ): GetApplicationRelease.Result {
        return withIOContext {
            val result = getApplicationRelease.await(
                GetApplicationRelease.Arguments(
                    isFoss = isFossBuildType,
                    isPreview = isPreviewBuildType || peekIntoPreview,
                    commitCount = BuildConfig.COMMIT_COUNT.toInt(),
                    versionName = getUpdateVersionName(),
                    repository = getGithubRepo(peekIntoPreview),
                    forceCheck = forceCheck,
                    // KMK -->
                    // "What's coming" lists all upcoming changes, real updates go one version at a time
                    peek = peekIntoPreview,
                    skippedVersion = exhPreferences.skippedAppVersion.get().ifEmpty { null },
                    // KMK <--
                ),
            )

            // KMK -->
            if (!peekIntoPreview) {
                // KMK <--
                when (result) {
                    is GetApplicationRelease.Result.NewUpdate -> {
                        // KMK -->
                        AppUpdateNotifier.releasePageUrl = result.release.releaseLink
                        // KMK <--
                        AppUpdateNotifier(context).promptUpdate(result.release)
                    }

                    else -> {}
                }

                // KMK -->
                if (autoUpdate && result is GetApplicationRelease.Result.NewUpdate) {
                    AppUpdateDownloadJob.start(
                        context = context,
                        url = result.release.downloadLink,
                        title = result.release.version,
                        scheduled = true,
                    )
                }
                // KMK <--
            }

            result
        }
    }

    // KMK -->
    suspend fun getReleaseNotes(): GetApplicationRelease.Result {
        return withIOContext {
            getApplicationRelease.awaitReleaseNotes(
                GetApplicationRelease.Arguments(
                    isFoss = isFossBuildType,
                    isPreview = isPreviewBuildType || peekIntoPreview,
                    commitCount = BuildConfig.COMMIT_COUNT.toInt(),
                    versionName = getUpdateVersionName(),
                    repository = getGithubRepo(peekIntoPreview),
                ),
            )
        }
    }

    /**
     * v0.8.25: the original Komikku project's published releases, for the About page's Original Komikku section. Read-only:
     * update checks, downloads and the release channel stay on [getGithubRepo].
     */
    suspend fun getOriginalKomikkuReleases(): List<Release> {
        return withIOContext {
            getApplicationRelease.awaitReleaseList(
                GetApplicationRelease.Arguments(
                    isFoss = isFossBuildType,
                    isPreview = false,
                    commitCount = BuildConfig.COMMIT_COUNT.toInt(),
                    versionName = getUpdateVersionName(),
                    repository = ORIGINAL_KOMIKKU_REPOSITORY,
                ),
            )
        }
    }
    // KMK <--
}

val GITHUB_REPO: String by lazy { getGithubRepo() }

// KMK v0.8.25: the project Komikku FC is based on; only its release notes and links are shown, never its updates
const val ORIGINAL_KOMIKKU_REPOSITORY = "komikku-app/komikku"

fun getGithubRepo(peekIntoPreview: Boolean = false): String = "FancyCorey/komikku-fc"

fun getUpdateVersionName(): String = KmkRecsReleaseNotes.VERSION_NAME.removePrefix("KMK-Recs ")

val RELEASE_TAG: String by lazy { getReleaseTag() }

fun getReleaseTag(peekIntoPreview: Boolean = false): String =
    if (isPreviewBuildType || peekIntoPreview) {
        "r${BuildConfig.COMMIT_COUNT}"
    } else {
        getUpdateVersionName()
    }

val RELEASE_URL = "https://github.com/$GITHUB_REPO/releases/tag/$RELEASE_TAG"

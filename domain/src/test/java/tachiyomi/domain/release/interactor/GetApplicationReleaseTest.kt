package tachiyomi.domain.release.interactor

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.release.model.Release
import tachiyomi.domain.release.service.ReleaseService

class GetApplicationReleaseTest {

    @Test
    fun `v093 fixes are offered in order before the next feature release`() {
        fun parsed(tag: String) = requireNotNull(parseReleaseVersion(false, tag, allowDebugSuffix = false))
        (parsed("v0.9.3") < parsed("v0.9.3-fix1")) shouldBe true
        (parsed("v0.9.3-fix1") < parsed("v0.9.3-fix2")) shouldBe true
        (parsed("v0.9.3-fix2") < parsed("v0.9.4")) shouldBe true
    }

    @Test
    fun `fork release comparison accepts only newer compatible tags`() = runTest {
        val cases = listOf(
            "v0.8.23" to true,
            "v0.8.22-fix1" to true,
            "v0.8.22" to false,
            "v0.8.21" to false,
            "v0.8" to false,
            "v0.8.22.0" to false,
            "r999999" to false,
            "latest" to false,
            "v1.14.2-fc-bridge" to false,
            "fc-bridge-v1.14.2" to false,
            "v999999999999999999999.1" to false,
        )
        for ((tag, shouldUpdate) in cases) {
            val release = Release(tag, "Notes", "https://example.com/release", "https://example.com/app.apk")
            coEvery { releaseService.releaseNotes(any()) } returns listOf(release)
            val result = getApplicationRelease.await(
                GetApplicationRelease.Arguments(false, false, 0, "v0.8.22", "FancyCorey/komikku-KMK", true),
            )
            (result is GetApplicationRelease.Result.NewUpdate) shouldBe shouldUpdate
        }
    }

    @Test
    fun `a skipped version is not offered again, but a later one is, and a check by hand shows both`() = runTest {
        fun release(tag: String) = Release(tag, "Notes", "link", "apk")
        suspend fun offered(vararg tags: String, forceCheck: Boolean = false): String? {
            coEvery { releaseService.releaseNotes(any()) } returns tags.map(::release)
            val arguments = GetApplicationRelease.Arguments(
                isFoss = false,
                isPreview = false,
                commitCount = 0,
                versionName = "v0.8.22",
                repository = "FancyCorey/komikku-KMK",
                forceCheck = forceCheck,
                skippedVersion = "v0.8.23",
            )
            return (getApplicationRelease.await(arguments) as? GetApplicationRelease.Result.NewUpdate)?.release?.version
        }
        offered("v0.8.23") shouldBe null
        offered("v0.8.23", "v0.8.22-fix1") shouldBe null
        offered("v0.8.23", "v0.8.24") shouldBe "v0.8.24"
        offered("v0.8.23", forceCheck = true) shouldBe "v0.8.23"
    }

    @Test
    fun `draft and prerelease builds are not offered to stable users`() = runTest {
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            Release("v0.8.24", "Draft", "link", "apk", draft = true),
            Release("v0.8.23", "Preview", "link", "apk", preRelease = true),
        )
        getApplicationRelease.await(
            GetApplicationRelease.Arguments(false, false, 0, "v0.8.22", "FancyCorey/komikku-KMK", true),
        ) shouldBe GetApplicationRelease.Result.NoNewUpdate
    }

    @Test
    fun `preview checks skip stable and malformed tags without crashing`() = runTest {
        val releases = listOf(
            Release("v0.8.23", "Stable", "link", "apk"),
            Release("r99999999999999999999", "Malformed", "link", "apk"),
            Release("r2000", "Preview", "link", "apk"),
        )
        coEvery { releaseService.releaseNotes(any()) } returns releases
        val result = getApplicationRelease.await(
            GetApplicationRelease.Arguments(false, true, 1000, "", "FancyCorey/komikku-KMK", true),
        )
        (result as GetApplicationRelease.Result.NewUpdate).release.version shouldBe "r2000"
    }

    @Test
    fun `legacy bridge reaches old public clients without masking future fork updates`() = runTest {
        val bridgeTag = "v1.14.2-fc-bridge"
        LegacyStableReleaseComparator.isNewVersion(false, 0, "1.14.1", "v0.8.22") shouldBe false
        for (oldVersion in listOf("1.12.0", "1.13.0", "1.14.0", "1.14.1")) {
            LegacyStableReleaseComparator.isNewVersion(false, 0, oldVersion, bridgeTag) shouldBe true
        }

        val bridge = Release(bridgeTag, "Compatibility", "bridge", "same-signed-apk")
        val current = Release("v0.8.23", "Current", "current", "same-signed-apk")
        coEvery { releaseService.releaseNotes(any()) } returns listOf(bridge, current)
        val arguments = GetApplicationRelease.Arguments(false, false, 0, "v0.8.23", "FancyCorey/komikku-fc", true)
        getApplicationRelease.await(arguments) shouldBe GetApplicationRelease.Result.NoNewUpdate

        val future = Release("v0.8.24", "Future", "future", "future-apk")
        for (releases in listOf(listOf(bridge, future, current), listOf(future, bridge, current))) {
            coEvery { releaseService.releaseNotes(any()) } returns releases
            (getApplicationRelease.await(arguments) as GetApplicationRelease.Result.NewUpdate).release.version shouldBe "v0.8.24"
        }
    }

    private lateinit var getApplicationRelease: GetApplicationRelease
    private lateinit var releaseService: ReleaseService

    @BeforeEach
    fun beforeEach() {
        releaseService = mockk()

        getApplicationRelease = GetApplicationRelease(releaseService)
    }

    @Test
    fun `When has update but is preview expect new update`() = runTest {
        val releases = listOf(
            Release(
                "r2000",
                "info",
                "http://example.com/release_link",
                "http://example.com/release_link.apk",
            ),
        )

        coEvery { releaseService.releaseNotes(any()) } returns releases

        val result = getApplicationRelease.await(
            GetApplicationRelease.Arguments(
                isFoss = false,
                isPreview = true,
                commitCount = 1000,
                versionName = "",
                repository = "test",
            ),
        )

        // KMK: Don't cast, will throw exception if the result is different from expected
        result shouldBe GetApplicationRelease.Result.NewUpdate(releases.getLatest()!!)
    }

    @Test
    fun `When has update expect new update`() = runTest {
        val releases =
            listOf(
                Release(
                    "v2.0.0",
                    "info",
                    "http://example.com/release_link",
                    "http://example.com/release_link.apk",
                ),
            )

        coEvery { releaseService.releaseNotes(any()) } returns releases

        val result = getApplicationRelease.await(
            GetApplicationRelease.Arguments(
                isFoss = false,
                isPreview = false,
                commitCount = 0,
                versionName = "v1.0.0",
                repository = "test",
            ),
        )

        // KMK: Don't cast, will throw exception if the result is different from expected
        result shouldBe GetApplicationRelease.Result.NewUpdate(releases.getLatest()!!)
    }

    @Test
    fun `When has no update expect no new update`() = runTest {
        val releases = listOf(
            Release(
                "v1.0.0",
                "info",
                "http://example.com/release_link",
                "http://example.com/release_link.apk",
            ),
        )

        coEvery { releaseService.releaseNotes(any()) } returns releases

        val result = getApplicationRelease.await(
            GetApplicationRelease.Arguments(
                isFoss = false,
                isPreview = false,
                commitCount = 0,
                versionName = "v2.0.0",
                repository = "test",
            ),
        )

        result shouldBe GetApplicationRelease.Result.NoNewUpdate
    }

    // KMK -->
    private fun release(version: String, preRelease: Boolean = false) = Release(
        version = version,
        info = "info $version",
        releaseLink = "http://example.com/$version",
        downloadLink = "http://example.com/$version.apk",
        preRelease = preRelease,
    )

    private fun stableArguments(
        versionName: String,
        commitCount: Int = 0,
        peek: Boolean = false,
    ) = GetApplicationRelease.Arguments(
        isFoss = false,
        isPreview = false,
        commitCount = commitCount,
        versionName = versionName,
        repository = "test",
        peek = peek,
    )

    private fun previewArguments(commitCount: Int) = GetApplicationRelease.Arguments(
        isFoss = false,
        isPreview = true,
        commitCount = commitCount,
        versionName = "",
        repository = "test",
    )

    @Test
    fun `When checking again right away expect another check`() = runTest {
        val next = release("v1.1.0")
        coEvery { releaseService.releaseNotes(any()) } returns listOf(next)

        getApplicationRelease.await(stableArguments("v1.0.0"))
        val result = getApplicationRelease.await(stableArguments("v1.0.0"))

        coVerify(exactly = 2) { releaseService.releaseNotes(any()) }
        result shouldBe GetApplicationRelease.Result.NewUpdate(listOf(next).getLatest()!!)
    }

    @Test
    fun `When several stable updates expect the smallest newer version only`() = runTest {
        val next = release("v1.1.0")
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            release("v1.3.0"),
            next,
            release("v1.2.0"),
            release("v0.9.0"),
        )

        val result = getApplicationRelease.await(stableArguments("v1.0.0"))

        result shouldBe GetApplicationRelease.Result.NewUpdate(listOf(next).getLatest()!!)
        val info = (result as GetApplicationRelease.Result.NewUpdate).release.info
        info shouldContain "info v1.1.0"
        info shouldNotContain "v1.2.0"
        info shouldNotContain "v1.3.0"
    }

    @Test
    fun `When several preview updates expect the smallest newer commit count only`() = runTest {
        val next = release("r1050")
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            release("r1200"),
            next,
            release("r1100"),
            release("r900"),
        )

        val result = getApplicationRelease.await(previewArguments(commitCount = 1000))

        result shouldBe GetApplicationRelease.Result.NewUpdate(listOf(next).getLatest()!!)
    }

    @Test
    fun `When installed version is older than all fetched releases expect the oldest one`() = runTest {
        val oldest = release("v2.0.0")
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            release("v2.3.0"),
            release("v2.2.0"),
            release("v2.1.0"),
            oldest,
        )

        val result = getApplicationRelease.await(stableArguments("v1.0.0"))

        result shouldBe GetApplicationRelease.Result.NewUpdate(listOf(oldest).getLatest()!!)
    }

    @Test
    fun `When latest release is the installed version expect no new update`() = runTest {
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            release("v1.2.0"),
            release("v1.1.0"),
        )

        val result = getApplicationRelease.await(stableArguments("v1.2.0"))

        result shouldBe GetApplicationRelease.Result.NoNewUpdate
    }

    @Test
    fun `When comparing stable versions expect numbers not text`() = runTest {
        val next = release("v1.10.0")
        coEvery { releaseService.releaseNotes(any()) } returns listOf(next, release("v1.8.0"))

        val result = getApplicationRelease.await(stableArguments("v1.9.0"))

        result shouldBe GetApplicationRelease.Result.NewUpdate(listOf(next).getLatest()!!)
    }

    @Test
    fun `When versions differ only by trailing zero expect no new update`() = runTest {
        coEvery { releaseService.releaseNotes(any()) } returns listOf(release("v1.2"))

        val result = getApplicationRelease.await(stableArguments("1.2.0"))

        result shouldBe GetApplicationRelease.Result.NoNewUpdate
    }

    @Test
    fun `When smaller pre-release or unparseable tag expect them skipped`() = runTest {
        val next = release("v1.2.0")
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            release("v1.3.0"),
            next,
            release("v1.1.0", preRelease = true),
            release("nightly"),
            release("v1.x.0"),
        )

        val result = getApplicationRelease.await(stableArguments("v1.0.0"))

        result shouldBe GetApplicationRelease.Result.NewUpdate(listOf(next).getLatest()!!)
    }

    @Test
    fun `When a preview release tag is not a commit count expect it skipped`() = runTest {
        val next = release("r2000")
        coEvery { releaseService.releaseNotes(any()) } returns listOf(release("r12.4"), next)

        val result = getApplicationRelease.await(previewArguments(commitCount = 1000))

        result shouldBe GetApplicationRelease.Result.NewUpdate(listOf(next).getLatest()!!)
    }

    @Test
    fun `When a release tag has fewer parts and is older expect no new update`() = runTest {
        coEvery { releaseService.releaseNotes(any()) } returns listOf(release("v1.0"))

        val result = getApplicationRelease.await(stableArguments("v1.0.1"))

        result shouldBe GetApplicationRelease.Result.NoNewUpdate
    }

    @Test
    fun `When peeking expect all newer versions combined`() = runTest {
        val newer = listOf(release("v1.2.0"), release("v1.1.0"))
        coEvery { releaseService.releaseNotes(any()) } returns newer + release("v1.0.0")

        val result = getApplicationRelease.await(stableArguments("v1.0.0", peek = true))

        result shouldBe GetApplicationRelease.Result.NewUpdate(newer.getLatest()!!)
    }

    @Test
    fun `When peeking finds nothing newer expect no new update`() = runTest {
        coEvery { releaseService.releaseNotes(any()) } returns listOf(release("v1.0.0"))

        val result = getApplicationRelease.await(stableArguments("v1.0.0", peek = true))

        result shouldBe GetApplicationRelease.Result.NoNewUpdate
    }

    @Test
    fun `When getting release notes expect only installed and older versions`() = runTest {
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            release("v1.3.0"),
            release("v1.2.0"),
            release("v1.1.0"),
            release("v1.0.0"),
        )

        val result = getApplicationRelease.awaitReleaseNotes(stableArguments("v1.1.0"))

        result.shouldBeInstanceOf<GetApplicationRelease.Result.NewUpdate>()
        result.release.version shouldBe "v1.1.0"
        result.release.info shouldContain "## v1.1.0"
        result.release.info shouldContain "## v1.0.0"
        result.release.info shouldNotContain "v1.2.0"
        result.release.info shouldNotContain "v1.3.0"
    }

    @Test
    fun `When getting preview release notes expect only installed and older versions`() = runTest {
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            release("r1200"),
            release("r1100"),
            release("r1000"),
        )

        val result = getApplicationRelease.awaitReleaseNotes(previewArguments(commitCount = 1100))

        result.shouldBeInstanceOf<GetApplicationRelease.Result.NewUpdate>()
        result.release.version shouldBe "r1100"
        result.release.info shouldNotContain "r1200"
    }

    @Test
    fun `When getting release notes older than every fetched release expect no notes`() = runTest {
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            release("r1200"),
            release("r1100"),
        )

        val result = getApplicationRelease.awaitReleaseNotes(previewArguments(commitCount = 900))

        result shouldBe GetApplicationRelease.Result.NoNewUpdate
    }

    @Test
    fun `When installed version name can't be parsed expect an error`() = runTest {
        coEvery { releaseService.releaseNotes(any()) } returns listOf(release("v1.1.0"))

        val error = shouldThrow<IllegalStateException> {
            getApplicationRelease.await(stableArguments("dev"))
        }

        error.message shouldContain "dev"
        coVerify(exactly = 0) { releaseService.releaseNotes(any()) }
    }

    @Test
    fun `When installed version name can't be parsed expect all release notes`() = runTest {
        val releases = listOf(release("v1.2.0"), release("v1.1.0"))
        coEvery { releaseService.releaseNotes(any()) } returns releases

        val result = getApplicationRelease.awaitReleaseNotes(stableArguments("dev"))

        result shouldBe GetApplicationRelease.Result.NewUpdate(releases.getLatest()!!)
    }

    @Test
    fun `When a backport was published last expect release notes in version order`() = runTest {
        // GitHub lists releases by publish date: v1.13.5 was published after v1.14.0
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            release("v1.13.5"),
            release("v1.14.0"),
            release("v1.13.4"),
        )

        val result = getApplicationRelease.awaitReleaseNotes(stableArguments("v1.14.0"))

        result shouldBe GetApplicationRelease.Result.NewUpdate(
            listOf(release("v1.14.0"), release("v1.13.5"), release("v1.13.4")).getLatest()!!,
        )
    }

    @Test
    fun `When peeking at releases published out of order expect version order`() = runTest {
        coEvery { releaseService.releaseNotes(any()) } returns listOf(
            release("r1100"),
            release("r1200"),
            release("r900"),
        )

        val result = getApplicationRelease.await(
            previewArguments(commitCount = 1000).copy(forceCheck = true, peek = true),
        )

        result shouldBe GetApplicationRelease.Result.NewUpdate(
            listOf(release("r1200"), release("r1100")).getLatest()!!,
        )
    }

    @Test
    fun `When sorting releases by version expect unparseable ones last`() {
        val sorted = listOf(release("nightly"), release("v1.2.0"), release("v1.10.0"), release("v1.9"))
            .map { it to parseReleaseVersion(isPreview = false, versionTag = it.version) }
            .sortedByVersionDescending()

        sorted.map { it.version } shouldBe listOf("v1.10.0", "v1.9", "v1.2.0", "nightly")
    }

    @Test
    fun `When parsing versions expect prefixes and debug suffix ignored`() {
        parseReleaseVersion(isPreview = false, versionTag = "v1.14.2")?.parts shouldBe listOf(1, 14, 2)
        parseReleaseVersion(isPreview = false, versionTag = "1.14.2-1234")?.parts shouldBe listOf(1, 14, 2)
        parseReleaseVersion(isPreview = true, versionTag = "r1234")?.parts shouldBe listOf(1234)
        parseReleaseVersion(isPreview = true, versionTag = "v1.2.3") shouldBe null
        parseReleaseVersion(isPreview = false, versionTag = "nightly") shouldBe null

        compareReleaseVersions(listOf(1, 2), listOf(1, 2, 0)) shouldBe 0
        (compareReleaseVersions(listOf(1, 10), listOf(1, 9, 9)) > 0) shouldBe true
        (compareReleaseVersions(listOf(1), listOf(1, 0, 1)) < 0) shouldBe true
    }
    // KMK <--
}

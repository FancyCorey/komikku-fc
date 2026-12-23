package exh.recs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.security.MessageDigest

class KmkReleaseNativeToolchainSourceTest {

    @Test
    fun `Android plugin classpath provides Kotlin 2_4 compatible R8`() {
        val settings = File("../settings.gradle.kts").readText()
        assertFalse(settings.contains("classpath(\"com.android.tools:r8:"))
        val appBuild = File("../app/build.gradle.kts").readText()
        assertTrue(appBuild.contains("com.android.tools.r8.Version.getVersionString()"))
        assertTrue(appBuild.contains("GradleVersion.version(\"9.1.29\")"))
        assertTrue(appBuild.contains(">= minimum"))
        assertTrue(appBuild.contains("dependsOn(verifyAndroidCompiler)"))
        val kotlinCatalog = File("../gradle/libs.versions.toml").readText()
        assertTrue(kotlinCatalog.contains("kotlin-gradle = \"2.4.20\""))
    }

    @Test
    fun `release tests and public assembly use separate serial compiler lanes`() {
        val workflow = File("../.github/workflows/build_release.yml").readText()
        val testCommand = workflow.lineSequence().first { "./gradlew spotlessCheck" in it }

        assertFalse(testCommand.contains("assembleKmkPublicTest"))
        assertTrue(testCommand.contains(":domain:testDebugUnitTest :data:testDebugUnitTest"))
        assertTrue(testCommand.contains("--max-workers=1 --no-parallel"))
        assertTrue(workflow.contains("gradle_args=(:app:assembleKmkPublicTest -Penable-updater"))
        assertTrue(workflow.contains("-Pkmk.releaseVersionCode=${'$'}{{ steps.identity.outputs.version_code }}"))
        assertTrue(workflow.contains("release_dir=\"app/build/outputs/apk/kmkPublicTest\""))
        assertTrue(workflow.contains("app-${'$'}{artifact}-kmkPublicTest.apk"))
    }

    @Test
    fun `release assembly takes both public tracker IDs from repository variables`() {
        val workflow = File("../.github/workflows/build_release.yml").readText()
        val assembly = workflow.substringAfter("Format, test, and build release").substringBefore("Verify signing secrets")
        for (service in listOf("mangabaka", "comick")) {
            val key = "KMK_${service.uppercase()}_CLIENT_ID"
            assertTrue(assembly.contains("$key: ${'$'}{{ vars.$key }}"))
            assertTrue(assembly.contains("-Pkmk.$service.clientId=${'$'}$key"))
        }
    }

    @Test
    fun `release workflow requires upgrade continuity before creating a draft`() {
        val workflow = File("../.github/workflows/build_release.yml").readText()
        val identityStart = workflow.indexOf("id: identity")
        val identityEnd = workflow.indexOf("name: Verify upgrade continuity with the published release")
        val continuity = workflow.indexOf("name: Verify upgrade continuity with the published release")
        val signing = workflow.indexOf("name: Sign release APKs")
        val draft = workflow.indexOf("name: Create draft release")

        assertTrue(identityStart >= 0 && identityEnd > identityStart)
        val identityStep = workflow.substring(identityStart, identityEnd)
        assertTrue(identityStep.contains("GH_TOKEN: ${'$'}{{ github.token }}"))
        assertTrue(continuity >= 0 && continuity < signing && signing < draft)
        assertTrue(workflow.contains("releases/latest --jq '.tag_name'"))
        assertTrue(workflow.contains("test \"${'$'}{VERSION_CODE}\" -gt \"${'$'}{previous_code}\""))
        assertTrue(workflow.contains("test \"${'$'}{certificate_fingerprint}\" = \"${'$'}{PREVIOUS_CERTIFICATE_SHA256}\""))
        assertTrue(workflow.contains("--argjson version_code \"${'$'}{VERSION_CODE}\""))
        assertTrue(workflow.contains("^v[0-9]+\\.[0-9]+\\.[0-9]+(\\.[0-9]+|-fix[0-9]+|-fc-bridge)?${'$'}"))
        assertTrue(workflow.contains("a numeric fourth component"))
        assertTrue(workflow.contains("bridge_version=\"${'$'}{RELEASE_TAG%-fc-bridge}\""))
        assertTrue(workflow.contains("version_name=\"${'$'}{bridge_version#v}\""))
        assertTrue(workflow.contains("-Pkmk.releaseVersionName=${'$'}{bridge_version}"))
        assertTrue(workflow.contains("gh release download \"${'$'}{previous_tag}\" --repo FancyCorey/komikku-fc"))
        assertTrue(workflow.contains("version_code=\"${'$'}((previous_code + 1))\""))
        assertTrue(workflow.contains("-Pkmk.releaseVersionCode=${'$'}{{ steps.identity.outputs.version_code }}"))
        assertTrue(appBuildVersionOverride())
        assertTrue(
            workflow.contains(
                "sed -n 's/^private val defaultAndroidVersionName = \"\\([^\"]*\\)\"/\\1/p' app/build.gradle.kts",
            ),
        )
        val appBuild = File("../app/build.gradle.kts").readText()
        assertTrue(appBuild.contains("private val defaultAndroidVersionName = \"1.14.2\""))
        // The release code must be allowed to increase; the workflow above enforces predecessor continuity.
        val defaultVersionCode = appBuild.lineSequence()
            .single { it.startsWith("private val defaultAndroidVersionCode = ") }
            .substringAfter(" = ").trim().toInt()
        assertTrue(defaultVersionCode > 0)
        assertTrue(appBuild.contains("?: defaultAndroidVersionCode"))
        assertFalse(workflow.contains("sed -n 's/^[[:space:]]*versionName ="))
        assertTrue(workflow.contains("package: name='app.komikku.kmk'"))
        assertTrue(workflow.contains("test \"${'$'}{kmk_feature_version}\" = \"${'$'}{RELEASE_TAG}\""))
        assertFalse(workflow.contains("tag=\"${'$'}{{ steps.release.outputs.tag }}\""))
    }

    @Test
    fun `draft creation rechecks the built tag and refuses existing releases including drafts`() {
        val workflow = File("../.github/workflows/build_release.yml").readText()
        val upload = workflow.indexOf("name: Upload release build record")
        val verify = workflow.indexOf("name: Verify existing tag and refuse changes to a release")
        val create = workflow.indexOf("name: Create draft release")
        assertTrue(upload >= 0 && upload < verify && verify < create)

        val guard = workflow.substring(verify, create)
        assertTrue(guard.contains("RELEASE_COMMIT: ${'$'}{{ steps.identity.outputs.commit }}"))
        assertTrue(guard.contains("git ls-remote --exit-code origin"))
        assertTrue(guard.contains("peeled != \"\" ? peeled : tag"))
        assertTrue(guard.contains("if [[ \"${'$'}{remote_commit}\" != \"${'$'}{RELEASE_COMMIT}\" ]]; then"))
        assertTrue(guard.contains("gh api --paginate \"repos/${'$'}{GITHUB_REPOSITORY}/releases?per_page=100\""))
        assertTrue(guard.contains("grep -Fxq -- \"${'$'}{RELEASE_TAG}\" <<< \"${'$'}release_tags\""))

        val draft = workflow.substring(create)
        assertTrue(draft.contains("gh release create \"${'$'}RELEASE_TAG\""))
        assertTrue(draft.contains("--verify-tag --draft"))
        assertTrue(draft.contains("--notes-file \"${'$'}NOTES_FILE\""))
        assertTrue(draft.contains("NOTES_FILE: ${'$'}{{ steps.notes.outputs.path }}"))
        assertFalse(draft.contains("--target"))
        assertFalse(draft.contains("--clobber"))
    }

    @Test
    fun `tagged release body owns the installation and verification guidance`() {
        val workflow = File("../.github/workflows/build_release.yml").readText()
        val validate = workflow.substringAfter("name: Verify release notes for the tagged checkout")
            .substringBefore("name: Set up JDK")
        assertTrue(validate.contains("notes_file=\"docs/kmk/releases/${'$'}{RELEASE_TAG}.md\""))
        assertTrue(validate.contains("exit !(heading_ok && body_ok)"))
        val tag = KmkRecsReleaseNotes.VERSION_NAME.removePrefix("KMK-Recs ")
        val notes = File("../docs/kmk/releases/$tag.md").readLines()
        assertEquals("# Komikku FC $tag", notes.first())
        val body = notes.drop(1).joinToString("\n")
        for (marker in listOf("Android 8.0 (API 26)", "universal APK", "arm64-v8a", "armeabi-v7a", "x86", "x86_64")) {
            assertTrue(body.contains(marker), marker)
        }
        for (marker in listOf("SHA256SUMS.txt", "CERTIFICATE_SHA256.txt", "RELEASE_MANIFEST.json")) {
            assertTrue(body.contains(marker), marker)
        }
        assertTrue(body.contains("previous public release"))
    }

    @Test
    fun `release note helper uses the renamed public repository`() {
        val script = File("../.github/scripts/release_note_generate.sh").readText()

        assertTrue(script.contains("https://api.github.com/repos/FancyCorey/komikku-fc/compare/"))
        assertFalse(script.contains("FancyCorey/komikku-KMK"))
    }

    @Test
    fun `release workflow canonicalizes signing certificate fingerprints`() {
        val workflow = File("../.github/workflows/build_release.yml").readText()

        assertTrue(workflow.contains("gsub(\":\"; \"\") | ascii_downcase"))
        assertTrue(workflow.contains("tr -d ':' | tr '[:upper:]' '[:lower:]'"))
        assertTrue(workflow.contains("^[0-9a-f]{64}$"))
    }

    private fun appBuildVersionOverride(): Boolean {
        val appBuild = File("../app/build.gradle.kts").readText()
        return appBuild.contains("providers.gradleProperty(\"kmk.releaseVersionName\").orNull") &&
            appBuild.contains("providers.gradleProperty(\"kmk.releaseVersionCode\")")
    }

    @Test
    fun `every signed release APK has its package and version verified`() {
        val workflow = File("../.github/workflows/build_release.yml").readText()
        val signedApkLoop = workflow.substringAfter("for apk in Komikku-KMK-*.apk; do").substringBefore("done")

        assertTrue(signedApkLoop.contains("dump badging \"${'$'}{apk}\""))
        assertTrue(signedApkLoop.contains("package: name='app.komikku.kmk'"))
        assertTrue(signedApkLoop.contains("versionName='${'$'}{VERSION_NAME}'"))
        assertTrue(signedApkLoop.contains("versionCode='${'$'}{VERSION_CODE}'"))
    }

    @Test
    fun `release workflow installs the native configuration tool`() {
        val workflow = File("../.github/workflows/build_release.yml").readText()

        assertTrue(workflow.contains("name: Set up native build tools"))
        assertTrue(workflow.contains("sudo apt-get install --yes nasm"))
        assertTrue(workflow.contains("meson==1.12.0"))
        assertTrue(workflow.contains("meson/bin\" >> \"${'$'}GITHUB_PATH"))
        assertTrue(workflow.contains("nasm --version"))
    }

    @Test
    fun `dav1d uses the active Android CMake toolchain on every host`() {
        val source = File("../core/image-decoder/src/main/cpp/libheif/dav1d.cmake").readText()

        assertTrue(source.contains("${'$'}{CMAKE_C_COMPILER}"))
        assertTrue(source.contains("${'$'}{CMAKE_CXX_COMPILER}"))
        assertTrue(source.contains("${'$'}{CMAKE_SYSROOT}"))
        assertFalse(source.contains("prebuilt/windows-x86_64"))
        assertFalse(source.contains("/bin/clang.exe"))
    }

    @Test
    fun `release build carries its unavailable JitPack dependency`() {
        val appBuild = File("../app/build.gradle.kts").readText()
        val catalog = File("../gradle/libs.versions.toml").readText()
        val artifact = File("../app/libs/flexible-adapter-c8013533.aar")

        assertTrue(appBuild.contains("implementation(files(\"libs/flexible-adapter-c8013533.aar\"))"))
        assertFalse(catalog.contains("com.github.arkon.FlexibleAdapter"))
        assertTrue(artifact.isFile)
        assertEquals(
            "41929c785c249e0395faf89fd6bb253aafd65d44d88dbeaa46ecd9658d706cc4",
            MessageDigest.getInstance("SHA-256")
                .digest(artifact.readBytes())
                .joinToString("") { "%02x".format(it) },
        )
    }

    @Test
    fun `formatting excludes generated native build files`() {
        val lintConvention = File("../gradle/build-logic/src/main/kotlin/PluginSpotless.kt").readText()

        assertTrue(lintConvention.contains("target(\"src/**/*.xml\")"))
    }

    @Test
    fun `release properties do not enable services in the development variant`() {
        val appBuild = File("../app/build.gradle.kts").readText()
        val debugBlock = appBuild.substringAfter("val debug = getByName(\"debug\") {", missingDelimiterValue = "")
            .substringBefore("val release = getByName(\"release\") {", missingDelimiterValue = "")
        assertTrue(debugBlock.isNotBlank())

        assertTrue(debugBlock.contains("buildConfigField(\"boolean\", \"UPDATER_ENABLED\", \"false\")"))
        assertTrue(debugBlock.contains("buildConfigField(\"boolean\", \"GOOGLE_DRIVE_SYNC_ENABLED\", \"\$debugGoogleDriveEnabled\")"))
        assertTrue(debugBlock.contains("providers.gradleProperty(\"kmk.googleDrive.debug.enabled\").orNull == \"true\""))
        assertFalse(debugBlock.contains("Config.enableGoogleDriveSync"))
    }

    @Test
    fun `release enables Android Drive without bundling the old client file`() {
        val workflow = File("../.github/workflows/build_release.yml").readText()
        val prWorkflow = File("../.github/workflows/build_pull_request.yml").readText()
        val appBuild = File("../app/build.gradle.kts").readText()

        assertTrue(workflow.contains("-Penable-google-drive-sync"))
        assertTrue(workflow.contains("GOOGLE_DRIVE_ENABLED: ${'$'}{{ steps.google_drive.outputs.enabled }}"))
        assertTrue(workflow.contains("GoogleDriveAuthorizationPolicy.kt"))
        assertTrue(workflow.contains("assets/client_secrets.json"))
        assertFalse(workflow.contains("secrets.GOOGLE_CLIENT_SECRETS_JSON"))
        assertFalse(prWorkflow.contains("secrets.GOOGLE_CLIENT_SECRETS_JSON"))
        assertTrue(appBuild.contains("!client_secrets.json"))
    }

    @Test
    fun `the bundled Drive client file is never committed`() {
        val ignored = File("../.gitignore").readLines()

        assertTrue("/app/src/main/assets/client_secrets.json" in ignored)
    }

    @Test
    fun `locale configuration is generated during task execution`() {
        val generator = File("../gradle/build-logic/src/main/kotlin/mihon/gradle/tasks/GenerateLocalesConfigTask.kt").readText()

        val i18nBuild = File("../i18n/build.gradle.kts").readText()
        assertTrue(generator.contains("@get:InputFiles"))
        assertTrue(generator.contains("@get:OutputDirectory"))
        assertTrue(generator.contains("@TaskAction"))
        assertTrue(i18nBuild.contains("localeFiles.from("))
        assertTrue(i18nBuild.contains("addGeneratedSourceDirectory(task) { it.outputDir }"))
    }
}

import com.mikepenz.aboutlibraries.plugin.AboutLibrariesTask
import mihon.gradle.Config
import mihon.gradle.getBuildTime
import mihon.gradle.getLatestCommitCount
import mihon.gradle.getLatestCommitSha
import mihon.gradle.tasks.ReplaceShortcutsPlaceholderTask
import java.time.Instant

private val defaultAndroidVersionName = "1.14.2"
private val defaultAndroidVersionCode = 100

plugins {
    alias(mihonx.plugins.android.application)
    alias(mihonx.plugins.compose)
    alias(mihonx.plugins.spotless)

    kotlin("plugin.parcelize")

    alias(libs.plugins.aboutLibraries)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)

    id("com.github.ben-manes.versions")
}

if (Config.includeTelemetry) {
    pluginManager.apply {
        apply(libs.plugins.google.services.get().pluginId)
        apply(libs.plugins.firebase.crashlytics.get().pluginId)
    }
}

aboutLibraries {
    collect {
        configPath = file("aboutlibraries")
    }
    license {
        additionalLicenses.add("mpl_2_0")
    }
}

// Dependency resolution feeds the generated catalog, but the plugin marks that data internal.
// Track the selected variant's compile/runtime coordinates so dependency updates invalidate it.
tasks.withType<AboutLibrariesTask>()
    .matching { it.name.startsWith("prepareLibraryDefinitions") }
    .configureEach {
        inputs.property(
            "resolvedVariantDependencyCoordinates",
            project.providers.provider {
                val selectedVariant = variant.get()
                project.configurations
                    .filter { configuration ->
                        configuration.name == "${selectedVariant}CompileClasspath" ||
                            configuration.name == "${selectedVariant}RuntimeClasspath"
                    }
                    .flatMap { configuration ->
                        configuration.incoming.resolutionResult.allComponents.map { component ->
                            "${configuration.name}:${component.id.displayName}"
                        }
                    }
                    .distinct()
                    .sorted()
            },
        )
    }

fun buildConfigString(value: String): String =
    "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

fun configuredGoogleDriveValue(propertyName: String, fallback: String): String =
    buildConfigString(providers.gradleProperty(propertyName).orNull ?: fallback)

// Robolectric 4.16 coordinates for the test suite's API 30, 31, and 35.
val robolectricSdkVersions = listOf("11-robolectric-6757853-i7", "12-robolectric-7732740-i7", "15-robolectric-13954326-i7")
val robolectricSdkDir = layout.buildDirectory.dir("robolectric-sdks")
val prepareRobolectricSdks = tasks.register<Sync>("prepareRobolectricSdks") {
    // Each SDK is a different version of the same artifact, so resolve each independently.
    from(
        robolectricSdkVersions.map { version ->
            configurations.detachedConfiguration(dependencies.create("org.robolectric:android-all-instrumented:$version@jar"))
        },
    )
    into(robolectricSdkDir)
}

val supportedAbis = listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
val validationAbi = providers.gradleProperty("kmk.validation.abi").orNull
require(validationAbi == null || validationAbi in supportedAbis) {
    "kmk.validation.abi must be one of ${supportedAbis.joinToString()}"
}

// Instrumentation owns its expected-data implementation: the measured APK intentionally
// excludes fixture classes. Reuse these exact sources, never the mutating seeder.
val continuityFixtureTestSourceDir = layout.buildDirectory.dir("generated/continuityFixtureTestSources")
val continuityFixtureTestSources = tasks.register<Sync>("prepareContinuityFixtureTestSources") {
    from("src/debug/java") {
        include(
            "exh/perf/PerformanceFixtureGenerator.kt",
            "exh/perf/PerformanceFixtureSpec.kt",
            "exh/perf/PerformanceFixtureDataset.kt",
        )
    }
    into(continuityFixtureTestSourceDir)
}

android {
    namespace = "eu.kanade.tachiyomi"

    defaultConfig {
        applicationId = "app.komikku"

        versionCode = providers.gradleProperty("kmk.releaseVersionCode").orNull?.toInt()
            ?: defaultAndroidVersionCode // Feature versions are tracked in KmkRecsReleaseNotes.
        // A compatibility bridge may need the Android version expected by an older updater.
        // Ordinary builds keep the established application version unless the release workflow
        // supplies an explicit bridge version.
        versionName = providers.gradleProperty("kmk.releaseVersionName").orNull ?: defaultAndroidVersionName

        buildConfigField("String", "COMMIT_COUNT", "\"${getLatestCommitCount()}\"")
        buildConfigField("String", "COMMIT_SHA", "\"${getLatestCommitSha()}\"")
        // Keep ordinary configuration and host validation reproducible. Candidate builders may
        // provide one stable ISO-8601 timestamp for the whole assembly invocation.
        val buildTime = providers.gradleProperty("kmk.buildTime").orNull
            ?: getBuildTime(useLatestCommitTime = true)
        require(runCatching { Instant.parse(buildTime) }.isSuccess) {
            "kmk.buildTime must be an ISO-8601 UTC instant, for example 2026-09-07T12:00:00Z"
        }
        buildConfigField("String", "BUILD_TIME", buildConfigString(buildTime))
        buildConfigField("boolean", "TELEMETRY_INCLUDED", "${Config.includeTelemetry}")
        buildConfigField("boolean", "UPDATER_ENABLED", "${Config.enableUpdater}")
        buildConfigField("boolean", "GOOGLE_DRIVE_SYNC_ENABLED", "${Config.enableGoogleDriveSync}")
        buildConfigField("String", "GOOGLE_DRIVE_CLIENT_SECRETS_ASSET", buildConfigString("client_secrets.json"))
        buildConfigField("String", "GOOGLE_DRIVE_CLIENT_ID", buildConfigString(""))
        // KMK v0.8.24: OAuth client ID of Komikku's own MangaBaka application; empty hides MangaBaka in Settings
        buildConfigField("String", "MANGABAKA_CLIENT_ID", configuredGoogleDriveValue("kmk.mangabaka.clientId", ""))
        buildConfigField("String", "SOURCES_TO_TRY_FIXTURE_SIGNER_SHA256", buildConfigString(""))
        buildConfigField("String", "BEST_VERSION_FIXTURE_PROFILE", buildConfigString(""))
        buildConfigField("String", "ALTERNATE_SOURCE_READER_FIXTURE_PROFILE", buildConfigString(""))
        buildConfigField("boolean", "KMK_BENCHMARK_FIXTURE", "false")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // KMK FC DOD-02: fixture instrumentation targets the separate seed build, never the
        // release-like measured benchmark APK. Ordinary development keeps debug androidTest.
        val updaterInstrumentation = providers.gradleProperty("kmk.updater.instrumentation").orNull == "true"
        val benchmarkFixture = providers.gradleProperty("kmk.benchmark.fixture").isPresent
        check(!(updaterInstrumentation && benchmarkFixture)) {
            "-Pkmk.updater.instrumentation=true cannot be combined with -Pkmk.benchmark.fixture."
        }
        testBuildType = when {
            benchmarkFixture -> "benchmarkSeed"
            updaterInstrumentation -> "kmkPublicTest"
            else -> "debug"
        }
    }

    buildTypes {
        val debug by getting {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-${getLatestCommitCount()}"
            isPseudoLocalesEnabled = true

            buildConfigField("boolean", "UPDATER_ENABLED", "false")
            // KMK --> Release flags never reach this variant. Drive sync needs its own opt-in plus the
            // development client ID, so a local build can't turn it on by accident or half-configured.
            val debugGoogleDriveEnabled = providers.gradleProperty("kmk.googleDrive.debug.enabled").orNull == "true"
            val debugGoogleDriveClientId = providers.gradleProperty("kmk.googleDrive.debug.clientId").orNull
            require(!debugGoogleDriveEnabled || !debugGoogleDriveClientId.isNullOrBlank()) {
                "kmk.googleDrive.debug.enabled=true also needs kmk.googleDrive.debug.clientId, " +
                    "the client ID from the client_secrets.json in app/src/main/assets"
            }
            buildConfigField("boolean", "GOOGLE_DRIVE_SYNC_ENABLED", "$debugGoogleDriveEnabled")
            // KMK <--

            buildConfigField(
                "String",
                "GOOGLE_DRIVE_CLIENT_SECRETS_ASSET",
                configuredGoogleDriveValue("kmk.googleDrive.debug.asset", "client_secrets.json"),
            )
            buildConfigField(
                "String",
                "GOOGLE_DRIVE_CLIENT_ID",
                configuredGoogleDriveValue("kmk.googleDrive.debug.clientId", ""),
            )
            buildConfigField(
                "String",
                "SOURCES_TO_TRY_FIXTURE_SIGNER_SHA256",
                buildConfigString(providers.gradleProperty("kmk.sourcesToTryFixture.signerSha256").orNull ?: ""),
            )
            buildConfigField(
                "String",
                "BEST_VERSION_FIXTURE_PROFILE",
                buildConfigString(providers.gradleProperty("kmk.bestVersionFixture.profile").orNull ?: ""),
            )
            buildConfigField(
                "String",
                "ALTERNATE_SOURCE_READER_FIXTURE_PROFILE",
                buildConfigString(providers.gradleProperty("kmk.alternateSourceReaderFixture.profile").orNull ?: ""),
            )
        }
        val release by getting {
            isMinifyEnabled = Config.enableCodeShrink
            isShrinkResources = Config.enableCodeShrink

            proguardFiles("proguard-android-optimize.txt", "proguard-rules.pro")

            buildConfigField(
                "String",
                "GOOGLE_DRIVE_CLIENT_SECRETS_ASSET",
                configuredGoogleDriveValue("kmk.googleDrive.release.asset", "client_secrets.json"),
            )
            buildConfigField(
                "String",
                "GOOGLE_DRIVE_CLIENT_ID",
                configuredGoogleDriveValue("kmk.googleDrive.release.clientId", ""),
            )
        }

        val commonMatchingFallbacks = listOf(release.name)

        create("releaseTest") {
            initWith(release)

            applicationIdSuffix = ".rt"
            isMinifyEnabled = false
            isShrinkResources = false

            matchingFallbacks.addAll(commonMatchingFallbacks)
        }
        create("foss") {
            initWith(release)

            applicationIdSuffix = ".foss"

            matchingFallbacks.addAll(commonMatchingFallbacks)
        }
        create("preview") {
            initWith(release)

            applicationIdSuffix = ".beta"

            versionNameSuffix = debug.versionNameSuffix
            signingConfig = debug.signingConfig

            matchingFallbacks.addAll(commonMatchingFallbacks)
        }
        create("benchmark") {
            initWith(release)

            // Separate instrumentation callers are invisible to the target APK's R8 graph.
            proguardFile("proguard-benchmark-verifier.pro")

            isDebuggable = false
            isProfileable = true
            // Retain release code/resource shrinking for measured-target parity. Fixture
            // implementation belongs only to benchmarkSeed, installed before this target.
            versionNameSuffix = "${debug.versionNameSuffix}-benchmark"
            applicationIdSuffix = ".benchmark"
            buildConfigField("boolean", "KMK_BENCHMARK_FIXTURE", "true")

            signingConfig = debug.signingConfig

            matchingFallbacks.addAll(commonMatchingFallbacks)
        }
        create("benchmarkSeed") {
            initWith(debug)

            // Same package, version code and signer permit a data-preserving in-place update
            // from this fixture carrier to the profileable benchmark target.
            applicationIdSuffix = ".benchmark"
            versionNameSuffix = "${debug.versionNameSuffix}-benchmark-seed"
            buildConfigField("boolean", "KMK_BENCHMARK_FIXTURE", "true")

            matchingFallbacks.addAll(listOf(debug.name, release.name))
        }
        // KMK --> public test build line: separate applicationId (app.komikku.kmk) for community sharing
        create("kmkPublicTest") {
            initWith(release)

            applicationIdSuffix = ".kmk"
            isMinifyEnabled = false
            isShrinkResources = false

            signingConfig = debug.signingConfig

            buildConfigField(
                "String",
                "GOOGLE_DRIVE_CLIENT_SECRETS_ASSET",
                configuredGoogleDriveValue("kmk.googleDrive.publicTest.asset", "client_secrets.json"),
            )
            buildConfigField(
                "String",
                "GOOGLE_DRIVE_CLIENT_ID",
                configuredGoogleDriveValue("kmk.googleDrive.publicTest.clientId", ""),
            )

            matchingFallbacks.addAll(commonMatchingFallbacks)
        }
        // KMK <--
    }

    sourceSets {
        getByName("preview").res.srcDirs("src/beta/res")
        getByName("benchmark").res.srcDirs("src/debug/res")
        // The fixture implementation is compiled into the seed carrier, not the measured APK.
        getByName("benchmarkSeed").res.srcDirs("src/debug/res")
        getByName("benchmarkSeed").java.srcDirs("src/debug/java")
        getByName("test").java.srcDir("src/testSupport/java")
        getByName("androidTest").java.srcDir("src/testSupport/java")
        if (providers.gradleProperty("kmk.benchmark.fixture").isPresent) {
            getByName("androidTest").java.srcDir(continuityFixtureTestSourceDir.get().asFile)
        }
        // These integration tests require owners compiled only into debug/benchmarkSeed.
        // Keep them in ordinary debug and benchmark-fixture runs; omit only from the
        // release-derived public-test updater instrumentation compile.
        if (providers.gradleProperty("kmk.updater.instrumentation").orNull == "true") {
            tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
                if (name == "compileKmkPublicTestAndroidTestKotlin") {
                    exclude(
                        listOf(
                            "eu/kanade/tachiyomi/extension/util/PrivateExtensionRecoveryDeviceTest.kt",
                            "exh/perf/PerformanceFixtureContinuityVerifierTest.kt",
                            "exh/perf/PerformanceFixtureDeviceSeedTest.kt",
                            "exh/perf/RatingPropagationDeviceFixtureSeedTest.kt",
                        ),
                    )
                }
            }
        }
        // KMK: the performance fixture generator and seeder exist only in src/debug (and benchmarkSeed), so their
        // unit tests compile only for those builds; release-like unit test runs such as testReleaseUnitTest leave them out.
        tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
            if (name.endsWith("UnitTestKotlin") && name != "compileDebugUnitTestKotlin" && name != "compileBenchmarkSeedUnitTestKotlin") {
                exclude(listOf("exh/perf/PerformanceFixtureGeneratorTest.kt", "exh/perf/PerformanceFixtureSeederTest.kt"))
            }
        }
        // KMK --> R-026: expose migration .sqm files as test classpath resources
        getByName("test").resources.srcDirs("../data/src/main/sqldelight/tachiyomi/migrations")
        // KMK <--
    }

    splits {
        abi {
            isEnable = true
            isUniversalApk = validationAbi == null
            reset()
            include(*(validationAbi?.let(::listOf) ?: supportedAbis).toTypedArray())
        }
    }

    packaging {
        jniLibs {
            keepDebugSymbols += listOf(
                "libandroidx.graphics.path",
                "libarchive-jni",
                "libconscrypt_jni",
                "libimagedecoder",
                "libquickjs",
                "libsqlite3x",
            )
                .map { "**/$it.so" }
        }
        resources {
            excludes += setOf(
                "kotlin-tooling-metadata.json",
                "LICENSE.txt",
                "META-INF/**/*.properties",
                "META-INF/**/LICENSE.txt",
                "META-INF/*.properties",
                "META-INF/*.version",
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/NOTICE",
                "META-INF/README.md",
            )
        }
    }

    dependenciesInfo {
        includeInApk = Config.includeDependencyInfo
        includeInBundle = Config.includeDependencyInfo
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        aidl = true

        // Disable some unused things
        renderScript = false
        shaders = false
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.jvmArgs(
                    "--add-opens=java.base/java.lang=ALL-UNNAMED",
                    "--add-opens=java.base/java.util=ALL-UNNAMED",
                    "--add-opens=java.base/java.io=ALL-UNNAMED",
                    "--add-opens=java.base/java.net=ALL-UNNAMED",
                    "--add-opens=java.base/java.security=ALL-UNNAMED",
                    "--add-opens=java.base/java.text=ALL-UNNAMED",
                    "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                    "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                    "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
                )
                it.dependsOn(prepareRobolectricSdks)
                it.inputs.dir(robolectricSdkDir)
                it.systemProperty("robolectric.dependency.dir", robolectricSdkDir.get().asFile.absolutePath)
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                // KMK v0.8.24: the full unit suite outgrew Gradle's default 512 MB test heap; the test JVM died silently
                // ("Could not complete execution for Gradle Test Executor") part-way through. Test runs only.
                it.maxHeapSize = "2g"
            }
        }
        managedDevices {
            localDevices {
                create("kmkAtdApi30") {
                    device = "Pixel 2"
                    apiLevel = 30
                    systemImageSource = "google_apis"
                    testedAbi = "x86"
                }
            }
        }
    }
}

roborazzi {
    outputDir.set(file("src/test/snapshots"))
}

configurations.configureEach {
    if (name.endsWith("UnitTestRuntimeClasspath")) {
        exclude(group = "org.conscrypt", module = "conscrypt-android")
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
            "-opt-in=androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=coil3.annotation.ExperimentalCoilApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.coroutines.FlowPreview",
            "-opt-in=kotlinx.coroutines.InternalCoroutinesApi",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
            "-Xannotation-default-target=param-property",
        )
    }
}

dependencies {
    implementation(projects.i18n)
    // KMK -->
    implementation(projects.i18nKmk)
    // KMK <--
    // SY -->
    implementation(projects.i18nSy)
    // SY <--
    implementation(projects.core.archive)
    implementation(projects.core.common)
    implementation(projects.coreMetadata)
    implementation(projects.sourceApi)
    implementation(projects.sourceLocal)
    implementation(projects.data)
    implementation(projects.domain)
    implementation(projects.presentationCore)
    implementation(projects.presentationWidget)
    implementation(projects.telemetry)

    // Compose
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.materialIcons)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.animationGraphics)
    debugImplementation(libs.androidx.compose.uiTooling)
    implementation(libs.androidx.compose.uiToolingPreview)
    implementation(libs.androidx.compose.uiUtil)
    implementation(libs.androidx.navigationEvent)

    implementation(libs.androidx.interpolator)

    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    implementation(libs.androidx.sqlite.bundled)

    // SY -->
    implementation(sylibs.sqlcipher)
    // SY <--

    implementation(libs.kotlin.reflect)
    implementation(libs.kotlinx.collections.immutable)

    implementation(libs.bundles.kotlinx.coroutines)

    // AndroidX libraries
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appCompat)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.constraintLayout)
    implementation(libs.androidx.core)
    implementation(libs.androidx.coreSplashScreen)
    implementation(libs.androidx.recyclerView)
    implementation(libs.androidx.viewPager)
    implementation(libs.androidx.profileInstaller)

    implementation(libs.bundles.androidx.lifecycle)

    // Job scheduling
    implementation(libs.androidx.work)

    // RxJava
    implementation(libs.rxJava)

    // Networking
    implementation(libs.bundles.okhttp)
    implementation(libs.okio)
    implementation(libs.conscrypt) // TLS 1.3 support for Android < 10

    // Data serialization (JSON, protobuf, xml)
    implementation(libs.bundles.serialization)

    // HTML parser
    implementation(libs.jsoup)

    // Disk
    implementation(libs.diskLruCache)
    implementation(libs.unifile)

    // Preferences
    implementation(libs.androidx.preference)

    // Dependency injection
    implementation(libs.injekt)

    // Image loading
    implementation(libs.bundles.coil)
    implementation(libs.subsamplingScaleImageView) {
        exclude(module = "image-decoder")
    }
    implementation(projects.core.imageDecoder)

    // UI libraries
    implementation(libs.material)
    // KMK: keep the pinned JitPack build. Upstream's Maven Central 5.1.0 is compiled for Java 21 (class file 65), while this
    // fork's builds and release workflow run on Java 17.
    implementation(files("libs/flexible-adapter-c8013533.aar"))
    implementation(libs.photoView)
    implementation(libs.directionalViewPager) {
        exclude(group = "androidx.viewpager", module = "viewpager")
    }
    implementation(libs.composeRichEditor)
    implementation(libs.aboutLibraries.compose)
    implementation(libs.bundles.voyager)
    implementation(libs.composeMaterialMotion)
    implementation(libs.swipe)
    implementation(libs.composeWebview)
    implementation(libs.composeGrid)
    implementation(libs.reorderable)
    implementation(libs.bundles.markdown)
    implementation(libs.materialKolor)

    // KMK -->
    implementation(libs.androidx.palette)
    implementation(libs.haze)
    implementation(libs.composeColorPicker)
    implementation(projects.flagkit)
    // KMK OCR -->
    implementation(libs.mlkit.text.recognition)
    // KMK OCR <--
    // KMK <--

    // Logging
    implementation(libs.timber)
    implementation(libs.logcat)

    // Shizuku
    implementation(libs.bundles.shizuku)

    // String similarity
    implementation(libs.stringSimilarity)

    // Tests
    testImplementation(libs.bundles.test)
    testImplementation(libs.junit4)
    testRuntimeOnly(libs.junit.vintage)
    testImplementation(libs.junit.platform.launcher)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.androidx.compose.uiTestJunit4)
    testImplementation(libs.androidx.workTesting)
    // KMK --> R-026: in-memory SQLite driver for migration tests
    testImplementation(libs.sqldelight.sqlite.driver)
    // KMK <--

    // For detecting memory leaks; see https://square.github.io/leakcanary/
    // debugImplementation(libs.leakCanary.android)
    implementation(libs.leakCanary.plumber)

    testImplementation(libs.kotlinx.coroutines.test)

    // Android UI evidence runner; never packaged in production APKs.
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.androidx.workTesting)
    // KMK v0.8.21-fix5: R5 correction -- genuine Compose semantics coverage for TrackInfoDialogHome's
    // Local/External row coexistence and accessible naming, per the exit gate's explicit "source
    // analogy alone is insufficient." Debug-only, instrumented; never packaged in production APKs.
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.uiTestJunit4)
    debugImplementation(libs.androidx.compose.uiTestManifest)

    // SY -->
    // Better logging (EH)
    implementation(sylibs.xlog)

    // RatingBar (SY)
    implementation(sylibs.ratingbar)
    implementation(sylibs.composeRatingbar)

    // Google drive
    implementation(sylibs.google.api.services.drive)

    // ZXing Android Embedded
    implementation(sylibs.zxing.android.embedded)
}

androidComponents {
    onVariants { variant ->
        val resSource = variant.sources.res ?: return@onVariants

        val variantName = variant.name.replaceFirstChar { it.uppercase() }
        val replaceShortcutsPlaceholderTask = tasks.register<ReplaceShortcutsPlaceholderTask>(
            "replace${variantName}ShortcutPlaceholder",
        ) {
            applicationId.set(variant.applicationId)
            shortcutsFile.set(projectDir.resolve("src/main/shortcuts.xml"))
        }
        resSource.addGeneratedSourceDirectory(replaceShortcutsPlaceholderTask) { it.outputDir }
    }

    onVariants(selector().withBuildType("debug")) {
        // API 30 loaded the large dev build by inflating DEX on the main thread during package replacement.
        it.packaging.dex.useLegacyPackaging.set(false)
    }

    onVariants(selector().withFlavor("default" to "standard")) {
        // Only excluding in standard flavor because this breaks
        // Layout Inspector's Compose tree
        it.packaging.resources.excludes.add("META-INF/*.version")
    }
}

buildscript {
    dependencies {
        classpath(libs.kotlin.gradle)
    }
}

val verifyAndroidCompiler = tasks.register("verifyAndroidCompiler") {
    doLast {
        val version = com.android.tools.r8.Version.getVersionString()
        check(version.substringBefore(" ") == "9.1.31") {
            "Expected Kotlin 2.4-compatible R8 9.1.31, found $version"
        }
        logger.lifecycle("Android bytecode compiler: R8 $version")
    }
}

if (providers.gradleProperty("kmk.benchmark.fixture").isPresent) {
    tasks.matching { it.name == "preBenchmarkSeedAndroidTestBuild" }.configureEach {
        dependsOn(continuityFixtureTestSources)
    }
}

tasks.matching { it.name == "assembleKmkPublicTest" }.configureEach {
    dependsOn(verifyAndroidCompiler)
}

package eu.kanade.tachiyomi.extension.util

import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.pm.PackageInfoCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.util.lang.Hash
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class ExtensionApkExporterDeviceTest {

    @Suppress("DEPRECATION")
    @Test
    fun exportsInstalledBetaFixtureApkUnchanged() = runBlocking {
        assumeTrue(
            "The installed Beta fixture export requires explicit opt-in.",
            InstrumentationRegistry.getArguments().getString("kmkExtensionExportFixture") == "true",
        )

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val packageName = "app.komikku.fixture.sources.beta"
        val installed = context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
        val appInfo = requireNotNull(installed.applicationInfo)
        val source = File(appInfo.publicSourceDir ?: appInfo.sourceDir)
        val extension = Extension.Installed(
            name = "Fixture Source Beta",
            pkgName = packageName,
            versionName = requireNotNull(installed.versionName),
            versionCode = PackageInfoCompat.getLongVersionCode(installed),
            libVersion = 1.6,
            lang = "en",
            isNsfw = false,
            signatureHash = Hash.sha256(requireNotNull(installed.signatures).single().toByteArray()),
            pkgFactory = null,
            sources = emptyList(),
            icon = null,
            isShared = true,
        )

        val exported = File.createTempFile("beta-fixture-export-", ".apk", context.cacheDir)
        try {
            assertEquals(
                ExtensionApkExporter.ExportResult.Success,
                ExtensionApkExporter.exportSingle(context, extension, Uri.fromFile(exported)),
            )
            assertTrue(
                "Exported APK must match the installed base APK byte for byte",
                source.readBytes().contentEquals(exported.readBytes()),
            )

            val identity = requireNotNull(ExtensionLoader.readArchiveIdentity(context, exported))
            assertEquals(packageName, identity.packageName)
            assertEquals(extension.versionName, identity.versionName)
            assertEquals(extension.versionCode, identity.versionCode)
            assertEquals(extension.signatureHash, identity.signatureHash)
        } finally {
            Files.deleteIfExists(exported.toPath())
        }
    }
}

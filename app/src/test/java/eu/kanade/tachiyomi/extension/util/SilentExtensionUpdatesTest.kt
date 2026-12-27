package eu.kanade.tachiyomi.extension.util

import eu.kanade.domain.base.BasePreferences.ExtensionInstaller
import eu.kanade.tachiyomi.extension.model.Extension
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test

class SilentExtensionUpdatesTest {
    private fun updates(sdk: Int = 34, shizuku: Boolean = true) =
        SilentExtensionUpdates(sdk, { shizuku }, { it == "installed.by.this.app" })

    private fun extension(shared: Boolean, packageName: String = "installed.by.this.app") =
        mockk<Extension.Installed> {
            every { isShared } returns shared
            every { pkgName } returns packageName
        }

    @Test
    fun `an extension is only updated where it already is`() {
        val onDevice = extension(shared = true)
        val inApp = extension(shared = false)
        updates().canUpdate(inApp, ExtensionInstaller.PRIVATE) shouldBe true
        updates().canUpdate(onDevice, ExtensionInstaller.PRIVATE) shouldBe false
        updates().canUpdate(inApp, ExtensionInstaller.SHIZUKU) shouldBe false
        updates().canUpdate(onDevice, ExtensionInstaller.SHIZUKU) shouldBe true
        updates().canUpdate(inApp, ExtensionInstaller.PACKAGEINSTALLER) shouldBe false
        updates().canUpdate(onDevice, ExtensionInstaller.PACKAGEINSTALLER) shouldBe true
    }

    @Test
    fun `whatever would open a question is left for the notification`() {
        val onDevice = extension(shared = true)
        updates().canUpdate(extension(shared = true, "from.another.app"), ExtensionInstaller.PACKAGEINSTALLER) shouldBe
            false
        updates(sdk = 30).canUpdate(onDevice, ExtensionInstaller.PACKAGEINSTALLER) shouldBe false
        updates(shizuku = false).canUpdate(onDevice, ExtensionInstaller.SHIZUKU) shouldBe false
        updates().canUpdate(onDevice, ExtensionInstaller.LEGACY) shouldBe false
    }

    @Test
    fun `the option is offered only where it can do something`() {
        updates(sdk = 30).isPossibleWith(ExtensionInstaller.PACKAGEINSTALLER) shouldBe false
        updates(sdk = 31).isPossibleWith(ExtensionInstaller.PACKAGEINSTALLER) shouldBe true
        updates(sdk = 26).isPossibleWith(ExtensionInstaller.PRIVATE) shouldBe true
        updates().isPossibleWith(ExtensionInstaller.LEGACY) shouldBe false
    }

    @Test
    fun `the oldest extension Android replaces without asking rises with each version`() {
        listOf(31, 32, 33, 34, 35, 36).map(::minimumTargetSdk) shouldBe listOf(29, 29, 30, 31, 33, 34)
    }
}

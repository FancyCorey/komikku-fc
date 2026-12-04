package exh.extension

import eu.kanade.tachiyomi.extension.model.Extension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BulkTrustPolicyTest {

    private fun ext(pkg: String, version: Long = 1, key: String = "aaaa1111bbbb2222") = Extension.Untrusted(
        name = pkg,
        pkgName = pkg,
        versionName = "1.$version",
        versionCode = version,
        libVersion = 1.4,
        signatureHash = key,
    )

    private fun ids(vararg extensions: Extension.Untrusted) = extensions.mapTo(mutableSetOf(), BulkTrustPolicy::identity)

    @Test
    fun `trusts what was reviewed and ticked`() {
        val a = ext("a")
        val b = ext("b")
        val c = ext("c")
        val decision = BulkTrustPolicy.decide(listOf(a, b, c), ids(a, c), listOf(a, b, c))
        assertEquals(listOf(a, c), decision.toTrust)
        assertFalse(decision.listChanged)
    }

    @Test
    fun `an extension that updated while the list was open is not trusted`() {
        val a = ext("a")
        val b = ext("b")
        val decision = BulkTrustPolicy.decide(listOf(a, b), ids(a, b), listOf(a, ext("b", version = 2)))
        assertTrue(decision.listChanged)
    }

    @Test
    fun `a new untrusted extension that was never shown makes the list stale`() {
        val a = ext("a")
        val b = ext("b")
        assertTrue(BulkTrustPolicy.decide(listOf(a, b), ids(a, b), listOf(a, b, ext("new"))).listChanged)
    }

    @Test
    fun `an unticked entry that has gone does not block the rest`() {
        val a = ext("a")
        val b = ext("b")
        // b was unticked and has since gone; nothing ticked changed, so the rest can be trusted
        val decision = BulkTrustPolicy.decide(listOf(a, b), ids(a), listOf(a))
        assertEquals(listOf(a), decision.toTrust)
        assertFalse(decision.listChanged)
    }

    @Test
    fun `the shared key and a short key are reported`() {
        val list = listOf(ext("a"), ext("b"), ext("c", key = "ffff0000eeee9999"))
        assertEquals("aaaa1111bbbb2222", BulkTrustPolicy.commonKey(list))
        assertNull(BulkTrustPolicy.commonKey(listOf(ext("a"), ext("c", key = "ffff0000eeee9999"))))
        assertEquals("ffff…9999", BulkTrustPolicy.shortKey("ffff0000eeee9999"))
    }
}

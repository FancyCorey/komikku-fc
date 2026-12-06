package eu.kanade.tachiyomi.data.sync.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GoogleDriveAuthorizationPolicyTest {
    @Test
    fun `first connection and reconnect keep the selected account`() {
        assertTrue(GoogleDriveAuthorizationPolicy.canConnect("", "first@example.invalid"))
        assertTrue(GoogleDriveAuthorizationPolicy.canConnect("first@example.invalid", "first@example.invalid"))
        assertFalse(GoogleDriveAuthorizationPolicy.canConnect("first@example.invalid", "other@example.invalid"))
        assertFalse(GoogleDriveAuthorizationPolicy.canConnect("", ""))
    }

    @Test
    fun `only a resolved result with app data access can start a transfer`() {
        assertEquals("token", GoogleDriveAuthorizationPolicy.authorizedToken("token", false, true))
        assertNull(GoogleDriveAuthorizationPolicy.authorizedToken("token", true, true))
        assertNull(GoogleDriveAuthorizationPolicy.authorizedToken("token", false, false))
        assertNull(GoogleDriveAuthorizationPolicy.authorizedToken(" ", false, true))
        assertNull(GoogleDriveAuthorizationPolicy.authorizedToken(null, false, true))
    }
}

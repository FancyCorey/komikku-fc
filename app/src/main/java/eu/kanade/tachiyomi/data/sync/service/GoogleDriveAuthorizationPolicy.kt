package eu.kanade.tachiyomi.data.sync.service

internal class GoogleDriveAuthorizationRequired(val servicesAvailable: Boolean) : Exception()

internal object GoogleDriveAuthorizationPolicy {
    fun canConnect(boundAccount: String, chosenAccount: String): Boolean =
        chosenAccount.isNotBlank() && (boundAccount.isBlank() || boundAccount == chosenAccount)

    fun authorizedToken(token: String?, consentRequired: Boolean, appDataGranted: Boolean): String? =
        token?.takeIf { !consentRequired && appDataGranted && it.isNotBlank() }
}

package eu.kanade.tachiyomi.data.sync.service

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class GoogleDriveService(private val context: Context) {
    private val syncPreferences: SyncPreferences = Injekt.get()
    private val connectionLock = Mutex()

    internal fun isSignInAvailable(): Boolean =
        BuildConfig.GOOGLE_DRIVE_SYNC_ENABLED &&
            GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

    internal fun connectedAccount(): String = syncPreferences.googleDriveAccount.get()

    internal suspend fun authorize(account: String): AuthorizationResult {
        val request = AuthorizationRequest.builder()
            .setAccount(Account(account, GOOGLE_ACCOUNT_TYPE))
            .setRequestedScopes(listOf(Scope(DriveScopes.DRIVE_APPDATA)))
            .build()
        return Identity.getAuthorizationClient(context).authorize(request).await()
    }

    internal fun authorizationResult(data: Intent): AuthorizationResult =
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)

    internal suspend fun connect(account: String, result: AuthorizationResult): Boolean = withConnection {
        if (!GoogleDriveAuthorizationPolicy.canConnect(connectedAccount(), account) || result.usableToken() == null) {
            return@withConnection false
        }
        syncPreferences.googleDriveAccount.set(account)
        // Old builds stored provider tokens. Keep neither token after successful Android authorization.
        syncPreferences.googleDriveAccessToken.delete()
        syncPreferences.googleDriveRefreshToken.delete()
        true
    }

    internal suspend fun disconnect(): Boolean {
        // A restore can still be queued after the Drive transfer has released the connection lock.
        if (!connectionLock.tryLock()) return false
        try {
            if (BackupRestoreJob.hasPendingRestore(context)) return false
            syncPreferences.googleDriveAccount.delete()
            return true
        } finally {
            connectionLock.unlock()
        }
    }

    internal suspend fun <T> withConnection(action: suspend () -> T): T =
        connectionLock.withLock { action() }

    internal suspend fun authorizedDrive(): Drive {
        if (!isSignInAvailable()) throw GoogleDriveAuthorizationRequired(servicesAvailable = false)
        val account = connectedAccount()
        if (account.isBlank()) throw GoogleDriveAuthorizationRequired(servicesAvailable = true)

        val result = try {
            authorize(account)
        } catch (e: ApiException) {
            when (e.statusCode) {
                CommonStatusCodes.SIGN_IN_REQUIRED, CommonStatusCodes.RESOLUTION_REQUIRED ->
                    throw GoogleDriveAuthorizationRequired(servicesAvailable = true)
                else -> error("Google Drive authorization failed")
            }
        }
        // Background sync never starts account selection or consent on its own.
        val token = result.usableToken() ?: throw GoogleDriveAuthorizationRequired(servicesAvailable = true)
        return Drive.Builder(
            NetHttpTransport(),
            GsonFactory.getDefaultInstance(),
        ) { request ->
            // KMK: the diagnostic Dev build must never issue a Drive write, even on a new account.
            if (BuildConfig.KMK_DRIVE_READ_ONLY) {
                request.interceptor = com.google.api.client.http.HttpExecuteInterceptor { check(it.requestMethod == "GET") }
            }
            request.headers.authorization = "Bearer $token"
        }
            .setApplicationName(context.stringResource(MR.strings.app_name))
            .build()
    }

    private fun AuthorizationResult.usableToken(): String? =
        GoogleDriveAuthorizationPolicy.authorizedToken(
            accessToken,
            consentRequired = hasResolution(),
            appDataGranted = DriveScopes.DRIVE_APPDATA in grantedScopes.orEmpty(),
        )

    companion object {
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }
}

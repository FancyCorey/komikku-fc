package eu.kanade.tachiyomi.ui.setting.track

import android.accounts.AccountManager
import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.common.api.ApiException
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveService
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.util.view.setComposeContent
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.screens.LoadingScreen
import uy.kohesive.injekt.injectLazy

class GoogleDriveLoginActivity : BaseActivity() {
    private val driveService: GoogleDriveService by injectLazy()
    private var requestedAccount: String? = null
    private var awaitingConsent = false

    private val accountPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            finish()
            return@registerForActivityResult
        }
        val account = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (account.isNullOrBlank() || result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE) !=
            GoogleDriveService.GOOGLE_ACCOUNT_TYPE
        ) {
            showFailure()
        } else {
            authorize(account)
        }
    }

    private val consent = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val data = result.data
        if (result.resultCode != Activity.RESULT_OK || data == null) {
            // KMK: Google also closes this step itself when it refuses the app, so say it didn't sign in.
            showFailure()
        } else {
            try {
                finishAuthorization(driveService.authorizationResult(data))
            } catch (_: ApiException) {
                showFailure()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setComposeContent { LoadingScreen() }
        requestedAccount = savedInstanceState?.getString(ACCOUNT)
        awaitingConsent = savedInstanceState?.getBoolean(CONSENT) == true
        if (savedInstanceState != null) {
            if (!awaitingConsent) requestedAccount?.let(::authorize)
            return
        }

        if (!driveService.isSignInAvailable()) {
            showFailure()
            return
        }
        val connected = driveService.connectedAccount()
        if (connected.isNotBlank()) {
            authorize(connected)
        } else {
            try {
                accountPicker.launch(
                    AccountManager.newChooseAccountIntent(
                        null,
                        null,
                        arrayOf(GoogleDriveService.GOOGLE_ACCOUNT_TYPE),
                        null,
                        null,
                        null,
                        null,
                    ),
                )
            } catch (_: ActivityNotFoundException) {
                showFailure()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(ACCOUNT, requestedAccount)
        outState.putBoolean(CONSENT, awaitingConsent)
        super.onSaveInstanceState(outState)
    }

    private fun authorize(account: String) {
        requestedAccount = account
        lifecycleScope.launch {
            try {
                val result = driveService.authorize(account)
                val pending = result.pendingIntent
                if (result.hasResolution() && pending != null) {
                    awaitingConsent = true
                    consent.launch(IntentSenderRequest.Builder(pending).build())
                } else {
                    finishAuthorization(result)
                }
            } catch (_: ApiException) {
                showFailure()
            }
        }
    }

    private fun finishAuthorization(result: AuthorizationResult) {
        awaitingConsent = false
        lifecycleScope.launch {
            if (!driveService.connect(requestedAccount.orEmpty(), result)) {
                showFailure()
                return@launch
            }
            Toast.makeText(this@GoogleDriveLoginActivity, stringResource(SYMR.strings.google_drive_login_success), Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun showFailure() {
        Toast.makeText(this, stringResource(SYMR.strings.google_drive_not_signed_in), Toast.LENGTH_LONG).show()
        finish()
    }

    private companion object {
        const val ACCOUNT = "google_drive_account"
        const val CONSENT = "awaiting_google_drive_consent"
    }
}

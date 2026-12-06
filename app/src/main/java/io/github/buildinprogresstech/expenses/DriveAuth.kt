package io.github.buildinprogresstech.expenses

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import io.github.buildinprogresstech.expenses.core.grantsScope
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Google sign-in for Drive backups: Google Play services' authorization API gives an access token for the
 * `drive.file` scope. The app matches by package name and signing key (an Android OAuth client in Google Cloud),
 * so there is no secret in the app. Once the user has agreed on screen ([authorize] with a resolution), the daily
 * job gets tokens silently.
 */
class GoogleDriveTokens(context: Context) : DriveTokens {
    private val appContext = context.applicationContext

    private val request: AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DriveBackupTarget.SCOPE)))
        .build()

    /** Silent token for the daily job; throws IOException when the user has to sign in again on screen. */
    override suspend fun token(): String {
        val r = try {
            authorize()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Couldn't reach Google sign-in: ${e.message}", e)
        }
        if (r.hasResolution()) throw DriveSignInNeeded("Google Drive needs you to sign in again: open Settings → Backups")
        if (!granted(r)) throw DriveSignInNeeded("Google Drive access wasn't granted: open Settings → Backups and connect again")
        return (r.accessToken ?: throw IOException("Google gave no access token")).also { lastToken = it }
    }

    @Volatile private var lastToken: String? = null

    /** Drive said 401: Play services keeps handing out a cached token until it's cleared. */
    override suspend fun invalidate(token: String) {
        try {
            Identity.getAuthorizationClient(appContext).clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best effort: the next token() decides whether sign-in is needed.
        }
        if (lastToken == token) lastToken = null
    }

    /** Before signing in on screen again: drop the token Play services may still hold from before. */
    suspend fun forgetToken() { lastToken?.let { invalidate(it) } }

    /**
     * Disconnect: takes the Drive permission back from Google, not only from this app's settings. Best effort (the
     * phone may be offline, or the permission already gone); returns whether Google confirmed. Backups stay in Drive.
     */
    suspend fun revoke(): Boolean {
        val client = Identity.getAuthorizationClient(appContext)
        return try {
            val account = authorize().toGoogleSignInAccount()?.account ?: return false
            client.revokeAccess(RevokeAccessRequest.builder().setAccount(account).setScopes(listOf(Scope(DriveBackupTarget.SCOPE))).build()).await()
            lastToken = null
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /** The result of asking Google; [AuthorizationResult.hasResolution] means a consent screen must be shown. */
    suspend fun authorize(): AuthorizationResult = Identity.getAuthorizationClient(appContext).authorize(request).await()

    /** Whether [r] carries a token that includes the Drive permission (it can be unticked on the consent screen). */
    fun granted(r: AuthorizationResult): Boolean = r.accessToken != null && grantsScope(r.grantedScopes, DriveBackupTarget.SCOPE)

    /** The result of the consent screen, from the activity result's [data]. */
    fun fromIntent(data: Intent?): AuthorizationResult = Identity.getAuthorizationClient(appContext).getAuthorizationResultFromIntent(data)
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
    addOnCanceledListener { c.cancel() }
}

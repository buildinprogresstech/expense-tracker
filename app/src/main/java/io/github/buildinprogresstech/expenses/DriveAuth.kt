package io.github.buildinprogresstech.expenses

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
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
        if (r.hasResolution()) throw IOException("Google Drive needs you to sign in again: open Settings → Backups")
        if (!granted(r)) throw IOException("Google Drive access wasn't granted: open Settings → Backups and connect again")
        return r.accessToken ?: throw IOException("Google gave no access token")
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

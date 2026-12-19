package com.example.auth

import android.content.Context
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlin.coroutines.cancellation.CancellationException

sealed class GoogleSignInResult {
    data class Success(val account: GoogleAccount) : GoogleSignInResult()
    data class Failure(val problem: GoogleSignInProblem) : GoogleSignInResult()
}

/**
 * Google sign-in through Credential Manager, which is the supported replacement for the old
 * GoogleSignInClient. Nothing is cached or kept except the name and address the person picked; the
 * ID token is not stored, because the app has no server to send it to.
 *
 * The app never decides for itself whether a Google account exists. It asks Google twice at most:
 * first for accounts already used with this app, then, if Google says it has nothing there, for
 * every account on the phone. Whatever comes back is reported as it is.
 *
 * The client ID is public information (it ships inside every build of any app that uses Google
 * sign-in), so it lives in the source. There is no secret here and none is needed.
 */
class GoogleSignInClient(private val context: Context) {

    suspend fun signIn(): GoogleSignInResult {
        var lastProblem: GoogleSignInProblem? = null

        for (filterByAuthorizedAccounts in listOf(true, false)) {
            try {
                return requestCredential(filterByAuthorizedAccounts)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Logged with the raw code so a screenshot of the message is enough to diagnose it.
                Log.w(TAG, "Google sign-in failed: ${error::class.java.simpleName}: ${error.message}")
                val problem = GoogleSignInError.classify(error::class.java.simpleName, error.message)
                if (!GoogleSignInError.shouldRetryWithAllAccounts(problem)) {
                    return GoogleSignInResult.Failure(problem)
                }
                lastProblem = problem
            }
        }

        return GoogleSignInResult.Failure(
            lastProblem ?: GoogleSignInError.classify("NoCredentialException", null)
        )
    }

    private suspend fun requestCredential(filterByAuthorizedAccounts: Boolean): GoogleSignInResult {
        val credentialManager = CredentialManager.create(context)
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(
                GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(filterByAuthorizedAccounts)
                    .setAutoSelectEnabled(false)
                    .setServerClientId(GOOGLE_WEB_CLIENT_ID)
                    .build()
            )
            .build()

        val response = credentialManager.getCredential(context = context, request = request)
        val credential = response.credential

        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleAccount = GoogleIdTokenCredential.createFrom(credential.data)
            return GoogleSignInResult.Success(
                GoogleAccount(
                    displayName = googleAccount.displayName ?: googleAccount.id.substringBefore('@'),
                    email = googleAccount.id
                )
            )
        }

        val raw = "unexpected credential type: ${credential.type}"
        Log.w(TAG, raw)
        return GoogleSignInResult.Failure(GoogleSignInError.classify("UnexpectedCredential", raw))
    }

    companion object {
        private const val TAG = "GoogleSignIn"

        /**
         * The **Web application** client ID from project expense-tracker-518212. Credential Manager's
         * Google ID option requires the Web client ID here: the Android client exists only to
         * authorise this package name and signing certificate with Google, and passing its ID
         * instead fails with a bare NoCredentialException. The Android client ID is deliberately not
         * in the source, because the app never needs to send it anywhere.
         *
         * This value is public: it ships inside every build of every app that uses Google sign-in.
         */
        const val GOOGLE_WEB_CLIENT_ID =
            "545520090255-vh0lon2v70fnb2gb1p587g8r1d6acde2.apps.googleusercontent.com"
    }
}

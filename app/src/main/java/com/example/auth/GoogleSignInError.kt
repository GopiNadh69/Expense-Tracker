package com.example.auth

/** Why Google sign-in did not finish, in terms the person holding the phone can act on. */
enum class GoogleSignInFailure {
    CANCELLED,
    NO_PLAY_SERVICES,
    NO_CREDENTIAL,
    NETWORK,
    DEVELOPER_ERROR,
    UNKNOWN
}

/**
 * One failure: the kind, a sentence that is true for the person reading it, and the raw text that
 * Google returned, kept so a screenshot of the message is enough to diagnose it.
 */
data class GoogleSignInProblem(
    val failure: GoogleSignInFailure,
    val message: String,
    val raw: String
)

/**
 * Turns whatever Credential Manager threw into one of a handful of honest cases. Kept free of
 * Android imports so the mapping can be unit tested on the JVM: the caller passes the exception's
 * class name and message rather than the exception itself.
 *
 * Nothing here guesses at the state of the phone. In particular, a "no credential" answer from
 * Google is never reported as "there is no Google account on this phone": the app cannot see the
 * device's accounts, and Google returning nothing is not the same as an account not existing.
 */
object GoogleSignInError {

    /** Google's code for "the package name or signing certificate does not match the client". */
    const val DEVELOPER_ERROR_CODE = 10

    fun classify(exceptionName: String, rawMessage: String?): GoogleSignInProblem {
        val raw = if (rawMessage.isNullOrBlank()) exceptionName else "$exceptionName: $rawMessage"
        val name = exceptionName.lowercase()
        val text = rawMessage.orEmpty().lowercase()

        val failure = when {
            name.contains("cancel") || text.contains("cancel") -> GoogleSignInFailure.CANCELLED

            name.contains("providerconfiguration") ||
                text.contains("play services") ||
                text.contains("no provider") ||
                text.contains("provider install") -> GoogleSignInFailure.NO_PLAY_SERVICES

            name.contains("nocredential") || text.contains("no credential") ->
                GoogleSignInFailure.NO_CREDENTIAL

            isDeveloperError(name, text) -> GoogleSignInFailure.DEVELOPER_ERROR

            name.contains("interrupted") ||
                text.contains("network") ||
                text.contains("timeout") ||
                text.contains("timed out") ||
                text.contains("unavailable") ||
                text.contains("unable to resolve host") ||
                text.contains("connect") -> GoogleSignInFailure.NETWORK

            else -> GoogleSignInFailure.UNKNOWN
        }

        return GoogleSignInProblem(failure, messageFor(failure, raw), raw)
    }

    /**
     * Google offers two ways to ask: only accounts already used with this app, or every account on
     * the phone. The narrow one is the better first ask, and "nothing there" means the wider one is
     * worth trying before giving up. That is the only decision the app makes on its own.
     */
    fun shouldRetryWithAllAccounts(problem: GoogleSignInProblem): Boolean =
        problem.failure == GoogleSignInFailure.NO_CREDENTIAL

    fun messageFor(failure: GoogleSignInFailure, raw: String): String = when (failure) {
        GoogleSignInFailure.CANCELLED ->
            "Sign-in cancelled. Nothing changed."
        GoogleSignInFailure.NO_PLAY_SERVICES ->
            "This phone cannot show the Google sign-in sheet because Google Play Services is " +
                "missing or out of date. A local passphrase still works."
        GoogleSignInFailure.NO_CREDENTIAL ->
            "Google did not offer an account to sign in with. If you are signed in on this phone, " +
                "check that Google Play Services is up to date and try again, or use a local " +
                "passphrase. Raw: $raw"
        GoogleSignInFailure.NETWORK ->
            "Could not reach Google. Check the connection and try again."
        GoogleSignInFailure.DEVELOPER_ERROR ->
            "Google refused this build (code $DEVELOPER_ERROR_CODE): the package name or signing " +
                "key does not match the registered client. That is an app problem, not yours. " +
                "Raw: $raw"
        GoogleSignInFailure.UNKNOWN ->
            "Google sign-in failed. Raw: $raw"
    }

    private fun isDeveloperError(name: String, text: String): Boolean {
        if (name.contains("developer")) return true
        if (text.contains("developer_error") || text.contains("developer console")) return true
        val mentionsApi = text.contains("api")
        return mentionsApi && DEVELOPER_CODE_PATTERN.containsMatchIn(text)
    }

    private val DEVELOPER_CODE_PATTERN = Regex("(^|\\D)10(:|\\D)")
}

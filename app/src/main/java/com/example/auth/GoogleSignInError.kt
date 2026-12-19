package com.example.auth

/** Why Google sign-in did not finish, in terms the person holding the phone can act on. */
enum class GoogleSignInFailure {
    CANCELLED,
    NO_PLAY_SERVICES,
    NO_GOOGLE_ACCOUNT,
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

            name.contains("nocredential") ||
                text.contains("no credential") ||
                text.contains("no google account") -> GoogleSignInFailure.NO_GOOGLE_ACCOUNT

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

    fun messageFor(failure: GoogleSignInFailure, raw: String): String = when (failure) {
        GoogleSignInFailure.CANCELLED ->
            "Sign-in cancelled. Nothing changed."
        GoogleSignInFailure.NO_PLAY_SERVICES ->
            "This phone cannot show the Google sign-in sheet because Google Play Services is " +
                "missing or out of date. A local passphrase still works."
        GoogleSignInFailure.NO_GOOGLE_ACCOUNT ->
            "There is no Google account on this phone yet. Add one in Android settings, or use a " +
                "local passphrase."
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

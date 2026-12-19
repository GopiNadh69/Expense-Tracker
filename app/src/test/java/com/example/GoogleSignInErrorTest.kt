package com.example

import com.example.auth.GoogleSignInError
import com.example.auth.GoogleSignInFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every way Google sign-in can fail has to end in a sentence that is true and an action someone can
 * take. These tests pin the mapping; the actual sign-in needs a device.
 */
class GoogleSignInErrorTest {

    @Test
    fun `cancelling says nothing changed`() {
        val problem = GoogleSignInError.classify(
            "GetCredentialCancellationException",
            "The user cancelled the sign-in flow"
        )
        assertEquals(GoogleSignInFailure.CANCELLED, problem.failure)
        assertEquals("Sign-in cancelled. Nothing changed.", problem.message)
    }

    @Test
    fun `a missing or outdated play services is named as such`() {
        val problem = GoogleSignInError.classify(
            "GetCredentialProviderConfigurationException",
            "No provider available for com.google.android.gms.auth.api.identity"
        )
        assertEquals(GoogleSignInFailure.NO_PLAY_SERVICES, problem.failure)
        assertTrue(problem.message.contains("Google Play Services"))
    }

    @Test
    fun `no credential is reported as Google offering nothing, never as no account on the phone`() {
        val problem = GoogleSignInError.classify(
            "NoCredentialException",
            "No credential available on this device"
        )
        assertEquals(GoogleSignInFailure.NO_CREDENTIAL, problem.failure)
        assertTrue(problem.message.contains("did not offer an account"))
        assertFalse(problem.message.contains("There is no Google account"))
        assertTrue(problem.message.contains("Raw:"))
    }

    @Test
    fun `no credential asks Google once more with every account on the phone`() {
        val problem = GoogleSignInError.classify("NoCredentialException", "No credential available")
        assertTrue(GoogleSignInError.shouldRetryWithAllAccounts(problem))
        assertFalse(
            GoogleSignInError.shouldRetryWithAllAccounts(
                GoogleSignInError.classify("GetCredentialCancellationException", "cancelled")
            )
        )
        assertFalse(
            GoogleSignInError.shouldRetryWithAllAccounts(
                GoogleSignInError.classify("GetCredentialUnknownException", "ApiException: 10: x")
            )
        )
    }

    @Test
    fun `a network failure says to check the connection`() {
        val problem = GoogleSignInError.classify(
            "GetCredentialUnknownException",
            "java.net.UnknownHostException: Unable to resolve host accounts.google.com"
        )
        assertEquals(GoogleSignInFailure.NETWORK, problem.failure)
        assertTrue(problem.message.contains("connection"))
    }

    @Test
    fun `code 10 is reported as a build configuration problem and keeps the raw code`() {
        val problem = GoogleSignInError.classify(
            "GetCredentialUnknownException",
            "ApiException: 10: Developer console is not set up correctly."
        )
        assertEquals(GoogleSignInFailure.DEVELOPER_ERROR, problem.failure)
        assertTrue(problem.message.contains("code 10"))
        assertTrue(problem.message.contains("ApiException: 10"))
        assertTrue(problem.raw.contains("Developer console"))
    }

    @Test
    fun `anything unrecognised keeps the raw text so it can be diagnosed`() {
        val problem = GoogleSignInError.classify(
            "GetCredentialUnknownException",
            "some new failure with code 4242"
        )
        assertEquals(GoogleSignInFailure.UNKNOWN, problem.failure)
        assertTrue(problem.message.contains("4242"))
        assertTrue(problem.raw.contains("GetCredentialUnknownException"))
    }

    @Test
    fun `an unexpected credential type is not mistaken for success`() {
        val problem = GoogleSignInError.classify("UnexpectedCredential", "unexpected credential type: password")
        assertEquals(GoogleSignInFailure.UNKNOWN, problem.failure)
        assertTrue(problem.message.contains("password"))
    }

    @Test
    fun `a null message still classifies without crashing`() {
        val problem = GoogleSignInError.classify("GetCredentialInterruptedException", null)
        assertEquals(GoogleSignInFailure.NETWORK, problem.failure)
        assertEquals("GetCredentialInterruptedException", problem.raw)
    }
}

package com.example

import com.example.auth.LocalCredential
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The optional local login keeps a PBKDF2 record on the phone, never the passphrase itself.
 * These tests pin that behaviour without needing an emulator.
 */
class LocalCredentialTest {

    @Test
    fun `salt is random on every setup`() {
        val salts = (1..20).map { LocalCredential.newSalt() }
        assertEquals(20, salts.toSet().size)
        assertEquals(32, salts.first().length)
    }

    @Test
    fun `record is never the passphrase`() {
        val record = LocalCredential.newRecord("budget-1234")
        assertNotEquals("budget-1234", record)
        assertFalse(record.contains("budget"))
        assertEquals(5, record.split(":").size)
    }

    @Test
    fun `record carries its scheme and iteration count`() {
        val record = LocalCredential.newRecord("budget-1234")
        assertEquals(LocalCredential.SCHEME, LocalCredential.schemeOf(record))
        assertEquals(LocalCredential.ITERATIONS, LocalCredential.iterationsOf(record))
        assertTrue(record.startsWith("pbkdf2-hmac-sha256:1:600000:"))
    }

    @Test
    fun `two records for the same passphrase differ`() {
        val first = LocalCredential.newRecord("budget-1234")
        val second = LocalCredential.newRecord("budget-1234")
        assertNotEquals(first, second)
        assertTrue(LocalCredential.verify("budget-1234", first))
        assertTrue(LocalCredential.verify("budget-1234", second))
    }

    @Test
    fun `the right passphrase verifies and a wrong one does not`() {
        val record = LocalCredential.newRecord("budget-1234")
        assertTrue(LocalCredential.verify("budget-1234", record))
        assertFalse(LocalCredential.verify("budget-1235", record))
        assertFalse(LocalCredential.verify("", record))
    }

    @Test
    fun `surrounding spaces are ignored but inner ones are not`() {
        val record = LocalCredential.newRecord("budget-1234")
        assertTrue(LocalCredential.verify("  budget-1234  ", record))
        assertFalse(LocalCredential.verify("budget 1234", record))
    }

    @Test
    fun `a damaged or empty record never verifies`() {
        val record = LocalCredential.newRecord("budget-1234")
        assertFalse(LocalCredential.verify("budget-1234", ""))
        assertFalse(LocalCredential.verify("budget-1234", "nonsense"))
        assertFalse(LocalCredential.verify("budget-1234", record.replace("pbkdf2-hmac-sha256", "sha256")))
        assertFalse(LocalCredential.verify("budget-1234", record.substringBeforeLast(":")))
    }

    @Test
    fun `a changed iteration count or salt does not verify`() {
        val record = LocalCredential.newRecord("budget-1234")
        val parts = record.split(":").toMutableList()
        parts[2] = "1000"
        assertFalse(LocalCredential.verify("budget-1234", parts.joinToString(":")))
        parts[2] = LocalCredential.ITERATIONS.toString()
        parts[3] = LocalCredential.newSalt()
        assertFalse(LocalCredential.verify("budget-1234", parts.joinToString(":")))
    }

    @Test
    fun `short passphrases are refused`() {
        assertFalse(LocalCredential.isUsable(""))
        assertFalse(LocalCredential.isUsable("123"))
        assertFalse(LocalCredential.isUsable("   "))
        assertTrue(LocalCredential.isUsable("1234"))
    }
}

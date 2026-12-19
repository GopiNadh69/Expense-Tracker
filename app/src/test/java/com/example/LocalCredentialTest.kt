package com.example

import com.example.auth.LocalCredential
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The optional local login keeps a salted hash on the phone, never the passphrase itself.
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
    fun `hash is never the passphrase`() {
        val salt = LocalCredential.newSalt()
        val hash = LocalCredential.hash("budget-1234", salt)
        assertNotEquals("budget-1234", hash)
        assertFalse(hash.contains("budget"))
        assertEquals(64, hash.length)
    }

    @Test
    fun `same passphrase hashes differently under different salts`() {
        val first = LocalCredential.hash("budget-1234", LocalCredential.newSalt())
        val second = LocalCredential.hash("budget-1234", LocalCredential.newSalt())
        assertNotEquals(first, second)
    }

    @Test
    fun `the right passphrase verifies and a wrong one does not`() {
        val salt = LocalCredential.newSalt()
        val hash = LocalCredential.hash("budget-1234", salt)
        assertTrue(LocalCredential.verify("budget-1234", salt, hash))
        assertFalse(LocalCredential.verify("budget-1235", salt, hash))
        assertFalse(LocalCredential.verify("", salt, hash))
    }

    @Test
    fun `surrounding spaces are ignored but inner ones are not`() {
        val salt = LocalCredential.newSalt()
        val hash = LocalCredential.hash("budget-1234", salt)
        assertTrue(LocalCredential.verify("  budget-1234  ", salt, hash))
        assertFalse(LocalCredential.verify("budget 1234", salt, hash))
    }

    @Test
    fun `an empty stored hash never verifies`() {
        assertFalse(LocalCredential.verify("budget-1234", LocalCredential.newSalt(), ""))
        assertFalse(LocalCredential.verify("budget-1234", "", "abc"))
    }

    @Test
    fun `short passphrases are refused`() {
        assertFalse(LocalCredential.isUsable(""))
        assertFalse(LocalCredential.isUsable("123"))
        assertFalse(LocalCredential.isUsable("   "))
        assertTrue(LocalCredential.isUsable("1234"))
    }
}

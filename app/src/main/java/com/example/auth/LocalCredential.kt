package com.example.auth

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Turns a locally chosen passphrase into something safe to keep on the phone: a random salt plus a
 * SHA-256 hash of that salt and the passphrase. The passphrase itself is never stored and nothing
 * here touches the network. Free of Android imports so it can be unit tested on the JVM.
 */
object LocalCredential {

    /** Shortest passphrase accepted. Long enough to be worth typing, short enough to stay usable. */
    const val MIN_LENGTH = 4

    private const val SALT_BYTES = 16
    private const val HEX = "0123456789abcdef"

    fun isUsable(passphrase: String): Boolean = passphrase.trim().length >= MIN_LENGTH

    /** A fresh random salt, different on every setup. */
    fun newSalt(): String {
        val bytes = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(bytes)
        return toHex(bytes)
    }

    fun hash(passphrase: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt.toByteArray(Charsets.UTF_8))
        digest.update(passphrase.trim().toByteArray(Charsets.UTF_8))
        return toHex(digest.digest())
    }

    /** Constant-time comparison, so a wrong guess cannot be narrowed down by timing. */
    fun verify(passphrase: String, salt: String, expectedHash: String): Boolean {
        if (salt.isEmpty() || expectedHash.isEmpty()) return false
        return MessageDigest.isEqual(
            hash(passphrase, salt).toByteArray(Charsets.UTF_8),
            expectedHash.lowercase().toByteArray(Charsets.UTF_8)
        )
    }

    private fun toHex(bytes: ByteArray): String {
        val builder = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            builder.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return builder.toString()
    }
}

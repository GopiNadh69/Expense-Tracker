package com.example.auth

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Turns a locally chosen passphrase into a record that is safe to keep on the phone: a scheme tag,
 * a version, the iteration count, a random salt and a PBKDF2 digest. The passphrase itself is never
 * stored and nothing here touches the network. Free of Android imports so it can be unit tested on
 * the JVM.
 *
 * A stored record is colon separated so it can be read back and upgraded later without guessing how
 * it was made:
 *
 *     pbkdf2-hmac-sha256:1:600000:<salt hex>:<digest hex>
 */
object LocalCredential {

    /** Shortest passphrase accepted. Long enough to be worth typing, short enough to stay usable. */
    const val MIN_LENGTH = 4

    /** Current scheme, record version and work factor. OWASP's floor for PBKDF2-HMAC-SHA256. */
    const val SCHEME = "pbkdf2-hmac-sha256"
    const val VERSION = 1
    const val ITERATIONS = 600_000

    /**
     * Android only offers PBKDF2WithHmacSHA256 from API 26, and this app runs from API 24, so the
     * older algorithm is used there. Which one made a record is written into the record itself, so
     * a record made on an old phone still verifies on a new one.
     */
    private const val FALLBACK_SCHEME = "pbkdf2-hmac-sha1"
    private const val PRIMARY_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val FALLBACK_ALGORITHM = "PBKDF2WithHmacSHA1"

    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private const val FIELDS = 5
    private const char SEPARATOR = ':'
    private const val HEX = "0123456789abcdef"

    fun isUsable(passphrase: String): Boolean = passphrase.trim().length >= MIN_LENGTH

    /** A fresh random salt, different on every setup. */
    fun newSalt(): String {
        val bytes = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(bytes)
        return toHex(bytes)
    }

    /**
     * Builds the record to store. Two calls with the same passphrase give different records,
     * because each one draws its own salt.
     */
    fun newRecord(passphrase: String, iterations: Int = ITERATIONS): String {
        val salt = newSalt()
        val algorithm = primaryOrFallback()
        val scheme = if (algorithm == PRIMARY_ALGORITHM) SCHEME else FALLBACK_SCHEME
        val digest = derive(passphrase, salt, iterations, algorithm)
        return listOf(scheme, VERSION.toString(), iterations.toString(), salt, digest)
            .joinToString(SEPARATOR.toString())
    }

    /**
     * Checks a passphrase against a stored record in constant time. A damaged, empty or unknown
     * record never passes.
     */
    fun verify(passphrase: String, record: String): Boolean {
        val parts = record.split(SEPARATOR)
        if (parts.size != FIELDS) return false
        val scheme = parts[0]
        val iterations = parts[2].toIntOrNull() ?: return false
        val salt = parts[3]
        val expected = parts[4]
        if (salt.isEmpty() || expected.isEmpty() || iterations <= 0) return false
        val algorithm = when (scheme) {
            SCHEME -> PRIMARY_ALGORITHM
            FALLBACK_SCHEME -> FALLBACK_ALGORITHM
            else -> return false
        }
        val actual = try {
            derive(passphrase, salt, iterations, algorithm)
        } catch (_: Exception) {
            return false
        }
        return MessageDigest.isEqual(
            actual.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
    }

    /** The scheme tag a stored record carries, so it can be read back and upgraded later. */
    fun schemeOf(record: String): String? = record.split(SEPARATOR).getOrNull(0)

    fun iterationsOf(record: String): Int? = record.split(SEPARATOR).getOrNull(2)?.toIntOrNull()

    private fun primaryOrFallback(): String =
        try {
            SecretKeyFactory.getInstance(PRIMARY_ALGORITHM)
            PRIMARY_ALGORITHM
        } catch (_: Exception) {
            FALLBACK_ALGORITHM
        }

    private fun derive(
        passphrase: String,
        salt: String,
        iterations: Int,
        algorithm: String
    ): String {
        val spec = PBEKeySpec(passphrase.trim().toCharArray(), fromHex(salt), iterations, KEY_BITS)
        return toHex(SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded)
    }

    private fun toHex(bytes: ByteArray): String {
        val builder = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            builder.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return builder.toString()
    }

    private fun fromHex(text: String): ByteArray {
        require(text.length % 2 == 0) { "salt is not hex" }
        val out = ByteArray(text.length / 2)
        for (index in out.indices) {
            val high = HEX.indexOf(text[index * 2])
            val low = HEX.indexOf(text[index * 2 + 1])
            require(high >= 0 && low >= 0) { "salt is not hex" }
            out[index] = ((high shl 4) or low).toByte()
        }
        return out
    }
}

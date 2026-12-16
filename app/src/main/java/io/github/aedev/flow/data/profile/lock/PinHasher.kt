package io.github.aedev.flow.data.profile.lock

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Salted PBKDF2 of a PIN, so a stored lock can be checked but never read back. */
internal object PinHasher {
    const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16

    data class Hashed(
        val salt: String,
        val hash: String,
        val iterations: Int,
    )

    fun hash(
        pin: String,
        salt: ByteArray = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) },
        iterations: Int = ITERATIONS,
    ): Hashed =
        Hashed(
            salt = Base64.getEncoder().encodeToString(salt),
            hash = Base64.getEncoder().encodeToString(derive(pin, salt, iterations)),
            iterations = iterations,
        )

    fun matches(
        pin: String,
        salt: String,
        hash: String,
        iterations: Int,
    ): Boolean {
        val expected = runCatching { Base64.getDecoder().decode(hash) }.getOrNull() ?: return false
        val saltBytes = runCatching { Base64.getDecoder().decode(salt) }.getOrNull() ?: return false
        return MessageDigest.isEqual(derive(pin, saltBytes, iterations), expected)
    }

    private fun derive(
        pin: String,
        salt: ByteArray,
        iterations: Int,
    ): ByteArray =
        SecretKeyFactory
            .getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS))
            .encoded
}

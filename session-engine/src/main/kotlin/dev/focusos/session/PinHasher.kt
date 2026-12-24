package dev.focusos.session

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Recovery PIN for the trusted person. Only a salted PBKDF2 hash is ever stored. */
object PinHasher {
    private const val ITERATIONS = 120_000

    fun isValidPin(pin: String) = pin.length in 4..12 && pin.all { it.isDigit() }

    fun newSaltHex(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHex()

    fun hashHex(pin: String, saltHex: String): String {
        val spec = PBEKeySpec(pin.toCharArray(), saltHex.fromHex(), ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.toHex()
    }

    fun verify(pin: String, saltHex: String, expectedHashHex: String): Boolean {
        if (saltHex.isEmpty() || expectedHashHex.isEmpty() || !isValidPin(pin)) return false
        return MessageDigest.isEqual(hashHex(pin, saltHex).toByteArray(), expectedHashHex.toByteArray())
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun String.fromHex() = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

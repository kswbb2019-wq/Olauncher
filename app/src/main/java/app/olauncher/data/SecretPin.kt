package app.olauncher.data

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Password of the secret page. Kept as "length:salt:hash" (SHA-256 of salt and digits, hex),
 * never as the digits themselves. Nothing stored yet means [DEFAULT].
 */
object SecretPin {

    const val DEFAULT = "0911"
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 8

    fun isValid(pin: String) = pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

    fun encode(pin: String, salt: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }): String =
        "${pin.length}:${salt.hex()}:${hash(salt, pin).hex()}"

    fun matches(stored: String, pin: String): Boolean {
        val parts = stored.split(':')
        if (parts.size != 3) return pin == DEFAULT
        val salt = parts[1].unhex() ?: return pin == DEFAULT
        val hash = parts[2].unhex() ?: return pin == DEFAULT
        return MessageDigest.isEqual(hash, hash(salt, pin))
    }

    // Digits to type, so the page opens on the last one without pressing OK
    fun length(stored: String): Int =
        stored.substringBefore(':').toIntOrNull()?.takeIf { it in MIN_LENGTH..MAX_LENGTH } ?: DEFAULT.length

    private fun hash(salt: ByteArray, pin: String): ByteArray =
        MessageDigest.getInstance("SHA-256").run {
            update(salt)
            digest(pin.toByteArray(Charsets.UTF_8))
        }

    private fun ByteArray.hex() = buildString {
        for (b in this@hex) {
            append(Character.forDigit((b.toInt() shr 4) and 0xf, 16))
            append(Character.forDigit(b.toInt() and 0xf, 16))
        }
    }

    private fun String.unhex(): ByteArray? {
        if (length % 2 != 0 || isEmpty()) return null
        return ByteArray(length / 2) { i ->
            substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: return null
        }
    }
}

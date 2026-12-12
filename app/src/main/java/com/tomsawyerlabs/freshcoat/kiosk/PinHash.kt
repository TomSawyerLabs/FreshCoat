package com.tomsawyerlabs.freshcoat.kiosk

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The admin PIN, stored only as a salted PBKDF2-HMAC-SHA256 hash:
 * `pbkdf2-sha256$<iterations>$<salt, base64>$<hash, base64>`.
 * `scripts/pin-hash.ts` makes one.
 */
class PinHash private constructor(private val iterations: Int, private val salt: ByteArray, private val hash: ByteArray) {
    fun matches(pin: String): Boolean = MessageDigest.isEqual(derive(pin, salt, iterations, hash.size), hash)

    companion object {
        private const val SCHEME = "pbkdf2-sha256"
        private const val MIN_ITERATIONS = 100_000

        fun parse(text: String): PinHash {
            val parts = text.split('$')
            require(parts.size == 4 && parts[0] == SCHEME) { "admin.pin_hash must look like $SCHEME\$<iterations>\$<salt>\$<hash>" }
            val iterations = parts[1].toIntOrNull()
            require(iterations != null && iterations >= MIN_ITERATIONS) {
                "admin.pin_hash: at least $MIN_ITERATIONS iterations"
            }
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(parts[2])
            val hash = decoder.decode(parts[3])
            require(salt.size >= 16 && hash.size >= 32) { "admin.pin_hash: salt or hash too short" }
            return PinHash(iterations, salt, hash)
        }

        fun derive(pin: String, salt: ByteArray, iterations: Int, bytes: Int): ByteArray {
            val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, bytes * 8)
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }
    }
}

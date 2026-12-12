package com.tomsawyerlabs.freshcoat.kiosk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PinHashTest {
    @Test
    fun `matches the right PIN only`() {
        val hash = PinHash.parse(hashOf("2468"))
        assertTrue(hash.matches("2468"))
        assertFalse(hash.matches("2469"))
        assertFalse(hash.matches(""))
    }

    @Test
    fun `matches a hash made by WebCrypto's PBKDF2 (scripts pin-hash ts)`() {
        // Generated with scripts/pin-hash.ts for the PIN 1234.
        val fromScript = "pbkdf2-sha256\$310000\$AAECAwQFBgcICQoLDA0ODw==\$" + KNOWN_1234
        assertTrue(PinHash.parse(fromScript).matches("1234"))
    }

    @Test
    fun `rejects weak or malformed hashes`() {
        assertThrows(IllegalArgumentException::class.java) { PinHash.parse("1234") }
        assertThrows(IllegalArgumentException::class.java) {
            PinHash.parse("pbkdf2-sha256\$1000\$AAECAwQFBgcICQoLDA0ODw==\$$KNOWN_1234")
        }
        assertThrows(IllegalArgumentException::class.java) { PinHash.parse("md5\$310000\$a\$b") }
    }

    companion object {
        /** PBKDF2-HMAC-SHA256("1234", salt 00..0f, 310000, 32 bytes), base64. */
        const val KNOWN_1234 = "63U6g4LdQ+AmU/sl2BSGvNRoijvnVb7Qy5OK+Vtyc4c="

        fun hashOf(pin: String): String {
            val salt = ByteArray(16) { it.toByte() }
            val hash = PinHash.derive(pin, salt, 310_000, 32)
            val b64 = Base64.getEncoder()
            return "pbkdf2-sha256\$310000\$${b64.encodeToString(salt)}\$${b64.encodeToString(hash)}"
        }
    }
}

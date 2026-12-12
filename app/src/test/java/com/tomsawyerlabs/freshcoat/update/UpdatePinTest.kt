package com.tomsawyerlabs.freshcoat.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePinTest {
    private val sha = "a".repeat(64)

    @Test
    fun `parses a pin`() {
        val pin = UpdatePin.parse(
            """{"version_code": 42, "version_name": "abc123", "apk_url": "https://example.com/f.apk", "sha256": "$sha"}""",
        )
        assertEquals(42L, pin.versionCode)
        assertEquals("abc123", pin.versionName)
    }

    @Test
    fun `rejects a bad pin`() {
        assertThrows(IllegalArgumentException::class.java) {
            UpdatePin(1, "x", "http://example.com/f.apk", sha)
        }
        assertThrows(IllegalArgumentException::class.java) {
            UpdatePin(1, "x", "https://example.com/f.apk", "A".repeat(64))
        }
    }

    @Test
    fun `installs only a newer build`() {
        val pin = UpdatePin(10, "x", "https://example.com/f.apk", sha)
        assertTrue(Updater.shouldInstall(9, pin))
        assertFalse(Updater.shouldInstall(10, pin))
        assertFalse(Updater.shouldInstall(11, pin))
    }

    @Test
    fun `sha256 of bytes`() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Updater.sha256(ByteArray(0)))
    }
}

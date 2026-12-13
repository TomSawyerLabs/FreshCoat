package com.tomsawyerlabs.freshcoat.ha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HaUrlTest {
    @Test
    fun `the default parses`() {
        assertEquals("homeassistant.local", parseHaUrl(DEFAULT_HA_URL)?.host)
    }

    @Test
    fun `https to any host`() {
        assertEquals("ha.example.com", parseHaUrl(" https://ha.example.com ")?.host)
    }

    @Test
    fun `plain http only to local hosts`() {
        assertNull(parseHaUrl("http://ha.example.com"))
        assertNull(parseHaUrl("http://192.168.1.10:8123"))
        assertNull(parseHaUrl("http://local:8123"))
    }

    @Test
    fun `not a url`() {
        assertNull(parseHaUrl("homeassistant.local"))
        assertNull(parseHaUrl(""))
    }
}

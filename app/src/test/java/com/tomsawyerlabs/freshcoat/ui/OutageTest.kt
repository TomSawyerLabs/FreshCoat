package com.tomsawyerlabs.freshcoat.ui

import com.tomsawyerlabs.freshcoat.ha.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutageTest {
    private val noDns = ConnectionState.Disconnected("Unable to resolve host \"ha.example\"", noSuchHost = true)

    @Test
    fun `no network outranks what the last attempt said`() {
        val o = outage(networkUp = false, noDns, "ha.example")
        assertEquals("No network", o.title)
        assertTrue(o.fixableHere)
    }

    @Test
    fun `a name that doesn't resolve may be the tablet's Wi-Fi`() {
        val o = outage(networkUp = true, noDns, "ha.example")
        assertEquals("Can't find Home Assistant", o.title)
        assertEquals(noDns.reason, o.error)
        assertTrue(o.fixableHere)
    }

    @Test
    fun `an HA that doesn't answer isn't fixed from the tablet`() {
        assertFalse(outage(networkUp = true, ConnectionState.Disconnected("timeout"), "ha.example").fixableHere)
        assertFalse(outage(networkUp = true, null, "ha.example").fixableHere)
    }
}

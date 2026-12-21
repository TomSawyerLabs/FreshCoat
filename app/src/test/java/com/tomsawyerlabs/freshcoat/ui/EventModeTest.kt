package com.tomsawyerlabs.freshcoat.ui

import com.tomsawyerlabs.freshcoat.Fixtures
import com.tomsawyerlabs.freshcoat.config.GateConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventModeTest {
    private val gate = GateConfig("sensor.gate", "sensor.countdown", "script.open_gate", "timer.gate", hold = "switch.hold")

    @Test
    fun `event mode stays as it was while HA can't say`() {
        assertTrue(eventIsOn("on", was = false))
        assertFalse(eventIsOn("off", was = true))
        for (unknown in listOf("unavailable", "unknown", null)) {
            assertTrue(eventIsOn(unknown, was = true))
            assertFalse(eventIsOn(unknown, was = false))
        }
    }

    @Test
    fun `the gate is held elsewhere only when it is held without our timer`() {
        fun held(hold: String, timer: String) = gateHeldElsewhere(gate, Fixtures.states("switch.hold" to hold, "timer.gate" to timer))
        assertTrue(held("on", "idle"))
        assertFalse(held("on", "active"))
        assertFalse(held("off", "idle"))
        assertFalse(held("unavailable", "idle"))
        // Not knowing about the timer isn't knowing it's idle: keep the button.
        assertFalse(held("on", "unavailable"))
        assertFalse(gateHeldElsewhere(gate, emptyMap()))
        assertFalse(gateHeldElsewhere(gate.copy(hold = null), Fixtures.states("switch.hold" to "on", "timer.gate" to "idle")))
    }
}

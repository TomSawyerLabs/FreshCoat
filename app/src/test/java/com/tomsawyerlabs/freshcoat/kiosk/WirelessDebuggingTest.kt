package com.tomsawyerlabs.freshcoat.kiosk

import com.tomsawyerlabs.freshcoat.kiosk.WirelessDebugging.Companion.ANSWER_MS
import com.tomsawyerlabs.freshcoat.kiosk.WirelessDebugging.Companion.RETRY_MS
import com.tomsawyerlabs.freshcoat.kiosk.WirelessDebugging.Companion.SETTLE_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WirelessDebuggingTest {
    /** Android's side: the setting, and whether it trusts the access point. */
    private class Tablet(scope: TestScope, wifiUp: Boolean = true, on: Boolean = false, var trusted: Boolean = true) {
        val wifi = MutableStateFlow(wifiUp)
        val enabled = MutableStateFlow(on)
        var asked = 0

        init {
            val keeper = WirelessDebugging(wifi, enabled, turnOn = { asked++; enabled.value = trusted }, log = {})
            scope.backgroundScope.launch { keeper.run() }
        }
    }

    private fun TestScope.pass(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun `switches it on once Wi-Fi is up`() = runTest {
        val t = Tablet(this, wifiUp = false)
        pass(RETRY_MS)
        assertEquals(0, t.asked)
        t.wifi.value = true
        pass(SETTLE_MS)
        assertTrue(t.enabled.value)
        pass(RETRY_MS * 3)
        assertEquals(1, t.asked)
    }

    @Test
    fun `leaves it alone when it is already on`() = runTest {
        val t = Tablet(this, on = true)
        pass(RETRY_MS * 3)
        assertEquals(0, t.asked)
    }

    @Test
    fun `switches it back on after a change of access point`() = runTest {
        val t = Tablet(this)
        pass(SETTLE_MS + ANSWER_MS)
        t.enabled.value = false
        pass(SETTLE_MS)
        assertTrue(t.enabled.value)
        assertEquals(2, t.asked)
    }

    @Test
    fun `waits for Wi-Fi to come back after a drop`() = runTest {
        val t = Tablet(this)
        pass(SETTLE_MS + ANSWER_MS)
        t.enabled.value = false
        t.wifi.value = false
        pass(RETRY_MS)
        assertEquals(1, t.asked)
        t.wifi.value = true
        pass(SETTLE_MS)
        assertTrue(t.enabled.value)
    }

    @Test
    fun `an untrusted access point is tried once an hour, and again on reconnecting`() = runTest {
        val t = Tablet(this, trusted = false)
        pass(SETTLE_MS + ANSWER_MS)
        assertEquals(1, t.asked)
        pass(RETRY_MS - 1)
        assertEquals(1, t.asked)
        pass(1 + SETTLE_MS)
        assertEquals(2, t.asked)
        // A new connection may be a trusted one: no waiting out the hour.
        t.trusted = true
        t.wifi.value = false
        pass(1)
        t.wifi.value = true
        pass(SETTLE_MS)
        assertTrue(t.enabled.value)
        assertEquals(3, t.asked)
    }
}

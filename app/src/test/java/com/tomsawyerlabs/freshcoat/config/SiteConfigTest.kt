package com.tomsawyerlabs.freshcoat.config

import com.tomsawyerlabs.freshcoat.Fixtures
import com.tomsawyerlabs.freshcoat.lights.PinFixture
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteConfigTest {
    private fun parse(text: String) = SiteConfig.fromDashboard(Json.parseToJsonElement(text).jsonObject)

    private val good = Fixtures.configJson.replace("PIN_HASH", PinFixture.HASH)

    @Test
    fun `parses the example and lists every watched entity`() {
        val config = parse(good)
        assertEquals(30, config.idleReturnSeconds)
        assertTrue(config.devices.getValue("Wall Tablet").kiosk)
        val ids = config.entityIds()
        assertTrue("sensor.gate" in ids)
        assertTrue("climate.one" in ids)
        assertTrue("light.e_s_4" in ids)
        // gate ×3, bathroom ×2, back door, one thermostat, and 16 light channels.
        assertEquals(6 + 1 + 16, ids.size)
    }

    @Test
    fun `a missing key names itself`() {
        val e = assertThrows(ConfigException::class.java) { parse(good.replace("\"idle_return_seconds\": 30,", "")) }
        assertTrue(e.message!!, e.message!!.contains("idle_return_seconds"))
    }

    @Test
    fun `an unknown key is an error, not ignored`() {
        val e = assertThrows(ConfigException::class.java) { parse(good.replace("\"idle_return_seconds\": 30,", "\"idle_return_seconds\": 30, \"idle_retrun\": 5,")) }
        assertTrue(e.message!!, e.message!!.contains("idle_retrun"))
    }

    @Test
    fun `semantic checks`() {
        assertThrows(ConfigException::class.java) { parse(good.replace("\"half_off_channel\": 2", "\"half_off_channel\": 1")) }
        assertThrows(ConfigException::class.java) { parse(good.replace("\"wall\": \"east\"", "\"wall\": \"up\"")) }
        assertThrows(ConfigException::class.java) { parse(good.replace("https://example.com", "http://example.com")) }
        assertThrows(ConfigException::class.java) { parse(good.replace("\"open_script\": \"script.open_gate\"", "\"open_script\": \"switch.gate\"")) }
        assertThrows(ConfigException::class.java) { parse(good.replace("\"light.w_n_4\"", "\"light.w_n_4\", \"light.extra\"")) }
        assertThrows(ConfigException::class.java) { parse(good.replace(PinFixture.HASH, "1234")) }
    }

    @Test
    fun `no freshcoat key`() {
        assertThrows(ConfigException::class.java) { parse("""{"views": []}""") }
    }
}

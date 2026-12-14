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

    private val panels = """
        "cameras": [{"name": "Door", "rtsp_url": "rtsp://cams.example:8554/door"}],
        "weather": {"entity": "weather.home", "forecast_days": 5},
        "calendar": {"entity": "calendar.field", "title": "Field", "days": 7},
        "music": {"player": "media_player.speaker", "lyrics_path": "/local/lyrics.json"},
        "idle_return_seconds": 30,
    """.trimIndent()

    @Test
    fun `the panels are optional, and watched when present`() {
        val none = parse(good)
        assertTrue(none.cameras.isEmpty())
        assertEquals(null, none.weather)
        val all = parse(good.replace("\"idle_return_seconds\": 30,", panels))
        assertEquals("rtsp://cams.example:8554/door", all.cameras.single().rtspUrl)
        assertTrue(setOf("weather.home", "calendar.field", "media_player.speaker").all { it in all.entityIds() })
    }

    @Test
    fun `panel checks`() {
        val all = good.replace("\"idle_return_seconds\": 30,", panels)
        assertThrows(ConfigException::class.java) { parse(all.replace("rtsp://cams", "http://cams")) }
        assertThrows(ConfigException::class.java) { parse(all.replace("weather.home", "sensor.home")) }
        assertThrows(ConfigException::class.java) { parse(all.replace("\"days\": 7", "\"days\": 0")) }
        assertThrows(ConfigException::class.java) { parse(all.replace("\"/local/lyrics.json\"", "\"local/lyrics.json\"")) }
    }

    @Test
    fun `a camera crop`() {
        val crop = "\"rtsp_url\": \"rtsp://cams.example:8554/door\", \"crop\": {\"aspect\": \"16:9\", \"focus_y\": 0.6}"
        val all = good.replace("\"idle_return_seconds\": 30,", panels)
        val cropped = all.replace("\"rtsp_url\": \"rtsp://cams.example:8554/door\"", crop)
        val c = parse(cropped).cameras.single().crop!!
        assertEquals(16f / 9f, c.ratio, 1e-6f)
        assertEquals(0.6, c.focusY, 0.0)
        assertEquals(null, parse(all).cameras.single().crop)
        assertThrows(ConfigException::class.java) { parse(cropped.replace("16:9", "wide")) }
        assertThrows(ConfigException::class.java) { parse(cropped.replace("0.6", "1.5")) }
    }

    @Test
    fun `no freshcoat key`() {
        assertThrows(ConfigException::class.java) { parse("""{"views": []}""") }
    }
}

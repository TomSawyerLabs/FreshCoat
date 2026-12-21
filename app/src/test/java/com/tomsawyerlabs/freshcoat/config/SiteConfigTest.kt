package com.tomsawyerlabs.freshcoat.config

import com.tomsawyerlabs.freshcoat.Fixtures
import com.tomsawyerlabs.freshcoat.lights.PinFixture
import com.tomsawyerlabs.freshcoat.ui.Mdi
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

    private val pfms = """
        "pfms": {"url": "https://pfms.example.com", "pages": [
          {"name": "Match", "path": "/match", "icon": "flag-checkered"},
          {"name": "CSA", "path": "/csa", "icon": "lan-check"}
        ]},
        "idle_return_seconds": 30,
    """.trimIndent()

    private val pfmsTablet = "\"show_marker\": true, \"pfms\": true}"

    @Test
    fun `pfms pages`() {
        val withPfms = good.replace("\"idle_return_seconds\": 30,", pfms).replace("\"show_marker\": true}", pfmsTablet)
        val config = parse(withPfms)
        val p = config.pfms!!
        assertTrue(config.devices.getValue("Wall Tablet").pfms)
        assertEquals(listOf("/match", "/csa"), p.pages.map { it.path })
        assertEquals("https://pfms.example.com/csa", p.urlOf(p.pages[1]))
        // Off unless the tablet asks for it.
        assertEquals(false, parse(good.replace("\"idle_return_seconds\": 30,", pfms)).devices.getValue("Wall Tablet").pfms)
        // A tablet asking for pFMS on a site without it.
        val orphan = assertThrows(ConfigException::class.java) { parse(good.replace("\"show_marker\": true}", pfmsTablet)) }
        assertTrue(orphan.message!!, orphan.message!!.contains("devices.Wall Tablet.pfms"))
        assertThrows(ConfigException::class.java) { parse(withPfms.replace("https://pfms.example.com", "http://pfms.example.com")) }
        assertThrows(ConfigException::class.java) { parse(withPfms.replace("https://pfms.example.com", "https://pfms.example.com/match")) }
        assertThrows(ConfigException::class.java) { parse(withPfms.replace("\"/csa\"", "\"csa\"")) }
        assertThrows(ConfigException::class.java) { parse(withPfms.replace("lan-check", "lan")) }
        assertThrows(ConfigException::class.java) { parse(withPfms.replace("\"pages\": [", "\"pages\": [], \"x\": [")) }
    }

    @Test
    fun `event mode`() {
        val block = """"event": {"switch": "input_boolean.event", "page": "/line?kiosk"}, """
        val tablet = """"show_marker": true, "event_screen": true, "event_switch": true}"""
        val site = good.replace("\"idle_return_seconds\": 30,", block + pfms)
            .replace("\"show_marker\": true}", tablet)
            .replace(""""cancel_timer": "timer.gate"""", """"cancel_timer": "timer.gate", "hold": "switch.gate"""")
        val config = parse(site)
        assertTrue(config.devices.getValue("Wall Tablet").run { eventScreen && eventSwitch && !pfms })
        assertTrue(config.entityIds().containsAll(listOf("input_boolean.event", "switch.gate")))
        val page = config.event!!.site(config.pfms!!)
        assertEquals("https://pfms.example.com/line?kiosk", page.urlOf(page.pages.single()))
        // Off unless the site and the tablet ask for it.
        assertEquals(null, parse(good).event)
        assertEquals(false, parse(good).devices.getValue("Wall Tablet").run { eventScreen || eventSwitch })
        fun problem(text: String) = assertThrows(ConfigException::class.java) { parse(text) }.message!!
        assertTrue(problem(good.replace("\"show_marker\": true}", tablet)).contains("event_screen needs the site's event block"))
        assertTrue(problem(good.replace("\"idle_return_seconds\": 30,", "$block\"idle_return_seconds\": 30,")).contains("event needs the site's pfms block"))
        assertTrue(problem(site.replace("input_boolean.event", "switch.event")).contains("event.switch"))
        assertTrue(problem(site.replace("\"/line?kiosk\"", "\"line\"")).contains("event.page"))
    }

    @Test
    fun `up to five pfms pages, and every icon a config may name exists`() {
        fun site(n: Int) = PfmsConfig("https://pfms.example.com", List(n) { PfmsPage("Page $it", "/$it", PfmsPage.ICONS.first()) })
        site(5).validate()
        assertThrows(IllegalArgumentException::class.java) { site(6).validate() }
        PfmsPage.ICONS.forEach { assertEquals(it, Mdi.named(it).name) }
    }

    @Test
    fun `only the pfms origin opens`() {
        val p = PfmsConfig("https://pfms.example.com", listOf(PfmsPage("Match", "/match", "flag-checkered")))
        assertTrue(p.allows("https://pfms.example.com/csa"))
        assertTrue(p.allows("https://PFMS.example.com:443/1234?x=1#radio"))
        assertEquals(false, p.allows("http://pfms.example.com/csa"))
        assertEquals(false, p.allows("https://pfms.example.com:8443/"))
        assertEquals(false, p.allows("https://api.slack.com/apps"))
        assertEquals(false, p.allows("https://pfms.example.com.evil.test/"))
        assertEquals(false, p.allows("intent://scan/#Intent;scheme=zxing;end"))
        assertEquals(false, p.allows("not a url"))
    }

    @Test
    fun `show_printers hides the printers for that tablet only`() {
        val map = """
            {"width_ft": 100, "depth_ft": 40, "rotation": 0,
             "margin_ft": {"north": 14, "south": 14, "east": 2, "west": 2},
             "bar_inset_ft": 5, "bar_half_ft": 8, "half_off_channel": 2,
             "set_lights_script": "script.set_lights",
             "bays": [{"label": "1", "x_ft": 0, "width_ft": 100}],
             "columns": [],
             "printers": {"x_ft": 10, "y_ft": 10, "width_ft": 5, "height_ft": 5, "status_entities": ["sensor.p"]}}
        """.trimIndent()
        val site = parse(good).copy(warehouseMap = Json.decodeFromString(WarehouseMapConfig.serializer(), map))
        val profile = site.devices.getValue("Wall Tablet")
        assertTrue(profile.showPrinters)
        assertTrue(site.forDevice(profile) === site)
        assertEquals(null, site.forDevice(profile.copy(showPrinters = false)).warehouseMap!!.printers)
        assertTrue(site.warehouseMap!!.printers != null)
    }

    @Test
    fun `wireless_debugging is off unless the tablet asks for it`() {
        assertEquals(false, parse(good).devices.getValue("Wall Tablet").wirelessDebugging)
        val on = good.replace("\"show_marker\": true}", "\"show_marker\": true, \"wireless_debugging\": true}")
        assertTrue(parse(on).devices.getValue("Wall Tablet").wirelessDebugging)
    }

    @Test
    fun `music presets`() {
        val all = good.replace("\"idle_return_seconds\": 30,", panels)
        val presets = "\"lyrics_path\": \"/local/lyrics.json\", \"presets\": [" +
            "{\"number\": 1, \"name\": \"Radio\", \"image\": \"https://img.example/1.jpg\"}, {\"number\": 3, \"name\": \"Album\"}]"
        val withPresets = all.replace("\"lyrics_path\": \"/local/lyrics.json\"", presets)
        val p = parse(withPresets).music!!.presets
        assertEquals(listOf(1, 3), p.map { it.number })
        assertEquals(null, p[1].image)
        assertEquals(emptyList<MusicPreset>(), parse(all).music!!.presets)
        assertThrows(ConfigException::class.java) { parse(withPresets.replace("https://img.example", "http://img.example")) }
        assertThrows(ConfigException::class.java) { parse(withPresets.replace("\"number\": 3", "\"number\": 1")) }
        assertThrows(ConfigException::class.java) { parse(withPresets.replace("\"number\": 3", "\"number\": 0")) }
        assertThrows(ConfigException::class.java) { parse(withPresets.replace("\"Album\"", "\" \"")) }
    }

    @Test
    fun `no freshcoat key`() {
        assertThrows(ConfigException::class.java) { parse("""{"views": []}""") }
    }
}

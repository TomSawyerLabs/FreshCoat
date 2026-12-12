package com.tomsawyerlabs.freshcoat.lights

import com.tomsawyerlabs.freshcoat.Fixtures
import com.tomsawyerlabs.freshcoat.config.SiteConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LightZoneTest {
    private val stem = LightZone("Stem", listOf("light.a2", "light.a3"), listOf("light.a2"))

    @Test
    fun `stem states`() {
        assertEquals(ZoneState.On, stem.state(Fixtures.states("light.a2" to "on", "light.a3" to "on")))
        assertEquals(ZoneState.Off, stem.state(Fixtures.states("light.a2" to "off", "light.a3" to "off")))
        assertEquals(ZoneState.Half, stem.state(Fixtures.states("light.a2" to "off", "light.a3" to "on")))
        // The other strip on alone matches no level.
        assertEquals(ZoneState.Mixed, stem.state(Fixtures.states("light.a2" to "on", "light.a3" to "off")))
    }

    @Test
    fun `any member neither on nor off makes the zone unavailable`() {
        assertEquals(ZoneState.Unavailable(1), stem.state(Fixtures.states("light.a2" to "unavailable", "light.a3" to "on")))
        assertEquals(ZoneState.Unavailable(2), stem.state(emptyMap()))
    }

    @Test
    fun `a zone with no half_off never reads as Half`() {
        val bar = LightZone("Bar", listOf("light.a1", "light.a4"), emptyList())
        assertEquals(ZoneState.Mixed, bar.state(Fixtures.states("light.a1" to "on", "light.a4" to "off")))
    }

    @Test
    fun `half_off must be members`() {
        assertThrows(IllegalArgumentException::class.java) { LightZone("Bad", listOf("light.a"), listOf("light.b")) }
    }

    @Test
    fun `service data is what script set_lights takes`() {
        val data = stem.serviceData(Level.Half)
        assertEquals(listOf("light.a2", "light.a3"), data.getValue("members").jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("light.a2"), data.getValue("half_off").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("half", data.getValue("level").jsonPrimitive.content)
    }

    @Test
    fun `the map's Ts split bar and stem, and All lights spans every channel`() {
        val config = SiteConfig.fromDashboard(
            Json.parseToJsonElement(Fixtures.configJson.replace("PIN_HASH", PinFixture.HASH)).jsonObject,
        )
        val lights = ShopLights(config.shopMap)
        assertEquals(4, lights.ts.size)
        val westNorth = lights.ts.first()
        assertEquals(listOf("light.w_n_1", "light.w_n_4"), westNorth.bar.members)
        assertEquals(listOf("light.w_n_2", "light.w_n_3"), westNorth.stem.members)
        assertEquals(listOf("light.w_n_2"), westNorth.stem.halfOff)
        assertEquals(16, lights.all.members.size)
        assertEquals(4, lights.all.halfOff.size)

        // All lights Half: every channel on except channel 2, bars included.
        val half = lights.all.members.associateWith { if (it in lights.all.halfOff) "off" else "on" }
        assertEquals(ZoneState.Half, lights.all.state(Fixtures.states(*half.toList().toTypedArray())))
    }
}

object PinFixture {
    /** The PIN "1234", made by scripts/pin-hash.ts's scheme. Computed once in [com.tomsawyerlabs.freshcoat.kiosk.PinHashTest]. */
    val HASH: String by lazy { com.tomsawyerlabs.freshcoat.kiosk.PinHashTest.hashOf("1234") }
}

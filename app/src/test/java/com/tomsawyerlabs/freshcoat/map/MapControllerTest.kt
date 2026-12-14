package com.tomsawyerlabs.freshcoat.map

import com.tomsawyerlabs.freshcoat.config.WarehouseMapConfig
import com.tomsawyerlabs.freshcoat.ha.ConnectionState
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HaUser
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import com.tomsawyerlabs.freshcoat.lights.Level
import com.tomsawyerlabs.freshcoat.map.WarehouseScene.Action
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// advanceTimeBy and runCurrent: the clock of a test.
@OptIn(ExperimentalCoroutinesApi::class)
class MapControllerTest {
    private class Recorder : HomeAssistant {
        val calls = mutableListOf<String>()
        override val connection = MutableStateFlow<ConnectionState>(ConnectionState.Connected)
        override val states = MutableStateFlow<Map<String, EntityState>>(emptyMap())
        override fun watch(entityIds: Set<String>) = Unit
        override suspend fun callService(domain: String, service: String, data: JsonObject) {
            calls += "$domain.$service ${data.filterKeys { it != "entity_id" }.mapValues { (it.value as? JsonPrimitive)?.content ?: it.value.toString() }}"
        }
        override suspend fun fetchFromService(domain: String, service: String, entityId: String, data: JsonObject) = error("unused")
        override val baseUrl = "https://ha.example.com/".toHttpUrl()
        override val dashboardUpdates = emptyFlow<String>()
        override suspend fun lovelaceConfig(urlPath: String) = error("unused")
        override suspend fun currentUser() = HaUser("t", "t", isAdmin = false)
    }

    private val config = Json.decodeFromString(
        WarehouseMapConfig.serializer(),
        """
        {
          "width_ft": 100, "depth_ft": 40, "rotation": 0,
          "margin_ft": {"north": 14, "south": 14, "east": 2, "west": 2},
          "bar_inset_ft": 5, "bar_half_ft": 8, "half_off_channel": 2,
          "set_lights_script": "script.set_lights",
          "bays": [],
          "columns": [{"name": "A", "x_ft": 30, "north": ["light.n1", "light.n2", "light.n3", "light.n4"], "south": ["light.s1", "light.s2", "light.s3", "light.s4"]}],
          "hvac_master": {"entity": "climate.all", "wall": "south", "from_ft": 40, "to_ft": 70,
            "quick": [{"name": "Full heat", "hvac_mode": "heat", "temperature": 86, "fan_mode": "high"}]}
        }
        """,
    )
    private val scene = WarehouseScene(WarehouseGeometry(config, 0))

    private fun climate(id: String, mode: String, target: Double) = id to EntityState(
        id,
        mode,
        JsonObject(mapOf("temperature" to JsonPrimitive(target), "target_temp_step" to JsonPrimitive(1), "min_temp" to JsonPrimitive(61), "max_temp" to JsonPrimitive(86))),
        0.0,
    )

    private fun TestScope.controller(ha: HomeAssistant) = MapController(backgroundScope, ha)

    @Test
    fun `setpoint taps add up and send once they settle`() = runTest {
        val ha = Recorder()
        val c = controller(ha)
        val states = mapOf(climate("climate.ne", "heat", 70.0))
        repeat(3) { c.tap(scene, Action.Step("climate.ne", "NE", 1, false), states) }
        assertEquals(73.0, c.drafts["climate.ne"])
        advanceTimeBy(MapController.SETTLE_MS + 1)
        runCurrent()
        assertEquals(listOf("climate.set_temperature {temperature=73.0}"), ha.calls)
        // Shown until HA has it.
        assertEquals(73.0, c.drafts["climate.ne"])
        c.settle(scene, mapOf(climate("climate.ne", "heat", 73.0)))
        assertNull(c.drafts["climate.ne"])
    }

    @Test
    fun `a unit that is off refuses a setpoint, the master does not`() = runTest {
        val ha = Recorder()
        val c = controller(ha)
        val states = mapOf(climate("climate.ne", "off", 70.0), climate("climate.all", "off", 70.0))
        c.tap(scene, Action.Step("climate.ne", "NE", 1, false), states)
        assertNull(c.drafts["climate.ne"])
        assertNotNull(c.message)
        c.tap(scene, Action.Step("climate.all", "All HVAC", -1, true), states)
        assertEquals(69.0, c.drafts["climate.all"])
    }

    @Test
    fun `a quick setting sends temperature and fan before the mode`() = runTest {
        val ha = Recorder()
        val c = controller(ha)
        c.tap(scene, Action.MasterQuick(config.hvacMaster!!.quick.single()), emptyMap())
        runCurrent()
        assertEquals(
            listOf("climate.set_temperature {temperature=86.0}", "climate.set_fan_mode {fan_mode=high}", "climate.set_hvac_mode {hvac_mode=heat}"),
            ha.calls,
        )
    }

    @Test
    fun `a stem tap cycles On, Half, Off and stays pending until the lights get there`() = runTest {
        val ha = Recorder()
        val c = controller(ha)
        val t = scene.ts.first()
        val on = t.channels.associateWith { EntityState(it, "on", JsonObject(emptyMap()), 0.0) }
        c.tap(scene, Action.CycleStem(t.stem), on)
        runCurrent()
        assertEquals(Level.Half, c.pending[t.stem.name])
        assertTrue(ha.calls.single(), ha.calls.single().startsWith("script.set_lights"))
        c.settle(scene, on + (t.channels[1] to EntityState(t.channels[1], "off", JsonObject(emptyMap()), 0.0)))
        assertNull(c.pending[t.stem.name])
    }
}

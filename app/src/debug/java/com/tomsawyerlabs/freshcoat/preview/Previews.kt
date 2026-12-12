package com.tomsawyerlabs.freshcoat.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.tomsawyerlabs.freshcoat.config.SiteConfig
import com.tomsawyerlabs.freshcoat.ha.ConnectionState
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HaUser
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import com.tomsawyerlabs.freshcoat.map.ShopMap
import com.tomsawyerlabs.freshcoat.ui.FreshCoatTheme
import com.tomsawyerlabs.freshcoat.ui.MainScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

// Debug-only previews (`android preview render`, or the IDE), with a made-up
// site: the real config lives only in Home Assistant.

private class FakeHomeAssistant(states: Map<String, EntityState>) : HomeAssistant {
    override val connection: StateFlow<ConnectionState> = MutableStateFlow(ConnectionState.Connected)
    override val states: StateFlow<Map<String, EntityState>> = MutableStateFlow(states)
    override fun watch(entityIds: Set<String>) = Unit
    override suspend fun callService(domain: String, service: String, data: JsonObject) = Unit
    override suspend fun lovelaceConfig(urlPath: String): JsonObject = error("previews have no dashboards")
    override suspend fun currentUser() = HaUser("preview", "Wall Tablet", isAdmin = false)
}

private val columns = listOf("A" to 20, "B" to 50, "C" to 80, "D" to 110)

private fun lights(column: String, side: String) = (1..4).map { "light.${column.lowercase()}_${side}_$it" }

private val config: SiteConfig = run {
    val columnsJson = columns.joinToString(",") { (name, x) ->
        val north = lights(name, "n").joinToString(",") { "\"$it\"" }
        val south = lights(name, "s").joinToString(",") { "\"$it\"" }
        """{"name": "$name", "x_ft": $x, "north": [$north], "south": [$south]}"""
    }
    val json = """
    {
      "views": [],
      "freshcoat": {
        "devices": {"Wall Tablet": {"name": "Wall Tablet", "kiosk": true, "keep_screen_on": true, "show_marker": true}},
        "admin": {"pin_hash": "pbkdf2-sha256${'$'}310000${'$'}pbVGvhvd0YfmyOXkdGrBsQ==${'$'}JV82H2XbWIDB/jEiMDYJzMMqzQlPlDkqk+t9IueAA+Q=", "unlock_minutes": 5},
        "update": {"pin_url": "https://example.com/freshcoat/pin.json", "check_minutes": 15},
        "idle_return_seconds": 60,
        "gate": {"state": "sensor.gate", "countdown": "sensor.gate_countdown", "open_script": "script.open_gate", "cancel_timer": "timer.gate"},
        "bathroom": {"timer": "timer.bath", "countdown": "sensor.bath_countdown", "unlock_script": "script.unlock_bath"},
        "lockup": {"script": "script.lockup", "back_door": "binary_sensor.back_door"},
        "thermostats": [
          {"entity": "climate.nw", "name": "North West"}, {"entity": "climate.ne", "name": "North East"},
          {"entity": "climate.sw", "name": "South West"}, {"entity": "climate.se", "name": "South East"}
        ],
        "hvac_modes": ["off", "heat", "cool", "heat_cool"],
        "shop_map": {
          "width_ft": 130, "depth_ft": 64, "bar_inset_ft": 6, "bar_half_ft": 8,
          "half_off_channel": 2,
          "set_lights_script": "script.set_lights",
          "bays": [{"label": "1", "x_ft": 0, "width_ft": 65}, {"label": "2", "x_ft": 65, "width_ft": 65}],
          "columns": [$columnsJson],
          "areas": [{"label": "Office", "x_ft": 8, "y_ft": 56, "width_ft": 14, "height_ft": 8}],
          "doors": [{"label": "Front", "wall": "east", "from_ft": 40, "to_ft": 46}],
          "field": {"game": "rebuilt", "x_ft": 70, "y_ft": 44, "red": "east", "red_outpost": "north"},
          "marker": {"label": "You are here", "x_ft": 127, "y_ft": 43}
        }
      }
    }
    """.trimIndent()
    SiteConfig.fromDashboard(Json.parseToJsonElement(json).jsonObject)
}

private fun state(id: String, s: String, vararg attrs: Pair<String, Any>) = id to EntityState(
    id,
    s,
    JsonObject(attrs.associate { (k, v) -> k to if (v is Number) JsonPrimitive(v) else JsonPrimitive(v.toString()) }),
    0.0,
)

private fun climate(id: String, mode: String, current: Double, target: Double) =
    state(id, mode, "current_temperature" to current, "temperature" to target, "min_temp" to 45, "max_temp" to 90, "target_temp_step" to 1)

private val states: Map<String, EntityState> = buildMap {
    // A mix: column A all on, B half (stem channel off), C off, D one light unavailable.
    for ((name, _) in columns) {
        for (side in listOf("n", "s")) {
            lights(name, side).forEachIndexed { i, id ->
                val s = when (name) {
                    "A" -> "on"
                    "B" -> if (i == 1) "off" else "on"
                    "C" -> "off"
                    else -> if (side == "s" && i == 3) "unavailable" else "on"
                }
                put(id, EntityState(id, s, JsonObject(emptyMap()), 0.0))
            }
        }
    }
    listOf(
        state("sensor.gate", "open"),
        state("sensor.gate_countdown", "4:32"),
        state("timer.bath", "idle"),
        state("sensor.bath_countdown", "idle"),
        state("binary_sensor.back_door", "on"),
        climate("climate.nw", "heat", 64.0, 68.0),
        climate("climate.ne", "cool", 74.5, 72.0),
        climate("climate.sw", "off", 61.0, 65.0),
        climate("climate.se", "heat_cool", 70.0, 70.0),
    ).forEach { (k, v) -> put(k, v) }
}

private val ha = FakeHomeAssistant(states)

@Preview(name = "Main, landscape", widthDp = 1280, heightDp = 800)
@Composable
fun MainLandscapePreview() = FreshCoatTheme { MainScreen(config, states, ha, onOpenLights = {}) }

@Preview(name = "Main, portrait", widthDp = 800, heightDp = 1280)
@Composable
fun MainPortraitPreview() = FreshCoatTheme { MainScreen(config, states, ha, onOpenLights = {}) }

@Preview(name = "Map, landscape", widthDp = 1280, heightDp = 800)
@Composable
fun MapLandscapePreview() = FreshCoatTheme { ShopMap(config.shopMap, states, ha, showMarker = true) }

@Preview(name = "Map, portrait", widthDp = 800, heightDp = 1280)
@Composable
fun MapPortraitPreview() = FreshCoatTheme { ShopMap(config.shopMap, states, ha, showMarker = true) }

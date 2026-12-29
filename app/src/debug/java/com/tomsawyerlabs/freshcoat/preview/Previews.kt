package com.tomsawyerlabs.freshcoat.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.tomsawyerlabs.freshcoat.config.CameraConfig
import com.tomsawyerlabs.freshcoat.config.EventConfig
import com.tomsawyerlabs.freshcoat.config.PfmsConfig
import com.tomsawyerlabs.freshcoat.config.SiteConfig
import com.tomsawyerlabs.freshcoat.ha.ConnectionState
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HaUser
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import com.tomsawyerlabs.freshcoat.map.ShopMap
import com.tomsawyerlabs.freshcoat.ui.EventScreen
import com.tomsawyerlabs.freshcoat.ui.FreshCoatTheme
import com.tomsawyerlabs.freshcoat.ui.MainScreen
import com.tomsawyerlabs.freshcoat.ui.Outage
import com.tomsawyerlabs.freshcoat.ui.OutageScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.time.LocalDate

// Debug-only previews (`android preview render`, or the IDE), with a made-up
// site: the real config lives only in Home Assistant.

private class FakeHomeAssistant(states: Map<String, EntityState>) : HomeAssistant {
    override val connection: StateFlow<ConnectionState> = MutableStateFlow(ConnectionState.Connected)
    override val states: StateFlow<Map<String, EntityState>> = MutableStateFlow(states)
    override fun watch(entityIds: Set<String>) = Unit
    override suspend fun callService(domain: String, service: String, data: JsonObject) = Unit
    override suspend fun fetchFromService(domain: String, service: String, entityId: String, data: JsonObject): JsonObject =
        Json.parseToJsonElement(
            when (service) {
                "get_forecasts" -> FORECAST
                "get_events" -> EVENTS
                else -> error("previews have no $service")
            },
        ).jsonObject
    override val baseUrl = "https://ha.example.com/".toHttpUrl()
    override val dashboardUpdates = kotlinx.coroutines.flow.emptyFlow<String>()
    override suspend fun lovelaceConfig(urlPath: String): JsonObject = error("previews have no dashboards")
    override suspend fun currentUser() = HaUser("preview", "Wall Tablet", isAdmin = false)
}

private val columns = listOf("A" to 20, "B" to 50, "C" to 80, "D" to 110)

private fun lights(column: String, side: String) = (1..4).map { "light.${column.lowercase()}_${side}_$it" }

private fun columnsJson(extra: (String) -> String = { "" }) = columns.joinToString(",") { (name, x) ->
    val north = lights(name, "n").joinToString(",") { "\"$it\"" }
    val south = lights(name, "s").joinToString(",") { "\"$it\"" }
    """{"name": "$name", "x_ft": $x, "north": [$north], "south": [$south]${extra(name)}}"""
}

/** The made-up site; [extra] is more `freshcoat` keys, each followed by a comma. */
private fun site(extra: String = ""): SiteConfig {
    val json = """
    {
      "views": [],
      "freshcoat": {
        $extra
        "devices": {"Wall Tablet": {"name": "Wall Tablet", "kiosk": true, "keep_screen_on": true, "show_marker": true}},
        "admin": {"pin_hash": "pbkdf2-sha256${'$'}310000${'$'}pbVGvhvd0YfmyOXkdGrBsQ==${'$'}JV82H2XbWIDB/jEiMDYJzMMqzQlPlDkqk+t9IueAA+Q=", "unlock_minutes": 5},
        "update": {"pin_url": "https://example.com/freshcoat/pin.json", "check_minutes": 15},
        "idle_return_seconds": 60,
        "gate": {"state": "sensor.gate", "countdown": "sensor.gate_countdown", "open_script": "script.open_gate", "cancel_timer": "timer.gate"},
        "bathroom": {"timer": "timer.bath", "countdown": "sensor.bath_countdown", "unlock_script": "script.unlock_bath"},
        "lockup": {"script": "script.lockup", "back_door": "binary_sensor.back_door"},
        "cameras": [{"name": "Front Door", "rtsp_url": "rtsp://cams.example:8554/door"}, {"name": "Lobby", "rtsp_url": "rtsp://cams.example:8554/lobby"}],
        "weather": {"entity": "weather.home", "forecast_days": 6},
        "calendar": {"entity": "calendar.field", "title": "Field Reservations", "days": 7},
        "music": {"player": "media_player.speaker"},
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
          "columns": [${columnsJson()}],
          "areas": [{"label": "Office", "x_ft": 8, "y_ft": 56, "width_ft": 14, "height_ft": 8}],
          "doors": [{"label": "Front", "wall": "east", "from_ft": 40, "to_ft": 46}],
          "field": {"game": "rebuilt", "x_ft": 70, "y_ft": 44, "red": "east", "red_outpost": "north"},
          "marker": {"label": "You are here", "x_ft": 127, "y_ft": 43}
        }
      }
    }
    """.trimIndent()
    return SiteConfig.fromDashboard(Json.parseToJsonElement(json).jsonObject)
}

private val config: SiteConfig = site()

/** The same building as a warehouse map: heat pumps at the corners, a master, doors and things on the floor. */
private val warehouseConfig: SiteConfig = site(
    """
    "warehouse_map": {
      "width_ft": 130, "depth_ft": 64, "rotation": 90,
      "margin_ft": {"north": 14, "south": 14, "east": 2, "west": 2},
      "bar_inset_ft": 6, "bar_half_ft": 8, "half_off_channel": 2,
      "set_lights_script": "script.set_lights",
      "bays": [{"label": "1", "x_ft": 0, "width_ft": 65}, {"label": "2", "x_ft": 65, "width_ft": 65}],
      "columns": [${columnsJson { ", \"temperature\": \"sensor.temp_${it.lowercase()}\"" }}],
      "all_lights": {"wall": "north", "from_ft": 45, "to_ft": 85},
      "climate": [
        {"entity": "climate.nw", "name": "NW", "wall": "north", "x_ft": 15, "follow": "input_boolean.follow_nw"},
        {"entity": "climate.ne", "name": "NE", "wall": "north", "x_ft": 115, "follow": "input_boolean.follow_ne"},
        {"entity": "climate.sw", "name": "SW", "wall": "south", "x_ft": 15, "follow": "input_boolean.follow_sw"},
        {"entity": "climate.se", "name": "SE", "wall": "south", "x_ft": 115}
      ],
      "hvac_master": {"entity": "climate.all", "wall": "south", "from_ft": 45, "to_ft": 85, "quick": [
        {"name": "Full heat", "hvac_mode": "heat", "temperature": 86, "fan_mode": "high"},
        {"name": "Warm", "hvac_mode": "heat", "temperature": 70, "fan_mode": "auto"},
        {"name": "Off", "hvac_mode": "off"}
      ]},
      "speakers": {"wall": "north", "x_ft": [35, 95]},
      "rollups": [{"entity": "binary_sensor.rollup", "name": "Rollup", "wall": "south", "from_ft": 58, "to_ft": 72}],
      "swing_doors": [{"entity": "binary_sensor.front_door", "name": "Front", "wall": "east", "hinge_ft": 40, "toward": "north", "width_ft": 3.5}],
      "features": [
        {"kind": "zone", "points_ft": [[0, 48], [22, 48], [22, 64], [0, 64]]},
        {"kind": "walls", "segments_ft": [[0, 48, 18, 48], [22, 48, 22, 64]]},
        {"kind": "desk", "x_ft": 11, "y_ft": 56, "half_ft": 4, "radius_ft": 3, "quarters": ["ne", "nw", "sw"]},
        {"kind": "storage", "label": "Shelves", "x_ft": 124, "y_ft": 2, "width_ft": 4, "height_ft": 20, "dividers_y_ft": [7, 12, 17]},
        {"kind": "box", "label": "Exhaust", "x_ft": 126, "y_ft": 30, "width_ft": 3, "height_ft": 8, "entity": "switch.exhaust"},
        {"kind": "fan", "x_ft": 65, "y_ft": 10, "radius_ft": 4, "blades": 6, "entity": "fan.big"},
        {"kind": "circle", "label": "Robot cart", "x_ft": 100, "y_ft": 54, "radius_ft": 2}
      ],
      "grid": {"step_ft": 10},
      "labels": [{"text": "Office", "x_ft": 11, "y_ft": 50}],
      "printers": {"x_ft": 2, "y_ft": 2, "width_ft": 16, "height_ft": 6, "status_entities": ["sensor.p1_print_status", "sensor.p2_print_status", "sensor.p3_print_status"]},
      "field": {"game": "rebuilt", "x_ft": 70, "y_ft": 44, "red": "east", "red_outpost": "north"},
      "here": {"label": "You are here", "x_ft": 127, "y_ft": 43}
    },
    """,
)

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
        state("weather.home", "partlycloudy", "temperature" to 58, "temperature_unit" to "°F", "humidity" to 71),
        state("calendar.field", "off"),
        state("media_player.speaker", "playing", "media_title" to "A Fairly Long Song Title", "media_artist" to "Some Band"),
    ).forEach { (k, v) -> put(k, v) }
}

private val ha = FakeHomeAssistant(states)

/**
 * Plausible states for every entity [site] reads that [known] lacks, by
 * domain, so any config can be looked at without its Home Assistant.
 */
private fun withFakes(site: SiteConfig, known: Map<String, EntityState>): Map<String, EntityState> =
    known + (site.entityIds() - known.keys).sorted().withIndex().associate { (i, id) ->
        id to when (id.substringBefore('.')) {
            "light", "switch", "fan", "input_boolean" -> EntityState(id, if (i % 3 == 0) "off" else "on", JsonObject(emptyMap()), 0.0)
            "binary_sensor" -> EntityState(id, if (i % 4 == 0) "on" else "off", JsonObject(emptyMap()), 0.0)
            "climate" -> climate(id, if (i % 4 == 1) "off" else "heat", 60.0 + i % 7, 70.0).second
            "sensor" -> when {
                id.endsWith("print_status") -> state(id, listOf("running", "finish", "idle", "failed")[i % 4]).second
                else -> state(id, "${48 + i % 9}.4", "unit_of_measurement" to "°F").second
            }
            else -> EntityState(id, "unknown", JsonObject(emptyMap()), 0.0)
        }
    }

private val warehouseStates = withFakes(warehouseConfig, states)

private val warehouseHa = FakeHomeAssistant(warehouseStates)

@Composable
private fun Main(site: SiteConfig, states: Map<String, EntityState>, ha: HomeAssistant) =
    MainScreen(site, states, ha, OkHttpClient(), onOpenLights = {}, showMarker = true, turnMap = true, eventSwitch = site.event != null, lastTouch = 0L)

@Preview(name = "Main, landscape", widthDp = 1280, heightDp = 800)
@Composable
fun MainLandscapePreview() = FreshCoatTheme { Main(config, states, ha) }

@Preview(name = "Main, portrait", widthDp = 800, heightDp = 1280)
@Composable
fun MainPortraitPreview() = FreshCoatTheme { Main(config, states, ha) }

@Preview(name = "Warehouse, landscape", widthDp = 1280, heightDp = 720)
@Composable
fun WarehouseLandscapePreview() = FreshCoatTheme { Main(warehouseConfig, warehouseStates, warehouseHa) }

@Preview(name = "Warehouse, portrait", widthDp = 800, heightDp = 1280)
@Composable
fun WarehousePortraitPreview() = FreshCoatTheme { Main(warehouseConfig, warehouseStates, warehouseHa) }

private val event = EventConfig("input_boolean.event_mode", "/line?kiosk")

private val eventSite = warehouseConfig.copy(pfms = PfmsConfig("https://pfms.example.com", emptyList()), event = event)

private val eventStates = warehouseStates + state(event.switch, "on")

@Preview(name = "Warehouse with the event switch", widthDp = 1280, heightDp = 800)
@Composable
fun EventSwitchPreview() = FreshCoatTheme { Main(eventSite, eventStates, warehouseHa) }

@Preview(name = "Event mode", widthDp = 1920, heightDp = 1080)
@Composable
fun EventScreenPreview() = FreshCoatTheme { EventScreen(eventSite, event, eventStates, warehouseHa, onStaff = {}) }

@Preview(name = "Can't find Home Assistant", widthDp = 1280, heightDp = 800)
@Composable
fun OutagePreview() = FreshCoatTheme {
    OutageScreen(Outage("Can't find Home Assistant", "This tablet is on a network, but looking up ha.example.com (DNS) fails.", "Unable to resolve host \"ha.example.com\"", fixableHere = true), onAdmin = {})
}

@Preview(name = "Map, landscape", widthDp = 1280, heightDp = 800)
@Composable
fun MapLandscapePreview() = FreshCoatTheme { ShopMap(config.shopMap, states, ha, showMarker = true) }

@Preview(name = "Map, portrait", widthDp = 800, heightDp = 1280)
@Composable
fun MapPortraitPreview() = FreshCoatTheme { ShopMap(config.shopMap, states, ha, showMarker = true) }

private val today: LocalDate = LocalDate.now()

private val FORECAST = """{"forecast": [${(0..6).joinToString(",") { i ->
    val c = listOf("sunny", "partlycloudy", "rainy", "cloudy", "pouring", "sunny", "fog")[i]
    """{"datetime": "${today.plusDays(i.toLong())}T20:00:00+00:00", "condition": "$c", "temperature": ${60 + i}, "templow": ${44 + i}, "precipitation_probability": ${i * 15}}"""
}}]}"""

private val EVENTS = """{"events": [
  {"start": "${today}T09:00:00-08:00", "end": "${today}T11:00:00-08:00", "summary": "Team 1234 practice"},
  {"start": "${today}T18:00:00-08:00", "end": "${today}T21:00:00-08:00", "summary": "Team 5678 practice", "location": "Full field"},
  {"start": "${today.plusDays(2)}", "end": "${today.plusDays(3)}", "summary": "Field reset"},
  {"start": "${today.plusDays(4)}T10:00:00-08:00", "end": "${today.plusDays(4)}T12:00:00-08:00", "summary": "Scrimmage"}
]}"""

/**
 * For [PreviewActivity]: the main screen of the made-up warehouse, or of
 * [dashboardJson] (a real `freshcoat-config` dashboard, kept out of the repo)
 * with made-up states; its cameras optionally pointed at a real stream.
 */
@Composable
fun MainOnDevice(rtspUrl: String?, dashboardJson: String?) = FreshCoatTheme {
    val base = dashboardJson?.let { SiteConfig.fromDashboard(Json.parseToJsonElement(it).jsonObject) } ?: warehouseConfig
    val site = if (rtspUrl == null) base else base.copy(cameras = listOf(CameraConfig("Camera", rtspUrl), CameraConfig("Second", rtspUrl)))
    val siteStates = if (dashboardJson == null) warehouseStates else withFakes(site, emptyMap())
    Main(site, siteStates, FakeHomeAssistant(siteStates))
}

package com.tomsawyerlabs.freshcoat

import com.tomsawyerlabs.freshcoat.ha.EntityState
import kotlinx.serialization.json.JsonObject

/** Made-up config for tests: the real one lives only in Home Assistant. */
object Fixtures {
    fun channels(prefix: String) = (1..4).map { "light.${prefix}_$it" }

    val configJson = """
    {
      "views": [],
      "freshcoat": {
        "devices": {
          "Wall Tablet": {"name": "Wall Tablet", "kiosk": true, "keep_screen_on": true, "show_marker": true}
        },
        "admin": {"pin_hash": "PIN_HASH", "unlock_minutes": 5},
        "update": {"pin_url": "https://example.com/freshcoat/pin.json", "check_minutes": 15},
        "idle_return_seconds": 30,
        "gate": {"state": "sensor.gate", "countdown": "sensor.gate_countdown", "open_script": "script.open_gate", "cancel_timer": "timer.gate"},
        "bathroom": {"timer": "timer.bath", "countdown": "sensor.bath_countdown", "unlock_script": "script.unlock_bath"},
        "lockup": {"script": "script.lockup", "back_door": "binary_sensor.back"},
        "thermostats": [{"entity": "climate.one", "name": "One"}],
        "hvac_modes": ["off", "heat", "cool", "auto"],
        "shop_map": {
          "width_ft": 100, "depth_ft": 60, "bar_inset_ft": 5, "bar_half_ft": 7,
          "half_off_channel": 2,
          "set_lights_script": "script.set_lights",
          "bays": [{"label": "1", "x_ft": 0, "width_ft": 50}, {"label": "2", "x_ft": 50, "width_ft": 50}],
          "columns": [
            {"name": "West", "x_ft": 25, "north": ["light.w_n_1", "light.w_n_2", "light.w_n_3", "light.w_n_4"], "south": ["light.w_s_1", "light.w_s_2", "light.w_s_3", "light.w_s_4"]},
            {"name": "East", "x_ft": 75, "north": ["light.e_n_1", "light.e_n_2", "light.e_n_3", "light.e_n_4"], "south": ["light.e_s_1", "light.e_s_2", "light.e_s_3", "light.e_s_4"]}
          ],
          "areas": [{"label": "Office", "x_ft": 10, "y_ft": 50}],
          "doors": [{"label": "Door", "wall": "east", "from_ft": 50, "to_ft": 55}],
          "field": {"game": "rebuilt", "x_ft": 60, "y_ft": 45, "red": "east", "red_outpost": "north"},
          "marker": {"label": "You are here", "x_ft": 98, "y_ft": 52}
        }
      }
    }
    """.trimIndent()

    fun states(vararg pairs: Pair<String, String>): Map<String, EntityState> =
        pairs.associate { (id, s) -> id to EntityState(id, s, JsonObject(emptyMap()), 0.0) }
}

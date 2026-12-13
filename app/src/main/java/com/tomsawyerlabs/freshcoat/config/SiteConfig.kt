package com.tomsawyerlabs.freshcoat.config

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Everything site-specific, read from Home Assistant after login: the
 * `freshcoat` key of the dashboard [DASHBOARD]'s raw config. Nothing here is
 * in the app's (public) source. Every field is required; a missing or wrong
 * one stops the app with a message naming it rather than guessing.
 */
@Serializable
data class SiteConfig(
    /** Per tablet, keyed by the name of the HA user it signs in as. */
    val devices: Map<String, DeviceProfile>,
    val admin: AdminConfig,
    val update: UpdateConfig,
    /** Seconds without a touch before a sub-screen returns to the main one. */
    @SerialName("idle_return_seconds") val idleReturnSeconds: Int,
    val gate: GateConfig,
    val bathroom: BathroomConfig,
    val lockup: LockupConfig,
    val thermostats: List<ThermostatConfig>,
    /** The HVAC modes offered on every thermostat, in order. */
    @SerialName("hvac_modes") val hvacModes: List<String>,
    @SerialName("shop_map") val shopMap: ShopMapConfig,
) {
    /** Every entity the screens read, for the state subscription. */
    fun entityIds(): Set<String> = buildSet {
        add(gate.state)
        add(gate.countdown)
        add(gate.cancelTimer)
        add(bathroom.timer)
        add(bathroom.countdown)
        add(lockup.backDoor)
        thermostats.forEach { add(it.entity) }
        shopMap.columns.forEach { addAll(it.north); addAll(it.south) }
    }

    fun validate(): SiteConfig {
        require(devices.isNotEmpty()) { "devices: at least one tablet is required" }
        require(idleReturnSeconds > 0) { "idle_return_seconds must be > 0" }
        admin.validate()
        update.validate()
        listOf(
            "gate.state" to gate.state,
            "gate.countdown" to gate.countdown,
            "gate.open_script" to gate.openScript,
            "gate.cancel_timer" to gate.cancelTimer,
            "bathroom.timer" to bathroom.timer,
            "bathroom.countdown" to bathroom.countdown,
            "bathroom.unlock_script" to bathroom.unlockScript,
            "lockup.script" to lockup.script,
            "lockup.back_door" to lockup.backDoor,
        ).forEach { (field, id) -> requireEntityId(field, id) }
        listOf(gate.openScript, bathroom.unlockScript, lockup.script, shopMap.setLightsScript).forEach {
            require(it.startsWith("script.")) { "$it must be a script.* entity" }
        }
        require(gate.cancelTimer.startsWith("timer.")) { "gate.cancel_timer must be a timer.* entity" }
        require(bathroom.timer.startsWith("timer.")) { "bathroom.timer must be a timer.* entity" }
        thermostats.forEachIndexed { i, t ->
            requireEntityId("thermostats[$i].entity", t.entity)
            require(t.entity.startsWith("climate.")) { "thermostats[$i].entity must be a climate.* entity" }
        }
        require(hvacModes.isNotEmpty()) { "hvac_modes must list at least one mode" }
        shopMap.validate()
        return this
    }

    companion object {
        /** HA requires a hyphen in a dashboard's URL. */
        const val DASHBOARD = "freshcoat-config"
        const val KEY = "freshcoat"

        private val json = Json {
            ignoreUnknownKeys = false
            explicitNulls = false
        }

        /** Parses and checks the dashboard config; throws [ConfigException] naming the problem. */
        fun fromDashboard(dashboard: JsonObject): SiteConfig {
            val raw = dashboard[KEY]
                ?: throw ConfigException("Dashboard '$DASHBOARD' has no '$KEY' key in its raw config")
            return try {
                json.decodeFromJsonElement(serializer(), raw).validate()
            } catch (e: SerializationException) {
                throw ConfigException(e.message ?: "Unreadable config")
            } catch (e: IllegalArgumentException) {
                throw ConfigException(e.message ?: "Invalid config")
            }
        }
    }
}

class ConfigException(message: String) : Exception(message)

@Serializable
data class DeviceProfile(
    /** Shown in the admin panel, e.g. "Front Door Kiosk". */
    val name: String,
    /** Lock task, home screen, no status bar. Needs Device Owner. */
    val kiosk: Boolean,
    /** Keep the screen on while the app is showing (mains-powered tablets). */
    @SerialName("keep_screen_on") val keepScreenOn: Boolean,
    /** Draw the shop map's "You are here" marker. */
    @SerialName("show_marker") val showMarker: Boolean,
)

@Serializable
data class AdminConfig(
    /** `pbkdf2-sha256$<iterations>$<salt b64>$<hash b64>`; see scripts/pin-hash.ts. */
    @SerialName("pin_hash") val pinHash: String,
    /** Minutes the kiosk stays unlocked after the last touch in the admin panel. */
    @SerialName("unlock_minutes") val unlockMinutes: Int,
) {
    fun validate() {
        require(unlockMinutes > 0) { "admin.unlock_minutes must be > 0" }
        com.tomsawyerlabs.freshcoat.kiosk.PinHash.parse(pinHash)
    }
}

@Serializable
data class UpdateConfig(
    /** The pin published by ops: which APK the tablets should run. */
    @SerialName("pin_url") val pinUrl: String,
    @SerialName("check_minutes") val checkMinutes: Int,
) {
    fun validate() {
        require(pinUrl.startsWith("https://")) { "update.pin_url must be an https:// URL" }
        require(checkMinutes > 0) { "update.check_minutes must be > 0" }
    }
}

@Serializable
data class GateConfig(
    val state: String,
    val countdown: String,
    @SerialName("open_script") val openScript: String,
    @SerialName("cancel_timer") val cancelTimer: String,
)

@Serializable
data class BathroomConfig(
    val timer: String,
    val countdown: String,
    @SerialName("unlock_script") val unlockScript: String,
)

@Serializable
data class LockupConfig(
    val script: String,
    @SerialName("back_door") val backDoor: String,
)

@Serializable
data class ThermostatConfig(val entity: String, val name: String)

internal fun requireEntityId(field: String, value: String) {
    require(ENTITY_ID.matches(value)) { "$field: '$value' is not an entity_id" }
}

private val ENTITY_ID = Regex("^[a-z0-9_]+\\.[a-z0-9_]+$")

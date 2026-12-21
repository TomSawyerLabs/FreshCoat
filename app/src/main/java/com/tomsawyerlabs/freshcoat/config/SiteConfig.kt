package com.tomsawyerlabs.freshcoat.config

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Everything site-specific, read from Home Assistant after login: the
 * `freshcoat` key of the dashboard [DASHBOARD]'s raw config. Nothing here is
 * in the app's (public) source. Every field is required except the optional
 * panels (cameras, weather, calendar, music, the warehouse map); a missing or
 * wrong one stops the app with a message naming it rather than guessing.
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
    // The panels below are optional: a site without one leaves its key out
    // and the main screen doesn't show it.
    /** Live views, shown one at a time; tap to switch. */
    val cameras: List<CameraConfig> = emptyList(),
    val weather: WeatherConfig? = null,
    val calendar: CalendarConfig? = null,
    val music: MusicConfig? = null,
    /** When set, the main screen is built around this map instead of the tiles and thermostats. */
    @SerialName("warehouse_map") val warehouseMap: WarehouseMapConfig? = null,
    /** pFMS pages a tablet can switch to beside the HA screen; see [DeviceProfile.pfms]. */
    val pfms: PfmsConfig? = null,
    /** What teams see while an event is on; see [DeviceProfile.eventScreen]. */
    val event: EventConfig? = null,
) {
    /** This config as [profile]'s tablet shows it. */
    fun forDevice(profile: DeviceProfile): SiteConfig =
        if (profile.showPrinters) this else copy(warehouseMap = warehouseMap?.copy(printers = null))

    /** Every entity the screens read, for the state subscription. */
    fun entityIds(): Set<String> = buildSet {
        add(gate.state)
        add(gate.countdown)
        add(gate.cancelTimer)
        gate.hold?.let { add(it) }
        add(bathroom.timer)
        add(bathroom.countdown)
        add(lockup.backDoor)
        thermostats.forEach { add(it.entity) }
        shopMap.columns.forEach { addAll(it.north); addAll(it.south) }
        weather?.let { add(it.entity) }
        calendar?.let { add(it.entity) }
        music?.let { add(it.player) }
        warehouseMap?.let { addAll(it.entityIds()) }
        event?.let { add(it.switch) }
    }

    fun validate(): SiteConfig {
        require(devices.isNotEmpty()) { "devices: at least one tablet is required" }
        devices.forEach { (user, d) ->
            require(!d.pfms || pfms != null) { "devices.$user.pfms needs the site's pfms block" }
            require(!d.eventScreen || event != null) { "devices.$user.event_screen needs the site's event block" }
            require(!d.eventSwitch || event != null) { "devices.$user.event_switch needs the site's event block" }
        }
        pfms?.validate()
        event?.let {
            require(pfms != null) { "event needs the site's pfms block" }
            it.validate()
        }
        gate.hold?.let { requireEntityId("gate.hold", it) }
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
        cameras.forEachIndexed { i, c ->
            require(c.name.isNotBlank()) { "cameras[$i].name must not be empty" }
            require(c.rtspUrl.startsWith("rtsp://")) { "cameras[$i].rtsp_url must be an rtsp:// URL" }
            c.crop?.validate("cameras[$i].crop")
        }
        weather?.let {
            requireEntityId("weather.entity", it.entity)
            require(it.entity.startsWith("weather.")) { "weather.entity must be a weather.* entity" }
            require(it.forecastDays in 1..14) { "weather.forecast_days must be 1–14" }
        }
        calendar?.let {
            requireEntityId("calendar.entity", it.entity)
            require(it.entity.startsWith("calendar.")) { "calendar.entity must be a calendar.* entity" }
            require(it.days in 1..31) { "calendar.days must be 1–31" }
        }
        warehouseMap?.validate()
        music?.let {
            requireEntityId("music.player", it.player)
            require(it.player.startsWith("media_player.")) { "music.player must be a media_player.* entity" }
            it.lyricsPath?.let { p -> require(p.startsWith("/")) { "music.lyrics_path must start with /" } }
            it.presets.forEachIndexed { i, p ->
                require(p.number >= 1) { "music.presets[$i].number must be 1 or more" }
                require(p.name.isNotBlank()) { "music.presets[$i].name must not be empty" }
                p.image?.let { url -> require(url.startsWith("https://")) { "music.presets[$i].image must be an https:// URL" } }
            }
            require(it.presets.map { p -> p.number }.toSet().size == it.presets.size) { "music.presets: each number only once" }
        }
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
    /** Show the warehouse map's turn button; leave it off on a tablet fixed to a wall. */
    @SerialName("turn_map") val turnMap: Boolean = true,
    /** Show the warehouse map's 3D printers block. */
    @SerialName("show_printers") val showPrinters: Boolean = true,
    /** Offer the site's [SiteConfig.pfms] pages beside the HA screen. */
    val pfms: Boolean = false,
    /** While an event is on, show teams the queue and keep everything only staff need behind the PIN. */
    @SerialName("event_screen") val eventScreen: Boolean = false,
    /** Show the switch that turns event mode on and off. */
    @SerialName("event_switch") val eventSwitch: Boolean = false,
    /** Keep Android's Wireless debugging on. Needs Android 11 and Device Owner. */
    @SerialName("wireless_debugging") val wirelessDebugging: Boolean = false,
)

/**
 * A practice field management system (pFMS) whose pages a tablet can show.
 * The pages open in the app, and nothing outside [url]'s origin does.
 */
@Serializable
data class PfmsConfig(
    /** The origin, e.g. `https://pfms.example.com`, with no path. */
    val url: String,
    val pages: List<PfmsPage>,
) {
    fun validate() {
        require(url.startsWith("https://")) { "pfms.url must be an https:// URL" }
        val uri = runCatching { java.net.URI(url) }.getOrNull()
        require(uri?.host != null && uri.rawPath.orEmpty().trimEnd('/').isEmpty() && uri.rawQuery == null && uri.rawFragment == null) {
            "pfms.url must be just an origin, like https://pfms.example.com"
        }
        require(pages.size in 1..MAX_PAGES) { "pfms.pages must list 1–$MAX_PAGES pages" }
        pages.forEachIndexed { i, p ->
            require(p.name.isNotBlank()) { "pfms.pages[$i].name must not be empty" }
            require(p.path.startsWith("/")) { "pfms.pages[$i].path must start with /" }
            require(p.icon in PfmsPage.ICONS) { "pfms.pages[$i].icon must be one of ${PfmsPage.ICONS.joinToString()}" }
        }
    }

    /** The page's full URL. */
    fun urlOf(page: PfmsPage): String = url.trimEnd('/') + page.path

    /** Whether [target] may open in the app: only pages on the pFMS's own origin. */
    fun allows(target: String): Boolean {
        val t = runCatching { java.net.URI(target) }.getOrNull() ?: return false
        val o = java.net.URI(url)
        return t.scheme.equals(o.scheme, ignoreCase = true) &&
            t.host.equals(o.host, ignoreCase = true) &&
            effectivePort(t) == effectivePort(o)
    }

    private fun effectivePort(u: java.net.URI): Int =
        if (u.port != -1) u.port else if (u.scheme.equals("https", ignoreCase = true)) 443 else 80

    companion object {
        /** With Home, six choices: one row of the switcher on an 800 dp wide screen. */
        const val MAX_PAGES = 5
    }
}

/** Event mode: while [switch] is on, a tablet with `event_screen` shows teams [page]. */
@Serializable
data class EventConfig(
    /** The `input_boolean.*` that is on during an event. */
    val switch: String,
    /** Path of the teams' page on the site's pFMS, e.g. `/line?kiosk`. */
    val page: String,
) {
    fun validate() {
        requireEntityId("event.switch", switch)
        require(switch.startsWith("input_boolean.")) { "event.switch must be an input_boolean.* entity" }
        require(page.startsWith("/")) { "event.page must start with /" }
    }

    /** [pfms] with the teams' page as its only page. */
    fun site(pfms: PfmsConfig): PfmsConfig = pfms.copy(pages = listOf(PfmsPage("The queue", page, "human-queue")))
}

@Serializable
data class PfmsPage(
    /** The tab's label, e.g. "Match". */
    val name: String,
    /** Path on the pFMS, e.g. `/match`. */
    val path: String,
    /** A Material Design Icons name from [ICONS]. */
    val icon: String,
) {
    companion object {
        val ICONS = setOf("flag-checkered", "human-queue", "lan-check", "test-tube", "text-box-outline")
    }
}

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
    /** Runs while [openScript] has the gate open; cancelling it lets the gate close. */
    @SerialName("cancel_timer") val cancelTimer: String,
    /**
     * On while anything holds the gate open. On with [cancelTimer] idle means
     * something else holds it. Opening it here would end that hold when the
     * timer ran out, so the event screen hides its gate button.
     */
    val hold: String? = null,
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

@Serializable
data class CameraConfig(
    val name: String,
    /** Played straight from the stream server (RTSP over TCP), so it must be reachable from the tablet. */
    @SerialName("rtsp_url") val rtspUrl: String,
    /** Show only a band of the picture, filling the pane, instead of all of it with bars. */
    val crop: CameraCrop? = null,
)

/**
 * A camera's visible band: the pane takes [aspect] (`"16:9"`), the picture
 * fills it, and what's cut off is split so the point [focusY] of the way down
 * the picture (0 top, 1 bottom) stays in the middle where it can.
 */
@Serializable
data class CameraCrop(
    val aspect: String,
    @SerialName("focus_y") val focusY: Double = 0.5,
) {
    /** Width over height. */
    val ratio: Float
        get() = aspect.split(':').map { it.trim().toFloat() }.let { (w, h) -> w / h }

    fun validate(field: String) {
        val parts = aspect.split(':')
        require(parts.size == 2 && parts.all { it.trim().toFloatOrNull()?.let { v -> v > 0 } == true }) {
            "$field.aspect must be like \"16:9\""
        }
        require(focusY in 0.0..1.0) { "$field.focus_y must be 0–1" }
    }
}

@Serializable
data class WeatherConfig(
    val entity: String,
    @SerialName("forecast_days") val forecastDays: Int,
)

@Serializable
data class CalendarConfig(
    val entity: String,
    val title: String,
    /** How many days ahead to list, starting today. */
    val days: Int,
)

@Serializable
data class MusicConfig(
    val player: String,
    /**
     * Synced lyrics JSON on the HA host (the `synced_lyrics` AppDaemon app's
     * `/local/lyrics_data.json`), or absent for no lyrics.
     */
    @SerialName("lyrics_path") val lyricsPath: String? = null,
    /**
     * The player's presets, offered in a picker and played with
     * `media_player.play_media`, which takes a preset number on players from
     * HA's WiiM integration. They're named here, as in the WiiM app.
     */
    val presets: List<MusicPreset> = emptyList(),
)

@Serializable
data class MusicPreset(
    /** The preset's number on the player, from 1. */
    val number: Int,
    val name: String,
    /** Cover art, https. */
    val image: String? = null,
)

internal fun requireEntityId(field: String, value: String) {
    require(ENTITY_ID.matches(value)) { "$field: '$value' is not an entity_id" }
}

private val ENTITY_ID = Regex("^[a-z0-9_]+\\.[a-z0-9_]+$")

package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.config.SiteConfig
import com.tomsawyerlabs.freshcoat.config.WarehouseMapConfig
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import com.tomsawyerlabs.freshcoat.lights.ShopLights
import com.tomsawyerlabs.freshcoat.lights.ZoneState
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry
import com.tomsawyerlabs.freshcoat.map.WarehouseMap
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.OkHttpClient

/**
 * The door's main screen: the time, the four big buttons, the cameras, the weather,
 * the calendar or what's playing, and the thermostats. Landscape is three
 * columns; portrait stacks them and scrolls. Panels the config leaves out
 * aren't shown. With a warehouse map in the config, the map is the middle of
 * the screen instead ([WarehouseScreen]).
 */
@Composable
fun MainScreen(
    config: SiteConfig,
    states: Map<String, EntityState>,
    ha: HomeAssistant,
    http: OkHttpClient,
    onOpenLights: () -> Unit,
    showMarker: Boolean,
    turnMap: Boolean,
    eventSwitch: Boolean,
    lastTouch: Long,
    modifier: Modifier = Modifier,
) {
    val eventRow: @Composable () -> Unit = { if (eventSwitch) config.event?.let { EventSwitch(it, states, ha) } }
    config.warehouseMap?.let {
        WarehouseScreen(config, it, states, ha, http, showMarker, turnMap, eventRow, lastTouch, modifier)
        return
    }
    val gap = 12.dp
    val music = config.music
    val musicState = music?.let { states[it.player] }
    val tiles: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(gap)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                GateTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
                BathroomTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                AllLightsTile(config, states, onOpenLights, Modifier.weight(1f).fillMaxHeight())
                LockupTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
    val thermostats: @Composable (Modifier, Int) -> Unit = { m, perRow ->
        Column(m, verticalArrangement = Arrangement.spacedBy(gap)) {
            config.thermostats.chunked(perRow).forEach { row ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { t ->
                        Thermostat(t, config.hvacModes, states[t.entity], ha, Modifier.weight(1f).fillMaxHeight())
                    }
                    repeat(perRow - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
    val cameras: @Composable (Modifier) -> Unit = { m ->
        if (config.cameras.isNotEmpty()) CameraPane(config.cameras, 16f / 9f, m)
    }
    val weather: @Composable (Modifier) -> Unit = { m ->
        config.weather?.let { WeatherPane(it, states[it.entity], ha, m) }
    }
    // While music plays, its lyrics take the calendar's place, as on the old dashboard.
    val playingWithLyrics = music?.lyricsPath != null && musicPlaying(musicState)
    val stations = music?.let { rememberMusicStations(it, ha) }
    val controls = musicControls(music, musicState, ha, http, stations)
    val agenda: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(gap)) {
            controls?.invoke(Modifier.fillMaxWidth())
            if (music != null && playingWithLyrics) {
                LyricsPane(music, ha, http, Modifier.weight(1f).fillMaxWidth())
            } else {
                config.calendar?.let { CalendarPane(it, states[it.entity], ha, Modifier.weight(1f).fillMaxWidth()) }
            }
        }
    }
    val hasMiddle = config.weather != null || config.calendar != null || music != null

    Box(modifier.fillMaxSize()) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(gap)) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    ClockPane(Modifier.fillMaxWidth())
                    tiles(Modifier.weight(1f).fillMaxWidth())
                    eventRow()
                    cameras(Modifier.fillMaxWidth())
                }
                if (hasMiddle) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                        weather(Modifier.fillMaxWidth())
                        agenda(Modifier.weight(1f).fillMaxWidth())
                    }
                }
                thermostats(Modifier.weight(1f).fillMaxHeight(), if (hasMiddle) 1 else 2)
            }
        } else {
            val h = maxHeight
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                ClockPane(Modifier.fillMaxWidth())
                tiles(Modifier.height(h * 0.4f).fillMaxWidth())
                eventRow()
                cameras(Modifier.fillMaxWidth())
                weather(Modifier.fillMaxWidth())
                if (config.calendar != null || music != null) agenda(Modifier.height(h * 0.45f).fillMaxWidth())
                thermostats(Modifier.height(h * 0.5f).fillMaxWidth(), 2)
            }
        }
    }
    // Over the whole screen.
    if (music != null && stations != null) {
        StationPicker(music, stations, http, lastTouch, config.idleReturnSeconds * 1000L)
    }
    }
}

/**
 * The warehouse map in the middle, as big as the height allows; the time, the gate,
 * bathroom and lockup buttons and the weather on its left; the camera, what's
 * playing, and the lyrics or calendar on its right. Portrait puts the map on
 * top and the rest under it.
 */
@Composable
private fun WarehouseScreen(
    config: SiteConfig,
    map: WarehouseMapConfig,
    states: Map<String, EntityState>,
    ha: HomeAssistant,
    http: OkHttpClient,
    showMarker: Boolean,
    turnMap: Boolean,
    eventRow: @Composable () -> Unit,
    lastTouch: Long,
    modifier: Modifier,
) {
    val gap = 12.dp
    val music = config.music
    val musicState = music?.let { states[it.player] }
    val playingWithLyrics = music?.lyricsPath != null && musicPlaying(musicState)
    val stations = music?.let { rememberMusicStations(it, ha) }
    val controls = musicControls(music, musicState, ha, http, stations)
    val mapView: @Composable (Modifier) -> Unit = { m ->
        WarehouseMap(
            map,
            states,
            ha,
            showMarker,
            turnMap,
            config.hvacModes,
            lastTouch,
            config.idleReturnSeconds * 1000L,
            m.clip(RoundedCornerShape(16.dp)).background(Palette.surface).padding(6.dp),
        )
    }
    val buttons: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(gap)) {
            GateTile(config, states, ha, Modifier.weight(1f).fillMaxWidth())
            BathroomTile(config, states, ha, Modifier.weight(1f).fillMaxWidth())
            LockupTile(config, states, ha, Modifier.weight(1f).fillMaxWidth())
        }
    }
    val media: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(gap)) {
            if (config.cameras.isNotEmpty()) CameraPane(config.cameras, 4f / 3f, Modifier.fillMaxWidth())
            controls?.invoke(Modifier.fillMaxWidth())
            if (music != null && playingWithLyrics) {
                LyricsPane(music, ha, http, Modifier.weight(1f).fillMaxWidth())
            } else {
                config.calendar?.let { CalendarPane(it, states[it.entity], ha, Modifier.weight(1f).fillMaxWidth()) }
            }
        }
    }
    Box(modifier.fillMaxSize()) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(gap)) {
        // The map's shape at its configured turn, padding included.
        val geo = WarehouseGeometry(map, map.rotation)
        val aspect = (geo.viewWidth / geo.viewHeight).toFloat()
        if (maxWidth > maxHeight) {
            val sideMin = 260.dp
            val mapWidth = minOf(maxHeight * aspect, maxWidth - (sideMin + gap) * 2)
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    ClockPane(Modifier.fillMaxWidth())
                    buttons(Modifier.weight(1f).fillMaxWidth())
                    eventRow()
                    config.weather?.let { WeatherPane(it, states[it.entity], ha, Modifier.fillMaxWidth()) }
                }
                mapView(Modifier.width(mapWidth).fillMaxHeight())
                media(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            val h = maxHeight
            val w = maxWidth
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                ClockPane(Modifier.fillMaxWidth())
                mapView(Modifier.fillMaxWidth().height(minOf(w / aspect, h * 0.7f)))
                Row(Modifier.fillMaxWidth().height(h * 0.15f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    GateTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
                    BathroomTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
                    LockupTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
                }
                eventRow()
                config.weather?.let { WeatherPane(it, states[it.entity], ha, Modifier.fillMaxWidth()) }
                media(Modifier.fillMaxWidth().height(h * 0.6f))
            }
        }
    }
    // Over the whole screen.
    if (music != null && stations != null) {
        StationPicker(music, stations, http, lastTouch, config.idleReturnSeconds * 1000L)
    }
    }
}

private val EMPTY = JsonObject(emptyMap())

/** A countdown sensor's text, or null when it has nothing to say. */
private fun countdown(state: EntityState?): String? =
    state?.state?.takeUnless { it == "idle" || it == "unavailable" || it == "unknown" || it.isEmpty() }

@Composable
internal fun GateTile(config: SiteConfig, states: Map<String, EntityState>, ha: HomeAssistant, modifier: Modifier) {
    val gate = config.gate
    val s = states[gate.state]?.state ?: "unavailable"
    val moving = s == "opening" || s == "closing" || s == "moving"
    val action = rememberAction<Boolean>(ha, "Gate", s == "open")
    val (domain, service) = serviceOf(gate.openScript)
    Tile(
        icon = if (s == "open" || moving) Mdi.gateOpen else Mdi.gate,
        title = when {
            s == "open" -> "OPEN"
            s == "closed" -> "Open Gate"
            moving -> "Moving…"
            s == "unavailable" || s == "unknown" -> "Offline"
            else -> s
        },
        detail = countdown(states[gate.countdown]),
        hint = if (s == "open") "Hold to cancel the timer" else null,
        tint = when {
            s == "open" -> Palette.green.copy(alpha = 0.25f)
            moving -> Palette.amber.copy(alpha = 0.2f)
            s == "unavailable" || s == "unknown" -> Palette.red.copy(alpha = 0.15f)
            else -> null
        },
        pending = action.pending != null,
        error = action.error,
        onClick = { action.run(true, domain, service, EMPTY) },
        onLongClick = { action.run(false, "timer", "cancel", entity(gate.cancelTimer)) },
        modifier = modifier,
    )
}

@Composable
internal fun BathroomTile(config: SiteConfig, states: Map<String, EntityState>, ha: HomeAssistant, modifier: Modifier) {
    val bath = config.bathroom
    val active = (states[bath.timer]?.state ?: "idle") != "idle"
    val action = rememberAction<Boolean>(ha, "Bathroom", active)
    val (domain, service) = serviceOf(bath.unlockScript)
    Tile(
        icon = Mdi.toilet,
        title = if (active) "Bathroom Unlocked" else "Unlock Bathroom",
        detail = countdown(states[bath.countdown]),
        hint = if (active) "Hold to lock now" else null,
        tint = if (active) Palette.green.copy(alpha = 0.2f) else null,
        pending = action.pending != null,
        error = action.error,
        onClick = { action.run(true, domain, service, EMPTY) },
        onLongClick = { action.run(false, "timer", "cancel", entity(bath.timer)) },
        modifier = modifier,
    )
}

@Composable
private fun LockupTile(config: SiteConfig, states: Map<String, EntityState>, ha: HomeAssistant, modifier: Modifier) {
    val door = states[config.lockup.backDoor]?.state
    val action = rememberAction<Unit>(ha, "Lockup", null)
    val (domain, service) = serviceOf(config.lockup.script)
    Tile(
        icon = Mdi.lock,
        title = "Lockup",
        detail = when (door) {
            "on" -> "Back door OPEN"
            "off" -> "Back door closed"
            else -> "Back door sensor offline"
        },
        hint = null,
        tint = when (door) {
            "on" -> Palette.red.copy(alpha = 0.35f)
            "off" -> Palette.purple.copy(alpha = 0.15f)
            else -> Palette.amber.copy(alpha = 0.2f)
        },
        pending = action.pending != null,
        error = action.error,
        onClick = { action.run(Unit, domain, service, EMPTY) },
        onLongClick = null,
        modifier = modifier,
    )
}

@Composable
private fun AllLightsTile(config: SiteConfig, states: Map<String, EntityState>, onOpen: () -> Unit, modifier: Modifier) {
    val all = androidx.compose.runtime.remember(config.shopMap) { ShopLights(config.shopMap).all }
    val state = all.state(states)
    Tile(
        icon = when (state) {
            ZoneState.On -> Mdi.lightbulbOn
            ZoneState.Half -> Mdi.lightbulbOnOutline
            ZoneState.Off -> Mdi.lightbulbOff
            ZoneState.Mixed, is ZoneState.Unavailable -> Mdi.lightbulbAlertOutline
        },
        title = "All Lights",
        detail = when (state) {
            ZoneState.On -> "On"
            ZoneState.Half -> "Half"
            ZoneState.Off -> "Off"
            ZoneState.Mixed -> "Mixed"
            is ZoneState.Unavailable -> "${state.count} unavailable"
        },
        hint = "Tap for the shop map",
        tint = when (state) {
            ZoneState.On -> Palette.amber.copy(alpha = 0.30f)
            ZoneState.Half -> Palette.orange.copy(alpha = 0.22f)
            ZoneState.Off -> Palette.grey.copy(alpha = 0.12f)
            ZoneState.Mixed -> Palette.purple.copy(alpha = 0.28f)
            is ZoneState.Unavailable -> Palette.red.copy(alpha = 0.15f)
        },
        pending = false,
        error = null,
        onClick = onOpen,
        onLongClick = null,
        modifier = modifier,
    )
}

private fun entity(id: String) = buildJsonObject { put("entity_id", JsonPrimitive(id)) }

@Composable
private fun Tile(
    icon: ImageVector,
    title: String,
    detail: String?,
    hint: String?,
    tint: Color?,
    pending: Boolean,
    error: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    BoxWithConstraints(
        modifier
            .clip(shape)
            .background(Palette.surface)
            .background(tint ?: Color.Transparent)
            .border(if (pending) 3.dp else 1.dp, if (pending) Palette.primary else Palette.divider, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = hint)
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        // As big as the Lovelace button-card drew it: 40% of the tile's width,
        // or less in a short tile: the text gets its room first (the weight).
        val iconSize = minOf(maxWidth * 0.4f, maxHeight * 0.4f)
        // "Bathroom Unlocked" stays on one line.
        val titleSize = if (maxWidth < 270.dp) 24.sp else 28.sp
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                icon,
                contentDescription = null,
                tint = Palette.icon,
                modifier = Modifier.weight(1f, fill = false).sizeIn(maxWidth = iconSize, maxHeight = iconSize).aspectRatio(1f),
            )
            Text(title, fontSize = titleSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (detail != null) Text(detail, fontSize = 20.sp, textAlign = TextAlign.Center)
            if (error != null) {
                Text(error, fontSize = 14.sp, color = Palette.error, textAlign = TextAlign.Center)
            } else if (hint != null) {
                Text(hint, fontSize = 13.sp, color = Palette.textDim, textAlign = TextAlign.Center)
            }
        }
    }
}

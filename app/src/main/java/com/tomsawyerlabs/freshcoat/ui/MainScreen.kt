package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.config.SiteConfig
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import com.tomsawyerlabs.freshcoat.lights.ShopLights
import com.tomsawyerlabs.freshcoat.lights.ZoneState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** The door's main screen: the four big buttons, and the thermostats. */
@Composable
fun MainScreen(
    config: SiteConfig,
    states: Map<String, EntityState>,
    ha: HomeAssistant,
    onOpenLights: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize().padding(12.dp)) {
        val landscape = maxWidth > maxHeight
        val tiles: @Composable (Modifier) -> Unit = { m ->
            Column(m, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GateTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
                    BathroomTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AllLightsTile(config, states, onOpenLights, Modifier.weight(1f).fillMaxHeight())
                    LockupTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
        val thermostats: @Composable (Modifier) -> Unit = { m ->
            Column(m, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                config.thermostats.chunked(2).forEach { row ->
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { t ->
                            Thermostat(t, config.hvacModes, states[t.entity], ha, Modifier.weight(1f).fillMaxHeight())
                        }
                        if (row.size == 1) Box(Modifier.weight(1f))
                    }
                }
            }
        }
        if (landscape) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                tiles(Modifier.weight(1f).fillMaxHeight())
                thermostats(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                tiles(Modifier.weight(1f).fillMaxWidth())
                thermostats(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

private val EMPTY = JsonObject(emptyMap())

/** A countdown sensor's text, or null when it has nothing to say. */
private fun countdown(state: EntityState?): String? =
    state?.state?.takeUnless { it == "idle" || it == "unavailable" || it == "unknown" || it.isEmpty() }

@Composable
private fun GateTile(config: SiteConfig, states: Map<String, EntityState>, ha: HomeAssistant, modifier: Modifier) {
    val gate = config.gate
    val s = states[gate.state]?.state ?: "unavailable"
    val moving = s == "opening" || s == "closing" || s == "moving"
    val action = rememberAction<Boolean>(ha, "Gate", s == "open")
    val (domain, service) = serviceOf(gate.openScript)
    Tile(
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
private fun BathroomTile(config: SiteConfig, states: Map<String, EntityState>, ha: HomeAssistant, modifier: Modifier) {
    val bath = config.bathroom
    val active = (states[bath.timer]?.state ?: "idle") != "idle"
    val action = rememberAction<Boolean>(ha, "Bathroom", active)
    val (domain, service) = serviceOf(bath.unlockScript)
    Tile(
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
    Box(
        modifier
            .clip(shape)
            .background(Palette.surface)
            .background(tint ?: Color.Transparent)
            .border(if (pending) 3.dp else 1.dp, if (pending) Palette.primary else Palette.divider, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = hint)
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (detail != null) Text(detail, fontSize = 20.sp, textAlign = TextAlign.Center)
            if (error != null) {
                Text(error, fontSize = 14.sp, color = Palette.error, textAlign = TextAlign.Center)
            } else if (hint != null) {
                Text(hint, fontSize = 13.sp, color = Palette.textDim, textAlign = TextAlign.Center)
            }
        }
    }
}

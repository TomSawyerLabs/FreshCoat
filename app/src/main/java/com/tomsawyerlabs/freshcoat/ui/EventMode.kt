package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.config.EventConfig
import com.tomsawyerlabs.freshcoat.config.GateConfig
import com.tomsawyerlabs.freshcoat.config.SiteConfig
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Whether event mode is on. While HA can't say, it stays as it [was], so a restart of HA doesn't unlock the screen. */
internal fun eventIsOn(state: String?, was: Boolean): Boolean = when (state) {
    "on" -> true
    "off" -> false
    else -> was
}

/** Whether something other than the gate button's own timer holds the gate open. */
internal fun gateHeldElsewhere(gate: GateConfig, states: Map<String, EntityState>): Boolean =
    gate.hold != null && states[gate.hold]?.state == "on" && states[gate.cancelTimer]?.state == "idle"

/**
 * What teams get during an event: the queue, the time, the gate and bathroom buttons,
 * and a way in for staff. The gate button hides while something else holds
 * the gate open.
 */
@Composable
fun EventScreen(
    config: SiteConfig,
    event: EventConfig,
    states: Map<String, EntityState>,
    ha: HomeAssistant,
    onStaff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pfms = checkNotNull(config.pfms) { "event needs pfms" }
    val page = remember(event, pfms) { PfmsState(event.site(pfms)).apply { show(0) } }

    // Nobody is there to press "Try again".
    val failed = page.errors[0]
    LaunchedEffect(failed) {
        if (failed == null) return@LaunchedEffect
        delay(RETRY_MS)
        page.retry(0)
    }

    // The timer and the hold don't change at the same instant, so only a hold that lasts counts.
    val held = gateHeldElsewhere(config.gate, states)
    var hideGate by remember { mutableStateOf(held) }
    LaunchedEffect(held) {
        if (held) delay(HELD_MS)
        hideGate = held
    }

    val gap = 12.dp
    BoxWithConstraints(modifier.fillMaxSize().padding(gap)) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Column(Modifier.width(SIDE_WIDTH).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    ClockPane(Modifier.fillMaxWidth())
                    if (!hideGate) GateTile(config, states, ha, Modifier.weight(1f).fillMaxWidth())
                    BathroomTile(config, states, ha, Modifier.weight(1f).fillMaxWidth())
                    StaffButton(onStaff)
                }
                PfmsPages(page, Modifier.weight(1f).fillMaxHeight(), FAILED_HINT)
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                ClockPane(Modifier.fillMaxWidth())
                PfmsPages(page, Modifier.weight(1f).fillMaxWidth(), FAILED_HINT)
                Row(Modifier.fillMaxWidth().height(180.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    if (!hideGate) GateTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
                    BathroomTile(config, states, ha, Modifier.weight(1f).fillMaxHeight())
                }
                StaffButton(onStaff)
            }
        }
    }
}

@Composable
private fun StaffButton(onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Staff only", fontSize = 18.sp) }
}

/** Over the usual screen while staff have it during an event. */
@Composable
fun StaffBar(onDone: () -> Unit) {
    Row(
        // Clear of the admin corner (EscapeHatch).
        Modifier.fillMaxWidth().background(Palette.amber.copy(alpha = 0.25f)).padding(start = 88.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Event Mode is on. The queue comes back when the screen is idle.", color = Palette.text, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onDone) { Text("Back to the queue") }
    }
}

/** Turns event mode on and off. */
@Composable
fun EventSwitch(event: EventConfig, states: Map<String, EntityState>, ha: HomeAssistant, modifier: Modifier = Modifier) {
    val state = states[event.switch]?.state
    val on = state == "on"
    val known = on || state == "off"
    val action = rememberAction<Boolean>(ha, "Event Mode", if (known) on else null)
    val shown = action.pending ?: on
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Palette.surface)
            .border(if (action.pending != null) 3.dp else 1.dp, if (action.pending != null) Palette.primary else Palette.divider, shape)
            .clickable(enabled = known, role = Role.Switch) {
                val service = if (shown) "turn_off" else "turn_on"
                action.run(!shown, "input_boolean", service, buildJsonObject { put("entity_id", JsonPrimitive(event.switch)) })
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Mdi.humanQueue, contentDescription = null, tint = Palette.icon, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f)) {
            Text("Event Mode", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            val error = action.error
            if (error != null) {
                Text(error, fontSize = 14.sp, color = Palette.error)
            } else if (!known) {
                Text("Offline", fontSize = 14.sp, color = Palette.textDim)
            }
        }
        // The whole row takes the tap.
        Switch(checked = shown, onCheckedChange = null, enabled = known)
    }
}

private val SIDE_WIDTH = 276.dp
private const val RETRY_MS = 15_000L
private const val HELD_MS = 2_000L

/** For teams, who can't fix it. */
private const val FAILED_HINT = "Trying again every ${RETRY_MS / 1000} seconds. Let staff know if it stays down."

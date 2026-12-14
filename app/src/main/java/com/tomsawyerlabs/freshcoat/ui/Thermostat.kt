package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.config.ThermostatConfig
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/**
 * One HVAC unit: the room temperature, the setpoint with − and +, and the
 * mode as chips. Setpoint taps collect for [SETPOINT_SETTLE_MS] before one
 * `climate.set_temperature`, so tapping + five times is one call.
 */
@Composable
fun Thermostat(
    config: ThermostatConfig,
    modes: List<String>,
    state: EntityState?,
    ha: HomeAssistant,
    modifier: Modifier = Modifier,
    /**
     * Whether − and + work while the unit is off. The LG units turn
     * themselves on when given a setpoint, and lose their old one, so not
     * by default.
     */
    stepWhileOff: Boolean = false,
) {
    val attrs = state?.attributes
    fun attr(name: String) = attrs?.get(name)?.jsonPrimitive?.doubleOrNull
    val current = attr("current_temperature")
    val target = attr("temperature")
    val step = attr("target_temp_step") ?: 0.5
    val min = attr("min_temp")
    val max = attr("max_temp")
    val mode = state?.state
    val available = state != null && mode != "unavailable" && mode != "unknown"
    val canStep = available && (stepWhileOff || mode != "off")

    val setpoint = rememberAction<Double>(ha, "${config.name} setpoint", target)
    val modeAction = rememberAction<String>(ha, "${config.name} mode", mode)
    var draft by remember(config.entity) { mutableStateOf<Double?>(null) }
    LaunchedEffect(draft) {
        val value = draft ?: return@LaunchedEffect
        delay(SETPOINT_SETTLE_MS)
        setpoint.run(
            value,
            "climate",
            "set_temperature",
            buildJsonObject {
                put("entity_id", JsonPrimitive(config.entity))
                put("temperature", JsonPrimitive(value))
            },
        )
        draft = null
    }
    val shown = draft ?: setpoint.pending ?: target

    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.clip(shape).background(Palette.surface).border(1.dp, Palette.divider, shape).padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(config.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                if (!available) "Offline" else current?.let { "Room ${fmt(it)}°" } ?: "",
                fontSize = 16.sp,
                color = if (available) Palette.textDim else Palette.error,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            RoundButton("−", enabled = canStep && shown != null) {
                val base = shown ?: return@RoundButton
                draft = clamp(base - step, min, max)
            }
            Text(
                shown?.let { "${fmt(it)}°" } ?: "—",
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                color = if (draft != null || setpoint.pending != null) Palette.primary else Palette.text,
            )
            RoundButton("+", enabled = canStep && shown != null) {
                val base = shown ?: return@RoundButton
                draft = clamp(base + step, min, max)
            }
        }
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (m in modes) {
                val active = mode == m
                val pending = modeAction.pending == m
                val chipShape = RoundedCornerShape(10.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(chipShape)
                        .background(if (active) modeColor(m).copy(alpha = 0.35f) else Color.Transparent)
                        .border(
                            if (active || pending) 2.dp else 1.dp,
                            when {
                                pending -> Palette.primary
                                active -> modeColor(m)
                                else -> Palette.divider
                            },
                            chipShape,
                        )
                        .clickable(enabled = available, onClickLabel = "${config.name}: ${modeLabel(m)}") {
                            modeAction.run(
                                m,
                                "climate",
                                "set_hvac_mode",
                                buildJsonObject {
                                    put("entity_id", JsonPrimitive(config.entity))
                                    put("hvac_mode", JsonPrimitive(m))
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Shrinks to fit a narrow chip ("Heat/Cool" in a landscape grid).
                    Text(
                        modeLabel(m),
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp),
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
        val error = setpoint.error ?: modeAction.error
        if (error != null) Text(error, color = Palette.error, fontSize = 13.sp)
    }
}

private const val SETPOINT_SETTLE_MS = 1_200L

private fun clamp(v: Double, min: Double?, max: Double?): Double = v.coerceIn(min ?: v, max ?: v)

private fun fmt(v: Double): String = if (v == v.roundToInt().toDouble()) v.roundToInt().toString() else "%.1f".format(v)

fun modeLabel(mode: String): String = when (mode) {
    "off" -> "Off"
    "heat" -> "Heat"
    "cool" -> "Cool"
    "auto" -> "Auto"
    "heat_cool" -> "Heat/Cool"
    "dry" -> "Dry"
    "fan_only" -> "Fan"
    else -> mode
}

private fun modeColor(mode: String): Color = when (mode) {
    "heat" -> Palette.orange
    "cool" -> Palette.blue
    "auto", "heat_cool" -> Palette.green
    "off" -> Palette.grey
    else -> Palette.purple
}

@Composable
private fun RoundButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Palette.surfaceHigh)
            .border(1.dp, Palette.divider, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 28.sp, color = if (enabled) Palette.text else Palette.textDim)
    }
}

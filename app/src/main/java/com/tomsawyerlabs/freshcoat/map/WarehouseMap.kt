package com.tomsawyerlabs.freshcoat.map

import android.util.Log
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.config.ThermostatConfig
import com.tomsawyerlabs.freshcoat.config.WarehouseMapConfig
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import com.tomsawyerlabs.freshcoat.lights.Level
import com.tomsawyerlabs.freshcoat.lights.LightZone
import com.tomsawyerlabs.freshcoat.ui.Palette
import com.tomsawyerlabs.freshcoat.ui.Thermostat
import com.tomsawyerlabs.freshcoat.ui.serviceOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * The warehouse map: the whole building to scale, with every light, heat
 * pump, door and the rest drawn where it is, live, and controlled where it is
 * drawn. A native port of ops's `warehouse-map-card.js`.
 *
 * The floor is drawn once per turn and size; only the live layer is redrawn
 * when a state changes. Taps are hit-tested against the scene, so the whole
 * map is two draw nodes, not hundreds of views.
 *
 * The button in the corner turns the map a quarter turn; after [idleMs]
 * without a touch it goes back to the configured turn, as does an open
 * heat-pump panel.
 */
@Composable
fun WarehouseMap(
    config: WarehouseMapConfig,
    states: Map<String, EntityState>,
    ha: HomeAssistant,
    showMarker: Boolean,
    /** Offer the turn button (not on a tablet fixed to a wall). */
    turnable: Boolean,
    /** The HVAC modes the heat-pump panels offer. */
    hvacModes: List<String>,
    lastTouch: Long,
    idleMs: Long,
    modifier: Modifier = Modifier,
) {
    var rotation by rememberSaveable(config.rotation) { mutableIntStateOf(config.rotation) }
    val scene = remember(config, rotation) { WarehouseScene(WarehouseGeometry(config, rotation)) }
    val scope = rememberCoroutineScope()
    val controller = remember(ha, config) { MapController(scope, ha) }
    // The tap handler outlives a composition; it must see today's states, not the first ones.
    val latestStates by rememberUpdatedState(states)

    LaunchedEffect(scene, states) { controller.settle(scene, states) }
    // Back to the configured turn, and the panel shut, once nobody is using the screen.
    LaunchedEffect(rotation, controller.detail, lastTouch) {
        if (rotation == config.rotation && controller.detail == null) return@LaunchedEffect
        delay((idleMs - (System.currentTimeMillis() - lastTouch)).coerceAtLeast(0))
        rotation = config.rotation
        controller.detail = null
    }
    // Read only while drawing the fans' layer, so a spin redraws that layer and nothing else.
    val fanAngle: State<Float> = if (config.features.any { it.kind == "fan" && it.entity != null && states[it.entity]?.state == "on" }) {
        rememberInfiniteTransition(label = "fan").animateFloat(0f, 360f, infiniteRepeatable(tween(2_500, easing = LinearEasing)), label = "fan")
    } else {
        remember { mutableFloatStateOf(0f) }
    }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val geo = scene.geo
        val density = LocalDensity.current
        val scale = minOf(constraints.maxWidth / geo.viewWidth, constraints.maxHeight / geo.viewHeight).toFloat()
        val mapW = with(density) { (geo.viewWidth * scale).toFloat().toDp() }
        val mapH = with(density) { (geo.viewHeight * scale).toFloat().toDp() }
        val measurer = rememberTextMeasurer(cacheSize = 256)
        Box(Modifier.size(mapW, mapH)) {
            // The floor: reads no state, so it is recorded once and replayed.
            Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                drawWarehouseFloor(scene, scale, measurer)
            }
            // Each layer is its own graphics layer, so redrawing one replays the others.
            if (config.features.any { it.kind == "fan" && it.entity != null }) {
                Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                    drawWarehouseFans(scene, states, fanAngle.value, scale, measurer)
                }
            }
            Canvas(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer()
                    .semantics { contentDescription = "Warehouse map" }
                    .pointerInput(scene, scale) {
                        detectTapGestures { at ->
                            scene.hitAt(at.x / scale.toDouble(), at.y / scale.toDouble())?.let { controller.tap(scene, it, latestStates) }
                        }
                    },
            ) {
                drawWarehouseLive(
                    scene,
                    states,
                    MapOverlay(controller.pending, controller.drafts, showMarker),
                    scale,
                    measurer,
                )
            }
        }
        if (turnable) RoundIcon("⟲", "Turn the map", Modifier.align(Alignment.TopEnd)) { rotation = (rotation + 90) % 360 }
        if (rotation != config.rotation) {
            RoundIcon("↺", "Turn the map back", Modifier.align(Alignment.BottomStart)) { rotation = config.rotation }
        }
        controller.message?.let { msg ->
            Text(
                msg,
                color = Palette.text,
                fontSize = 15.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Palette.surfaceHigh)
                    .border(1.dp, Palette.error, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        controller.detail?.let { detail ->
            ClimatePanel(detail, states[detail.entity], ha, if (detail.isMaster) WarehouseMapConfig.MASTER_MODES else hvacModes, controller)
        }
    }
}

@Composable
private fun RoundIcon(glyph: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .padding(4.dp)
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = Palette.textDim, fontSize = 24.sp)
    }
}

/** A heat pump's (or All HVAC's) full controls over the map: setpoint, mode, fan. Tap outside to close. */
@Composable
private fun ClimatePanel(
    detail: MapController.Detail,
    state: EntityState?,
    ha: HomeAssistant,
    modes: List<String>,
    controller: MapController,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close") {
                controller.detail = null
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(380.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Palette.background)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Thermostat(
                ThermostatConfig(detail.entity, detail.name),
                modes,
                state,
                ha,
                // The units turn themselves on when given a setpoint; the master has no hardware.
                stepWhileOff = detail.isMaster,
                modifier = Modifier.fillMaxWidth().height(200.dp),
            )
            val fanModes = state?.attributes?.get("fan_modes")?.let { runCatching { it.jsonArray.map { m -> m.jsonPrimitive.content } }.getOrNull() }
            if (!fanModes.isNullOrEmpty()) {
                val current = state.attributes["fan_mode"]?.jsonPrimitive?.content
                Text("Fan", color = Palette.textDim, fontSize = 14.sp)
                Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (m in fanModes) {
                        val active = m == current
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(shape)
                                .background(if (active) Palette.primary.copy(alpha = 0.25f) else Color.Transparent)
                                .border(if (active) 2.dp else 1.dp, if (active) Palette.primary else Palette.divider, shape)
                                .clickable(onClickLabel = "${detail.name}: fan $m") { controller.setFan(detail, state, m) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(m.replace("very ", "v. "), fontSize = 12.sp, maxLines = 1, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, Palette.divider, RoundedCornerShape(10.dp))
                    .clickable(onClickLabel = "Close") { controller.detail = null },
                contentAlignment = Alignment.Center,
            ) { Text("Close", fontSize = 16.sp) }
        }
    }
}

/**
 * What taps on the map do, and what they're waiting for: [pending] light
 * zones (by name) until the zone reaches the level asked for or
 * [PENDING_MS] passes; [drafts] of setpoints tapped but not yet sent or
 * not yet seen; a [message] when HA refuses something.
 */
@Stable
class MapController(private val scope: CoroutineScope, private val ha: HomeAssistant) {
    data class Detail(val entity: String, val name: String, val isMaster: Boolean)

    val pending = mutableStateMapOf<String, Level>()
    val drafts = mutableStateMapOf<String, Double>()
    var message: String? by mutableStateOf(null)
        private set
    var detail: Detail? by mutableStateOf(null)
    private val pendingJobs = mutableMapOf<String, Job>()
    private val draftJobs = mutableMapOf<String, Job>()
    private var messageJob: Job? = null

    /** Clears what the states show has happened. */
    fun settle(scene: WarehouseScene, states: Map<String, EntityState>) {
        val zones = zonesOf(scene)
        for ((name, level) in pending.toMap()) {
            val zone = zones[name] ?: continue
            if (zone.state(states).level == level) {
                pendingJobs.remove(name)?.cancel()
                pending.remove(name)
            }
        }
        for ((entity, value) in drafts.toMap()) {
            if (draftJobs[entity]?.isActive == true && !sent.contains(entity)) continue
            if (attr(states[entity], "temperature") == value) {
                draftJobs.remove(entity)?.cancel()
                sent.remove(entity)
                drafts.remove(entity)
            }
        }
    }

    private val sent = mutableSetOf<String>()

    private fun zonesOf(scene: WarehouseScene): Map<String, LightZone> =
        (scene.ts.flatMap { listOf(it.bar, it.stem) } + scene.all).associateBy { it.name }

    fun tap(scene: WarehouseScene, action: WarehouseScene.Action, states: Map<String, EntityState>) {
        val config = scene.config
        val (domain, service) = serviceOf(config.setLightsScript)
        when (action) {
            is WarehouseScene.Action.ToggleBar -> {
                val next = if (action.zone.state(states) == com.tomsawyerlabs.freshcoat.lights.ZoneState.On) Level.Off else Level.On
                setLights(action.zone, next, domain, service)
            }
            is WarehouseScene.Action.CycleStem -> setLights(action.zone, WarehouseScene.nextLevel(action.zone.state(states)), domain, service)
            is WarehouseScene.Action.SetAll -> setLights(scene.all, action.level, domain, service)
            is WarehouseScene.Action.Toggle -> fire(action.label) { call("homeassistant", "toggle", entity(action.entity), action.label) }
            is WarehouseScene.Action.Step -> step(action, states)
            is WarehouseScene.Action.Follow -> fire(action.name) { call("input_boolean", "toggle", entity(action.entity), action.name) }
            is WarehouseScene.Action.Open -> detail = Detail(action.entity, action.name, action.isMaster)
            is WarehouseScene.Action.MasterMode -> config.hvacMaster?.let { m ->
                fire(m.name) { call("climate", "set_hvac_mode", entity(m.entity, "hvac_mode" to JsonPrimitive(action.mode)), m.name) }
            }
            // Temperature and fan first: the master's automation sends them on when the mode turns it on.
            is WarehouseScene.Action.MasterQuick -> config.hvacMaster?.let { m ->
                val q = action.quick
                fire(q.name) {
                    q.temperature?.let { call("climate", "set_temperature", entity(m.entity, "temperature" to JsonPrimitive(it)), q.name) }
                    q.fanMode?.let { call("climate", "set_fan_mode", entity(m.entity, "fan_mode" to JsonPrimitive(it)), q.name) }
                    call("climate", "set_hvac_mode", entity(m.entity, "hvac_mode" to JsonPrimitive(q.hvacMode)), q.name)
                }
            }
        }
    }

    fun setFan(detail: Detail, state: EntityState?, mode: String) {
        // Untested on an off LG unit, so treated like a setpoint: it may turn the unit on.
        if (!detail.isMaster && state?.state == "off") {
            notify("${detail.name} is off. Turn it on first.")
            return
        }
        fire(detail.name) { call("climate", "set_fan_mode", entity(detail.entity, "fan_mode" to JsonPrimitive(mode)), detail.name) }
    }

    private fun setLights(zone: LightZone, level: Level, domain: String, service: String) {
        pendingJobs.remove(zone.name)?.cancel()
        pending[zone.name] = level
        pendingJobs[zone.name] = scope.launch {
            delay(PENDING_MS)
            pending.remove(zone.name)
        }
        scope.launch {
            try {
                call(domain, service, zone.serviceData(level), zone.name)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                pendingJobs.remove(zone.name)?.cancel()
                pending.remove(zone.name)
            }
        }
    }

    /**
     * A setpoint tap. Taps collect for [SETTLE_MS] into one call; the chip shows
     * the draft until the entity has it. An LG unit given a setpoint while off
     * turns itself on, so a unit that is off refuses (the master has no hardware).
     */
    private fun step(a: WarehouseScene.Action.Step, states: Map<String, EntityState>) {
        val s = states[a.entity]
        if (!a.isMaster && s?.state == "off") {
            notify("${a.name} is off. Turn it on first.")
            return
        }
        val current = drafts[a.entity] ?: attr(s, "temperature")
        if (current == null) {
            notify("${a.name}: no target temperature to change")
            return
        }
        val inc = attr(s, "target_temp_step") ?: 1.0
        val next = (current + a.dir * inc).coerceIn(attr(s, "min_temp") ?: Double.NEGATIVE_INFINITY, attr(s, "max_temp") ?: Double.POSITIVE_INFINITY)
        drafts[a.entity] = next
        sent.remove(a.entity)
        draftJobs.remove(a.entity)?.cancel()
        draftJobs[a.entity] = scope.launch {
            delay(SETTLE_MS)
            try {
                call("climate", "set_temperature", entity(a.entity, "temperature" to JsonPrimitive(next)), a.name)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                drafts.remove(a.entity)
                return@launch
            }
            sent.add(a.entity)
            delay(PENDING_MS)
            sent.remove(a.entity)
            drafts.remove(a.entity)
        }
    }

    /** Runs [block] without waiting; a failure is already shown by [call]. */
    private fun fire(what: String, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "$what: stopped after a failed call", e)
            }
        }
    }

    /** Calls a service; a failure is logged, shown, and rethrown. */
    private suspend fun call(domain: String, service: String, data: JsonObject, what: String) {
        try {
            ha.callService(domain, service, data)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "$what: $domain.$service failed", e)
            notify("$what: $domain.$service failed: ${e.message}")
            throw e
        }
    }

    private fun notify(text: String) {
        message = text
        messageJob?.cancel()
        messageJob = scope.launch {
            delay(MESSAGE_MS)
            message = null
        }
    }

    private fun entity(id: String, vararg extra: Pair<String, JsonPrimitive>) = buildJsonObject {
        put("entity_id", JsonPrimitive(id))
        for ((k, v) in extra) put(k, v)
    }

    companion object {
        private const val TAG = "FreshCoat/Map"
        const val PENDING_MS = 10_000L
        const val SETTLE_MS = 900L
        const val MESSAGE_MS = 6_000L

        fun attr(s: EntityState?, name: String): Double? = s?.attributes?.get(name)?.jsonPrimitive?.doubleOrNull
    }
}

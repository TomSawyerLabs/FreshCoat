package com.tomsawyerlabs.freshcoat.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.config.ShopMapConfig
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import com.tomsawyerlabs.freshcoat.lights.Level
import com.tomsawyerlabs.freshcoat.lights.LightZone
import com.tomsawyerlabs.freshcoat.lights.ShopLights
import com.tomsawyerlabs.freshcoat.lights.ZoneState
import com.tomsawyerlabs.freshcoat.ui.Palette
import com.tomsawyerlabs.freshcoat.ui.rememberAction
import com.tomsawyerlabs.freshcoat.ui.serviceOf
import androidx.compose.ui.platform.LocalDensity

// Sizes in feet of map, as in ops's shop-map-card.js. Each stem's control runs
// along the stem, 1 to 14 ft out from the centre line: short of the field's
// HUBs and clear of the big bay numbers.
private const val STEM_GAP = 0.6
private const val STEM_CLEAR = 0.8
private const val FONT_FT = 2.0
private const val CONTROL_LEN_FT = 13.0
private const val CONTROL_W_FT = 8.0
private const val CONTROL_FROM_CENTRE_FT = 7.5
private const val BAR_TOGGLE_MARGIN_FT = 0.75
private const val BAR_TOGGLE_H_FT = 4.0

/**
 * The shop lighting screen: "All lights" above a to-scale map of the shop,
 * every T drawn live, with a toggle on each bar and Off / Half / On along each
 * stem. The map turns a quarter turn when that draws it bigger; text stays
 * upright.
 */
@Composable
fun ShopMap(
    config: ShopMapConfig,
    states: Map<String, EntityState>,
    ha: HomeAssistant,
    showMarker: Boolean,
    modifier: Modifier = Modifier,
) {
    val lights = androidx.compose.runtime.remember(config) { ShopLights(config) }
    val (domain, service) = serviceOf(config.setLightsScript)
    Column(modifier) {
        AllLightsBar(lights.all, states, ha, domain, service)
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val density = LocalDensity.current
            val wPx = constraints.maxWidth.toDouble()
            val hPx = constraints.maxHeight.toDouble()
            val plan = FloorPlan.choose(config.widthFt, config.depthFt, wPx, hPx, 0.0)
            val scale = plan.scaleFor(wPx, hPx, 0.0)
            val mapW = with(density) { (plan.viewWidth * scale).toFloat().toDp() }
            val mapH = with(density) { (plan.viewHeight * scale).toFloat().toDp() }
            // 1 em of control text is FONT_FT of map.
            val em = textUnit(density, FONT_FT * FloorPlan.S * scale)
            val measurer = rememberTextMeasurer()
            Box(Modifier.size(mapW, mapH)) {
                Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Shop map" }) {
                    drawMap(config, plan, scale.toFloat(), states, showMarker, measurer)
                }
                for (t in lights.ts) {
                    val x = t.column.xFt
                    val barY = if (t.north) config.depthFt - config.barInsetFt else config.barInsetFt
                    val toward = if (t.north) 1 else -1
                    val bar = plan.place(x, barY, 2 * (config.barHalfFt + BAR_TOGGLE_MARGIN_FT), BAR_TOGGLE_H_FT)
                    BarToggle(t.bar, states, ha, domain, service, em, Modifier.placed(bar, scale, density))
                    val stem = plan.place(
                        x,
                        config.depthFt / 2 + toward * CONTROL_FROM_CENTRE_FT,
                        CONTROL_W_FT,
                        CONTROL_LEN_FT,
                    )
                    LevelControl(
                        zone = t.stem,
                        states = states,
                        ha = ha,
                        domain = domain,
                        service = service,
                        // Stems run north-south: up the screen unless the map is turned.
                        vertical = !plan.rotated,
                        em = em,
                        modifier = Modifier.placed(stem, scale, density),
                    )
                }
            }
            Text(
                if (plan.rotated) "N ←" else "N ↑",
                color = Palette.textDim,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
            )
        }
    }
}

private fun textUnit(density: Density, px: Double): TextUnit = (px / density.density / density.fontScale).sp

private fun Modifier.placed(box: FloorPlan.Box, scale: Double, density: Density): Modifier = with(density) {
    this@placed
        .offset((box.x * scale).toFloat().toDp(), (box.y * scale).toFloat().toDp())
        .size((box.width * scale).toFloat().toDp(), (box.height * scale).toFloat().toDp())
}

@Composable
private fun AllLightsBar(
    zone: LightZone,
    states: Map<String, EntityState>,
    ha: HomeAssistant,
    domain: String,
    service: String,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text("All lights", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(end = 16.dp))
        LevelControl(
            zone = zone,
            states = states,
            ha = ha,
            domain = domain,
            service = service,
            vertical = false,
            em = 18.sp,
            modifier = Modifier.width(320.dp).height(64.dp),
        )
    }
}

/** Off / Half / On for one zone; the current level highlighted. Stacked, On is at the top, like a dimmer. */
@Composable
fun LevelControl(
    zone: LightZone,
    states: Map<String, EntityState>,
    ha: HomeAssistant,
    domain: String,
    service: String,
    vertical: Boolean,
    em: TextUnit,
    modifier: Modifier = Modifier,
) {
    val state = zone.state(states)
    val action = rememberAction<Level>(ha, zone.name, state.level)
    val levels = if (vertical) Level.entries.reversed() else Level.entries
    Box(modifier) {
        val shape = RoundedCornerShape(12.dp)
        val inner: @Composable (Modifier) -> Unit = { m ->
            for (level in levels) {
                LevelButton(
                    label = level.label,
                    level = level,
                    active = state.level == level,
                    pending = action.pending == level,
                    em = em,
                    description = "${zone.name}: ${level.label}",
                    modifier = m,
                    onClick = { action.run(level, domain, service, zone.serviceData(level)) },
                )
            }
        }
        val frame = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Palette.surface)
            .border(1.dp, Palette.divider, shape)
            .padding(3.dp)
        if (vertical) {
            Column(frame, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                inner(Modifier.weight(1f).fillMaxWidth())
            }
        } else {
            Row(frame, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                inner(Modifier.weight(1f).fillMaxSize())
            }
        }
        StatusChip(statusText(state, action.error), action.error != null, Modifier.align(Alignment.BottomCenter).offset(y = 22.dp))
    }
}

@Composable
private fun LevelButton(
    label: String,
    level: Level,
    active: Boolean,
    pending: Boolean,
    em: TextUnit,
    description: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val accent = when (level) {
        Level.Off -> Palette.grey
        Level.Half -> Palette.orange
        Level.On -> Palette.amber
    }
    val shape = RoundedCornerShape(8.dp)
    val border = when {
        pending -> Modifier.border(2.dp, Palette.primary, shape)
        active -> Modifier.border(2.dp, accent, shape)
        else -> Modifier.border(1.dp, Palette.divider, shape)
    }
    Box(
        modifier
            .clip(shape)
            .background(if (active) accent.copy(alpha = if (level == Level.Off) 0.3f else 0.35f) else Color.Transparent)
            .then(border)
            .clickable(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = em * 0.8f,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/** A T bar: tap turns both halves on, or off if both are on already. */
@Composable
private fun BarToggle(
    zone: LightZone,
    states: Map<String, EntityState>,
    ha: HomeAssistant,
    domain: String,
    service: String,
    em: TextUnit,
    modifier: Modifier,
) {
    val state = zone.state(states)
    val action = rememberAction<Level>(ha, zone.name, state.level)
    val next = if (state == ZoneState.On) Level.Off else Level.On
    val shape = RoundedCornerShape(percent = 50)
    val border = when {
        action.pending != null -> Modifier.border(2.dp, Palette.primary, shape)
        state == ZoneState.On -> Modifier.border(2.dp, Palette.amber, shape)
        else -> Modifier.border(1.dp, Palette.divider, shape)
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .background(if (state == ZoneState.On) Palette.amber.copy(alpha = 0.12f) else Color.Transparent)
                .then(border)
                .clickable(onClickLabel = "${zone.name}: turn ${next.label.lowercase()}") {
                    action.run(next, domain, service, zone.serviceData(next))
                },
        )
        // Outside the clipped bar, and free to be wider than a narrow (rotated) one.
        StatusChip(statusText(state, action.error), action.error != null, Modifier.wrapContentSize(unbounded = true), em * 0.7f)
    }
}

private fun statusText(state: ZoneState, error: String?): String? = when {
    error != null -> error
    state is ZoneState.Unavailable -> "${state.count} unavailable"
    state == ZoneState.Mixed -> "Mixed"
    else -> null
}

@Composable
private fun StatusChip(text: String?, isError: Boolean, modifier: Modifier, size: TextUnit = 12.sp) {
    if (text == null) return
    Text(
        text,
        color = if (isError) Palette.error else Palette.textDim,
        fontSize = size,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Palette.surface)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** Everything that isn't a control: walls, bays, field, areas, doors, the lights, the marker. */
private fun DrawScope.drawMap(
    c: ShopMapConfig,
    plan: FloorPlan,
    scale: Float,
    states: Map<String, EntityState>,
    showMarker: Boolean,
    measurer: TextMeasurer,
) {
    fun p(x: Double, y: Double): Offset = plan.pt(x, y).let { Offset(it.x.toFloat() * scale, it.y.toFloat() * scale) }
    fun line(color: Color, width: Float, x1: Double, y1: Double, x2: Double, y2: Double, dash: FloatArray? = null, cap: StrokeCap = StrokeCap.Butt) =
        drawLine(color, p(x1, y1), p(x2, y2), width * scale, cap, dash?.let { PathEffect.dashPathEffect(it.map { d -> d * scale }.toFloatArray()) })
    fun rect(color: Color, x1: Double, x2: Double, y1: Double, y2: Double, stroke: Float? = null, dash: FloatArray? = null) {
        val b = plan.rect(x1, x2, y1, y2)
        val topLeft = Offset(b.x.toFloat() * scale, b.y.toFloat() * scale)
        val size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale)
        if (stroke == null) {
            drawRect(color, topLeft, size)
        } else {
            drawRect(color, topLeft, size, style = Stroke(stroke * scale, pathEffect = dash?.let { PathEffect.dashPathEffect(it.map { d -> d * scale }.toFloatArray()) }))
        }
    }
    // `anchor` says which edge of the text sits at `at.x`: Start, End, or (default) Center.
    fun text(content: String, at: Offset, color: Color, unitsPx: Float, bold: Boolean = false, anchor: TextAlign = TextAlign.Center) {
        val style = TextStyle(color = color, fontSize = (unitsPx * scale / density / fontScale).sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center)
        val layout = measurer.measure(content, style)
        val x = when (anchor) {
            TextAlign.Start -> at.x
            TextAlign.End -> at.x - layout.size.width
            else -> at.x - layout.size.width / 2f
        }
        drawText(layout, topLeft = Offset(x, at.y - layout.size.height / 2f))
    }

    val w = c.widthFt
    val d = c.depthFt
    for (bay in c.bays) {
        if (bay.xFt > 0) line(Palette.divider, 1.5f, bay.xFt, d, bay.xFt, 0.0)
        text(bay.label, p(bay.xFt + bay.widthFt / 2, d / 2), Palette.text.copy(alpha = 0.1f), 180f, bold = true)
    }
    line(Palette.divider, 1.5f, 0.0, d / 2, w, d / 2, floatArrayOf(8f, 8f))

    c.field?.let { field -> drawField(field, { x, y -> p(x, y) }, scale) }

    for (area in c.areas) {
        if (area.widthFt != null && area.heightFt != null) {
            rect(Palette.divider, area.xFt, area.xFt + area.widthFt, area.yFt, area.yFt + area.heightFt, stroke = 2f)
            text(area.label, p(area.xFt + area.widthFt / 2, area.yFt + area.heightFt / 2), Palette.textDim.copy(alpha = 0.75f), 22f)
        } else {
            text(area.label, p(area.xFt, area.yFt), Palette.textDim.copy(alpha = 0.75f), 22f)
        }
    }

    rect(Palette.textDim, 0.0, w, 0.0, d, stroke = 3f)
    for (door in c.doors) {
        when (door.wall) {
            "east", "west" -> {
                val x = if (door.wall == "east") w else 0.0
                line(Palette.background, 7f, x, door.fromFt, x, door.toFt)
            }
            else -> {
                val y = if (door.wall == "north") d else 0.0
                line(Palette.background, 7f, door.fromFt, y, door.toFt, y)
            }
        }
    }

    fun channel(id: String, width: Float, x1: Double, y1: Double, x2: Double, y2: Double) {
        when (states[id]?.state) {
            "on" -> {
                line(Palette.amber.copy(alpha = 0.35f), width + 6f, x1, y1, x2, y2, cap = StrokeCap.Round)
                line(Palette.amber, width, x1, y1, x2, y2, cap = StrokeCap.Round)
            }
            "off" -> line(Palette.grey.copy(alpha = 0.45f), width, x1, y1, x2, y2, cap = StrokeCap.Round)
            else -> line(Palette.error.copy(alpha = 0.7f), width, x1, y1, x2, y2, floatArrayOf(3f, 5f), StrokeCap.Round)
        }
    }
    val half = c.barHalfFt
    for (column in c.columns) {
        val x = column.xFt
        for ((north, toward) in listOf(true to -1, false to 1)) {
            val barY = if (north) d - c.barInsetFt else c.barInsetFt
            val (ch1, ch2, ch3, ch4) = if (north) column.north else column.south
            val stemFrom = barY + toward * STEM_CLEAR
            val stemTo = d / 2 - toward * STEM_CLEAR
            channel(ch1, 9f, x - half, barY, x - 0.4, barY)
            channel(ch4, 9f, x + 0.4, barY, x + half, barY)
            channel(ch3, 4f, x - STEM_GAP / 2, stemFrom, x - STEM_GAP / 2, stemTo)
            channel(ch2, 4f, x + STEM_GAP / 2, stemFrom, x + STEM_GAP / 2, stemTo)
        }
    }

    val m = c.marker
    if (m != null && showMarker) {
        val at = p(m.xFt, m.yFt)
        drawCircle(Palette.primary, 9f * scale, at)
        // Beside the dot, clear of a T bar at the same y.
        if (plan.rotated) {
            text(m.label, Offset(at.x + 16f * scale, at.y), Palette.primary, 22f, bold = true, anchor = TextAlign.Start)
        } else {
            text(m.label, Offset(at.x + 4f * scale, at.y + 36f * scale), Palette.primary, 22f, bold = true, anchor = TextAlign.End)
        }
    }
}

/** The FRC field; [p] places a floor point (ft) in pixels, so it draws on any map at any turn. */
internal fun DrawScope.drawField(field: ShopMapConfig.Field, p: (Double, Double) -> Offset, scale: Float) {
    val shapes = RebuiltField.shapes(field)
    fun allianceColor(a: RebuiltField.Alliance?) = if (a == RebuiltField.Alliance.Red) Palette.red else Palette.blue
    for (r in shapes.rects) {
        val a = p(r.x1, r.y1)
        val b = p(r.x2, r.y2)
        val topLeft = Offset(minOf(a.x, b.x), minOf(a.y, b.y))
        val size = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y))
        val stroke = { w: Float -> Stroke(w * scale) }
        val ac = allianceColor(r.alliance)
        when (r.kind) {
            RebuiltField.Kind.Field -> {
                drawRect(Palette.grey.copy(alpha = 0.07f), topLeft, size)
                drawRect(Palette.grey.copy(alpha = 0.5f), topLeft, size, style = stroke(1.5f))
            }
            RebuiltField.Kind.AllianceZone -> drawRect(ac.copy(alpha = 0.1f), topLeft, size)
            RebuiltField.Kind.Trench -> drawRect(ac.copy(alpha = 0.6f), topLeft, size, style = Stroke(1.5f * scale, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * scale, 4f * scale))))
            RebuiltField.Kind.Bump -> drawRect(ac.copy(alpha = 0.4f), topLeft, size)
            RebuiltField.Kind.Hub -> {
                drawRect(Color(0x2EC8C8C8), topLeft, size)
                drawRect(Color(0x99C8C8C8), topLeft, size, style = stroke(1.5f))
            }
            RebuiltField.Kind.Tower -> {
                drawRect(ac.copy(alpha = 0.45f), topLeft, size)
                drawRect(ac, topLeft, size, style = stroke(1.5f))
            }
            RebuiltField.Kind.Outpost -> {
                drawRect(ac.copy(alpha = 0.15f), topLeft, size)
                drawRect(ac, topLeft, size, style = stroke(1.5f))
            }
            RebuiltField.Kind.Depot -> {
                drawRect(Color(0x4DFFD600), topLeft, size)
                drawRect(ac, topLeft, size, style = stroke(2f))
            }
        }
    }
    for (l in shapes.lines) {
        val (color, width, alpha) = when (l.kind) {
            RebuiltField.LineKind.Centre -> Triple(Color.White, 1.5f, 0.35f)
            RebuiltField.LineKind.AllianceWall -> Triple(allianceColor(l.alliance), 6f, 1f)
            RebuiltField.LineKind.StartLine -> Triple(allianceColor(l.alliance), 1.5f, 0.6f)
        }
        drawLine(color.copy(alpha = alpha), p(l.x, l.y1), p(l.x, l.y2), width * scale)
    }
    for ((alliance, corners) in shapes.hexes) {
        val path = Path()
        corners.forEachIndexed { i, (x, y) ->
            val o = p(x, y)
            if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }
        path.close()
        drawPath(path, allianceColor(alliance), style = Stroke(1.5f * scale))
    }
    for ((x, y) in shapes.fuel) drawCircle(Color(0x73FFD600), 2.5f * scale, p(x, y))
}

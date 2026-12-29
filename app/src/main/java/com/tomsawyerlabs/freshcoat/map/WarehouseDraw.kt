package com.tomsawyerlabs.freshcoat.map

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.config.WarehouseMapConfig
import com.tomsawyerlabs.freshcoat.config.WarehouseMapConfig.Wall
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.lights.Level
import com.tomsawyerlabs.freshcoat.lights.ZoneState
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry.Anchor
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry.Box
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry.Companion.S
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry.Pt
import com.tomsawyerlabs.freshcoat.ui.Palette
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** The colours of the HA theme the Lovelace card drew with; they follow [Palette]. */
private object MapColors {
    val text get() = Palette.text
    val dim get() = Palette.textDim
    val divider get() = Palette.ink.copy(alpha = 0.12f)
    val card get() = Palette.surface
    val error get() = Palette.error
    val success = Color(0xFF43A047)
    val primary = Palette.primary
    val amber = Palette.amber
    val orange = Palette.orange
    val grey = Color(150, 150, 150)
    val heat = Color(0xFFFF8100)
    val cool = Color(0xFF2B9AF3)
    val dry = Color(0xFFE0B000)
    val fan = Color(0xFF9E9E9E)

    fun mode(mode: String?): Color? = when (mode) {
        "heat" -> heat
        "cool" -> cool
        "auto" -> success
        "dry" -> dry
        "fan_only" -> fan
        "off" -> grey
        else -> null
    }
}

/** Text sizes, in drawing units, from the card's stylesheet. */
private enum class Font(val units: Float, private val pick: () -> Color, val weight: FontWeight = FontWeight.Normal, val alpha: Float = 1f) {
    Normal(16f, { MapColors.text }),
    Small(13f, { MapColors.dim }),
    FLabel(15f, { MapColors.dim }, alpha = 0.85f),
    BayLabel(170f, { MapColors.text }, FontWeight.Bold, 0.08f),
    Big(30f, { MapColors.text }, FontWeight.Medium),
    Huge(56f, { MapColors.text }, FontWeight.Medium),
    Bold(18f, { MapColors.text }, FontWeight.Bold),
    Grid(12f, { MapColors.dim }, alpha = 0.75f),
    Marker(13f, { MapColors.primary }),
    Mode(13f, { MapColors.dim }, FontWeight.Bold),
    ;

    val color: Color get() = pick()
}

private const val LINE_UNITS = 16f
private const val LABEL_FT_PER_CHAR = 0.8
private const val GRID_LABEL_IN_FT = 1.0
private const val HERE_LABEL_GAP_FT = 0.5
private const val DOOR_LABEL_HALF_UNITS = 62.0
private const val DOOR_LABEL_INSET_UNITS = 10.0
private val DESK_QUARTERS = mapOf("ne" to (1 to 1), "nw" to (-1 to 1), "sw" to (-1 to -1), "se" to (1 to -1))
private val HVAC_LABEL = mapOf("off" to "OFF", "cool" to "COOL", "heat" to "HEAT", "auto" to "AUTO", "dry" to "DRY", "fan_only" to "FAN")

/** Draws in drawing units, scaled to pixels. */
private class Pen(val scope: DrawScope, val geo: WarehouseGeometry, val scale: Float, val measurer: TextMeasurer) {
    fun o(p: Pt) = Offset(p.x.toFloat() * scale, p.y.toFloat() * scale)
    fun of(x: Double, y: Double) = o(geo.p(x, y))
    private fun dash(on: Float, off: Float) = PathEffect.dashPathEffect(floatArrayOf(on * scale, off * scale))

    fun line(color: Color, width: Float, a: Offset, b: Offset, dash: Pair<Float, Float>? = null, cap: StrokeCap = StrokeCap.Butt) =
        scope.drawLine(color, a, b, width * scale, cap, dash?.let { dash(it.first, it.second) })

    fun floorLine(color: Color, width: Float, x1: Double, y1: Double, x2: Double, y2: Double, dash: Pair<Float, Float>? = null, cap: StrokeCap = StrokeCap.Butt) =
        line(color, width, of(x1, y1), of(x2, y2), dash, cap)

    fun box(b: Box, fill: Color?, stroke: Color?, width: Float = 1.5f, radius: Float = 0f, dash: Pair<Float, Float>? = null) {
        val tl = Offset(b.left.toFloat() * scale, b.top.toFloat() * scale)
        val size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale)
        val r = CornerRadius(radius * scale)
        if (fill != null) scope.drawRoundRect(fill, tl, size, r)
        if (stroke != null) scope.drawRoundRect(stroke, tl, size, r, Stroke(width * scale, pathEffect = dash?.let { dash(it.first, it.second) }))
    }

    private fun style(font: Font, color: Color?) = TextStyle(
        color = (color ?: font.color).let { it.copy(alpha = it.alpha * font.alpha) },
        fontSize = (font.units * scale / scope.density / scope.fontScale).sp,
        fontWeight = font.weight,
    )

    /** How wide one line of text is drawn, in ft. */
    fun widthFt(line: String, font: Font): Double = measurer.measure(line, style(font, null)).size.width / scale / S

    /** Text centred vertically on [at]; lines [LINE_UNITS] apart. */
    fun text(content: String, at: Pt, font: Font, anchor: Anchor = Anchor.Middle, color: Color? = null, rotateDeg: Float = 0f) {
        if (content.isEmpty()) return
        val style = style(font, color)
        val lines = content.split('\n')
        val c = o(at)
        val draw: DrawScope.() -> Unit = {
            lines.forEachIndexed { i, l ->
                val layout = measurer.measure(l, style)
                val y = c.y + (i - (lines.size - 1) / 2f) * LINE_UNITS * scale
                val x = when (anchor) {
                    Anchor.Start -> c.x
                    Anchor.End -> c.x - layout.size.width
                    Anchor.Middle -> c.x - layout.size.width / 2f
                }
                drawText(layout, topLeft = Offset(x, y - layout.size.height / 2f))
            }
        }
        if (rotateDeg != 0f) scope.rotate(rotateDeg, c, draw) else scope.draw()
    }

    fun floorText(content: String, x: Double, y: Double, font: Font, anchor: Anchor = Anchor.Middle, color: Color? = null) =
        text(content, geo.p(x, y), font, geo.anchorOnScreen(anchor), color)
}

/** Everything that never changes with a state: the floor, the field, features and labels. Drawn once. */
fun DrawScope.drawWarehouseFloor(scene: WarehouseScene, scale: Float, measurer: TextMeasurer) {
    val pen = Pen(this, scene.geo, scale, measurer)
    val c = scene.config
    val geo = scene.geo
    val w = geo.w
    val d = geo.d

    for (f in c.features) {
        if (f.kind != "zone") continue
        val path = Path()
        f.pointsFt.forEachIndexed { i, (x, y) ->
            val o = pen.of(x, y)
            if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }
        path.close()
        drawPath(path, Color(76, 175, 80).copy(alpha = 0.16f))
    }
    c.grid?.let { g ->
        var x = g.stepFt
        while (x < w) { pen.floorLine(MapColors.grey.copy(alpha = 0.14f), 1f, x, 0.0, x, d); x += g.stepFt }
        var y = g.stepFt
        while (y < d) { pen.floorLine(MapColors.grey.copy(alpha = 0.14f), 1f, 0.0, y, w, y); y += g.stepFt }
    }
    for (bay in c.bays) {
        if (bay.xFt > 0) pen.floorLine(MapColors.divider, 1.5f, bay.xFt, d, bay.xFt, 0.0)
        pen.floorText(bay.label, bay.xFt + bay.widthFt / 2, d / 2, Font.BayLabel)
    }
    pen.floorLine(MapColors.divider, 1.5f, 0.0, d / 2, w, d / 2, 8f to 8f)
    c.field?.let { drawWarehouseField(it, geo, scale) }

    for (f in c.features) {
        when (f.kind) {
            "zone" -> Unit
            "walls" -> for ((x1, y1, x2, y2) in f.segmentsFt) {
                pen.floorLine(MapColors.grey.copy(alpha = 0.7f), 2.5f, x1, y1, x2, y2, cap = StrokeCap.Round)
            }
            "desk" -> drawDesk(f, pen)
            "fan" -> if (f.entity == null) drawFan(f, pen, 0f)
            "circle" -> {
                val center = pen.of(f.xFt!!, f.yFt!!)
                val r = (f.radiusFt!! * S).toFloat() * scale
                if (f.solid) {
                    drawCircle(MapColors.grey.copy(alpha = 0.28f), r, center)
                    drawCircle(MapColors.grey.copy(alpha = 0.45f), r, center, style = Stroke(1.5f * scale))
                } else {
                    drawCircle(MapColors.grey.copy(alpha = 0.45f), r, center, style = Stroke(1.5f * scale, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * scale, 4f * scale))))
                }
                f.label?.let { pen.floorText(it, f.labelXFt ?: f.xFt, f.labelYFt ?: (f.yFt + f.radiusFt + 1.2), Font.FLabel) }
            }
            else -> {
                val x2 = f.xFt!! + f.widthFt!!
                val y2 = f.yFt!! + f.heightFt!!
                val b = geo.rect(f.xFt, x2, f.yFt, y2)
                if (f.entity == null) featureBox(pen, f, b, null)
                for (dy in f.dividersYFt) pen.floorLine(MapColors.grey.copy(alpha = 0.45f), 1.5f, f.xFt, dy, x2, dy)
                for (dx in f.dividersXFt) pen.floorLine(MapColors.grey.copy(alpha = 0.45f), 1.5f, dx, f.yFt, dx, y2)
                if (f.entity == null) featureLabel(pen, f, null)
            }
        }
    }
    for (l in c.labels) {
        val anchor = when (l.anchor) { "start" -> Anchor.Start; "end" -> Anchor.End; else -> Anchor.Middle }
        pen.floorText(l.text, l.xFt, l.yFt, Font.FLabel, anchor)
    }
    c.grid?.let { g ->
        var i = 0
        while (i * g.stepFt < w) {
            val letter = ('A' + i).toString()
            for (y in listOf(GRID_LABEL_IN_FT, d - GRID_LABEL_IN_FT)) pen.floorText(letter, (i + 0.5) * g.stepFt, y, Font.Grid)
            i++
        }
        var j = 0
        while (j * g.stepFt < d) {
            for (x in listOf(GRID_LABEL_IN_FT, w - GRID_LABEL_IN_FT)) pen.floorText("${j + 1}", x, (j + 0.5) * g.stepFt, Font.Grid)
            j++
        }
    }
}

/** A box or storage feature; [state] (on / off / unavailable) for one with an entity. */
private fun DrawScope.featureBox(pen: Pen, f: WarehouseMapConfig.Feature, b: Box, state: String?) {
    val grey = MapColors.grey.copy(alpha = 0.45f)
    when (state) {
        "on" -> pen.box(b, MapColors.success.copy(alpha = 0.35f), MapColors.success, 2.5f)
        "unavailable" -> pen.box(b, Palette.ink.copy(alpha = 0.03f), MapColors.error, 1.5f, dash = 5f to 4f)
        else -> {
            if (f.kind == "storage") {
                // Hatched: 45° lines 8 units apart.
                clipRect(b.left.toFloat() * pen.scale, b.top.toFloat() * pen.scale, b.right.toFloat() * pen.scale, b.bottom.toFloat() * pen.scale) {
                    val step = 8f * pen.scale
                    val l = b.left.toFloat() * pen.scale
                    val t = b.top.toFloat() * pen.scale
                    val wPx = b.width.toFloat() * pen.scale
                    val hPx = b.height.toFloat() * pen.scale
                    var k = -hPx
                    while (k < wPx) {
                        drawLine(Palette.ink.copy(alpha = 0.12f), Offset(l + k, t + hPx), Offset(l + k + hPx, t), 3f * pen.scale)
                        k += step * sqrt(2f)
                    }
                }
                pen.box(b, null, grey, 1.5f)
            } else {
                pen.box(b, Palette.ink.copy(alpha = 0.03f), grey, 1.5f)
            }
        }
    }
}

private fun featureLabel(pen: Pen, f: WarehouseMapConfig.Feature, state: String?) {
    val label = f.label ?: return
    val geo = pen.geo
    val lx = f.labelXFt ?: (f.xFt!! + f.widthFt!! / 2)
    val ly = f.labelYFt ?: (f.yFt!! + f.heightFt!! / 2)
    val text = if (state == null) label else "$label ${if (state == "unavailable") "offline" else state.uppercase()}"
    // Too long for the box as drawn: run up the screen instead.
    val (boxW, boxH) = if (geo.quarter) f.heightFt!! to f.widthFt!! else f.widthFt!! to f.heightFt!!
    val longest = label.split('\n').maxOf { it.length } + (if (f.entity != null) 4 else 0)
    val turn = longest * LABEL_FT_PER_CHAR > boxW && boxH > boxW
    pen.text(text, geo.p(lx, ly), Font.FLabel, geo.anchorOnScreen(Anchor.Middle), rotateDeg = if (turn) -90f else 0f)
}

private fun DrawScope.drawDesk(f: WarehouseMapConfig.Feature, pen: Pen) {
    val h = f.halfFt!!
    val r = f.radiusFt!!
    val x = f.xFt!!
    val y = f.yFt!!
    for (q in f.quarters) {
        val (sx, sy) = DESK_QUARTERS.getValue(q)
        val path = Path()
        val a = pen.of(x + sx * r, y)
        val c = pen.of(x, y)
        path.moveTo(a.x, a.y)
        // The quarter circle from a to b, about the centre.
        val steps = 12
        val a0 = kotlin.math.atan2((a.y - c.y).toDouble(), (a.x - c.x).toDouble())
        val bPt = pen.of(x, y + sy * r)
        var a1 = kotlin.math.atan2((bPt.y - c.y).toDouble(), (bPt.x - c.x).toDouble())
        var delta = a1 - a0
        while (delta > PI) delta -= 2 * PI
        while (delta < -PI) delta += 2 * PI
        a1 = a0 + delta
        val rr = (r * S).toFloat() * pen.scale
        for (i in 1..steps) {
            val ang = a0 + (a1 - a0) * i / steps
            path.lineTo(c.x + rr * cos(ang).toFloat(), c.y + rr * sin(ang).toFloat())
        }
        for ((ex, ey) in listOf(x to y + sy * h, x + sx * h to y + sy * h, x + sx * h to y)) {
            val e = pen.of(ex, ey)
            path.lineTo(e.x, e.y)
        }
        path.close()
        drawPath(path, MapColors.grey.copy(alpha = 0.28f))
        drawPath(path, MapColors.grey.copy(alpha = 0.55f), style = Stroke(1f * pen.scale))
    }
}

private fun DrawScope.drawFan(f: WarehouseMapConfig.Feature, pen: Pen, angleDeg: Float) {
    val c = pen.of(f.xFt!!, f.yFt!!)
    val r = (f.radiusFt!! * S).toFloat() * pen.scale
    val blades = f.blades!!
    rotate(angleDeg, c) {
        for (i in 0 until blades) {
            val a = 2 * PI * i / blades
            val ux = cos(a).toFloat()
            val uy = sin(a).toFloat()
            drawLine(Color(170, 170, 170).copy(alpha = 0.5f), Offset(c.x + ux * r * 0.15f, c.y + uy * r * 0.15f), Offset(c.x + ux * r, c.y + uy * r), 7f * pen.scale, StrokeCap.Round)
        }
    }
    drawCircle(Color(170, 170, 170).copy(alpha = 0.7f), 8f * pen.scale, c)
}

/** Live values the map draws besides entity states. */
class MapOverlay(
    /** Light zones waiting for the level they were asked for, by zone name. */
    val pending: Map<String, Level>,
    /** Setpoints tapped but not yet in the entity, by entity. */
    val drafts: Map<String, Double>,
    val showMarker: Boolean,
)

/**
 * The fans with an entity, turned [angleDeg] while on. A layer of their own,
 * so a spinning fan redraws only itself.
 */
fun DrawScope.drawWarehouseFans(scene: WarehouseScene, states: Map<String, EntityState>, angleDeg: Float, scale: Float, measurer: TextMeasurer) {
    val pen = Pen(this, scene.geo, scale, measurer)
    for (f in scene.config.features) {
        val entity = f.entity ?: continue
        if (f.kind == "fan") drawFan(f, pen, if (states[entity]?.state == "on") angleDeg else 0f)
    }
}

/** Everything that follows a state: lights, doors, chips, the printers, the marker. */
fun DrawScope.drawWarehouseLive(
    scene: WarehouseScene,
    states: Map<String, EntityState>,
    overlay: MapOverlay,
    scale: Float,
    measurer: TextMeasurer,
) {
    val pen = Pen(this, scene.geo, scale, measurer)
    val c = scene.config
    val geo = scene.geo
    val w = geo.w
    val d = geo.d
    fun state(id: String?) = id?.let { states[it]?.state }

    // Features with an entity
    for (f in c.features) {
        val entity = f.entity ?: continue
        if (f.kind == "fan") continue
        val s = state(entity).let { if (it == "on" || it == "off") it else "unavailable" }
        val b = geo.rect(f.xFt!!, f.xFt + f.widthFt!!, f.yFt!!, f.yFt + f.heightFt!!)
        featureBox(pen, f, b, s)
        featureLabel(pen, f, s)
    }

    // Presence tints, under the lights
    for (col in c.columns) {
        for ((entity, y1, y2) in listOf(Triple(col.presenceNorth, d / 2, d), Triple(col.presenceSouth, 0.0, d / 2))) {
            if (entity == null || state(entity) != "on") continue
            pen.box(geo.rect(col.xFt - 8, col.xFt + 8, y1, y2), MapColors.primary.copy(alpha = 0.1f), null)
        }
    }

    pen.box(geo.rect(0.0, w, 0.0, d), null, MapColors.dim, 3f)

    // Doors
    fun doorState(entity: String) = when (state(entity)) { "on" -> "open"; "off" -> "closed"; else -> "unknown" }
    for (r in c.rollups) {
        val wall = WarehouseMapConfig.wall(r.wall)
        val a1 = geo.onWall(wall, r.fromFt)
        val a2 = geo.onWall(wall, r.toFt)
        val st = doorState(r.entity)
        val (color, dash, alpha) = when (st) {
            "closed" -> Triple(MapColors.grey.copy(alpha = 0.8f), null, 1f)
            "open" -> Triple(MapColors.error, null, 1f)
            else -> Triple(MapColors.error, 4f to 4f, 0.7f)
        }
        pen.floorLine(color.copy(alpha = color.alpha * alpha), 7f, a1.first, a1.second, a2.first, a2.second, dash)
        val inward = when (wall) { Wall.North -> -7.4; Wall.South -> 7.4; else -> 0.0 }
        pen.floorText(
            "${r.name} · ${if (st == "unknown") "offline" else st}",
            (r.fromFt + r.toFt) / 2,
            geo.onWall(wall, 0.0).second + inward,
            Font.Small,
            color = if (st != "closed") MapColors.error else null,
        )
    }
    for (door in c.swingDoors) {
        val wall = WarehouseMapConfig.wall(door.wall)
        val sign = if (door.toward == "north" || door.toward == "east") 1 else -1
        val hinge = geo.onWall(wall, door.hingeFt)
        val closedTo = geo.onWall(wall, door.hingeFt + sign * door.widthFt)
        val openTo = geo.onWall(wall, door.hingeFt, door.widthFt)
        pen.floorLine(MapColors.card, 7f, hinge.first, hinge.second, closedTo.first, closedTo.second)
        val h = pen.of(hinge.first, hinge.second)
        val cl = pen.of(closedTo.first, closedTo.second)
        val op = pen.of(openTo.first, openTo.second)
        val st = doorState(door.entity)
        if (st == "open") {
            // The swing: a quarter arc from the closed edge to the open one, about the hinge.
            val r = (door.widthFt * S).toFloat() * scale
            val a0 = kotlin.math.atan2((cl.y - h.y).toDouble(), (cl.x - h.x).toDouble())
            var delta = kotlin.math.atan2((op.y - h.y).toDouble(), (op.x - h.x).toDouble()) - a0
            while (delta > PI) delta -= 2 * PI
            while (delta < -PI) delta += 2 * PI
            val path = Path().apply {
                moveTo(cl.x, cl.y)
                for (i in 1..12) {
                    val ang = a0 + delta * i / 12
                    lineTo(h.x + r * cos(ang).toFloat(), h.y + r * sin(ang).toFloat())
                }
            }
            drawPath(path, MapColors.error, style = Stroke(1.2f * scale, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * scale, 3f * scale))))
        }
        val to = if (st == "open") op else cl
        when (st) {
            "closed" -> pen.line(MapColors.text, 3f, h, to, cap = StrokeCap.Round)
            "open" -> pen.line(MapColors.error, 3f, h, to, cap = StrokeCap.Round)
            else -> pen.line(MapColors.error, 3f, h, to, 3f to 4f, StrokeCap.Round)
        }
        if (door.name.isEmpty()) continue
        val inside = geo.onWall(wall, door.hingeFt + sign * door.widthFt / 2, -2.2)
        val l = geo.p(inside.first, inside.second)
        // Near a corner, keep the label inside the building.
        val minX = geo.pad.getValue(WarehouseGeometry.Side.Left) * S + DOOR_LABEL_INSET_UNITS
        val maxX = (geo.pad.getValue(WarehouseGeometry.Side.Left) + geo.floorW) * S - DOOR_LABEL_INSET_UNITS
        val side = geo.sideOf(wall)
        val leftRight = side == WarehouseGeometry.Side.Left || side == WarehouseGeometry.Side.Right
        val anchor = when {
            side == WarehouseGeometry.Side.Left -> Anchor.Start
            side == WarehouseGeometry.Side.Right -> Anchor.End
            l.x - DOOR_LABEL_HALF_UNITS < minX -> Anchor.Start
            l.x + DOOR_LABEL_HALF_UNITS > maxX -> Anchor.End
            else -> Anchor.Middle
        }
        val labelX = if (leftRight) l.x else when (anchor) { Anchor.Start -> minX; Anchor.End -> maxX; Anchor.Middle -> l.x }
        val text = if (st == "closed") door.name else "${door.name} · ${if (st == "open") "OPEN" else "offline"}"
        pen.text(text, Pt(labelX, l.y), Font.Small, anchor, if (st != "closed") MapColors.error else null)
    }

    // Lights: each T's controls, then its channels over them.
    fun channel(id: String, width: Float, x1: Double, y1: Double, x2: Double, y2: Double) {
        when (state(id)) {
            "on" -> {
                pen.floorLine(MapColors.amber.copy(alpha = 0.35f), width + 5f, x1, y1, x2, y2, cap = StrokeCap.Round)
                pen.floorLine(MapColors.amber, width, x1, y1, x2, y2, cap = StrokeCap.Round)
            }
            "off" -> pen.floorLine(MapColors.grey.copy(alpha = 0.45f), width, x1, y1, x2, y2, cap = StrokeCap.Round)
            else -> pen.floorLine(MapColors.error.copy(alpha = 0.7f), width, x1, y1, x2, y2, 3f to 5f, StrokeCap.Round)
        }
    }
    val half = c.barHalfFt
    for (t in scene.ts) {
        val bar = t.bar.state(states)
        val barPending = overlay.pending[t.bar.name] != null
        when {
            barPending -> pen.box(t.toggle, MapColors.card, MapColors.primary, 2f, 20f, 5f to 4f)
            bar == ZoneState.On -> pen.box(t.toggle, MapColors.amber.copy(alpha = 0.12f), MapColors.amber, 2f, 20f)
            bar == ZoneState.Mixed -> pen.box(t.toggle, MapColors.card, MapColors.divider, 1.2f, 20f, 6f to 4f)
            else -> pen.box(t.toggle, MapColors.card, MapColors.divider, 1.2f, 20f)
        }
        val stem = t.stem.state(states)
        val stemPending = overlay.pending[t.stem.name] != null
        when {
            stemPending -> pen.box(t.stemBox, Palette.ink.copy(alpha = 0.02f), MapColors.primary, 2f, 20f, 5f to 4f)
            stem == ZoneState.On -> pen.box(t.stemBox, MapColors.amber.copy(alpha = 0.12f), MapColors.amber, 2f, 20f)
            stem == ZoneState.Half -> pen.box(t.stemBox, MapColors.orange.copy(alpha = 0.08f), MapColors.orange, 2f, 20f)
            stem == ZoneState.Mixed -> pen.box(t.stemBox, Palette.ink.copy(alpha = 0.02f), MapColors.divider, 1.2f, 20f, 6f to 4f)
            stem is ZoneState.Unavailable -> pen.box(t.stemBox, Palette.ink.copy(alpha = 0.02f), MapColors.error, 1.2f, 20f, 3f to 5f)
            else -> pen.box(t.stemBox, Palette.ink.copy(alpha = 0.02f), MapColors.divider, 1.2f, 20f)
        }
        val status = when (stem) {
            ZoneState.Mixed -> "Mixed"
            is ZoneState.Unavailable -> "${stem.count} unavailable"
            else -> ""
        }
        pen.floorText(status, t.x + WarehouseScene.STEM_W_FT / 2 + 0.4, (t.near + t.far) / 2, Font.Small, Anchor.Start, if (stem is ZoneState.Unavailable) MapColors.error else null)
        val (ch1, ch2, ch3, ch4) = t.channels
        channel(ch1, 9f, t.x - half, t.barY, t.x - 0.4, t.barY)
        channel(ch4, 9f, t.x + 0.4, t.barY, t.x + half, t.barY)
        channel(ch3, 4f, t.x - 0.3, t.barY + t.toward * 0.8, t.x - 0.3, d / 2 - t.toward * 0.8)
        channel(ch2, 4f, t.x + 0.3, t.barY + t.toward * 0.8, t.x + 0.3, d / 2 - t.toward * 0.8)
    }
    for (col in c.columns) {
        val id = col.temperature ?: continue
        val v = state(id)?.toDoubleOrNull()
        pen.floorText(if (v != null && v.isFinite()) "${v.roundToInt()}°" else "—", col.xFt + WarehouseScene.STEM_W_FT / 2 + 0.4, d / 2, Font.Small, Anchor.Start)
    }

    // All lights
    scene.allLights?.let { a ->
        pen.box(a.chip.whole, MapColors.card, MapColors.divider, 1.5f, 12f)
        if (a.tall) pen.text("All lights", a.chip.at(0.0, a.chip.halfH - 2.6), Font.Bold)
        else pen.text("All lights", a.chip.at(1.5 - a.chip.halfW, 0.0), Font.Bold, Anchor.Start)
        val st = scene.all.state(states)
        val pending = overlay.pending[scene.all.name]
        a.buttons.forEachIndexed { i, (lv, box) ->
            val accent = when (lv) { Level.Off -> MapColors.grey; Level.Half -> MapColors.orange; Level.On -> MapColors.amber }
            val fillAlpha = when (lv) { Level.Off -> 0.3f; Level.Half -> 0.3f; Level.On -> 0.4f }
            when {
                pending == lv -> pen.box(box, Palette.ink.copy(alpha = 0.06f), MapColors.primary, 2f, 8f, 5f to 4f)
                st.level == lv -> pen.box(box, accent.copy(alpha = fillAlpha), accent, 2f, 8f)
                else -> pen.box(box, Palette.ink.copy(alpha = 0.06f), MapColors.divider, 1.2f, 8f)
            }
            pen.text(lv.label, a.buttonCentres[i], if (a.tall) Font.Big else Font.Normal)
        }
    }

    // Climate chips
    fun attr(s: EntityState?, name: String) = s?.attributes?.get(name)?.jsonPrimitive?.doubleOrNull
    for (cl in scene.climates) {
        val s = states[cl.config.entity]
        val chip = cl.chip
        val live = s != null && s.state != "unavailable" && s.state != "unknown"
        val modeColor = if (live) MapColors.mode(s.state) else null
        when {
            !live -> pen.box(chip.whole, MapColors.card, MapColors.error, 1.5f, 12f, 6f to 4f)
            modeColor != null && s.state != "off" -> pen.box(chip.whole, MapColors.card, modeColor, 2.5f, 12f)
            else -> pen.box(chip.whole, MapColors.card, MapColors.divider, 1.5f, 12f)
        }
        val tempFont = if (cl.tall) Font.Huge else Font.Big
        pen.text(cl.config.name, cl.nameAt, if (cl.tall) Font.Bold else Font.Normal, Anchor.Start)
        if (!live) {
            if (!cl.tall) pen.text("?", cl.modeAt, Font.Mode, Anchor.Start)
            pen.text("—", cl.tempAt, tempFont)
            pen.text(s?.state ?: "missing", cl.targetAt, if (cl.tall) Font.Normal else Font.Small)
        } else {
            val mode = HVAC_LABEL[s.state] ?: s.state.uppercase()
            val cur = attr(s, "current_temperature")
            pen.text(if (cur != null) "${cur.roundToInt()}°" else "—", cl.tempAt, tempFont)
            val target = fmt(overlay.drafts[cl.config.entity] ?: attr(s, "temperature"))
            if (cl.tall) {
                // The top-right corner stays clear (the map's turn button can sit
                // there), so the mode goes on the setpoint line.
                val line = if (s.state == "off") "$mode · $target°" else "$mode → $target°"
                pen.text(line, cl.targetAt, Font.Bold, color = modeColor.takeIf { s.state != "off" } ?: MapColors.dim)
            } else {
                pen.text(mode, cl.modeAt, Font.Mode, Anchor.Start, modeColor.takeIf { s.state != "off" })
                pen.text(if (s.state == "off") "off · $target°" else "→ $target°", cl.targetAt, Font.Small)
            }
        }
        for ((box, label, at) in listOf(Triple(cl.minus, "−", cl.minusAt), Triple(cl.plus, "+", cl.plusAt))) {
            pen.box(box, Palette.ink.copy(alpha = 0.06f), MapColors.divider, 1.2f, if (cl.tall) 8f else 6f)
            pen.text(label, at, if (cl.tall) Font.Big else Font.Normal)
        }
        val follow = cl.config.follow
        if (cl.follow != null && follow != null) {
            val fs = state(follow)
            if (fs == "on") pen.box(cl.follow, MapColors.primary.copy(alpha = 0.16f), MapColors.primary, 2f, 8f)
            else pen.box(cl.follow, Palette.ink.copy(alpha = 0.03f), MapColors.divider, 1.2f, 8f)
            val word = when (fs) {
                "on" -> "Follows ${c.hvacMaster?.name ?: "master"}"
                "off" -> "On its own"
                else -> "Follow: offline"
            }
            pen.text(word, cl.followAt, if (cl.tall) Font.Normal else Font.Small)
        }
    }

    // All HVAC
    scene.master?.let { m ->
        val s = states[m.config.entity]
        val live = s != null && s.state != "unavailable" && s.state != "unknown"
        if (live) pen.box(m.chip.whole, MapColors.card, MapColors.divider, 1.5f, 12f)
        else pen.box(m.chip.whole, MapColors.card, MapColors.error, 1.5f, 12f, 6f to 4f)
        pen.text(m.config.name, m.chip.at(m.title.first, m.title.second), Font.Bold, m.title.third)
        val followed = c.climate.filter { it.follow != null }
        val on = followed.count { state(it.follow) == "on" }
        pen.text("$on of ${followed.size} units", m.chip.at(m.units.first, m.units.second), Font.Small, m.units.third)
        val target = overlay.drafts[m.config.entity] ?: attr(s, "temperature")
        pen.text(if (live) "${fmt(target)}°" else "—", m.tempAt, Font.Big)
        for ((btn, label) in listOf(m.minus to "−", m.plus to "+")) {
            pen.box(btn.first, Palette.ink.copy(alpha = 0.06f), MapColors.divider, 1.2f, 6f)
            pen.text(label, btn.second, Font.Bold)
        }
        for ((mode, box, at) in m.modes) {
            val active = s?.state == mode
            val color = MapColors.mode(mode)!!
            if (active) pen.box(box, color.copy(alpha = 0.3f), color, 2f, 8f)
            else pen.box(box, Palette.ink.copy(alpha = 0.06f), MapColors.divider, 1.2f, 8f)
            pen.text(HVAC_LABEL.getValue(mode), at, if (m.tall) Font.Bold else Font.Small)
        }
        for ((q, box, at) in m.quick) {
            val active = s?.state == q.hvacMode &&
                (q.temperature == null || attr(s, "temperature") == q.temperature) &&
                (q.fanMode == null || s.attributes["fan_mode"]?.jsonPrimitive?.content == q.fanMode)
            val color = MapColors.mode(q.hvacMode)!!
            if (active) pen.box(box, color.copy(alpha = 0.3f), color, 2f, 8f)
            else pen.box(box, Palette.ink.copy(alpha = 0.06f), MapColors.divider, 1.2f, 8f)
            pen.text(if (m.tall) q.name else q.name.replaceFirst(' ', '\n'), at, if (m.tall) Font.Bold else Font.Small)
        }
        pen.box(m.fan.first, Palette.ink.copy(alpha = 0.06f), MapColors.divider, 1.2f, 8f)
        val fan = s?.attributes?.get("fan_mode")?.jsonPrimitive?.content
        pen.text(if (live) "Fan ${fan ?: "—"} ›" else (s?.state ?: "missing"), m.fan.second, Font.Small)
    }

    // Speakers
    c.speakers?.let { sp ->
        val wy = if (sp.wall == "south") 0.0 else d
        for (sx in sp.xFt) pen.box(geo.rect(sx - 0.9, sx + 0.9, wy - 0.6, wy + 0.6), MapColors.primary, null, radius = 3f)
    }

    // Printers
    c.printers?.let { p ->
        val center = geo.p(p.xFt + p.widthFt / 2, p.yFt + p.heightFt / 2)
        val (wFt, hFt) = if (geo.quarter) p.heightFt to p.widthFt else p.widthFt to p.heightFt
        val chip = WarehouseGeometry.Chip(center.x, center.y, wFt / 2, hFt / 2)
        val sts = p.statusEntities.map { state(it) }
        val printing = sts.count { it == "running" }
        val problem = sts.count { it == "failed" || it == "pause" }
        val offline = sts.count { it == null || it == "offline" || it == "unavailable" || it == "unknown" }
        val idle = sts.size - printing - problem - offline
        pen.box(chip.whole, MapColors.card, if (problem > 0) MapColors.error else MapColors.success, 2f, 10f, if (problem > 0) 6f to 4f else null)
        val stacked = wFt < 10
        pen.text(if (stacked) p.name.replaceFirst(' ', '\n') else p.name, chip.at(0.0, chip.halfH - if (stacked) 2.0 else 1.6), Font.Normal)
        val parts = listOfNotNull(
            "$printing printing",
            if (idle > 0) "$idle idle" else null,
            if (problem > 0) "$problem need attention" else null,
            if (offline > 0) "$offline offline" else null,
        )
        pen.text(if (stacked) parts.joinToString("\n") else parts.joinToString(" · "), chip.at(0.0, if (stacked) -2.0 else 1.8 - chip.halfH), Font.Small)
    }

    // You are here
    val here = c.here
    if (here != null && overlay.showMarker) {
        drawCircle(MapColors.primary, 9f * scale, pen.of(here.xFt, here.yFt))
        // Outside the building, where the lights and the field can't cover it.
        val label = geo.labelOutside(here.xFt, here.yFt, pen.widthFt(here.label, Font.Marker) / 2 + HERE_LABEL_GAP_FT)
        pen.text(here.label, label.at, Font.Marker, rotateDeg = label.rotateDeg)
    }
}

private fun fmt(v: Double?): String = when {
    v == null || !v.isFinite() -> "—"
    v == v.roundToInt().toDouble() -> v.roundToInt().toString()
    else -> "%.1f".format(v)
}

/** The FRC field, as on the lighting page, through this map's turn. */
private fun DrawScope.drawWarehouseField(field: com.tomsawyerlabs.freshcoat.config.ShopMapConfig.Field, geo: WarehouseGeometry, scale: Float) {
    drawField(field, { x, y -> geo.p(x, y).let { Offset(it.x.toFloat() * scale, it.y.toFloat() * scale) } }, scale)
}

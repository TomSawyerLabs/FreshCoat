package com.tomsawyerlabs.freshcoat.map

import com.tomsawyerlabs.freshcoat.config.WarehouseMapConfig
import com.tomsawyerlabs.freshcoat.lights.Level
import com.tomsawyerlabs.freshcoat.lights.LightZone
import com.tomsawyerlabs.freshcoat.lights.ZoneState
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry.Box
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry.Chip
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry.Companion.ALL_LIGHTS_H_FT
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry.Companion.CHIP_H_FT
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry.Companion.CHIP_W_FT

/**
 * Where everything on the warehouse map goes for one turn of it, and what
 * each tap does. Built once per rotation; drawing reads it with the live
 * states. Sizes are ops's `warehouse-map-card.js` constants.
 */
class WarehouseScene(val geo: WarehouseGeometry) {
    val config = geo.config
    private val d = geo.d

    /** One light T: its bar toggle (channels 1 + 4) and its stem (2 + 3), which cycles On → Half → Off. */
    class T(
        val name: String,
        val x: Double,
        val barY: Double,
        /** -1 for a north T (its stem runs south to the centre line), +1 for south. */
        val toward: Int,
        val channels: List<String>,
        val bar: LightZone,
        val stem: LightZone,
        val toggle: Box,
        val stemBox: Box,
        val near: Double,
        val far: Double,
    )

    val ts: List<T> = config.columns.flatMap { col ->
        listOf(true, false).map { north ->
            val channels = if (north) col.north else col.south
            val (ch1, ch2, ch3, ch4) = channels
            val toward = if (north) -1 else 1
            val barY = if (north) d - config.barInsetFt else config.barInsetFt
            val name = "${col.name} ${if (north) "N" else "S"}"
            val half = config.barHalfFt
            val near = d / 2 - toward * STEM_CLEAR_FT
            val far = barY + toward * BAR_CLEAR_FT
            T(
                name = name,
                x = col.xFt,
                barY = barY,
                toward = toward,
                channels = channels,
                bar = LightZone("$name bar", listOf(ch1, ch4), emptyList()),
                stem = LightZone(name, listOf(ch2, ch3), listOf(channels[config.halfOffChannel - 1])),
                toggle = geo.rect(
                    col.xFt - half - BAR_TOGGLE_MARGIN_FT,
                    col.xFt + half + BAR_TOGGLE_MARGIN_FT,
                    barY - BAR_TOGGLE_H_FT / 2,
                    barY + BAR_TOGGLE_H_FT / 2,
                ),
                stemBox = geo.rect(col.xFt - STEM_W_FT / 2, col.xFt + STEM_W_FT / 2, minOf(near, far), maxOf(near, far)),
                near = near,
                far = far,
            )
        }
    }

    /** Every channel of every T; Half leaves each `half_off_channel` off. */
    val all = LightZone("All lights", ts.flatMap { it.channels }, ts.map { it.stem.halfOff.single() })

    class AllLights(val chip: Chip, val tall: Boolean, val buttons: List<Pair<Level, Box>>, val buttonCentres: List<WarehouseGeometry.Pt>)

    val allLights: AllLights? = config.allLights?.let { a ->
        val wall = WarehouseMapConfig.wall(a.wall)
        val along = (a.fromFt + a.toFt) / 2
        val tall = geo.beside(wall)
        val span = a.toFt - a.fromFt
        val chip = if (tall) geo.chipBox(wall, along, CHIP_W_FT, span) else geo.chipBox(wall, along, span, ALL_LIGHTS_H_FT)
        val gap = 0.5
        val area = if (tall) {
            doubleArrayOf(1 - chip.halfW, chip.halfW - 1, 1 - chip.halfH, chip.halfH - 5.4)
        } else {
            doubleArrayOf(13 - chip.halfW, chip.halfW - 1, 1 - chip.halfH, chip.halfH - 1)
        }
        val (ax1, ax2, ay1, ay2) = area.toList()
        val step = ((if (tall) ay2 - ay1 else ax2 - ax1) + gap) / 3
        val levels = if (tall) listOf(Level.On, Level.Half, Level.Off) else listOf(Level.Off, Level.Half, Level.On)
        val cells = levels.mapIndexed { i, lv ->
            val (x1, x2, y1, y2) = if (tall) {
                listOf(ax1, ax2, ay2 - (i + 1) * step + gap, ay2 - i * step)
            } else {
                listOf(ax1 + i * step, ax1 + (i + 1) * step - gap, ay1, ay2)
            }
            Triple(lv, chip.rect(x1, x2, y1, y2), chip.at((x1 + x2) / 2, (y1 + y2) / 2))
        }
        AllLights(chip, tall, cells.map { it.first to it.second }, cells.map { it.third })
    }

    /**
     * A heat pump's chip. Beside the map, it grows along its wall into the
     * free stretch around it (up to the view's end and the next chip), and a
     * [tall] one lays out bigger, top to bottom.
     */
    class Climate(
        val config: WarehouseMapConfig.Climate,
        val chip: Chip,
        val tall: Boolean,
        val minus: Box,
        val plus: Box,
        val follow: Box?,
        val nameAt: WarehouseGeometry.Pt,
        val modeAt: WarehouseGeometry.Pt,
        val tempAt: WarehouseGeometry.Pt,
        val targetAt: WarehouseGeometry.Pt,
        val minusAt: WarehouseGeometry.Pt,
        val plusAt: WarehouseGeometry.Pt,
        val followAt: WarehouseGeometry.Pt,
    )

    /** The stretch of its wall, in ft along it, the chip for [cl] gets. */
    internal fun climateSpan(cl: WarehouseMapConfig.Climate): ClosedFloatingPointRange<Double> {
        val compact = (cl.xFt - CHIP_H_FT / 2)..(cl.xFt + CHIP_H_FT / 2)
        if (!geo.beside(WarehouseMapConfig.wall(cl.wall))) return compact
        // Climates are on north or south, so "along" is x: the view runs past
        // the west and east walls by their margins.
        var lo = -geo.pad.getValue(geo.sideOf(WarehouseMapConfig.Wall.West)) + CLIMATE_EDGE_FT
        var hi = geo.w + geo.pad.getValue(geo.sideOf(WarehouseMapConfig.Wall.East)) - CLIMATE_EDGE_FT
        val others = buildList {
            config.allLights?.takeIf { it.wall == cl.wall }?.let { add(it.fromFt to it.toFt) }
            config.hvacMaster?.takeIf { it.wall == cl.wall }?.let { add(it.fromFt to it.toFt) }
        }
        for ((from, to) in others) {
            if (to <= cl.xFt) lo = maxOf(lo, to + CHIP_GAP_ALONG_FT)
            if (from >= cl.xFt) hi = minOf(hi, from - CHIP_GAP_ALONG_FT)
        }
        for (o in config.climate) {
            if (o === cl || o.wall != cl.wall) continue
            val mid = (o.xFt + cl.xFt) / 2
            if (o.xFt < cl.xFt) lo = maxOf(lo, mid + CHIP_GAP_ALONG_FT / 2)
            if (o.xFt > cl.xFt) hi = minOf(hi, mid - CHIP_GAP_ALONG_FT / 2)
        }
        if (hi - lo < CHIP_H_FT) return compact
        val span = minOf(hi - lo, CLIMATE_MAX_FT)
        val centre = cl.xFt.coerceIn(lo + span / 2, hi - span / 2)
        return (centre - span / 2)..(centre + span / 2)
    }

    val climates: List<Climate> = config.climate.map { cl ->
        val span = climateSpan(cl)
        val length = span.endInclusive - span.start
        val chip = geo.chipBox(WarehouseMapConfig.wall(cl.wall), (span.start + span.endInclusive) / 2, CHIP_W_FT, length)
        if (length >= CLIMATE_TALL_FT) {
            val hh = chip.halfH
            val btnY1 = hh - 22.0
            val btnY2 = hh - 16.4
            Climate(
                config = cl,
                chip = chip,
                tall = true,
                minus = chip.rect(-8.4, -0.4, btnY1, btnY2),
                plus = chip.rect(0.4, 8.4, btnY1, btnY2),
                follow = cl.follow?.let { chip.rect(-8.4, 8.4, 0.8 - hh, 5.2 - hh) },
                nameAt = chip.at(-8.0, hh - 2.6),
                modeAt = chip.at(8.0, hh - 2.6),
                tempAt = chip.at(0.0, hh - 9.0),
                targetAt = chip.at(0.0, hh - 14.0),
                minusAt = chip.at(-4.4, (btnY1 + btnY2) / 2),
                plusAt = chip.at(4.4, (btnY1 + btnY2) / 2),
                followAt = chip.at(0.0, 3.0 - hh),
            )
        } else {
            Climate(
                config = cl,
                chip = chip,
                tall = false,
                minus = chip.rect(3.6 - 1.3, 3.6 + 1.3, 0.2, 4.4),
                plus = chip.rect(6.6 - 1.3, 6.6 + 1.3, 0.2, 4.4),
                follow = cl.follow?.let { chip.rect(-8.4, 8.4, -5.4, -1.6) },
                nameAt = chip.at(-8.0, 4.0),
                modeAt = chip.at(-8.0, 0.6),
                tempAt = chip.at(-0.8, 2.6),
                targetAt = chip.at(-0.8, -0.4),
                minusAt = chip.at(3.6, 2.3),
                plusAt = chip.at(6.6, 2.3),
                followAt = chip.at(0.0, -3.5),
            )
        }
    }

    /** All HVAC: positions in ft from the chip's centre, for a chip beside the map (tall) or above/below it. */
    class Master(
        val config: WarehouseMapConfig.HvacMaster,
        val chip: Chip,
        val tall: Boolean,
        val title: Triple<Double, Double, WarehouseGeometry.Anchor>,
        val units: Triple<Double, Double, WarehouseGeometry.Anchor>,
        val tempAt: WarehouseGeometry.Pt,
        val minus: Pair<Box, WarehouseGeometry.Pt>,
        val plus: Pair<Box, WarehouseGeometry.Pt>,
        val modes: List<Triple<String, Box, WarehouseGeometry.Pt>>,
        val quick: List<Triple<WarehouseMapConfig.Quick, Box, WarehouseGeometry.Pt>>,
        val fan: Pair<Box, WarehouseGeometry.Pt>,
    )

    private class Block(val x1: Double, val y2: Double, val w: Double, val h: Double, val cols: Int) {
        fun cell(i: Int): DoubleArray {
            val x1 = x1 + (i % cols) * (w + 0.4)
            val y2 = y2 - (i / cols) * (h + 0.4)
            return doubleArrayOf(x1, x1 + w, y2 - h, y2)
        }
    }

    val master: Master? = config.hvacMaster?.let { m ->
        val wall = WarehouseMapConfig.wall(m.wall)
        val tall = geo.beside(wall)
        val span = m.toFt - m.fromFt
        val along = (m.fromFt + m.toFt) / 2
        val chip = if (tall) geo.chipBox(wall, along, CHIP_W_FT, span) else geo.chipBox(wall, along, span, CHIP_H_FT)
        val hh = chip.halfH
        val mid = WarehouseGeometry.Anchor.Middle
        val start = WarehouseGeometry.Anchor.Start
        val title = if (tall) Triple(0.0, hh - 2.6, mid) else Triple(-18.2, 2.6, start)
        val units = if (tall) Triple(0.0, hh - 5.6, mid) else Triple(-18.2, -2.4, start)
        // temp: x, y, button height, minus x, plus x
        val (tx, ty, btnH, minusX, plusX) = if (tall) listOf(0.0, hh - 11, 5.0, -6.2, 6.2) else listOf(-2.0, 2.4, 4.6, -7.0, 3.0)
        val modes = if (tall) Block(-8.0, hh - 14.6, 5.06, 5.0, 3) else Block(5.6, 5.4, 4.4, 5.2, 3)
        val quick = if (tall) Block(-8.0, hh - 20, 16.0, 4.4, 1) else Block(5.6, -0.2, 4.4, 5.2, 3)
        val fan = if (tall) doubleArrayOf(-8.0, 8.0, 1 - hh, 4.6 - hh) else doubleArrayOf(-8.8, 4.8, -5.2, -1.6)
        fun button(bx: Double) = chip.rect(bx - 1.8, bx + 1.8, ty - btnH / 2, ty + btnH / 2) to chip.at(bx, ty)
        fun cell(b: Block, i: Int): Pair<Box, WarehouseGeometry.Pt> {
            val (x1, x2, y1, y2) = b.cell(i).toList()
            return chip.rect(x1, x2, y1, y2) to chip.at((x1 + x2) / 2, (y1 + y2) / 2)
        }
        Master(
            config = m,
            chip = chip,
            tall = tall,
            title = title,
            units = units,
            tempAt = chip.at(tx, ty),
            minus = button(minusX),
            plus = button(plusX),
            modes = WarehouseMapConfig.MASTER_MODES.mapIndexed { i, mode -> cell(modes, i).let { Triple(mode, it.first, it.second) } },
            quick = m.quick.mapIndexed { i, q -> cell(quick, i).let { Triple(q, it.first, it.second) } },
            fan = chip.rect(fan[0], fan[1], fan[2], fan[3]) to chip.at((fan[0] + fan[1]) / 2, (fan[2] + fan[3]) / 2),
        )
    }

    /** What a tap does. */
    sealed interface Action {
        data class ToggleBar(val zone: LightZone) : Action
        data class CycleStem(val zone: LightZone) : Action
        data class SetAll(val level: Level) : Action
        data class Toggle(val entity: String, val label: String) : Action
        data class Step(val entity: String, val name: String, val dir: Int, val isMaster: Boolean) : Action
        data class Follow(val entity: String, val name: String) : Action
        data class Open(val entity: String, val name: String, val isMaster: Boolean) : Action
        data class MasterMode(val mode: String) : Action
        data class MasterQuick(val quick: WarehouseMapConfig.Quick) : Action
    }

    class Hit(val box: Box, val action: Action)

    /** Tap targets, bottom to top: the last one under a tap wins. */
    val hits: List<Hit> = buildList {
        for (f in config.features) {
            val entity = f.entity ?: continue
            if (f.kind != "box") continue
            val x1 = f.xFt!!
            val y1 = f.yFt!!
            val box = geo.rect(x1 - HIT_PAD_FT, x1 + f.widthFt!! + HIT_PAD_FT, y1 - HIT_PAD_FT, y1 + f.heightFt!! + HIT_PAD_FT)
            add(Hit(box, Action.Toggle(entity, f.label ?: entity)))
        }
        for (t in ts) {
            add(Hit(t.toggle, Action.ToggleBar(t.bar)))
            add(Hit(t.stemBox, Action.CycleStem(t.stem)))
        }
        allLights?.buttons?.forEach { (lv, box) -> add(Hit(box, Action.SetAll(lv))) }
        for (cl in climates) {
            val c = cl.config
            add(Hit(cl.chip.whole, Action.Open(c.entity, c.name, false)))
            add(Hit(cl.minus, Action.Step(c.entity, c.name, -1, false)))
            add(Hit(cl.plus, Action.Step(c.entity, c.name, 1, false)))
            if (cl.follow != null && c.follow != null) add(Hit(cl.follow, Action.Follow(c.follow, c.name)))
        }
        master?.let { m ->
            val e = m.config.entity
            add(Hit(m.chip.whole, Action.Open(e, m.config.name, true)))
            add(Hit(m.minus.first, Action.Step(e, m.config.name, -1, true)))
            add(Hit(m.plus.first, Action.Step(e, m.config.name, 1, true)))
            m.modes.forEach { (mode, box, _) -> add(Hit(box, Action.MasterMode(mode))) }
            m.quick.forEach { (q, box, _) -> add(Hit(box, Action.MasterQuick(q))) }
            add(Hit(m.fan.first, Action.Open(e, m.config.name, true)))
        }
    }

    /** The tap target at (x, y) drawing units, if any. */
    fun hitAt(x: Double, y: Double): Action? = hits.lastOrNull { it.box.contains(x, y) }?.action

    companion object {
        const val STEM_W_FT = 4.0
        const val STEM_CLEAR_FT = 1.2
        const val BAR_CLEAR_FT = 2.4
        const val BAR_TOGGLE_MARGIN_FT = 0.75
        const val BAR_TOGGLE_H_FT = 4.0
        const val HIT_PAD_FT = 1.2

        /** A grown climate chip stays this far from the view's end... */
        const val CLIMATE_EDGE_FT = 0.6

        /** ...and this far from the next chip along its wall. */
        const val CHIP_GAP_ALONG_FT = 1.0

        /** A climate chip grows to at most this long... */
        const val CLIMATE_MAX_FT = 36.0

        /** ...and from this long lays out tall. */
        const val CLIMATE_TALL_FT = 29.0

        /** On → Half → Off → On; Mixed or anything else → On. */
        fun nextLevel(state: ZoneState): Level = when (state) {
            ZoneState.On -> Level.Half
            ZoneState.Half -> Level.Off
            ZoneState.Off -> Level.On
            else -> Level.On
        }
    }
}

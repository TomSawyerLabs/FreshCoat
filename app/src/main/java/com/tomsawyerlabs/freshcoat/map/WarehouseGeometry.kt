package com.tomsawyerlabs.freshcoat.map

import com.tomsawyerlabs.freshcoat.config.WarehouseMapConfig
import com.tomsawyerlabs.freshcoat.config.WarehouseMapConfig.Wall

/**
 * Floor feet to drawing units for the warehouse map, turned by [rotation]
 * degrees anticlockwise in quarter turns. Ported from ops's
 * `warehouse-map-card.js` `_buildMap`: 1 ft is [S] units, and each wall gets
 * its margin, widened beside the screen's left and right edges to fit a chip.
 * Points turn; text and chips don't.
 */
class WarehouseGeometry(val config: WarehouseMapConfig, val rotation: Int) {
    val w = config.widthFt
    val d = config.depthFt
    val turns = rotation / 90

    /** East-west runs up the screen. */
    val quarter = turns % 2 == 1

    /** Where [wall] is on the screen after the turn. */
    fun sideOf(wall: Wall): Side = Side.entries[(wall.ordinal - turns + 4) % 4]

    /** [wall] is at the screen's left or right edge. */
    fun beside(wall: Wall): Boolean = sideOf(wall) == Side.Left || sideOf(wall) == Side.Right

    private fun hasChips(wall: Wall): Boolean {
        val name = wall.name.lowercase()
        return config.allLights?.wall == name || config.hvacMaster?.wall == name || config.climate.any { it.wall == name }
    }

    /** The margin on each side of the screen, in ft. */
    val pad: Map<Side, Double> = Wall.entries.associate { wall ->
        val margin = config.marginFt.of(wall)
        sideOf(wall) to if (beside(wall) && hasChips(wall)) maxOf(margin, CHIP_MARGIN_FT) else margin
    }

    val floorW = if (quarter) d else w
    val floorH = if (quarter) w else d
    val viewWidth = (floorW + pad.getValue(Side.Left) + pad.getValue(Side.Right)) * S
    val viewHeight = (floorH + pad.getValue(Side.Top) + pad.getValue(Side.Bottom)) * S

    /** Feet on the floor to drawing units on the screen. */
    fun p(x: Double, y: Double): Pt {
        val (sx, sy) = when (turns) {
            0 -> x to d - y
            1 -> d - y to w - x
            2 -> w - x to y
            else -> y to x
        }
        return Pt((pad.getValue(Side.Left) + sx) * S, (pad.getValue(Side.Top) + sy) * S)
    }

    /**
     * A point on [wall], [along] ft along it (x for north and south, y for east
     * and west), [out] ft outside the building.
     */
    fun onWall(wall: Wall, along: Double, out: Double = 0.0): Pair<Double, Double> = when (wall) {
        Wall.North -> along to d + out
        Wall.South -> along to -out
        Wall.East -> w + out to along
        Wall.West -> -out to along
    }

    /** A text anchor along east, as it lands on the screen: centred when east runs up it. */
    fun anchorOnScreen(anchor: Anchor): Anchor = when {
        quarter -> Anchor.Middle
        turns == 2 -> when (anchor) {
            Anchor.Start -> Anchor.End
            Anchor.End -> Anchor.Start
            Anchor.Middle -> Anchor.Middle
        }
        else -> anchor
    }

    /** The box of a chip outside [wall], centred [along] ft along it. Chips never turn. */
    fun chipBox(wall: Wall, along: Double, widthFt: Double, heightFt: Double): Chip {
        val (fx, fy) = onWall(wall, along)
        val at = p(fx, fy)
        val wu = widthFt * S
        val hu = heightFt * S
        val gap = CHIP_GAP_FT * S
        val cx = when (sideOf(wall)) {
            Side.Left -> at.x - gap - wu / 2
            Side.Right -> at.x + gap + wu / 2
            else -> at.x
        }
        val cy = when (sideOf(wall)) {
            Side.Top -> at.y - gap - hu / 2
            Side.Bottom -> at.y + gap + hu / 2
            else -> at.y
        }
        return Chip(cx, cy, widthFt / 2, heightFt / 2)
    }

    /** A screen rectangle (drawing units) from floor corners. */
    fun rect(x1: Double, x2: Double, y1: Double, y2: Double): Box {
        val a = p(x1, y1)
        val b = p(x2, y2)
        return Box(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    }

    enum class Side { Top, Right, Bottom, Left }

    enum class Anchor { Start, Middle, End }

    data class Pt(val x: Double, val y: Double)

    data class Box(val left: Double, val top: Double, val right: Double, val bottom: Double) {
        val width get() = right - left
        val height get() = bottom - top

        fun contains(x: Double, y: Double) = x in left..right && y in top..bottom

        fun grow(by: Double) = Box(left - by, top - by, right + by, bottom + by)
    }

    /** A chip: centre in drawing units, half sizes in ft. */
    data class Chip(val cx: Double, val cy: Double, val halfW: Double, val halfH: Double) {
        /** A point in the chip, in ft from its centre, y up. */
        fun at(dx: Double, dy: Double) = Pt(cx + dx * S, cy - dy * S)

        /** A rectangle in the chip, in ft from its centre, y up. */
        fun rect(dx1: Double, dx2: Double, dy1: Double, dy2: Double) = Box(cx + dx1 * S, cy - dy2 * S, cx + dx2 * S, cy - dy1 * S)

        val whole get() = rect(-halfW, halfW, -halfH, halfH)
    }

    companion object {
        /** Drawing units per foot. */
        const val S = 10.0
        const val CHIP_W_FT = 18.0
        const val CHIP_H_FT = 12.0
        const val ALL_LIGHTS_H_FT = 8.0
        const val CHIP_GAP_FT = 1.4
        const val CHIP_MARGIN_FT = CHIP_GAP_FT + CHIP_W_FT + 0.6
    }
}

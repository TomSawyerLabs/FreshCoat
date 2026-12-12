package com.tomsawyerlabs.freshcoat.map

import com.tomsawyerlabs.freshcoat.config.ShopMapConfig
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * FRC 2026 REBUILT, from the game manual (section 5, version TU22), in feet,
 * as shapes in floor feet. Depths run from an alliance wall towards the centre
 * line (negative: behind the wall). `fromRail` (where a wall element sits
 * along the wall, from the guardrail on that alliance's OUTPOST side) comes
 * from WPILib's welded-field data. Ported from ops's `shop-map-card.js`.
 */
object RebuiltField {
    private const val IN = 1.0 / 12
    private const val LENGTH = 651.2 * IN
    private const val WIDTH = 317.7 * IN
    private const val ALLIANCE_ZONE = 158.6 * IN
    private const val HUB = 47 * IN
    private const val HUB_OPENING = 41.7 * IN
    private const val BUMP_WIDTH = 73 * IN
    private const val BUMP_DEPTH = 44.4 * IN
    private const val TRENCH_DEPTH = 47 * IN

    private class WallElement(val kind: Kind, val width: Double, val depth: Double, val fromRail: Double)

    private val WALL_ELEMENTS = listOf(
        WallElement(Kind.Tower, 49.25 * IN, 45 * IN, 147.5 * IN),
        WallElement(Kind.Depot, 42 * IN, 27 * IN, 235.3 * IN),
        WallElement(Kind.Outpost, 35.8 * IN, -37.6 * IN, 26.2 * IN),
    )

    // Not to the manual: where the FUEL starts, a block on the centre line.
    private const val FUEL_DEPTH = 6.0
    private const val FUEL_WIDTH = 15.0
    private const val FUEL_SPACING = 1.0

    enum class Alliance { Red, Blue }

    enum class Kind { Field, AllianceZone, Hub, Bump, Trench, Tower, Depot, Outpost }

    /** An axis-aligned rectangle in floor feet. */
    data class Rect(val kind: Kind, val alliance: Alliance?, val x1: Double, val x2: Double, val y1: Double, val y2: Double)

    /** A line across the field at x, in floor feet. */
    data class Across(val kind: LineKind, val alliance: Alliance?, val x: Double, val y1: Double, val y2: Double)

    enum class LineKind { Centre, AllianceWall, StartLine }

    data class Shapes(
        val rects: List<Rect>,
        val lines: List<Across>,
        /** Each alliance's HUB opening: six corners in floor feet. */
        val hexes: List<Pair<Alliance, List<Pair<Double, Double>>>>,
        val fuel: List<Pair<Double, Double>>,
    )

    fun shapes(field: ShopMapConfig.Field): Shapes {
        val cx = field.xFt
        val cy = field.yFt
        val rects = mutableListOf<Rect>()
        val lines = mutableListOf<Across>()
        val hexes = mutableListOf<Pair<Alliance, List<Pair<Double, Double>>>>()
        val y1 = cy - WIDTH / 2
        val y2 = cy + WIDTH / 2
        rects += Rect(Kind.Field, null, cx - LENGTH / 2, cx + LENGTH / 2, y1, y2)
        lines += Across(LineKind.Centre, null, cx, y1, y2)
        for (alliance in Alliance.entries) {
            val red = alliance == Alliance.Red
            // +1 if this alliance's wall is at the east end; at(d) is the x d ft from it.
            val dir = if ((field.red == "east") == red) 1 else -1
            val wall = cx + dir * LENGTH / 2
            fun at(d: Double) = wall - dir * d
            val lineMid = ALLIANCE_ZONE + HUB / 2
            rects += Rect(Kind.AllianceZone, alliance, wall, at(ALLIANCE_ZONE), y1, y2)
            lines += Across(LineKind.AllianceWall, alliance, wall, y1, y2)
            lines += Across(LineKind.StartLine, alliance, at(ALLIANCE_ZONE), y1, y2)
            for (side in listOf(1, -1)) {
                val bumpFrom = cy + side * HUB / 2
                val bumpTo = bumpFrom + side * BUMP_WIDTH
                rects += Rect(Kind.Trench, alliance, at(lineMid - TRENCH_DEPTH / 2), at(lineMid + TRENCH_DEPTH / 2), bumpTo, cy + side * WIDTH / 2)
                rects += Rect(Kind.Bump, alliance, at(lineMid - BUMP_DEPTH / 2), at(lineMid + BUMP_DEPTH / 2), bumpFrom, bumpTo)
            }
            rects += Rect(Kind.Hub, null, at(ALLIANCE_ZONE), at(ALLIANCE_ZONE + HUB), cy - HUB / 2, cy + HUB / 2)
            // +1 if this alliance's OUTPOST is on the north side.
            val outpostSide = if ((field.redOutpost == "north") == red) 1 else -1
            fun acrossFromRail(d: Double) = cy + outpostSide * (WIDTH / 2 - d)
            for (e in WALL_ELEMENTS) {
                val y = acrossFromRail(e.fromRail)
                rects += Rect(e.kind, alliance, wall, at(e.depth), y - e.width / 2, y + e.width / 2)
            }
            // A hexagon with its corners along the field; the manual doesn't say which way it turns.
            val r = HUB_OPENING / sqrt(3.0)
            hexes += alliance to (0 until 6).map { i ->
                val a = PI / 3 * i
                at(lineMid) + r * cos(a) to cy + r * sin(a)
            }
        }
        val fuel = buildList {
            var i = 0
            while (i * FUEL_SPACING <= FUEL_DEPTH) {
                var j = 0
                while (j * FUEL_SPACING <= FUEL_WIDTH) {
                    add(cx - FUEL_DEPTH / 2 + i * FUEL_SPACING to cy - FUEL_WIDTH / 2 + j * FUEL_SPACING)
                    j++
                }
                i++
            }
        }
        return Shapes(rects, lines, hexes, fuel)
    }
}

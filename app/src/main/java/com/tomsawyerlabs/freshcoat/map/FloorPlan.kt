package com.tomsawyerlabs.freshcoat.map

import kotlin.math.abs
import kotlin.math.min

/**
 * Floor feet to drawing units: north up, or, [rotated], a quarter turn
 * anticlockwise with east up and north to the left. Everything on the map is
 * placed through [pt], so it all turns together; text is placed at a turned
 * point but drawn upright. Ported from ops's `shop-map-card.js` `floorPlan`.
 */
class FloorPlan(val widthFt: Double, val depthFt: Double, val rotated: Boolean) {
    val viewWidth: Double = (if (rotated) depthFt else widthFt) * S + PAD * 2
    val viewHeight: Double = (if (rotated) widthFt else depthFt) * S + PAD * 2

    fun pt(x: Double, y: Double): Point =
        if (rotated) Point(PAD + (depthFt - y) * S, PAD + (widthFt - x) * S) else Point(PAD + x * S, PAD + (depthFt - y) * S)

    /** The rectangle with corners at x1/x2 east-west and y1/y2 north-south. */
    fun rect(x1: Double, x2: Double, y1: Double, y2: Double): Box {
        val a = pt(x1, y1)
        val b = pt(x2, y2)
        return Box(min(a.x, b.x), min(a.y, b.y), abs(b.x - a.x), abs(b.y - a.y))
    }

    /**
     * A control centred on (x, y) ft, [alongX] ft east-west and [alongY] ft
     * north-south, in drawing units.
     */
    fun place(x: Double, y: Double, alongX: Double, alongY: Double): Box {
        val c = pt(x, y)
        val (w, h) = if (rotated) alongY to alongX else alongX to alongY
        return Box(c.x - w * S / 2, c.y - h * S / 2, w * S, h * S)
    }

    data class Point(val x: Double, val y: Double)

    data class Box(val x: Double, val y: Double, val width: Double, val height: Double)

    companion object {
        /** Drawing units per foot, and the margin around the walls. */
        const val S = 10.0
        const val PAD = 24.0

        /**
         * Whichever way round draws the shop bigger in [width] × [height], north
         * up on a tie. [reservedHeightFt] is the height, in feet of map, taken by
         * the "All lights" bar above it, which scales with the map.
         */
        fun choose(widthFt: Double, depthFt: Double, width: Double, height: Double, reservedHeightFt: Double): FloorPlan {
            val upright = FloorPlan(widthFt, depthFt, false)
            val turned = FloorPlan(widthFt, depthFt, true)
            return if (turned.scaleFor(width, height, reservedHeightFt) > upright.scaleFor(width, height, reservedHeightFt)) {
                turned
            } else {
                upright
            }
        }
    }

    /** Pixels per drawing unit that fit the map, plus the bar above it, in [width] × [height]. */
    fun scaleFor(width: Double, height: Double, reservedHeightFt: Double): Double =
        min(width / viewWidth, height / (viewHeight + reservedHeightFt * S))
}

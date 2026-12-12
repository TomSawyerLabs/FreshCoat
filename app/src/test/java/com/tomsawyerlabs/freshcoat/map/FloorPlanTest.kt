package com.tomsawyerlabs.freshcoat.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorPlanTest {
    private val pad = FloorPlan.PAD
    private val s = FloorPlan.S

    @Test
    fun `north up, x runs right and y runs up`() {
        val plan = FloorPlan(100.0, 60.0, rotated = false)
        assertEquals(FloorPlan.Point(pad, pad + 60 * s), plan.pt(0.0, 0.0)) // south-west corner, bottom left
        assertEquals(FloorPlan.Point(pad + 100 * s, pad), plan.pt(100.0, 60.0)) // north-east, top right
        assertEquals(100 * s + 2 * pad, plan.viewWidth, 0.0)
        assertEquals(60 * s + 2 * pad, plan.viewHeight, 0.0)
    }

    @Test
    fun `turned, east is up and north is left`() {
        val plan = FloorPlan(100.0, 60.0, rotated = true)
        assertEquals(FloorPlan.Point(pad, pad), plan.pt(100.0, 60.0)) // north-east, top left
        assertEquals(FloorPlan.Point(pad + 60 * s, pad + 100 * s), plan.pt(0.0, 0.0)) // south-west, bottom right
        assertEquals(60 * s + 2 * pad, plan.viewWidth, 0.0)
    }

    @Test
    fun `a stem control lies along the stem either way round`() {
        val upright = FloorPlan(100.0, 60.0, false).place(20.0, 37.5, 8.0, 13.0)
        assertEquals(8 * s, upright.width, 1e-9)
        assertEquals(13 * s, upright.height, 1e-9)
        val turned = FloorPlan(100.0, 60.0, true).place(20.0, 37.5, 8.0, 13.0)
        assertEquals(13 * s, turned.width, 1e-9)
        assertEquals(8 * s, turned.height, 1e-9)
    }

    @Test
    fun `picks whichever way draws the map bigger`() {
        assertFalse(FloorPlan.choose(100.0, 60.0, 1280.0, 800.0, 0.0).rotated) // landscape tablet
        assertTrue(FloorPlan.choose(100.0, 60.0, 800.0, 1280.0, 0.0).rotated) // portrait tablet
        assertTrue(FloorPlan.choose(100.0, 60.0, 390.0, 780.0, 0.0).rotated) // phone
    }
}

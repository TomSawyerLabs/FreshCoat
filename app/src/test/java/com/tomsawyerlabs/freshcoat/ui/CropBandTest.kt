package com.tomsawyerlabs.freshcoat.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CropBandTest {
    @Test
    fun `a tall picture fills a wide pane, centred on the focus`() {
        // 3:4 picture into a 16:9 pane 160 wide: scaled to 160 × 213.3.
        val b = cropBand(480f, 640f, 160f, 90f, 0.5)
        assertEquals(160f, b.width, 1e-3f)
        assertEquals(213.333f, b.height, 1e-3f)
        assertEquals(0f, b.left, 1e-3f)
        assertEquals((213.333f - 90f) / 2, b.top, 1e-3f)
    }

    @Test
    fun `the focus moves the band, but never past the picture's edges`() {
        assertEquals(0.6f * 213.333f - 45f, cropBand(480f, 640f, 160f, 90f, 0.6).top, 1e-3f)
        assertEquals(0f, cropBand(480f, 640f, 160f, 90f, 0.0).top, 1e-3f)
        assertEquals(213.333f - 90f, cropBand(480f, 640f, 160f, 90f, 1.0).top, 1e-3f)
    }

    @Test
    fun `a wide picture in a tall pane is cut evenly at the sides`() {
        val b = cropBand(1600f, 900f, 90f, 90f, 0.5)
        assertEquals(160f, b.width, 1e-3f)
        assertEquals(35f, b.left, 1e-3f)
        assertEquals(0f, b.top, 1e-3f)
    }
}

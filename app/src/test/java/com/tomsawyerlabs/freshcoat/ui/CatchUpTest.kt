package com.tomsawyerlabs.freshcoat.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CatchUpTest {
    @Test
    fun `plays fast while behind, normal once caught up, and holds in between`() {
        assertEquals(RUSH_SPEED, catchUpSpeed(5_000, 1f))
        assertEquals(RUSH_SPEED, catchUpSpeed(1_000, RUSH_SPEED))
        assertEquals(CATCH_UP_SPEED, catchUpSpeed(1_000, 1f))
        assertEquals(CATCH_UP_SPEED, catchUpSpeed(CATCH_UP_ABOVE_MS + 1, 1f))
        assertEquals(CATCH_UP_SPEED, catchUpSpeed(450, CATCH_UP_SPEED))
        assertEquals(1f, catchUpSpeed(450, 1f))
        assertEquals(1f, catchUpSpeed(CATCH_UP_BELOW_MS - 1, CATCH_UP_SPEED))
    }
}

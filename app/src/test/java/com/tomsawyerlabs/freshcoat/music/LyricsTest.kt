package com.tomsawyerlabs.freshcoat.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    private val data = LyricsData.parse(
        """
        {"title": "Song", "artist": "Band", "entity_picture": "/api/x", "has_lyrics": true, "start_time": 1000.5, "extra": 1,
         "lines": [{"time": 0.0, "text": ""}, {"time": 4.2, "text": "one"}, {"time": 9.0, "text": "two"}]}
        """.trimIndent(),
    )

    @Test
    fun `finds the current line`() {
        assertTrue(data.hasLyrics)
        assertEquals(-1, data.lineAt(-0.1))
        assertEquals(0, data.lineAt(0.0))
        assertEquals(1, data.lineAt(8.99))
        assertEquals(2, data.lineAt(500.0))
    }

    @Test
    fun `no lyrics parses to an empty track`() {
        val none = LyricsData.parse("""{"title": "Song", "has_lyrics": false}""")
        assertEquals(-1, none.lineAt(10.0))
        // What the app writes between tracks.
        val idle = LyricsData.parse("""{"artist": "", "title": "", "start_time": 0, "lines": null, "has_lyrics": false}""")
        assertTrue(idle.lines.isEmpty())
    }

    @Test
    fun `clock skew is the median sample, centred in the Date header's second`() {
        val skew = ClockSkew()
        // Server says 10_000 (→ 10_500); the request's midpoint was 9_000: +1500.
        skew.add(serverDateMs = 10_000, sentMs = 8_900, receivedMs = 9_100)
        assertEquals(1_500, skew.skewMs)
        skew.add(serverDateMs = 10_000, sentMs = 9_900, receivedMs = 10_100) // +500
        skew.add(serverDateMs = 10_000, sentMs = 0, receivedMs = 0) // +10_500, an outlier
        assertEquals(1_500, skew.skewMs)
    }
}

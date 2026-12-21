package com.tomsawyerlabs.freshcoat.music

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackTextTest {
    @Test
    fun `decodes what a player left escaped`() {
        assertEquals("I'm Not Over", trackText("I&apos;m Not Over"))
        assertEquals("Simon & Garfunkel", trackText("Simon &amp; Garfunkel"))
        assertEquals("\"Heroes\" <live>", trackText("&quot;Heroes&quot; &lt;live&gt;"))
        assertEquals("Don't – Stop", trackText("Don&#39;t &#x2013; Stop"))
    }

    @Test
    fun `leaves everything else alone`() {
        for (title in listOf("I'm Not Over", "R&B; Soul", "Q&A", "AT&T", "&#9999999;", "")) assertEquals(title, trackText(title))
    }

    @Test
    fun `takes off one layer only`() {
        assertEquals("&lt;3", trackText("&amp;lt;3"))
    }
}

package com.tomsawyerlabs.freshcoat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtworkPathTest {
    @Test
    fun `prefers HA's copy of the cover to the player's own URL`() {
        val attrs = mapOf(
            "entity_picture" to "https://192.0.2.1/data/cover.jpg",
            "entity_picture_local" to "/api/media_player_proxy/media_player.speaker?token=x",
        )
        assertEquals("/api/media_player_proxy/media_player.speaker?token=x", artworkPath(attrs::get))
    }

    @Test
    fun `uses entity_picture when there is no local copy`() {
        assertEquals("/api/x", artworkPath(mapOf("entity_picture" to "/api/x")::get))
        assertNull(artworkPath(emptyMap<String, String>()::get))
    }
}

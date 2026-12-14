package com.tomsawyerlabs.freshcoat.music

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the `synced_lyrics` AppDaemon app writes to `/local/lyrics_data.json`:
 * the track, and its lines timed from [startTime] (seconds since the epoch,
 * on HA's clock). Someone else's format, so unknown keys are ignored.
 */
@Serializable
data class LyricsData(
    val title: String? = null,
    val artist: String? = null,
    @SerialName("has_lyrics") val hasLyrics: Boolean = false,
    val lines: List<LyricLine> = emptyList(),
    @SerialName("start_time") val startTime: Double? = null,
) {
    /** The line being sung [elapsedSeconds] into the track, or -1 before the first. */
    fun lineAt(elapsedSeconds: Double): Int {
        var current = -1
        for ((i, line) in lines.withIndex()) {
            if (line.time <= elapsedSeconds) current = i else break
        }
        return current
    }

    companion object {
        // It writes `"lines": null` between tracks; that reads as no lines.
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        fun parse(text: String): LyricsData = json.decodeFromString(serializer(), text)
    }
}

@Serializable
data class LyricLine(val time: Double, val text: String)

/**
 * This tablet's clock against HA's: the median of the last few
 * (server − local) samples, each from an HTTP `Date` header (1 s
 * resolution, so its middle, +500 ms, is used).
 */
class ClockSkew(private val keep: Int = 9) {
    private val samples = ArrayDeque<Long>()

    /** Milliseconds to add to the local clock to get HA's. */
    var skewMs: Long = 0
        private set

    fun add(serverDateMs: Long, sentMs: Long, receivedMs: Long) {
        samples.addLast(serverDateMs + 500 - (sentMs + receivedMs) / 2)
        if (samples.size > keep) samples.removeFirst()
        skewMs = samples.sorted()[samples.size / 2]
    }
}

package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.config.MusicConfig
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import com.tomsawyerlabs.freshcoat.music.ClockSkew
import com.tomsawyerlabs.freshcoat.music.LyricsData
import com.tomsawyerlabs.freshcoat.music.trackText
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** Whether the player has something to show: playing or paused, not idle or off. */
fun musicActive(state: EntityState?): Boolean =
    state != null && state.state !in setOf("idle", "off", "standby", "unavailable", "unknown")

fun musicPlaying(state: EntityState?): Boolean = state?.state == "playing"

/**
 * Where to get the cover. `entity_picture` can be a URL on the player itself
 * (HA's WiiM integration does this, with the speaker's own certificate);
 * `entity_picture_local` is always HA's copy, when the player has one.
 */
fun artworkPath(attr: (String) -> String?): String? = attr("entity_picture_local") ?: attr("entity_picture")

/**
 * What's playing, with previous / play-pause / next and the volume. In a
 * narrow column the buttons go under the title.
 */
@Composable
fun NowPlaying(
    config: MusicConfig,
    state: EntityState,
    ha: HomeAssistant,
    http: OkHttpClient,
    modifier: Modifier = Modifier,
    /** Opens the station picker; null for no button. */
    onStations: (() -> Unit)? = null,
) {
    fun attr(name: String) = state.attributes[name]?.jsonPrimitive?.contentOrNull
    val art by rememberRemoteImage(http, artworkPath(::attr)?.let { resolve(ha.baseUrl, it) }, maxPx = 256)
    val playing = musicPlaying(state)
    val action = rememberAction<Unit>(ha, "Music", null)
    fun call(service: String, vararg extra: Pair<String, JsonPrimitive>) = action.run(
        Unit,
        "media_player",
        service,
        buildJsonObject {
            put("entity_id", JsonPrimitive(config.player))
            for ((k, v) in extra) put(k, v)
        },
    )
    val volume = state.attributes["volume_level"]?.jsonPrimitive?.floatOrNull

    Panel(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 420.dp
            val buttons: @Composable () -> Unit = {
                MediaButton(Glyph.Previous, "Previous track") { call("media_previous_track") }
                MediaButton(if (playing) Glyph.Pause else Glyph.Play, if (playing) "Pause" else "Play", big = true) { call("media_play_pause") }
                MediaButton(Glyph.Next, "Next track") { call("media_next_track") }
                onStations?.let { StationsButton(it) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(Palette.surfaceHigh)) {
                        art?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(attr("media_title")?.let(::trackText) ?: "—", fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(attr("media_artist")?.let(::trackText) ?: "", fontSize = 14.sp, color = Palette.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!narrow) buttons()
                }
                if (narrow) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        buttons()
                    }
                }
                if (volume != null) {
                    VolumeSlider(volume) { call("volume_set", "volume_level" to JsonPrimitive(it)) }
                }
            }
        }
        action.error?.let { Text(it, color = Palette.error, fontSize = 13.sp) }
    }
}

/** The player's volume; a drag sends one `volume_set` when it ends. */
@Composable
private fun VolumeSlider(level: Float, onSet: (Float) -> Unit) {
    val state = rememberSliderState(value = level)
    // Follow the player, except under a finger.
    LaunchedEffect(level) { if (!state.isDragging) state.value = level }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Vol", fontSize = 13.sp, color = Palette.textDim)
        Slider(
            state = state,
            onValueChange = { state.value = it },
            onValueChangeFinished = { onSet(state.value) },
            colors = SliderDefaults.colors(thumbColor = Palette.primary, activeTrackColor = Palette.primary, inactiveTrackColor = Palette.surfaceHigh),
            modifier = Modifier.weight(1f).semantics { contentDescription = "Volume" },
        )
        Text("${(state.value * 100).roundToInt()}", fontSize = 13.sp, color = Palette.textDim)
    }
}

/** HA's relative URLs (`/api/media_player_proxy/…?token=…`) are on its own host. */
private fun resolve(base: HttpUrl, url: String): HttpUrl? = if (url.startsWith("/")) base.resolve(url) else url.toHttpUrlOrNull()

private enum class Glyph { Previous, Play, Pause, Next }

@Composable
private fun MediaButton(glyph: Glyph, label: String, big: Boolean = false, onClick: () -> Unit) {
    val size = if (big) 56.dp else 46.dp
    Box(
        Modifier.size(size).clip(CircleShape).background(if (big) Palette.primary.copy(alpha = 0.25f) else Palette.surfaceHigh)
            .border(1.dp, Palette.divider, CircleShape)
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size / 2.6f)) { drawGlyph(glyph, Palette.text) }
    }
}

private fun DrawScope.drawGlyph(glyph: Glyph, color: Color) {
    val w = size.width
    val h = size.height
    fun triangle(left: Float, right: Float, pointRight: Boolean) = Path().apply {
        if (pointRight) {
            moveTo(left, 0f); lineTo(right, h / 2); lineTo(left, h)
        } else {
            moveTo(right, 0f); lineTo(left, h / 2); lineTo(right, h)
        }
        close()
    }
    val bar = w * 0.18f
    when (glyph) {
        Glyph.Play -> drawPath(triangle(w * 0.1f, w, pointRight = true), color)
        Glyph.Pause -> {
            drawRect(color, Offset(w * 0.12f, 0f), androidx.compose.ui.geometry.Size(w * 0.28f, h))
            drawRect(color, Offset(w * 0.60f, 0f), androidx.compose.ui.geometry.Size(w * 0.28f, h))
        }
        Glyph.Next -> {
            drawPath(triangle(0f, w - bar, pointRight = true), color)
            drawRect(color, Offset(w - bar, 0f), androidx.compose.ui.geometry.Size(bar, h))
        }
        Glyph.Previous -> {
            drawRect(color, Offset(0f, 0f), androidx.compose.ui.geometry.Size(bar, h))
            drawPath(triangle(bar, w, pointRight = false), color)
        }
    }
}

/**
 * Synced lyrics for what's playing, from the HA host's lyrics JSON: polled
 * every [LYRICS_POLL_MS], with the current line kept in the middle
 * and timed on HA's clock (corrected for this tablet's skew).
 */
@Composable
fun LyricsPane(config: MusicConfig, ha: HomeAssistant, http: OkHttpClient, modifier: Modifier = Modifier) {
    val path = config.lyricsPath ?: return
    val skew = remember { ClockSkew() }
    val data by rememberPolled(path, LYRICS_POLL_MS) { fetchLyrics(http, ha.baseUrl.resolve(path)!!, skew) }
    val lyrics = (data as? Fetched.Ok)?.value
    var current by remember { mutableIntStateOf(-1) }
    LaunchedEffect(lyrics) {
        while (lyrics != null) {
            val start = lyrics.startTime
            current = if (start == null) -1 else lyrics.lineAt((System.currentTimeMillis() + skew.skewMs) / 1000.0 - start)
            delay(TICK_MS)
        }
    }

    Panel(modifier) {
        when {
            data is Fetched.Failed -> Text("Lyrics unavailable: ${(data as Fetched.Failed).message}", color = Palette.error, fontSize = 13.sp)
            lyrics == null -> Unit
            !lyrics.hasLyrics || lyrics.lines.isEmpty() ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No lyrics for this track", color = Palette.textDim) }
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val list = rememberLazyListState()
                LaunchedEffect(lyrics, current) {
                    if (current >= 0) list.centre(current)
                }
                LazyColumn(
                    state = list,
                    userScrollEnabled = false,
                    contentPadding = PaddingValues(vertical = maxHeight / 2),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(lyrics.lines) { i, line ->
                        val distance = i - current
                        // Every line is laid out at the current line's size and the
                        // others drawn smaller, so the highlight moving never reflows
                        // the list under the scroll.
                        val scale = if (distance == 0) 1f else LYRIC_OTHER_SCALE
                        Text(
                            line.text,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            },
                            color = when {
                                distance == 0 -> Palette.text
                                distance in -1..2 -> Palette.text.copy(alpha = 0.55f)
                                else -> Palette.text.copy(alpha = 0.25f)
                            },
                        )
                    }
                }
            }
        }
    }
}

private suspend fun fetchLyrics(http: OkHttpClient, url: HttpUrl, skew: ClockSkew): LyricsData = withContext(Dispatchers.IO) {
    val sent = System.currentTimeMillis()
    val request = Request.Builder().url(url.newBuilder().setQueryParameter("t", sent.toString()).build()).build()
    http.newCall(request).execute().use { r ->
        val received = System.currentTimeMillis()
        check(r.isSuccessful) { "HTTP ${r.code}" }
        r.headers.getDate("Date")?.let { skew.add(it.time, sent, received) }
        LyricsData.parse(r.body.string())
    }
}

/** Scrolls so line [index]'s middle sits at the middle of the viewport. */
private suspend fun LazyListState.centre(index: Int) {
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) {
        scrollToItem(index)
        withFrameNanos { } // let the jump lay out before measuring it
    }
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
    animateScrollBy((item.offset + item.size / 2 - middle).toFloat())
}

private const val LYRIC_OTHER_SCALE = 18f / 22f
private const val LYRICS_POLL_MS = 4_000L
private const val TICK_MS = 250L

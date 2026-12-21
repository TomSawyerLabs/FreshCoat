package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.config.MusicConfig
import com.tomsawyerlabs.freshcoat.config.MusicPreset
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/** Whether the station picker is open, and the call that starts a station. */
@Stable
class MusicStations(private val config: MusicConfig, val action: ActionState<Int>) {
    var open by mutableStateOf(false)

    fun play(preset: MusicPreset) {
        action.run(
            preset.number,
            "media_player",
            "play_media",
            buildJsonObject {
                put("entity_id", JsonPrimitive(config.player))
                put("media_content_type", JsonPrimitive("music"))
                put("media_content_id", JsonPrimitive(preset.number.toString()))
            },
        )
        open = false
    }
}

@Composable
fun rememberMusicStations(config: MusicConfig, ha: HomeAssistant): MusicStations {
    val action = rememberAction<Int>(ha, "Music preset", null)
    return remember(config, action) { MusicStations(config, action) }
}

/**
 * The music controls: what's playing, or, while nothing is and the player
 * has presets, a button to start one. Null when there's nothing to show.
 */
fun musicControls(
    music: MusicConfig?,
    state: EntityState?,
    ha: HomeAssistant,
    http: OkHttpClient,
    stations: MusicStations?,
): (@Composable (Modifier) -> Unit)? {
    if (music == null) return null
    val active = state != null && musicActive(state)
    val picker = stations?.takeIf { music.presets.isNotEmpty() }
    if (!active && picker == null) return null
    return { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (active) {
                NowPlaying(music, state, ha, http, Modifier.fillMaxWidth(), onStations = picker?.let { { it.open = true } })
            } else {
                PlayMusicButton(Modifier.fillMaxWidth()) { picker!!.open = true }
            }
            picker?.action?.error?.let { Text(it, color = Palette.error, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun PlayMusicButton(modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.clip(shape).background(Palette.surface).border(1.dp, Palette.divider, shape)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Mdi.music, contentDescription = null, tint = Palette.icon, modifier = Modifier.size(28.dp))
        Text("Play music", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.text, modifier = Modifier.weight(1f))
        Text("›", fontSize = 26.sp, color = Palette.textDim)
    }
}

/** The button beside the player's controls that opens the station picker. */
@Composable
internal fun StationsButton(onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(Palette.surfaceHigh).border(1.dp, Palette.divider, CircleShape)
            .clickable(onClickLabel = "Choose music", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Mdi.playlistMusic, contentDescription = null, tint = Palette.text, modifier = Modifier.size(22.dp))
    }
}

/**
 * The player's presets over the whole screen; tap one to play it. Tapping
 * outside, Close, or [idleMs] untouched closes it.
 */
@Composable
fun StationPicker(music: MusicConfig, stations: MusicStations, http: OkHttpClient, lastTouch: Long, idleMs: Long) {
    if (!stations.open) return
    LaunchedEffect(lastTouch) {
        delay((idleMs - (System.currentTimeMillis() - lastTouch)).coerceAtLeast(0))
        stations.open = false
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
            .pointerInput(Unit) { detectTapGestures { stations.open = false } },
        contentAlignment = Alignment.Center,
    ) {
        Panel(
            Modifier.widthIn(max = 960.dp).fillMaxWidth(0.9f).fillMaxHeight(0.9f)
                // Taps inside the panel don't close it.
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Choose music", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Palette.text, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { stations.open = false }) { Text("Close") }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                modifier = Modifier.weight(1f).padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(music.presets, key = { it.number }) { preset -> PresetTile(preset, http) { stations.play(preset) } }
            }
        }
    }
}

@Composable
private fun PresetTile(preset: MusicPreset, http: OkHttpClient, onClick: () -> Unit) {
    val art by rememberRemoteImage(http, preset.image?.toHttpUrlOrNull(), maxPx = 300)
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.clip(shape).background(Palette.surfaceHigh).clickable(onClickLabel = "Play ${preset.name}", onClick = onClick).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(Palette.surface), contentAlignment = Alignment.Center) {
            val image = art
            if (image != null) {
                Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Mdi.music, contentDescription = null, tint = Palette.textDim, modifier = Modifier.size(48.dp))
            }
        }
        Text(
            preset.name,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = Palette.text,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

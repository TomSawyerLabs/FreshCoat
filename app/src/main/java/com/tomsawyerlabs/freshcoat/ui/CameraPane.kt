package com.tomsawyerlabs.freshcoat.ui

import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.rememberPresentationState
import com.tomsawyerlabs.freshcoat.config.CameraConfig
import kotlinx.coroutines.delay

/**
 * The live cameras, one at a time: tap to show the next. Plays RTSP straight
 * from the stream server with the hardware decoder, video only, with a small
 * buffer and a catch-up ([catchUpSpeed]) so it stays close to live. It stops
 * while the app isn't showing, and starts the stream again whenever it stops
 * playing: an error, a stall, or the server ending it.
 */
@OptIn(UnstableApi::class)
@Composable
fun CameraPane(cameras: List<CameraConfig>, aspect: Float, modifier: Modifier = Modifier) {
    if (LocalInspectionMode.current) {
        // Previews have no player: show where the video goes.
        Box(modifier.aspectRatio(cameras.first().crop?.ratio ?: aspect).clip(RoundedCornerShape(16.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            Text("${cameras.first().name} (live video)", color = OnVideoDim)
        }
        return
    }
    var index by remember { mutableIntStateOf(0) }
    val camera = cameras[index.coerceIn(cameras.indices)]
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(LIVE_BUFFER_MS, 2 * LIVE_BUFFER_MS, LIVE_START_MS, LIVE_START_MS)
                    .build(),
            )
            .build()
            .apply {
                // Video only: no audio to decode, so the system clock paces playback.
                trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
                playWhenReady = true
            }
    }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                Log.w(TAG, "camera stream failed", e)
                error = e.errorCodeName
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) error = null
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // A new camera, or a retry after an error, starts the stream afresh.
    LaunchedEffect(camera.rtspUrl, attempt) {
        player.setMediaSource(
            RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(camera.rtspUrl)),
        )
        player.prepare()
    }
    // Every network stall pauses playback while the camera keeps sending, so
    // without this the picture falls further behind live with each one. Play a
    // little fast whenever more than a moment of video is waiting.
    LaunchedEffect(player) {
        var lastLog = 0L
        while (true) {
            delay(CATCH_UP_CHECK_MS)
            if (!player.isPlaying) continue
            val ahead = player.bufferedPosition - player.currentPosition
            val speed = catchUpSpeed(ahead, player.playbackParameters.speed)
            if (speed != player.playbackParameters.speed) {
                Log.i(TAG, "camera ${ahead} ms behind the newest video: playing at ${speed}x")
                player.setPlaybackSpeed(speed)
            }
            val now = System.currentTimeMillis()
            if (now - lastLog >= 60_000) {
                lastLog = now
                Log.i(TAG, "camera ${ahead} ms behind the newest video at ${player.playbackParameters.speed}x")
            }
        }
    }

    // Only stream while the app is in front.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Not every failure is an error: when the server ends the stream or goes
    // quiet, the player just stops on its last frame.
    LaunchedEffect(lifecycle, player) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var stoppedMs = 0L
            while (true) {
                delay(STOPPED_CHECK_MS)
                stoppedMs = if (player.isPlaying) 0 else stoppedMs + STOPPED_CHECK_MS
                if (stoppedMs >= if (error != null) RETRY_MS else STALL_MS) {
                    Log.w(TAG, "camera not playing for $stoppedMs ms (state ${player.playbackState}, error $error): starting it again")
                    stoppedMs = 0
                    attempt++
                }
            }
        }
    }
    DisposableEffect(lifecycle, player) {
        var stopped = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (stopped) {
                    stopped = false
                    attempt++
                }
                Lifecycle.Event.ON_STOP -> {
                    stopped = true
                    player.stop()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val shape = RoundedCornerShape(16.dp)
    val presentation = rememberPresentationState(player)
    val crop = camera.crop
    BoxWithConstraints(
        modifier
            .aspectRatio(crop?.ratio ?: aspect)
            .clip(shape)
            .background(Color.Black)
            .border(1.dp, Palette.divider, shape)
            .clickable(enabled = cameras.size > 1, onClickLabel = "Next camera") {
                index = (index + 1) % cameras.size
                error = null
            },
        contentAlignment = Alignment.Center,
    ) {
        val video = presentation.videoSizeDp
        if (crop == null) {
            PlayerSurface(
                player = player,
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                modifier = Modifier.resizeWithContentScale(ContentScale.Fit, video),
            )
        } else if (video != null && video.width > 0f && video.height > 0f) {
            // The picture fills the pane and overflows it; the overflow is
            // clipped, so this is a TextureView (a SurfaceView ignores clips).
            val band = cropBand(video.width, video.height, maxWidth.value, maxHeight.value, crop.focusY)
            PlayerSurface(
                player = player,
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .offset(x = (-band.left).dp, y = (-band.top).dp)
                    .requiredSize(band.width.dp, band.height.dp),
            )
        } else {
            // No size yet: lay the surface out so the first frame arrives.
            PlayerSurface(player = player, surfaceType = SURFACE_TYPE_TEXTURE_VIEW, modifier = Modifier.size(1.dp))
        }
        if (presentation.coverSurface || error != null) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Text(
                    if (error != null) "${camera.name}: can't reach the camera, retrying… ($error)" else "Connecting to ${camera.name}…",
                    color = OnVideoDim,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        // A lone camera needs no caption; with several, the chip says which
        // one is showing and how many a tap cycles through.
        if (cameras.size > 1) {
            Row(
                Modifier.align(Alignment.BottomStart).padding(10.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(camera.name, color = OnVideo, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                cameras.indices.forEach { i ->
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (i == index) OnVideo else OnVideoDim.copy(alpha = 0.4f)))
                }
            }
        }
    }
}

/**
 * Where a [videoW] × [videoH] picture, scaled to fill a [paneW] × [paneH] pane,
 * goes relative to the pane: its size, and how far its top-left sits above and
 * left of the pane's. The cut is split evenly across; down, it keeps the point
 * [focusY] of the way down the picture centred, as far as the picture allows.
 */
internal fun cropBand(videoW: Float, videoH: Float, paneW: Float, paneH: Float, focusY: Double): CropBand {
    val scale = maxOf(paneW / videoW, paneH / videoH)
    val w = videoW * scale
    val h = videoH * scale
    val top = (focusY.toFloat() * h - paneH / 2).coerceIn(0f, h - paneH)
    return CropBand(left = (w - paneW) / 2, top = top, width = w, height = h)
}

/**
 * Playback speed for a live stream with [aheadMs] of video waiting: a little
 * fast while more than [CATCH_UP_ABOVE_MS] is, double over [RUSH_ABOVE_MS]
 * (the doorbell's stream arrives in bursts of up to 5 s, which 1.15x takes
 * half a minute to drain), and back to normal under [CATCH_UP_BELOW_MS]. In
 * between it keeps its speed, so it doesn't flap.
 */
internal fun catchUpSpeed(aheadMs: Long, current: Float): Float = when {
    aheadMs > RUSH_ABOVE_MS -> RUSH_SPEED
    aheadMs > CATCH_UP_ABOVE_MS -> maxOf(current, CATCH_UP_SPEED)
    aheadMs < CATCH_UP_BELOW_MS -> 1f
    else -> current
}

internal const val RUSH_ABOVE_MS = 1_500L
internal const val RUSH_SPEED = 2f
internal const val CATCH_UP_ABOVE_MS = 600L
internal const val CATCH_UP_BELOW_MS = 300L
internal const val CATCH_UP_SPEED = 1.15f
private const val CATCH_UP_CHECK_MS = 500L

internal data class CropBand(val left: Float, val top: Float, val width: Float, val height: Float)

/** Text over the video, which is black or dark in either theme. */
private val OnVideo = Color.White
private val OnVideoDim = Color.White.copy(alpha = 0.7f)

private const val TAG = "FreshCoat/Camera"
private const val LIVE_BUFFER_MS = 1_000
private const val LIVE_START_MS = 250
private const val RETRY_MS = 5_000L
private const val STALL_MS = 15_000L
private const val STOPPED_CHECK_MS = 1_000L

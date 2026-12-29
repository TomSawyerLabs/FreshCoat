package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.tomsawyerlabs.freshcoat.ha.ConnectionState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

/** Why the screen can't work right now, in words for whoever is standing there. */
data class Outage(
    val title: String,
    val detail: String,
    /** The error as it came, for whoever fixes it. */
    val error: String?,
    /** Whether the tablet's own settings could be the problem. */
    val fixableHere: Boolean,
)

/** Describes having no connection to the HA at [host]. [last] is how the latest attempt failed, if one has. */
internal fun outage(networkUp: Boolean, last: ConnectionState.Disconnected?, host: String): Outage = when {
    !networkUp -> Outage(
        "No network",
        "This tablet isn't connected to a network, so its controls can't work.",
        error = null,
        fixableHere = true,
    )
    last?.noSuchHost == true -> Outage(
        "Can't find Home Assistant",
        "This tablet is on a network, but looking up $host (DNS) fails. It may be on the wrong Wi-Fi, or the network may still be starting.",
        error = last.reason,
        fixableHere = true,
    )
    else -> Outage(
        "Can't reach Home Assistant",
        "This tablet is on a network, but $host isn't answering. It may be restarting.",
        error = last?.reason,
        fixableHere = false,
    )
}

/**
 * The outage to show, or null. A lost connection counts once it has lasted
 * [GRACE_MS] with the screen on: Wi-Fi takes a few seconds to return after
 * the tablet wakes, and a blip shouldn't cover the screen.
 */
@Composable
fun rememberOutage(ha: HomeAssistant, networkUp: Boolean): Outage? {
    val connection by ha.connection.collectAsState()
    // Every retry goes through Connecting, which mustn't wipe the reason off the screen.
    var last by remember(ha) { mutableStateOf<ConnectionState.Disconnected?>(null) }
    LaunchedEffect(connection) {
        when (val c = connection) {
            is ConnectionState.Disconnected -> last = c
            ConnectionState.Connected -> last = null
            ConnectionState.Connecting, is ConnectionState.AuthFailed -> Unit
        }
    }
    val down = connection != ConnectionState.Connected
    var lasted by remember(ha) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(ha, down, lifecycle) {
        if (!down) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                delay(GRACE_MS)
                lasted = true
                awaitCancellation()
            } finally {
                lasted = false
            }
        }
    }
    return if (down && lasted) outage(networkUp, last, ha.baseUrl.host) else null
}

private const val GRACE_MS = 4_000L

/** Covers what can't work without HA. [onAdmin] opens the PIN pad; null when this tablet knows no PIN. */
@Composable
fun OutageScreen(outage: Outage, onAdmin: (() -> Unit)?) {
    Box(
        // Takes every touch, so nothing underneath can be pressed.
        Modifier.fillMaxSize().background(Palette.background).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 640.dp).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(outage.title, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Palette.text, textAlign = TextAlign.Center)
            Text(outage.detail, fontSize = 20.sp, lineHeight = 28.sp, color = Palette.text, textAlign = TextAlign.Center)
            Text("Still trying. This screen closes by itself once it connects.", fontSize = 18.sp, color = Palette.textDim, textAlign = TextAlign.Center)
            if (outage.fixableHere && onAdmin != null) {
                Button(onClick = onAdmin) { Text("Fix it (admin PIN)", fontSize = 18.sp) }
            }
            outage.error?.let { Text(it, fontSize = 13.sp, color = Palette.textDim, textAlign = TextAlign.Center) }
        }
    }
}

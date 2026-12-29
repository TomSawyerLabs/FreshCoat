package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** The PIN pad behind the escape hatch. [check] is slow (PBKDF2), so it runs off the UI thread. */
@Composable
fun PinPad(check: suspend (String) -> Boolean, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }
    Overlay {
        Text("Admin PIN", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(
            "•".repeat(pin.length).ifEmpty { " " },
            fontSize = 36.sp,
            modifier = Modifier.semantics { contentDescription = "${pin.length} digits entered" },
        )
        if (wrong) Text("Wrong PIN", color = Palette.error)
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK")
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { key ->
                    Box(
                        Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(Palette.surfaceHigh)
                            .border(1.dp, Palette.divider, CircleShape)
                            .clickable(enabled = !busy, onClickLabel = if (key == "⌫") "Delete" else key) {
                                wrong = false
                                when (key) {
                                    "⌫" -> pin = pin.dropLast(1)
                                    "OK" -> {
                                        busy = true
                                        scope.launch {
                                            val ok = check(pin)
                                            busy = false
                                            if (!ok) {
                                                wrong = true
                                                pin = ""
                                            }
                                        }
                                    }
                                    else -> if (pin.length < 12) pin += key
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { Text(key, fontSize = 26.sp) }
                }
            }
        }
        OutlinedButton(onClick = onCancel) { Text("Cancel") }
    }
}

/**
 * What an admin can do once unlocked. While this shows, the kiosk is
 * unlocked: Android's home screen and status bar work, so Settings is reachable.
 */
@Composable
fun AdminPanel(
    deviceName: String,
    /** Null until HA has said. */
    userName: String?,
    versionName: String,
    versionCode: Long,
    deviceOwner: Boolean,
    /** Null while there's no config to say where updates come from. */
    updateStatus: String?,
    onOpenWifiSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onCheckUpdate: () -> Unit,
    onReloadConfig: () -> Unit,
    onReboot: () -> Unit,
    onSignOut: () -> Unit,
    onLock: () -> Unit,
) {
    var confirmSignOut by remember { mutableStateOf(false) }
    var confirmReboot by remember { mutableStateOf(false) }
    Overlay {
        Text("Admin", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(if (userName == null) deviceName else "$deviceName · signed in as $userName", color = Palette.textDim)
        Text("FreshCoat $versionName (build $versionCode)", color = Palette.textDim)
        Text(if (deviceOwner) "Device Owner: yes" else "Device Owner: no, so not locked down", color = Palette.textDim)
        if (updateStatus != null) Text(updateStatus, color = Palette.textDim)
        Button(onClick = onOpenWifiSettings, modifier = Modifier.fillMaxWidth()) { Text("Wi-Fi settings") }
        Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text("Android settings") }
        if (updateStatus != null) {
            Button(onClick = onCheckUpdate, modifier = Modifier.fillMaxWidth()) { Text("Check for an update now") }
        }
        Button(onClick = onReloadConfig, modifier = Modifier.fillMaxWidth()) { Text("Reload config from Home Assistant") }
        if (deviceOwner) {
            if (confirmReboot) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onReboot) { Text("Restart the tablet") }
                    OutlinedButton(onClick = { confirmReboot = false }) { Text("Keep running") }
                }
            } else {
                OutlinedButton(onClick = { confirmReboot = true }, modifier = Modifier.fillMaxWidth()) { Text("Restart the tablet…") }
            }
        }
        if (confirmSignOut) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSignOut) { Text("Sign out") }
                OutlinedButton(onClick = { confirmSignOut = false }) { Text("Stay signed in") }
            }
        } else {
            OutlinedButton(onClick = { confirmSignOut = true }, modifier = Modifier.fillMaxWidth()) { Text("Sign out of Home Assistant…") }
        }
        Button(onClick = onLock, modifier = Modifier.fillMaxWidth()) { Text("Lock now") }
    }
}

@Composable
private fun Overlay(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color(0xCC000000)).clickable(enabled = true, onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Palette.surface)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { content() }
    }
}

package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.AppController
import com.tomsawyerlabs.freshcoat.AppState
import com.tomsawyerlabs.freshcoat.config.SiteConfig
import com.tomsawyerlabs.freshcoat.map.ShopMap
import com.tomsawyerlabs.freshcoat.update.UpdateState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class Screen { Main, Lights }

/** What the activity does on the app's behalf: the things only it can. */
interface Host {
    val isDeviceOwner: Boolean
    val versionName: String
    val versionCode: Long

    /** An HA URL handed over at setup, to prefill sign-in ([com.tomsawyerlabs.freshcoat.MainActivity.EXTRA_HA_URL]). */
    val suggestedHaUrl: String?

    fun openSettings()

    fun openWifiSettings()

    fun reboot()
}

@Composable
fun Root(controller: AppController, host: Host) {
    val state by controller.state.collectAsState()
    var askingPin by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            AppState.Starting -> Centered("Starting…")
            is AppState.SignedOut -> LoginScreen(controller, s.message, host.suggestedHaUrl)
            is AppState.Loading -> {
                val networkUp by controller.networkUp.collectAsState()
                val outage = rememberOutage(s.ha, networkUp)
                if (outage == null) {
                    Centered("Connecting to Home Assistant…")
                } else {
                    OutageScreen(outage, onAdmin = if (controller.access == null) null else ({ askingPin = true }))
                }
            }
            is AppState.Broken -> Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("FreshCoat can't use its config", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(s.message, color = Palette.error)
                Text("Fix the '${SiteConfig.DASHBOARD}' dashboard in Home Assistant, then try again.", color = Palette.textDim)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = controller::reloadConfig) { Text("Try again") }
                    OutlinedButton(onClick = controller::signOut) { Text("Sign out") }
                }
            }
            is AppState.Ready -> Ready(controller, s, host, onAdmin = { askingPin = true })
        }
        if (state !is AppState.SignedOut && controller.access != null) {
            AdminAccess(controller, state as? AppState.Ready, host, askingPin) { askingPin = it }
        }
    }
}

@Composable
private fun Ready(controller: AppController, ready: AppState.Ready, host: Host, onAdmin: () -> Unit) {
    val states by ready.ha.states.collectAsState()
    val lastTouch by controller.lastTouch.collectAsState()
    val networkUp by controller.networkUp.collectAsState()
    val outage = rememberOutage(ready.ha, networkUp)
    var screen by remember { mutableStateOf(Screen.Main) }
    val config = remember(ready.config, ready.profile) { ready.config.forDevice(ready.profile) }
    val pfms = config.pfms?.takeIf { ready.profile.pfms }?.let { remember(it) { PfmsState(it) } }

    // Event mode: teams get the queue, and staff the usual screen for the PIN.
    val event = config.event?.takeIf { ready.profile.eventScreen }
    val eventState = event?.let { states[it.switch]?.state }
    var eventOn by remember(event) { mutableStateOf(eventIsOn(eventState, was = false)) }
    var staff by remember { mutableStateOf(false) }
    var askingStaffPin by remember { mutableStateOf(false) }
    LaunchedEffect(eventState) { eventOn = eventIsOn(eventState, was = eventOn) }
    LaunchedEffect(eventOn) {
        screen = Screen.Main
        staff = false
        askingStaffPin = false
    }

    // Back to the main screen, or the queue, after idle_return_seconds untouched.
    LaunchedEffect(screen, staff, askingStaffPin, lastTouch) {
        if (screen == Screen.Main && !staff && !askingStaffPin) return@LaunchedEffect
        val idleFor = System.currentTimeMillis() - lastTouch
        delay((ready.config.idleReturnSeconds * 1000L - idleFor).coerceAtLeast(0))
        screen = Screen.Main
        staff = false
        askingStaffPin = false
    }

    val home: @Composable () -> Unit = {
        when (screen) {
            Screen.Main -> MainScreen(config, states, ready.ha, controller.http, onOpenLights = { screen = Screen.Lights }, showMarker = ready.profile.showMarker, turnMap = ready.profile.turnMap, eventSwitch = ready.profile.eventSwitch, lastTouch = lastTouch)
            Screen.Lights -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp)) {
                    OutlinedButton(onClick = { screen = Screen.Main }) { Text("‹ Back") }
                }
                ShopMap(config.shopMap, states, ready.ha, ready.profile.showMarker, Modifier.weight(1f).fillMaxWidth().padding(8.dp))
            }
        }
        // With a network, only what needs HA is covered: the pFMS pages have their own server.
        if (outage != null && networkUp) OutageScreen(outage, onAdmin)
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        val showingPfms = (event != null && eventOn && !staff) || pfms?.showing != null
        if (outage != null && networkUp && showingPfms) Banner(outage.title)
        if (ready.profile.kiosk && !host.isDeviceOwner) {
            Banner("Not Device Owner, so this tablet isn't locked down. See the setup steps in the FreshCoat README.")
        }
        if (eventOn && staff) StaffBar(onDone = { staff = false })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                event != null && eventOn && !staff -> EventScreen(config, event, states, ready.ha, onStaff = { askingStaffPin = true })
                pfms == null -> home()
                else -> PfmsNavigation(pfms, home)
            }
        }
    }

    if (outage != null && !networkUp) OutageScreen(outage, onAdmin)
    if (askingStaffPin) {
        PinPad(
            check = { pin ->
                controller.checkPin(pin).also {
                    if (it) {
                        staff = true
                        askingStaffPin = false
                    }
                }
            },
            onCancel = { askingStaffPin = false },
        )
    }
    }
}

/** The way out of the kiosk: the escape hatch, the PIN pad, and what the PIN opens. Works without HA ([ready] is null). */
@Composable
private fun BoxScope.AdminAccess(controller: AppController, ready: AppState.Ready?, host: Host, askingPin: Boolean, onAskPin: (Boolean) -> Unit) {
    val adminUntil by controller.adminUntil.collectAsState()
    EscapeHatch(Modifier.align(Alignment.TopStart)) { onAskPin(true) }
    if (adminUntil == null) {
        if (askingPin) PinPad(check = { pin -> controller.tryUnlock(pin).also { if (it) onAskPin(false) } }, onCancel = { onAskPin(false) })
    } else {
        val update = ready?.updater?.state?.collectAsState()?.value
        val scope = rememberCoroutineScope()
        AdminPanel(
            deviceName = controller.access?.profile?.name.orEmpty(),
            userName = ready?.user?.name,
            versionName = host.versionName,
            versionCode = host.versionCode,
            deviceOwner = host.isDeviceOwner,
            updateStatus = update?.let(::updateText),
            onOpenWifiSettings = host::openWifiSettings,
            onOpenSettings = host::openSettings,
            onCheckUpdate = { scope.launch { ready?.updater?.check() } },
            onReloadConfig = controller::reloadConfig,
            onReboot = host::reboot,
            onSignOut = controller::signOut,
            onLock = controller::relock,
        )
    }
}

/**
 * Hold the top-left corner for [HATCH_HOLD_MS] to get the PIN pad. The corner
 * takes its touches, so holding it doesn't also long-press what's under it.
 */
@Composable
private fun EscapeHatch(modifier: Modifier, onTrigger: () -> Unit) {
    Box(
        modifier
            .size(72.dp)
            .semantics { contentDescription = "Admin: hold for five seconds" }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var ended = false
                    withTimeoutOrNull(HATCH_HOLD_MS) {
                        waitForUpOrCancellation()
                        ended = true
                    }
                    if (!ended) onTrigger()
                }
            },
    )
}

private const val HATCH_HOLD_MS = 5_000L

@Composable
private fun Banner(text: String) {
    Text(
        text,
        color = Palette.text,
        modifier = Modifier.fillMaxWidth().background(Palette.red.copy(alpha = 0.35f)).padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun Centered(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(text, fontSize = 22.sp, color = Palette.textDim) }
}

private fun updateText(state: UpdateState): String = when (state) {
    UpdateState.Idle -> "Updates: not checked yet"
    is UpdateState.UpToDate -> "Updates: up to date"
    is UpdateState.Ready -> "Update ${state.pin.versionName} (build ${state.pin.versionCode}) installs when the screen is left alone"
    is UpdateState.Installing -> "Installing ${state.pin.versionName}…"
    is UpdateState.Failed -> "Updates: ${state.message}"
}

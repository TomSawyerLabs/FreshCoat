package com.tomsawyerlabs.freshcoat.ui

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * One tappable thing's progress: [pending] from the tap until the state it
 * asked for shows up (or [PENDING_MS] passes), and [error] if HA refused the
 * call. The call itself isn't awaited for the highlight: scripts can run
 * for a while, and the state change is what people care about.
 */
@Stable
class ActionState<T>(private val scope: CoroutineScope, private val ha: HomeAssistant, private val name: String) {
    var pending: T? by mutableStateOf(null)
        private set
    var error: String? by mutableStateOf(null)
        private set
    private var timer: Job? = null

    fun run(target: T, domain: String, service: String, data: JsonObject) {
        pending = target
        error = null
        timer?.cancel()
        timer = scope.launch {
            delay(PENDING_MS)
            pending = null
        }
        scope.launch {
            try {
                ha.callService(domain, service, data)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("FreshCoat/Action", "$name: $domain.$service failed", e)
                timer?.cancel()
                pending = null
                error = "Failed: ${e.message}"
            }
        }
    }

    /** The state reached what was asked for. */
    fun reached(current: T?) {
        if (current != null && current == pending) {
            timer?.cancel()
            pending = null
        }
    }

    companion object {
        const val PENDING_MS = 10_000L
    }
}

@Composable
fun <T> rememberAction(ha: HomeAssistant, name: String, current: T?): ActionState<T> {
    val scope = rememberCoroutineScope()
    val action = remember(ha, name) { ActionState<T>(scope, ha, name) }
    LaunchedEffect(current, action.pending) { action.reached(current) }
    return action
}

/** "script.gate_open" → ("script", "gate_open"). */
fun serviceOf(entityId: String): Pair<String, String> = entityId.substringBefore('.') to entityId.substringAfter('.')

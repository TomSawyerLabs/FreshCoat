package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.AppController
import com.tomsawyerlabs.freshcoat.ha.DEFAULT_HA_URL
import com.tomsawyerlabs.freshcoat.ha.HaAuth
import com.tomsawyerlabs.freshcoat.ha.parseHaUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

/**
 * Signs this tablet in to Home Assistant, once. The URL, then whatever HA's
 * login flow asks for (username and password, and a code if the user has
 * two-factor on). The URL starts as [suggestedUrl] when setup handed one
 * over, else HA's LAN default.
 */
@Composable
fun LoginScreen(controller: AppController, message: String?, suggestedUrl: String?) {
    val scope = rememberCoroutineScope()
    val url = rememberTextFieldState(suggestedUrl ?: DEFAULT_HA_URL)
    LaunchedEffect(suggestedUrl) {
        if (suggestedUrl != null) url.setTextAndPlaceCursorAtEnd(suggestedUrl)
    }
    var base by remember { mutableStateOf<HttpUrl?>(null) }
    var form by remember { mutableStateOf<HaAuth.Step.Form?>(null) }
    // One text field per field of the current login step, keyed by name.
    val values = remember { mutableStateMapOf<String, TextFieldState>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(message) }

    suspend fun handle(step: HaAuth.Step, at: HttpUrl) {
        when (step) {
            is HaAuth.Step.Form -> {
                values.clear()
                for (field in step.fields) values[field.name] = TextFieldState()
                form = step
                error = step.errors.values.firstOrNull()?.let(::loginError)
            }
            is HaAuth.Step.Done -> controller.signedIn(at, controller.auth.exchangeCode(at, step.code))
        }
    }

    fun attempt(work: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Sign in to Home Assistant", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            val current = form
            if (current == null) {
                OutlinedTextField(
                    state = url,
                    label = { Text("Home Assistant URL") },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = !busy,
                    onClick = {
                        val parsed = parseHaUrl(url.text.toString())
                        if (parsed == null) {
                            error = "Enter an https:// address, or http:// to a .local name"
                        } else {
                            attempt {
                                base = parsed
                                handle(controller.auth.startLogin(parsed), parsed)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Next") }
            } else {
                Text(base.toString(), color = Palette.textDim)
                for (field in current.fields) {
                    val state = values.getValue(field.name)
                    if (field.name == "password") {
                        OutlinedSecureTextField(
                            state = state,
                            label = { Text(fieldLabel(field.name)) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        OutlinedTextField(
                            state = state,
                            label = { Text(fieldLabel(field.name)) },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (field.name == "code") KeyboardType.NumberPassword else KeyboardType.Text,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Button(
                    enabled = !busy,
                    onClick = {
                        val at = base ?: return@Button
                        val answers = values.mapValues { it.value.text.toString() }
                        attempt { handle(controller.auth.submit(at, current, answers), at) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Sign in") }
            }
            error?.let { Text(it, color = Palette.error) }
        }
    }
}

private fun fieldLabel(name: String) = when (name) {
    "username" -> "Username"
    "password" -> "Password"
    "code" -> "Two-factor code"
    else -> name
}

private fun loginError(key: String) = when (key) {
    "invalid_auth" -> "Wrong username or password"
    "invalid_code" -> "Wrong code"
    else -> "Home Assistant said: $key"
}

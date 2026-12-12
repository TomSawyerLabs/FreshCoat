package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.AppController
import com.tomsawyerlabs.freshcoat.ha.HaAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Signs this tablet in to Home Assistant, once. The URL, then whatever HA's
 * login flow asks for (username and password, and a code if the user has
 * two-factor on).
 */
@Composable
fun LoginScreen(controller: AppController, message: String?) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("https://") }
    var base by remember { mutableStateOf<HttpUrl?>(null) }
    var form by remember { mutableStateOf<HaAuth.Step.Form?>(null) }
    val values = remember { mutableStateMapOf<String, String>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(message) }

    suspend fun handle(step: HaAuth.Step, at: HttpUrl) {
        when (step) {
            is HaAuth.Step.Form -> {
                form = step
                values.clear()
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
                    value = url,
                    onValueChange = { url = it.trim() },
                    label = { Text("Home Assistant URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = !busy,
                    onClick = {
                        val parsed = url.toHttpUrlOrNull()
                        if (parsed == null || !parsed.isHttps) {
                            error = "Enter the https:// address of Home Assistant"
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
                    val secret = field.name == "password"
                    OutlinedTextField(
                        value = values[field.name] ?: "",
                        onValueChange = { values[field.name] = it },
                        label = { Text(fieldLabel(field.name)) },
                        singleLine = true,
                        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = when {
                                secret -> KeyboardType.Password
                                field.name == "code" -> KeyboardType.NumberPassword
                                else -> KeyboardType.Text
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Button(
                    enabled = !busy,
                    onClick = {
                        val at = base ?: return@Button
                        attempt { handle(controller.auth.submit(at, current, values.toMap()), at) }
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

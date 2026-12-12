package com.tomsawyerlabs.freshcoat.ha

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * HA's own login, the same one its web frontend uses: the login flow API
 * (`/auth/login_flow`) yields an authorization code, which `/auth/token`
 * exchanges for an access token and a refresh token.
 *
 * The client_id is the HA server's own origin and the redirect is on the same
 * host, which HA accepts without fetching anything (IndieAuth same-host rule,
 * core `auth/indieauth.py`). The redirect is never loaded: the login flow
 * hands the code straight back.
 */
class HaAuth(private val client: OkHttpClient) {
    /** One step of the login flow: a form to fill, or the finished code. */
    sealed interface Step {
        data class Form(
            val flowId: String,
            val stepId: String,
            val fields: List<Field>,
            /** Field name (or "base") to HA's error key, e.g. "invalid_auth". */
            val errors: Map<String, String>,
        ) : Step

        data class Done(val code: String) : Step
    }

    data class Field(val name: String, val type: String, val required: Boolean)

    data class Tokens(val accessToken: String, val expiresAtMillis: Long, val refreshToken: String?)

    /** HA refused the refresh token: it was revoked or the user removed. */
    class InvalidGrantException : HaException("Home Assistant refused this tablet's login")

    suspend fun startLogin(base: HttpUrl): Step {
        val providers = getJson(base.resolveRequired("auth/providers"))
        // Older HA returns the list itself; newer wraps it in {providers: [...]}.
        val list = (providers as? JsonArray) ?: providers.jsonObject.getValue("providers").jsonArray
        val local = list.map { it.jsonObject }.firstOrNull { it["type"]?.jsonPrimitive?.content == "homeassistant" }
            ?: throw HaException("This Home Assistant has no username/password login")
        val body = buildJsonObject {
            put("client_id", JsonPrimitive(clientId(base)))
            put(
                "handler",
                buildJsonArray {
                    add(JsonPrimitive("homeassistant"))
                    add(local["id"] ?: JsonNull)
                },
            )
            put("redirect_uri", JsonPrimitive(redirectUri(base)))
            put("type", JsonPrimitive("authorize"))
        }
        return parseStep(postJson(base.resolveRequired("auth/login_flow"), body))
    }

    suspend fun submit(base: HttpUrl, form: Step.Form, values: Map<String, String>): Step {
        val body = buildJsonObject {
            put("client_id", JsonPrimitive(clientId(base)))
            values.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
        }
        return parseStep(postJson(base.resolveRequired("auth/login_flow/${form.flowId}"), body))
    }

    suspend fun exchangeCode(base: HttpUrl, code: String): Tokens = token(
        base,
        FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("client_id", clientId(base))
            .build(),
    )

    suspend fun refresh(base: HttpUrl, refreshToken: String): Tokens = token(
        base,
        FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", clientId(base))
            .build(),
    ).copy(refreshToken = refreshToken)

    private suspend fun token(base: HttpUrl, form: FormBody): Tokens = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(base.resolveRequired("auth/token")).post(form).build()
        client.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (response.code == 400 && text.contains("invalid_grant")) throw InvalidGrantException()
            if (!response.isSuccessful) throw HaException("Token request failed: HTTP ${response.code} $text")
            val json = Json.parseToJsonElement(text).jsonObject
            Tokens(
                accessToken = json.getValue("access_token").jsonPrimitive.content,
                expiresAtMillis = System.currentTimeMillis() + json.getValue("expires_in").jsonPrimitive.long * 1000,
                refreshToken = json["refresh_token"]?.jsonPrimitive?.contentOrNull,
            )
        }
    }

    private fun parseStep(json: JsonElement): Step {
        val o = json.jsonObject
        return when (val type = o["type"]?.jsonPrimitive?.content) {
            "create_entry" -> Step.Done(o.getValue("result").jsonPrimitive.content)
            "form" -> Step.Form(
                flowId = o.getValue("flow_id").jsonPrimitive.content,
                stepId = o.getValue("step_id").jsonPrimitive.content,
                fields = (o["data_schema"] as? JsonArray).orEmpty().map {
                    val f = it.jsonObject
                    Field(
                        name = f.getValue("name").jsonPrimitive.content,
                        type = f["type"]?.jsonPrimitive?.content ?: "string",
                        required = f["required"]?.jsonPrimitive?.content == "true",
                    )
                },
                errors = (o["errors"] as? JsonObject).orEmpty().mapValues { it.value.jsonPrimitive.content },
            )
            "abort" -> throw HaException("Login stopped: ${o["reason"]?.jsonPrimitive?.content}")
            else -> throw HaException("Unexpected login flow answer: $type")
        }
    }

    private suspend fun getJson(url: HttpUrl): JsonElement = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) throw HaException("GET ${url.encodedPath}: HTTP ${response.code} $text")
            Json.parseToJsonElement(text)
        }
    }

    private suspend fun postJson(url: HttpUrl, body: JsonObject): JsonElement = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).post(body.toString().toRequestBody(JSON)).build()
        client.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) throw HaException("POST ${url.encodedPath}: HTTP ${response.code} $text")
            Json.parseToJsonElement(text)
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType()

        fun clientId(base: HttpUrl): String = base.newBuilder().encodedPath("/").query(null).build().toString()

        fun redirectUri(base: HttpUrl): String =
            base.newBuilder().encodedPath("/").query("auth_callback=1").build().toString()
    }
}

private fun HttpUrl.resolveRequired(path: String): HttpUrl =
    newBuilder().encodedPath("/").build().resolve(path) ?: error("Bad path $path")

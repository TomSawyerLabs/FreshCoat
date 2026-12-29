package com.tomsawyerlabs.freshcoat.ha

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/**
 * [HomeAssistant] over HA's WebSocket API (`/api/websocket`).
 *
 * One connection at a time. It authenticates, subscribes to the watched
 * entities with `subscribe_entities` (compressed state deltas), pings every
 * [PING_MS], and on any failure drops every pending request, waits (1 s,
 * doubling to 10 s, or until [checkNow]) and starts again. A fresh subscription always starts from
 * an empty state map, so a reconnect can't leave stale entities behind. A
 * refused subscription counts as a failure: without it every entity would look
 * offline on a connection that otherwise works.
 */
class WebSocketHomeAssistant(
    private val base: HttpUrl,
    private val tokens: AccessTokens,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
) : HomeAssistant {
    private val _connection = MutableStateFlow<ConnectionState>(ConnectionState.Connecting)
    override val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    private val _states = MutableStateFlow<Map<String, EntityState>>(emptyMap())
    override val states: StateFlow<Map<String, EntityState>> = _states.asStateFlow()

    private val watched = MutableStateFlow<Set<String>>(emptySet())

    private val _dashboardUpdates = MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val dashboardUpdates: Flow<String> = _dashboardUpdates.asSharedFlow()

    // The connection loop and its children run one at a time on this.
    private val confined = Dispatchers.Default.limitedParallelism(1)

    // HA refuses a command whose id isn't above the last one it got, so taking
    // an id and sending it happen together under [sendLock].
    private val sendLock = Any()
    private var lastId = 0
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonElement?>>()

    @Volatile private var socket: WebSocket? = null
    private var loop: Job? = null

    /** [checkNow] asked. Taken by whichever wait is running: the next ping's or the reconnect's. */
    private val nudge = Channel<Unit>(Channel.CONFLATED)

    fun start() {
        check(loop == null) { "already started" }
        loop = scope.launch(confined) { run() }
    }

    fun stop() {
        loop?.cancel()
        socket?.close(1000, null)
    }

    /**
     * The network came back or the tablet woke up: retry at once instead of
     * waiting out the backoff, or, if connected, ask HA for a sign of life.
     */
    fun checkNow() {
        nudge.trySend(Unit)
    }

    override fun watch(entityIds: Set<String>) {
        watched.value = entityIds
    }

    override suspend fun callService(domain: String, service: String, data: JsonObject) {
        if (_connection.value != ConnectionState.Connected) throw NotConnectedException()
        send(
            buildJsonObject {
                put("type", JsonPrimitive("call_service"))
                put("domain", JsonPrimitive(domain))
                put("service", JsonPrimitive(service))
                put("service_data", data)
            },
        )
    }

    override val baseUrl: HttpUrl get() = base

    override suspend fun fetchFromService(domain: String, service: String, entityId: String, data: JsonObject): JsonObject {
        if (_connection.value != ConnectionState.Connected) throw NotConnectedException()
        val result = send(
            buildJsonObject {
                put("type", JsonPrimitive("call_service"))
                put("domain", JsonPrimitive(domain))
                put("service", JsonPrimitive(service))
                put("service_data", data)
                put("target", buildJsonObject { put("entity_id", JsonPrimitive(entityId)) })
                put("return_response", JsonPrimitive(true))
            },
        )?.jsonObject ?: throw HaException("$domain.$service returned nothing")
        return result["response"]?.jsonObject?.get(entityId)?.jsonObject
            ?: throw HaException("$domain.$service returned no data for $entityId")
    }

    override suspend fun lovelaceConfig(urlPath: String): JsonObject {
        awaitConnected()
        val result = send(
            buildJsonObject {
                put("type", JsonPrimitive("lovelace/config"))
                put("url_path", JsonPrimitive(urlPath))
                put("force", JsonPrimitive(true))
            },
        )
        return result?.jsonObject ?: throw HaException("Dashboard $urlPath has no config")
    }

    override suspend fun currentUser(): HaUser {
        awaitConnected()
        val user = send(buildJsonObject { put("type", JsonPrimitive("auth/current_user")) })?.jsonObject
            ?: throw HaException("auth/current_user returned nothing")
        return HaUser(
            id = user.getValue("id").jsonPrimitive.content,
            name = user.getValue("name").jsonPrimitive.content,
            isAdmin = user["is_admin"]?.jsonPrimitive?.boolean == true,
        )
    }

    private suspend fun awaitConnected() {
        val state = _connection.first { it == ConnectionState.Connected || it is ConnectionState.AuthFailed }
        if (state is ConnectionState.AuthFailed) throw HaException(state.reason)
    }

    /** Sends a command and waits for its `result`. */
    private suspend fun send(command: JsonObject): JsonElement? {
        val ws = socket ?: throw NotConnectedException()
        val deferred = CompletableDeferred<JsonElement?>()
        val id = sendWithId(ws, command) { pending[it] = deferred } ?: throw NotConnectedException()
        try {
            return deferred.await()
        } finally {
            pending.remove(id)
        }
    }

    /**
     * Sends [command] with the next id, and returns that id, or null if the
     * socket is closed. [beforeSend] gets the id before HA can answer it.
     */
    private fun sendWithId(ws: WebSocket, command: JsonObject, beforeSend: (Int) -> Unit = {}): Int? = synchronized(sendLock) {
        val id = ++lastId
        beforeSend(id)
        if (ws.send(JsonObject(command + ("id" to JsonPrimitive(id))).toString())) {
            id
        } else {
            pending.remove(id)
            null
        }
    }

    private suspend fun run() {
        var backoff = MIN_BACKOFF_MS
        while (scope.isActive) {
            try {
                session { backoff = MIN_BACKOFF_MS }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HaAuth.InvalidGrantException) {
                _connection.value = ConnectionState.AuthFailed(e.message ?: "Login refused")
                failPending("Login refused")
                return
            } catch (e: Exception) {
                Log.w(TAG, "connection lost", e)
                _connection.value = ConnectionState.Disconnected(
                    e.message ?: e.javaClass.simpleName,
                    noSuchHost = generateSequence<Throwable>(e) { it.cause }.any { it is UnknownHostException },
                )
            }
            failPending("Connection lost")
            socket = null
            val nudged = withTimeoutOrNull(backoff) { nudge.receive() } != null
            backoff = if (nudged) MIN_BACKOFF_MS else (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    private fun failPending(reason: String) {
        pending.values.forEach { it.completeExceptionally(HaException(reason)) }
        pending.clear()
    }

    private sealed interface Incoming {
        data class Text(val text: String) : Incoming

        data class Closed(val reason: String, val cause: Throwable? = null) : Incoming
    }

    /** One connection, from connect to failure. Throws when it ends. */
    private suspend fun session(onSubscribed: () -> Unit) = coroutineScope {
        _connection.value = ConnectionState.Connecting
        val incoming = Channel<Incoming>(Channel.UNLIMITED)
        val wsUrl = base.newBuilder().encodedPath("/api/websocket").query(null).build()
            .toString().replaceFirst("http", "ws")
        val ws = client.newWebSocket(
            Request.Builder().url(wsUrl).build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    incoming.trySend(Incoming.Text(text))
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    incoming.trySend(Incoming.Closed("closed by Home Assistant ($code $reason)"))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    incoming.trySend(Incoming.Closed(t.message ?: t.javaClass.simpleName, t))
                }
            },
        )
        try {
            // Only touched on [confined], so the subscriber and this loop never race.
            var subscription: Int? = null
            var lovelaceSubscription: Int? = null
            val pongs = Channel<Unit>(Channel.CONFLATED)
            while (true) {
                val message = when (val m = incoming.receive()) {
                    is Incoming.Closed -> throw HaException(m.reason, m.cause)
                    is Incoming.Text -> Json.parseToJsonElement(m.text).jsonObject
                }
                when (message["type"]?.jsonPrimitive?.content) {
                    "auth_required" -> ws.send(
                        buildJsonObject {
                            put("type", JsonPrimitive("auth"))
                            put("access_token", JsonPrimitive(tokens.get()))
                        }.toString(),
                    )
                    "auth_invalid" -> {
                        tokens.invalidate()
                        throw HaException("Access token refused: ${message["message"]?.jsonPrimitive?.content}")
                    }
                    "auth_ok" -> {
                        socket = ws
                        _connection.value = ConnectionState.Connected
                        // Non-admin users may subscribe to this one (it's how the HA frontend reloads dashboards).
                        lovelaceSubscription = sendWithId(
                            ws,
                            buildJsonObject {
                                put("type", JsonPrimitive("subscribe_events"))
                                put("event_type", JsonPrimitive("lovelace_updated"))
                            },
                        )
                        launch {
                            watched.collect { ids ->
                                subscription?.let { old ->
                                    sendWithId(
                                        ws,
                                        buildJsonObject {
                                            put("type", JsonPrimitive("unsubscribe_events"))
                                            put("subscription", JsonPrimitive(old))
                                        },
                                    )
                                }
                                if (ids.isEmpty()) {
                                    subscription = null
                                    _states.value = emptyMap()
                                    return@collect
                                }
                                _states.value = emptyMap()
                                subscription = sendWithId(
                                    ws,
                                    buildJsonObject {
                                        put("type", JsonPrimitive("subscribe_entities"))
                                        put("entity_ids", buildJsonArray { ids.sorted().forEach { add(JsonPrimitive(it)) } })
                                    },
                                )
                            }
                        }
                        launch {
                            while (true) {
                                withTimeoutOrNull(PING_MS) { nudge.receive() }
                                pongs.tryReceive()
                                sendWithId(ws, buildJsonObject { put("type", JsonPrimitive("ping")) })
                                // Timed from this ping, not from the last pong: a tablet that
                                // slept in between would drop a connection that still works.
                                if (withTimeoutOrNull(PONG_GRACE_MS) { pongs.receive() } == null) {
                                    incoming.trySend(Incoming.Closed("no answer to ping"))
                                    return@launch
                                }
                            }
                        }
                    }
                    "pong" -> pongs.trySend(Unit)
                    "event" -> {
                        val id = message["id"]?.jsonPrimitive?.intOrNull
                        if (id != null && id == subscription) {
                            _states.value = CompressedStates.apply(_states.value, message.getValue("event").jsonObject)
                        } else if (id != null && id == lovelaceSubscription) {
                            message.getValue("event").jsonObject["data"]?.jsonObject?.get("url_path")?.jsonPrimitive?.contentOrNull
                                ?.let { _dashboardUpdates.tryEmit(it) }
                        }
                    }
                    "result" -> {
                        val id = message.getValue("id").jsonPrimitive.int
                        val error = if (message["success"]?.jsonPrimitive?.boolean == true) {
                            null
                        } else {
                            message["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                                ?: "Home Assistant reported an error"
                        }
                        if (id == subscription || id == lovelaceSubscription) {
                            if (error != null) throw HaException("Subscription refused: $error")
                            if (id == subscription) onSubscribed()
                        } else {
                            val waiter = pending[id] ?: continue
                            if (error == null) waiter.complete(message["result"]) else waiter.completeExceptionally(HaException(error))
                        }
                    }
                }
            }
        } finally {
            socket = null
            ws.cancel()
            coroutineContext[Job]?.children?.forEach { it.cancel() }
        }
    }

    private companion object {
        const val TAG = "FreshCoat/HA"
        const val MIN_BACKOFF_MS = 1_000L
        const val MAX_BACKOFF_MS = 10_000L
        const val PING_MS = 20_000L
        const val PONG_GRACE_MS = 10_000L
    }
}

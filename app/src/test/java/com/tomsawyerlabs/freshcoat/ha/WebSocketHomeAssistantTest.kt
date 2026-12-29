package com.tomsawyerlabs.freshcoat.ha

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.net.UnknownHostException

class WebSocketHomeAssistantTest {
    private val server = MockWebServer()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    /** A minimal HA: accepts any token, and announces two dashboard saves once subscribed to them. */
    private val fakeHa = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
            webSocket.send("""{"type": "auth_required"}""")
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val m = Json.parseToJsonElement(text).jsonObject
            when (m["type"]?.jsonPrimitive?.content) {
                "auth" -> webSocket.send("""{"type": "auth_ok"}""")
                "subscribe_events" -> {
                    val id = m.getValue("id").jsonPrimitive.int
                    assertEquals("lovelace_updated", m.getValue("event_type").jsonPrimitive.content)
                    webSocket.send("""{"id": $id, "type": "result", "success": true, "result": null}""")
                    for (path in listOf("some-other", "freshcoat-config")) {
                        webSocket.send(
                            """{"id": $id, "type": "event", "event": {"event_type": "lovelace_updated", "data": {"url_path": "$path", "mode": "storage"}}}""",
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `passes on dashboard saves`() = runBlocking {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(fakeHa).build())
        val base = server.url("/")
        val tokens = AccessTokens(HaAuth(OkHttpClient()), base, "refresh", HaAuth.Tokens("access", Long.MAX_VALUE, null))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val ha = WebSocketHomeAssistant(base, tokens, OkHttpClient(), scope)
        try {
            val saves = async(start = CoroutineStart.UNDISPATCHED) {
                val seen = mutableListOf<String>()
                ha.dashboardUpdates.first { seen += it; seen.size == 2 }
                seen
            }
            ha.start()
            assertEquals(listOf("some-other", "freshcoat-config"), withTimeout(10_000) { saves.await() })
        } finally {
            ha.stop()
            scope.cancel()
        }
    }

    /**
     * HA's own rule (core `websocket_api/connection.py`): an id not above the last one is refused.
     * [refuseEntities] says whether to refuse this connection's entity subscription outright.
     */
    private fun strictHa(refuseEntities: Boolean = false) = object : WebSocketListener() {
        private var lastId = 0

        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
            webSocket.send("""{"type": "auth_required"}""")
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val m = Json.parseToJsonElement(text).jsonObject
            val type = m["type"]?.jsonPrimitive?.content
            if (type == "auth") {
                webSocket.send("""{"type": "auth_ok"}""")
                return
            }
            val id = m.getValue("id").jsonPrimitive.int
            if (id <= lastId || (refuseEntities && type == "subscribe_entities")) {
                webSocket.send(
                    """{"id": $id, "type": "result", "success": false, "error": {"code": "id_reuse", "message": "Identifier values have to increase."}}""",
                )
                return
            }
            lastId = id
            val result = if (type == "auth/current_user") """{"id": "u", "name": "Kiosk", "is_admin": false}""" else "null"
            webSocket.send("""{"id": $id, "type": "result", "success": true, "result": $result}""")
            if (type == "subscribe_entities") {
                webSocket.send("""{"id": $id, "type": "event", "event": {"a": {"light.a": {"s": "on", "a": {}, "lc": 1.0}}}}""")
            }
        }
    }

    private fun withHa(vararg connections: WebSocketListener, block: suspend CoroutineScope.(WebSocketHomeAssistant) -> Unit) {
        connections.forEach { server.enqueue(MockResponse.Builder().webSocketUpgrade(it).build()) }
        val base = server.url("/")
        val tokens = AccessTokens(HaAuth(OkHttpClient()), base, "refresh", HaAuth.Tokens("access", Long.MAX_VALUE, null))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val ha = WebSocketHomeAssistant(base, tokens, OkHttpClient(), scope)
        try {
            runBlocking { block(ha) }
        } finally {
            ha.stop()
            scope.cancel()
        }
    }

    @Test
    fun `sends ids in order from many threads at once`() = withHa(strictHa()) { ha ->
        ha.start()
        withTimeout(10_000) {
            List(500) { async(Dispatchers.Default) { ha.currentUser() } }.awaitAll()
        }
    }

    @Test
    fun `reconnects when the entity subscription is refused`() = withHa(strictHa(refuseEntities = true), strictHa()) { ha ->
        ha.watch(setOf("light.a"))
        ha.start()
        val states = withTimeout(10_000) { ha.states.first { it.isNotEmpty() } }
        assertEquals("on", states.getValue("light.a").state)
    }

    @Test
    fun `checkNow retries at once, cutting the wait short`() {
        val refusals = 4
        repeat(refusals) { server.enqueue(MockResponse(code = 503)) }
        withHa(strictHa()) { ha ->
            ha.start()
            // Left alone, four failures wait 1 + 2 + 4 + 8 s.
            withTimeout(5_000) {
                while (ha.connection.value != ConnectionState.Connected) {
                    ha.checkNow()
                    delay(50)
                }
            }
        }
        assertEquals(refusals + 1, server.requestCount)
    }

    @Test
    fun `says when the name doesn't resolve`() = runBlocking {
        val noDns = OkHttpClient.Builder().dns { throw UnknownHostException("Unable to resolve host \"$it\"") }.build()
        val base = "http://ha.example/".toHttpUrl()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val ha = WebSocketHomeAssistant(base, AccessTokens(HaAuth(noDns), base, "refresh"), noDns, scope)
        try {
            ha.start()
            val lost = withTimeout(5_000) { ha.connection.first { it is ConnectionState.Disconnected } }
            assertEquals(ConnectionState.Disconnected("Unable to resolve host \"ha.example\"", noSuchHost = true), lost)
        } finally {
            ha.stop()
            scope.cancel()
        }
    }

}

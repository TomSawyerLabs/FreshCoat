package com.tomsawyerlabs.freshcoat.ha

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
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
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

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
}

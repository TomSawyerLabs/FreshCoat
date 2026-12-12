package com.tomsawyerlabs.freshcoat.ha

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HaAuthTest {
    private val server = MockWebServer()
    private val auth = HaAuth(OkHttpClient())

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    @Test
    fun `logs in through the login flow and exchanges the code`() = runTest {
        val base = server.url("/")
        server.enqueue(json("""{"providers": [{"name": "Home Assistant Local", "id": null, "type": "homeassistant"}]}"""))
        server.enqueue(
            json(
                """{"type": "form", "flow_id": "f1", "step_id": "init",
                    "data_schema": [{"name": "username", "type": "string", "required": true},
                                    {"name": "password", "type": "string", "required": true}], "errors": {}}""",
            ),
        )
        server.enqueue(json("""{"type": "create_entry", "result": "CODE"}"""))
        server.enqueue(json("""{"access_token": "AT", "expires_in": 1800, "refresh_token": "RT", "token_type": "Bearer"}"""))

        val form = auth.startLogin(base) as HaAuth.Step.Form
        assertEquals(listOf("username", "password"), form.fields.map { it.name })
        val done = auth.submit(base, form, mapOf("username" to "tablet", "password" to "pw")) as HaAuth.Step.Done
        val tokens = auth.exchangeCode(base, done.code)
        assertEquals("AT", tokens.accessToken)
        assertEquals("RT", tokens.refreshToken)

        assertEquals("/auth/providers", server.takeRequest().url.encodedPath)
        val start = server.takeRequest()
        val startBody = Json.parseToJsonElement(start.body!!.utf8()).jsonObject
        assertEquals(base.toString(), startBody.getValue("client_id").jsonPrimitive.content)
        assertEquals("homeassistant", startBody.getValue("handler").jsonArray[0].jsonPrimitive.content)
        assertTrue(startBody.getValue("redirect_uri").jsonPrimitive.content.startsWith(base.toString()))
        assertEquals("/auth/login_flow/f1", server.takeRequest().url.encodedPath)
        val token = server.takeRequest()
        assertTrue(token.body!!.utf8().contains("grant_type=authorization_code"))
        assertTrue(token.body!!.utf8().contains("code=CODE"))
    }

    @Test
    fun `wrong password comes back as a form with an error`() = runTest {
        val base = server.url("/")
        server.enqueue(json("""{"type": "form", "flow_id": "f1", "step_id": "init", "data_schema": [], "errors": {"base": "invalid_auth"}}"""))
        val form = HaAuth.Step.Form("f1", "init", emptyList(), emptyMap())
        val again = auth.submit(base, form, mapOf("username" to "u", "password" to "bad")) as HaAuth.Step.Form
        assertEquals("invalid_auth", again.errors["base"])
    }

    @Test
    fun `a revoked refresh token is InvalidGrant`() = runTest {
        val base = server.url("/")
        server.enqueue(json("""{"error": "invalid_grant", "error_description": "Invalid refresh token"}""", 400))
        assertThrows(HaAuth.InvalidGrantException::class.java) {
            kotlinx.coroutines.runBlocking { auth.refresh(base, "RT") }
        }
    }

    @Test
    fun `refresh keeps the refresh token`() = runTest {
        val base = server.url("/")
        server.enqueue(json("""{"access_token": "AT2", "expires_in": 1800, "token_type": "Bearer"}"""))
        val tokens = auth.refresh(base, "RT")
        assertEquals("AT2", tokens.accessToken)
        assertEquals("RT", tokens.refreshToken)
    }
}

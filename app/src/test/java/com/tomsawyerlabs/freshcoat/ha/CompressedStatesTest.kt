package com.tomsawyerlabs.freshcoat.ha

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CompressedStatesTest {
    private fun event(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `adds, changes and removes entities`() {
        var states = CompressedStates.apply(
            emptyMap(),
            event("""{"a": {"light.a": {"s": "off", "a": {"friendly_name": "A", "brightness": 10}, "c": "x", "lc": 1.5},
                             "light.b": {"s": "on", "a": {}, "c": "y", "lc": 2.0}}}"""),
        )
        assertEquals("off", states.getValue("light.a").state)
        assertEquals(1.5, states.getValue("light.a").lastChanged, 0.0)

        states = CompressedStates.apply(
            states,
            event("""{"c": {"light.a": {"+": {"s": "on", "lc": 3.0, "a": {"brightness": 200}}, "-": {"a": ["friendly_name"]}}}}"""),
        )
        val a = states.getValue("light.a")
        assertEquals("on", a.state)
        assertEquals(3.0, a.lastChanged, 0.0)
        assertEquals("200", a.attributes.getValue("brightness").jsonPrimitive.content)
        assertFalse(a.attributes.containsKey("friendly_name"))

        states = CompressedStates.apply(states, event("""{"r": ["light.b"]}"""))
        assertEquals(setOf("light.a"), states.keys)
    }

    @Test
    fun `a change that only moves last_updated keeps the state`() {
        val start = CompressedStates.apply(emptyMap(), event("""{"a": {"sensor.t": {"s": "20", "a": {}, "c": "x", "lc": 1.0}}}"""))
        val next = CompressedStates.apply(start, event("""{"c": {"sensor.t": {"+": {"lu": 5.0, "c": "z"}}}}"""))
        assertEquals("20", next.getValue("sensor.t").state)
        assertEquals(1.0, next.getValue("sensor.t").lastChanged, 0.0)
    }

    @Test
    fun `a change for an unknown entity is ignored`() {
        val next = CompressedStates.apply(emptyMap(), event("""{"c": {"light.ghost": {"+": {"s": "on"}}}}"""))
        assertEquals(emptyMap<String, EntityState>(), next)
    }
}

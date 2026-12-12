package com.tomsawyerlabs.freshcoat.ha

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Applies one `subscribe_entities` event to the current states. HA sends
 * compressed states (core `homeassistant/core.py` `as_compressed_state`):
 *
 * - `a`: entities added, each `{s, a, c, lc, lu}` (`lu` only when it differs
 *   from `lc`);
 * - `c`: changes, each `{"+": {s?, a?, lc?, lu?}, "-": {a: [removed keys]}}`;
 *   a new `lc` also moves `lu`, and a new `lu` alone leaves `lc` alone;
 * - `r`: entity_ids removed.
 */
object CompressedStates {
    fun apply(current: Map<String, EntityState>, event: JsonObject): Map<String, EntityState> {
        val next = current.toMutableMap()
        event["a"]?.jsonObject?.forEach { (id, raw) ->
            val s = raw.jsonObject
            next[id] = EntityState(
                entityId = id,
                state = s.getValue("s").jsonPrimitive.content,
                attributes = s["a"]?.jsonObject ?: JsonObject(emptyMap()),
                lastChanged = s.getValue("lc").jsonPrimitive.double,
            )
        }
        event["c"]?.jsonObject?.forEach { (id, raw) ->
            val old = next[id] ?: return@forEach // a change for an entity we never had
            val change = raw.jsonObject
            var state = old
            change["+"]?.jsonObject?.let { plus ->
                plus["s"]?.let { state = state.copy(state = it.jsonPrimitive.content) }
                plus["lc"]?.jsonPrimitive?.doubleOrNull?.let { state = state.copy(lastChanged = it) }
                plus["a"]?.jsonObject?.let { attrs ->
                    state = state.copy(attributes = JsonObject(state.attributes + attrs))
                }
            }
            change["-"]?.jsonObject?.get("a")?.jsonArray?.let { removed ->
                val keys = removed.map { (it as JsonPrimitive).content }.toSet()
                state = state.copy(attributes = JsonObject(state.attributes.filterKeys { it !in keys }))
            }
            next[id] = state
        }
        (event["r"] as? JsonArray)?.forEach { next.remove((it as JsonPrimitive).content) }
        return next
    }

    /** Builds an `a` entry, for tests and fakes. */
    fun added(state: String, lastChanged: Double = 0.0, attributes: JsonObject = JsonObject(emptyMap())) =
        buildJsonObject {
            put("s", JsonPrimitive(state))
            put("a", attributes)
            put("lc", JsonPrimitive(lastChanged))
        }
}

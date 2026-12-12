package com.tomsawyerlabs.freshcoat.lights

import com.tomsawyerlabs.freshcoat.config.ShopMapConfig
import com.tomsawyerlabs.freshcoat.ha.EntityState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * A set of light channels switched together. Half is every member except
 * [halfOff] on, and [halfOff] off, the same rule `script.set_lights` applies,
 * so the highlight and the result of a tap always agree.
 */
data class LightZone(val name: String, val members: List<String>, val halfOff: List<String>) {
    init {
        val strays = halfOff - members.toSet()
        require(strays.isEmpty()) { "$name: half_off entries not in members: $strays" }
    }

    private val halfOn = members - halfOff.toSet()

    fun state(states: Map<String, EntityState>): ZoneState {
        val values = members.map { states[it]?.state }
        val unavailable = values.count { it != "on" && it != "off" }
        if (unavailable > 0) return ZoneState.Unavailable(unavailable)
        fun isOn(id: String) = states.getValue(id).state == "on"
        return when {
            members.all(::isOn) -> ZoneState.On
            members.none(::isOn) -> ZoneState.Off
            halfOn.all(::isOn) && halfOff.none(::isOn) -> ZoneState.Half
            else -> ZoneState.Mixed
        }
    }

    /** The `script.set_lights` fields for [level]. */
    fun serviceData(level: Level): JsonObject = buildJsonObject {
        put("members", JsonArray(members.map(::JsonPrimitive)))
        put("half_off", JsonArray(halfOff.map(::JsonPrimitive)))
        put("level", JsonPrimitive(level.wire))
    }
}

enum class Level(val wire: String, val label: String) {
    Off("off", "Off"),
    Half("half", "Half"),
    On("on", "On"),
}

sealed interface ZoneState {
    data object On : ZoneState

    data object Half : ZoneState

    data object Off : ZoneState

    /** Some channels switched by hand: matches no level. */
    data object Mixed : ZoneState

    /** [count] members are neither on nor off, so the real state is unknown. */
    data class Unavailable(val count: Int) : ZoneState

    val level: Level?
        get() = when (this) {
            On -> Level.On
            Half -> Level.Half
            Off -> Level.Off
            else -> null
        }
}

/** One controller: its bar (channels 1 + 4) and its stem (2 + 3). */
data class LightT(
    val column: ShopMapConfig.Column,
    val north: Boolean,
    val channels: List<String>,
    val bar: LightZone,
    val stem: LightZone,
)

/** The Ts of the map, and the zone that is every channel of all of them. */
class ShopLights(config: ShopMapConfig) {
    val ts: List<LightT> = config.columns.flatMap { column ->
        listOf(true, false).map { north ->
            val channels = if (north) column.north else column.south
            val (ch1, ch2, ch3, ch4) = channels
            val name = "${column.name} ${if (north) "N" else "S"}"
            LightT(
                column = column,
                north = north,
                channels = channels,
                bar = LightZone("$name bar", listOf(ch1, ch4), emptyList()),
                stem = LightZone(name, listOf(ch2, ch3), listOf(channels[config.halfOffChannel - 1])),
            )
        }
    }

    /** "All lights": Half is every channel on except `half_off_channel`, bars included. */
    val all = LightZone(
        "All lights",
        ts.flatMap { it.channels },
        ts.map { it.channels[config.halfOffChannel - 1] },
    )
}

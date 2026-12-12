package com.tomsawyerlabs.freshcoat.config

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The shop map, in feet, in cam-track's floor coordinates: x runs east from
 * the west wall, y north from the south wall. The same shape as ops's
 * `shop-map-card` config (minus `device_model`, which became the per-device
 * `show_marker`), plus the script every control calls.
 */
@Serializable
data class ShopMapConfig(
    @SerialName("width_ft") val widthFt: Double,
    @SerialName("depth_ft") val depthFt: Double,
    @SerialName("bar_inset_ft") val barInsetFt: Double,
    @SerialName("bar_half_ft") val barHalfFt: Double,
    /** The stem strip (2 or 3) that is off in Half. */
    @SerialName("half_off_channel") val halfOffChannel: Int,
    /** Takes `members`, `half_off` and `level` (on / half / off). */
    @SerialName("set_lights_script") val setLightsScript: String,
    val bays: List<Bay>,
    val columns: List<Column>,
    val areas: List<Area>,
    val doors: List<Door>,
    val field: Field? = null,
    val marker: Marker? = null,
) {
    @Serializable
    data class Bay(val label: String, @SerialName("x_ft") val xFt: Double, @SerialName("width_ft") val widthFt: Double)

    /** One T pair. `north` and `south` are channels 1–4 of each controller, in order. */
    @Serializable
    data class Column(
        val name: String,
        @SerialName("x_ft") val xFt: Double,
        val north: List<String>,
        val south: List<String>,
    )

    @Serializable
    data class Area(
        val label: String,
        @SerialName("x_ft") val xFt: Double,
        @SerialName("y_ft") val yFt: Double,
        @SerialName("width_ft") val widthFt: Double? = null,
        @SerialName("height_ft") val heightFt: Double? = null,
    )

    @Serializable
    data class Door(
        val label: String,
        val wall: String,
        @SerialName("from_ft") val fromFt: Double,
        @SerialName("to_ft") val toFt: Double,
    )

    @Serializable
    data class Field(
        val game: String,
        @SerialName("x_ft") val xFt: Double,
        @SerialName("y_ft") val yFt: Double,
        /** The end the red alliance wall is at: east or west. */
        val red: String,
        /** The side of that wall red's OUTPOST is on: north or south. */
        @SerialName("red_outpost") val redOutpost: String,
    )

    @Serializable
    data class Marker(val label: String, @SerialName("x_ft") val xFt: Double, @SerialName("y_ft") val yFt: Double)

    fun validate() {
        for ((name, v) in listOf("width_ft" to widthFt, "depth_ft" to depthFt, "bar_inset_ft" to barInsetFt, "bar_half_ft" to barHalfFt)) {
            require(v > 0) { "shop_map.$name must be > 0" }
        }
        require(halfOffChannel == 2 || halfOffChannel == 3) { "shop_map.half_off_channel must be 2 or 3" }
        requireEntityId("shop_map.set_lights_script", setLightsScript)
        require(columns.isNotEmpty()) { "shop_map.columns must not be empty" }
        columns.forEachIndexed { i, c ->
            require(c.name.isNotBlank()) { "shop_map.columns[$i].name is required" }
            for ((side, channels) in listOf("north" to c.north, "south" to c.south)) {
                require(channels.size == 4) { "shop_map.columns[$i].$side must be 4 entity_ids, channels 1-4" }
                channels.forEach { requireEntityId("shop_map.columns[$i].$side", it) }
            }
        }
        bays.forEachIndexed { i, b -> require(b.widthFt > 0) { "shop_map.bays[$i].width_ft must be > 0" } }
        areas.forEachIndexed { i, a ->
            require((a.widthFt == null) == (a.heightFt == null)) {
                "shop_map.areas[$i] needs both width_ft and height_ft, or neither"
            }
        }
        doors.forEachIndexed { i, d ->
            require(d.wall in WALLS) { "shop_map.doors[$i].wall must be one of $WALLS" }
        }
        field?.let {
            require(it.game == "rebuilt") { "shop_map.field.game: only 'rebuilt' is drawn" }
            require(it.red == "east" || it.red == "west") { "shop_map.field.red must be east or west" }
            require(it.redOutpost == "north" || it.redOutpost == "south") {
                "shop_map.field.red_outpost must be north or south"
            }
        }
    }

    companion object {
        private val WALLS = listOf("north", "south", "east", "west")
    }
}

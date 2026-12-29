package com.tomsawyerlabs.freshcoat.config

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The warehouse map on the main screen: a to-scale, top-down map of the
 * building with each thing's status and controls drawn where it physically
 * is. The same shape as ops's `warehouse-map-card` config, less what only
 * made sense in a Lovelace page (`left`, `right`, `idle_reset`, the
 * printers' `navigation_path`, `here.device_model`), plus the script every
 * light control calls.
 *
 * Feet, in cam-track's floor coordinates: x runs east from the west wall, y
 * north from the south wall.
 */
@Serializable
data class WarehouseMapConfig(
    @SerialName("width_ft") val widthFt: Double,
    @SerialName("depth_ft") val depthFt: Double,
    /** Degrees anticlockwise: 0 is north up, 90 north to the left. */
    val rotation: Int,
    /** Room outside each wall for the chips beside it. */
    @SerialName("margin_ft") val marginFt: Margins,
    @SerialName("bar_inset_ft") val barInsetFt: Double,
    @SerialName("bar_half_ft") val barHalfFt: Double,
    /** The stem strip (2 or 3) that is off in Half. */
    @SerialName("half_off_channel") val halfOffChannel: Int,
    /** Takes `members`, `half_off` and `level` (on / half / off). */
    @SerialName("set_lights_script") val setLightsScript: String,
    val bays: List<Bay>,
    val columns: List<Column>,
    @SerialName("all_lights") val allLights: Span? = null,
    val climate: List<Climate> = emptyList(),
    @SerialName("hvac_master") val hvacMaster: HvacMaster? = null,
    val speakers: Speakers? = null,
    val rollups: List<Rollup> = emptyList(),
    @SerialName("swing_doors") val swingDoors: List<SwingDoor> = emptyList(),
    val features: List<Feature> = emptyList(),
    val grid: Grid? = null,
    val labels: List<Label> = emptyList(),
    val printers: Printers? = null,
    val field: ShopMapConfig.Field? = null,
    /** "You are here", on tablets whose profile has `show_marker`: a dot, with its label outside the nearest wall. */
    val here: Here? = null,
) {
    @Serializable
    data class Margins(val north: Double, val south: Double, val east: Double, val west: Double) {
        fun of(wall: Wall): Double = when (wall) {
            Wall.North -> north
            Wall.South -> south
            Wall.East -> east
            Wall.West -> west
        }
    }

    @Serializable
    data class Bay(val label: String, @SerialName("x_ft") val xFt: Double, @SerialName("width_ft") val widthFt: Double)

    /** One T pair. `north` and `south` are channels 1–4 of each controller, in order. */
    @Serializable
    data class Column(
        val name: String,
        @SerialName("x_ft") val xFt: Double,
        val north: List<String>,
        val south: List<String>,
        /** Tints that half of the bay while on. */
        @SerialName("presence_north") val presenceNorth: String? = null,
        @SerialName("presence_south") val presenceSouth: String? = null,
        /** Shown on the centre line. */
        val temperature: String? = null,
    )

    /** A chip in the margin outside [wall] (north or south), from [fromFt] to [toFt] along it. */
    @Serializable
    data class Span(val wall: String, @SerialName("from_ft") val fromFt: Double, @SerialName("to_ft") val toFt: Double)

    /** A heat pump's chip, in the margin outside [wall], centred on [xFt]. */
    @Serializable
    data class Climate(
        val entity: String,
        val name: String,
        val wall: String,
        @SerialName("x_ft") val xFt: Double,
        /** An input_boolean: whether this unit takes its settings from the master. */
        val follow: String? = null,
    )

    /** A climate entity that exists only to be copied to the units that follow it. */
    @Serializable
    data class HvacMaster(
        val entity: String,
        val name: String = "All HVAC",
        val wall: String,
        @SerialName("from_ft") val fromFt: Double,
        @SerialName("to_ft") val toFt: Double,
        val quick: List<Quick> = emptyList(),
    )

    /** A one-tap setting for the master: temperature and fan first, then the mode. */
    @Serializable
    data class Quick(
        val name: String,
        @SerialName("hvac_mode") val hvacMode: String,
        val temperature: Double? = null,
        @SerialName("fan_mode") val fanMode: String? = null,
    )

    @Serializable
    data class Speakers(val wall: String, @SerialName("x_ft") val xFt: List<Double>)

    /** A gap in the wall, coloured by state (a door sensor: on is open). */
    @Serializable
    data class Rollup(
        val entity: String,
        val name: String,
        val wall: String,
        @SerialName("from_ft") val fromFt: Double,
        @SerialName("to_ft") val toFt: Double,
    )

    /** A door that opens outward; its state is drawn on the leaf. */
    @Serializable
    data class SwingDoor(
        val entity: String,
        /** Written beside the door with its state. Empty: no label, though the door is still drawn red while open. */
        val name: String = "",
        val wall: String,
        @SerialName("hinge_ft") val hingeFt: Double,
        /** Along the wall, from the hinge to the free edge when closed. */
        val toward: String,
        @SerialName("width_ft") val widthFt: Double,
    )

    /**
     * A fixed thing on the floor, drawn under everything else. [kind] says which
     * fields it uses: box and storage a rectangle from (x, y); circle and fan a
     * centre and radius; desk a centre, size and the quarters drawn; zone a
     * polygon; walls a list of segments.
     */
    @Serializable
    data class Feature(
        val kind: String,
        val label: String? = null,
        @SerialName("x_ft") val xFt: Double? = null,
        @SerialName("y_ft") val yFt: Double? = null,
        @SerialName("width_ft") val widthFt: Double? = null,
        @SerialName("height_ft") val heightFt: Double? = null,
        @SerialName("radius_ft") val radiusFt: Double? = null,
        val solid: Boolean = false,
        val blades: Int? = null,
        @SerialName("half_ft") val halfFt: Double? = null,
        val quarters: List<String> = emptyList(),
        @SerialName("points_ft") val pointsFt: List<List<Double>> = emptyList(),
        @SerialName("segments_ft") val segmentsFt: List<List<Double>> = emptyList(),
        @SerialName("dividers_x_ft") val dividersXFt: List<Double> = emptyList(),
        @SerialName("dividers_y_ft") val dividersYFt: List<Double> = emptyList(),
        @SerialName("label_x_ft") val labelXFt: Double? = null,
        @SerialName("label_y_ft") val labelYFt: Double? = null,
        /** box: tap toggles it, and its state is drawn on it. fan: spins while on. */
        val entity: String? = null,
    )

    /** Squares named by letter (A at the west wall) and number (1 at the south wall). */
    @Serializable
    data class Grid(@SerialName("step_ft") val stepFt: Double)

    @Serializable
    data class Label(
        val text: String,
        @SerialName("x_ft") val xFt: Double,
        @SerialName("y_ft") val yFt: Double,
        /** Along east: start runs east of the point. */
        val anchor: String = "middle",
    )

    /** A rectangle on the floor summing up the printers' states. */
    @Serializable
    data class Printers(
        @SerialName("x_ft") val xFt: Double,
        @SerialName("y_ft") val yFt: Double,
        @SerialName("width_ft") val widthFt: Double,
        @SerialName("height_ft") val heightFt: Double,
        val name: String = "3D printers",
        @SerialName("status_entities") val statusEntities: List<String>,
    )

    @Serializable
    data class Here(val label: String, @SerialName("x_ft") val xFt: Double, @SerialName("y_ft") val yFt: Double)

    enum class Wall { North, East, South, West }

    /** Every entity the map reads. */
    fun entityIds(): Set<String> = buildSet {
        for (c in columns) {
            addAll(c.north)
            addAll(c.south)
            c.presenceNorth?.let(::add)
            c.presenceSouth?.let(::add)
            c.temperature?.let(::add)
        }
        for (c in climate) {
            add(c.entity)
            c.follow?.let(::add)
        }
        hvacMaster?.let { add(it.entity) }
        rollups.forEach { add(it.entity) }
        swingDoors.forEach { add(it.entity) }
        features.forEach { f -> f.entity?.let(::add) }
        printers?.let { addAll(it.statusEntities) }
    }

    fun validate() {
        fun need(ok: Boolean, msg: String) = require(ok) { "warehouse_map: $msg" }
        for ((name, v) in listOf("width_ft" to widthFt, "depth_ft" to depthFt, "bar_inset_ft" to barInsetFt, "bar_half_ft" to barHalfFt)) {
            need(v > 0, "$name must be > 0")
        }
        need(rotation in ROTATIONS, "rotation must be one of $ROTATIONS")
        need(Wall.entries.all { marginFt.of(it) >= 0 }, "margin_ft must be >= 0 on every wall")
        need(halfOffChannel == 2 || halfOffChannel == 3, "half_off_channel must be 2 or 3")
        requireEntityId("warehouse_map.set_lights_script", setLightsScript)
        need(setLightsScript.startsWith("script."), "set_lights_script must be a script.* entity")
        need(columns.isNotEmpty(), "columns must not be empty")
        columns.forEachIndexed { i, c ->
            need(c.name.isNotBlank(), "columns[$i].name is required")
            for ((side, channels) in listOf("north" to c.north, "south" to c.south)) {
                need(channels.size == 4, "columns[$i].$side must be 4 entity_ids, channels 1-4")
                channels.forEach { requireEntityId("warehouse_map.columns[$i].$side", it) }
            }
            listOfNotNull(c.presenceNorth, c.presenceSouth, c.temperature).forEach {
                requireEntityId("warehouse_map.columns[$i]", it)
            }
        }
        bays.forEachIndexed { i, b -> need(b.widthFt > 0, "bays[$i].width_ft must be > 0") }
        fun span(s: Span, what: String) {
            need(s.wall in NORTH_SOUTH, "$what.wall must be north or south")
            need(s.toFt > s.fromFt, "$what needs from_ft < to_ft")
        }
        allLights?.let { span(it, "all_lights") }
        climate.forEachIndexed { i, c ->
            requireEntityId("warehouse_map.climate[$i].entity", c.entity)
            need(c.entity.startsWith("climate."), "climate[$i].entity must be a climate.* entity")
            need(c.wall in NORTH_SOUTH, "climate[$i].wall must be north or south")
            c.follow?.let { requireEntityId("warehouse_map.climate[$i].follow", it) }
        }
        hvacMaster?.let { m ->
            span(Span(m.wall, m.fromFt, m.toFt), "hvac_master")
            requireEntityId("warehouse_map.hvac_master.entity", m.entity)
            need(m.entity.startsWith("climate."), "hvac_master.entity must be a climate.* entity")
            need(m.quick.size <= MASTER_QUICK_MAX, "hvac_master.quick: at most $MASTER_QUICK_MAX")
            m.quick.forEachIndexed { i, q ->
                need(q.hvacMode in MASTER_MODES, "hvac_master.quick[$i].hvac_mode must be one of $MASTER_MODES")
            }
        }
        speakers?.let { need(it.wall in NORTH_SOUTH, "speakers.wall must be north or south") }
        rollups.forEachIndexed { i, r ->
            requireEntityId("warehouse_map.rollups[$i].entity", r.entity)
            need(r.wall in WALLS, "rollups[$i].wall must be one of $WALLS")
        }
        swingDoors.forEachIndexed { i, d ->
            requireEntityId("warehouse_map.swing_doors[$i].entity", d.entity)
            need(d.wall in WALLS, "swing_doors[$i].wall must be one of $WALLS")
            need(d.widthFt > 0, "swing_doors[$i].width_ft must be > 0")
            val along = if (d.wall in NORTH_SOUTH) listOf("east", "west") else NORTH_SOUTH
            need(d.toward in along, "swing_doors[$i].toward must be ${along.joinToString(" or ")}")
        }
        features.forEachIndexed { i, f -> validateFeature(i, f, ::need) }
        grid?.let { need(it.stepFt > 0, "grid.step_ft must be > 0") }
        labels.forEachIndexed { i, l -> need(l.anchor in ANCHORS, "labels[$i].anchor must be one of $ANCHORS") }
        printers?.let { p ->
            need(p.widthFt > 0 && p.heightFt > 0, "printers needs width_ft and height_ft > 0")
            need(p.statusEntities.isNotEmpty(), "printers.status_entities must not be empty")
            p.statusEntities.forEach { requireEntityId("warehouse_map.printers.status_entities", it) }
        }
        field?.let {
            need(it.game == "rebuilt", "field.game: only 'rebuilt' is drawn")
            need(it.red == "east" || it.red == "west", "field.red must be east or west")
            need(it.redOutpost in NORTH_SOUTH, "field.red_outpost must be north or south")
        }
    }

    private fun validateFeature(i: Int, f: Feature, need: (Boolean, String) -> Unit) {
        val at = "features[$i]"
        need(f.kind in FEATURE_KINDS, "$at.kind must be one of $FEATURE_KINDS")
        need(f.entity == null || f.kind == "box" || f.kind == "fan", "$at.entity needs kind box or fan")
        f.entity?.let { requireEntityId("warehouse_map.$at.entity", it) }
        when (f.kind) {
            "zone" -> need(f.pointsFt.size >= 3 && f.pointsFt.all { it.size == 2 }, "$at (zone) needs points_ft, at least 3 [x, y]")
            "walls" -> need(f.segmentsFt.isNotEmpty() && f.segmentsFt.all { it.size == 4 }, "$at (walls) needs segments_ft, [x1, y1, x2, y2] each")
            else -> {
                need(f.xFt != null && f.yFt != null, "$at needs x_ft and y_ft")
                when (f.kind) {
                    "circle" -> need((f.radiusFt ?: 0.0) > 0, "$at (circle) needs radius_ft")
                    "fan" -> need((f.radiusFt ?: 0.0) > 0 && (f.blades ?: 0) > 0, "$at (fan) needs radius_ft and blades")
                    "desk" -> {
                        need((f.halfFt ?: 0.0) > 0 && (f.radiusFt ?: 0.0) > 0 && f.radiusFt!! < f.halfFt!!, "$at (desk) needs half_ft and a smaller radius_ft")
                        need(f.quarters.isNotEmpty() && f.quarters.all { it in DESK_QUARTERS }, "$at (desk).quarters must be some of $DESK_QUARTERS")
                    }
                    else -> need((f.widthFt ?: 0.0) > 0 && (f.heightFt ?: 0.0) > 0, "$at needs width_ft and height_ft")
                }
            }
        }
    }

    companion object {
        val ROTATIONS = listOf(0, 90, 180, 270)
        val MASTER_MODES = listOf("off", "heat", "fan_only")
        const val MASTER_QUICK_MAX = 3
        private val WALLS = listOf("north", "east", "south", "west")
        private val NORTH_SOUTH = listOf("north", "south")
        private val ANCHORS = listOf("start", "middle", "end")
        private val FEATURE_KINDS = listOf("box", "storage", "circle", "zone", "walls", "desk", "fan")
        val DESK_QUARTERS = listOf("ne", "nw", "sw", "se")

        fun wall(name: String): Wall = Wall.valueOf(name.replaceFirstChar { it.uppercase() })
    }
}

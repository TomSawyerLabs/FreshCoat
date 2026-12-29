package com.tomsawyerlabs.freshcoat.map

import com.tomsawyerlabs.freshcoat.config.WarehouseMapConfig
import com.tomsawyerlabs.freshcoat.config.WarehouseMapConfig.Wall
import com.tomsawyerlabs.freshcoat.lights.Level
import com.tomsawyerlabs.freshcoat.map.WarehouseGeometry.Side
import com.tomsawyerlabs.freshcoat.map.WarehouseScene.Action
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WarehouseMapTest {
    private fun lights(col: String, side: String) = (1..4).joinToString(",") { "\"light.${col}_${side}_$it\"" }

    private fun json(rotation: Int = 0, extra: String = "") = """
    {
      "width_ft": 100, "depth_ft": 40, "rotation": $rotation,
      "margin_ft": {"north": 14, "south": 14, "east": 2, "west": 2},
      "bar_inset_ft": 5, "bar_half_ft": 8, "half_off_channel": 2,
      "set_lights_script": "script.set_lights",
      "bays": [{"label": "1", "x_ft": 0, "width_ft": 100}],
      "columns": [{"name": "A", "x_ft": 30, "north": [${lights("a", "n")}], "south": [${lights("a", "s")}], "temperature": "sensor.t_a"}],
      "all_lights": {"wall": "north", "from_ft": 40, "to_ft": 70},
      "climate": [{"entity": "climate.nw", "name": "NW", "wall": "north", "x_ft": 15, "follow": "input_boolean.follow_nw"}],
      "hvac_master": {"entity": "climate.all", "wall": "south", "from_ft": 40, "to_ft": 70,
        "quick": [{"name": "Heat", "hvac_mode": "heat", "temperature": 80}]},
      "features": [{"kind": "box", "label": "Fan", "x_ft": 90, "y_ft": 10, "width_ft": 4, "height_ft": 4, "entity": "switch.fan"}]
      $extra
    }
    """

    private fun parse(text: String): WarehouseMapConfig = Json.decodeFromString(WarehouseMapConfig.serializer(), text)

    private fun scene(rotation: Int) = parse(json(rotation)).let { WarehouseScene(WarehouseGeometry(it, rotation)) }

    @Test
    fun `parses, validates and lists every entity`() {
        val c = parse(json())
        c.validate()
        val ids = c.entityIds()
        assertTrue("light.a_n_1" in ids && "light.a_s_4" in ids)
        assertTrue("sensor.t_a" in ids && "climate.nw" in ids && "input_boolean.follow_nw" in ids)
        assertTrue("climate.all" in ids && "switch.fan" in ids)
        assertEquals(8 + 5, ids.size)
    }

    @Test
    fun `an unknown key is an error`() {
        assertThrows(Exception::class.java) { parse(json(extra = ", \"left\": []")) }
    }

    @Test
    fun `validation names what is wrong`() {
        fun fails(text: String, needle: String) {
            val e = assertThrows(IllegalArgumentException::class.java) { parse(text).validate() }
            assertTrue(e.message!!, e.message!!.contains(needle))
        }
        fails(json(45), "rotation")
        fails(json().replace("\"half_off_channel\": 2", "\"half_off_channel\": 1"), "half_off_channel")
        fails(json().replace("\"script.set_lights\"", "\"light.x\""), "set_lights_script")
        fails(json().replace("\"wall\": \"north\", \"from_ft\": 40", "\"wall\": \"east\", \"from_ft\": 40"), "all_lights.wall")
        fails(json().replace("\"hvac_mode\": \"heat\"", "\"hvac_mode\": \"cool\""), "hvac_mode")
        fails(json().replace("\"height_ft\": 4, \"entity\"", "\"height_ft\": 0, \"entity\""), "features[0]")
    }

    @Test
    fun `each wall lands on the screen side it says, at every rotation`() {
        for (rotation in WarehouseMapConfig.ROTATIONS) {
            val geo = WarehouseGeometry(parse(json(rotation)), rotation)
            val s = WarehouseGeometry.S
            for (wall in Wall.entries) {
                val along = if (wall == Wall.North || wall == Wall.South) geo.w / 3 else geo.d / 3
                val (x, y) = geo.onWall(wall, along)
                val pt = geo.p(x, y)
                val edge = when (geo.sideOf(wall)) {
                    Side.Top -> pt.y to geo.pad.getValue(Side.Top) * s
                    Side.Bottom -> pt.y to geo.viewHeight - geo.pad.getValue(Side.Bottom) * s
                    Side.Left -> pt.x to geo.pad.getValue(Side.Left) * s
                    Side.Right -> pt.x to geo.viewWidth - geo.pad.getValue(Side.Right) * s
                }
                assertEquals("$wall at $rotation", edge.second, edge.first, 1e-9)
            }
        }
    }

    @Test
    fun `quarter turns put north at the left and the right`() {
        assertEquals(Side.Top, WarehouseGeometry(parse(json()), 0).sideOf(Wall.North))
        assertEquals(Side.Left, WarehouseGeometry(parse(json(90)), 90).sideOf(Wall.North))
        assertEquals(Side.Bottom, WarehouseGeometry(parse(json(180)), 180).sideOf(Wall.North))
        assertEquals(Side.Right, WarehouseGeometry(parse(json(270)), 270).sideOf(Wall.North))
    }

    @Test
    fun `a wall beside the screen edge with chips is widened to fit them`() {
        val geo = WarehouseGeometry(parse(json(90)), 90)
        assertEquals(WarehouseGeometry.CHIP_MARGIN_FT, geo.pad.getValue(Side.Left), 1e-9)
        assertEquals(WarehouseGeometry.CHIP_MARGIN_FT, geo.pad.getValue(Side.Right), 1e-9)
        assertEquals((40 + 2 * WarehouseGeometry.CHIP_MARGIN_FT) * WarehouseGeometry.S, geo.viewWidth, 1e-9)
        // Not beside: the configured margin.
        assertEquals(14.0, WarehouseGeometry(parse(json()), 0).pad.getValue(Side.Top), 1e-9)
    }

    @Test
    fun `taps reach the control drawn there, at every rotation`() {
        for (rotation in WarehouseMapConfig.ROTATIONS) {
            val scene = scene(rotation)
            val cl = scene.climates.single()
            fun centre(b: WarehouseGeometry.Box) = scene.hitAt((b.left + b.right) / 2, (b.top + b.bottom) / 2)
            assertEquals("plus at $rotation", Action.Step("climate.nw", "NW", 1, false), centre(cl.plus))
            assertEquals("minus at $rotation", Action.Step("climate.nw", "NW", -1, false), centre(cl.minus))
            assertEquals(Action.Follow("input_boolean.follow_nw", "NW"), centre(cl.follow!!))
            assertEquals(Action.Open("climate.nw", "NW", false), scene.hitAt(cl.chip.cx - cl.chip.halfW * WarehouseGeometry.S * 0.9, cl.chip.cy - cl.chip.halfH * WarehouseGeometry.S * 0.9))
            val all = scene.allLights!!
            for ((level, box) in all.buttons) assertEquals(Action.SetAll(level), centre(box))
            val m = scene.master!!
            assertEquals(Action.MasterMode("heat"), centre(m.modes[1].second))
            assertEquals(Action.MasterQuick(m.config.quick.single()), centre(m.quick.single().second))
            val t = scene.ts.first()
            assertEquals(Action.ToggleBar(t.bar), centre(t.toggle))
            assertEquals(Action.CycleStem(t.stem), centre(t.stemBox))
            val fan = scene.hits.first().box
            assertEquals(Action.Toggle("switch.fan", "Fan"), centre(fan))
        }
    }

    @Test
    fun `All lights reads On, Half, Off down a tall chip and Off, Half, On across a wide one`() {
        assertEquals(listOf(Level.On, Level.Half, Level.Off), scene(90).allLights!!.buttons.map { it.first })
        assertEquals(listOf(Level.Off, Level.Half, Level.On), scene(0).allLights!!.buttons.map { it.first })
    }

    @Test
    fun `a climate chip beside the map grows into its free stretch of wall`() {
        // Turned 90, north is the left edge. NW at x 15 gets from the view's
        // end (west margin 2 ft, less 0.6) up to all_lights at 40 (less 1),
        // capped at 36 ft, kept as near x 15 as the cap allows.
        val turned = scene(90)
        val span = turned.climateSpan(turned.config.climate.single())
        assertEquals(-1.4, span.start, 1e-9)
        assertEquals(34.6, span.endInclusive, 1e-9)
        assertTrue(turned.climates.single().tall)
        // Above or below the map it keeps its compact size.
        val flat = scene(0)
        val compact = flat.climateSpan(flat.config.climate.single())
        assertEquals(9.0, compact.start, 1e-9)
        assertEquals(21.0, compact.endInclusive, 1e-9)
        assertTrue(!flat.climates.single().tall)
    }

    @Test
    fun `a tall climate chip's buttons are inside it and tappable`() {
        val sc = scene(90)
        val cl = sc.climates.single()
        val whole = cl.chip.whole
        for (b in listOfNotNull(cl.minus, cl.plus, cl.follow)) {
            assertTrue(b.left >= whole.left && b.right <= whole.right && b.top >= whole.top && b.bottom <= whole.bottom)
        }
        val mid = { b: WarehouseGeometry.Box -> (b.left + b.right) / 2 to (b.top + b.bottom) / 2 }
        val (mx, my) = mid(cl.minus)
        assertEquals(Action.Step("climate.nw", "NW", -1, false), sc.hitAt(mx, my))
        val (px, py) = mid(cl.plus)
        assertEquals(Action.Step("climate.nw", "NW", 1, false), sc.hitAt(px, py))
        assertTrue(cl.minus.bottom < cl.follow!!.top)
    }

    private fun withDoor(rotation: Int, door: String) =
        parse(json(rotation, extra = ", \"swing_doors\": [$door]")).also { it.validate() }.let { WarehouseGeometry(it, rotation) }

    private val eastDoor = """{"entity": "binary_sensor.door", "wall": "east", "hinge_ft": 34, "toward": "south", "width_ft": 3}"""

    @Test
    fun `a label goes outside the nearest wall, beside its point`() {
        val geo = WarehouseGeometry(parse(json(90)), 90)
        // East is up: above the building, level with y 20.
        val label = geo.labelOutside(98.0, 20.0, 4.0)
        assertEquals(geo.p(100 + WarehouseGeometry.OUTSIDE_LABEL_FT, 20.0), label.at)
        assertEquals(0f, label.rotateDeg)
        // Unturned, east is the right edge, so it reads up the wall.
        assertEquals(-90f, WarehouseGeometry(parse(json()), 0).labelOutside(98.0, 20.0, 4.0).rotateDeg)
    }

    @Test
    fun `a label outside a wall keeps clear of a door and the corners`() {
        val out = 100 + WarehouseGeometry.OUTSIDE_LABEL_FT
        val geo = withDoor(90, eastDoor)
        // The door is at y 31 to 34. North of it there isn't room before the corner at 40.
        assertEquals(geo.p(out, 27.0), geo.labelOutside(98.0, 32.0, 4.0).at)
        assertEquals(geo.p(out, 27.0), geo.labelOutside(98.0, 29.0, 4.0).at)
        assertEquals(geo.p(out, 20.0), geo.labelOutside(98.0, 20.0, 4.0).at)
        assertEquals(geo.p(out, 4.0), geo.labelOutside(99.5, 1.0, 4.0).at)
    }

}

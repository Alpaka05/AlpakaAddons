package net.alpaka.addons.features.minimap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MapGeometryTest {
    private val out = FloatArray(4)
    private val world = DoubleArray(2)

    private fun assertNear(expected: Float, actual: Float) = assertEquals(expected, actual, 1e-3f)

    @Test
    fun `north-up keeps north at the top`() {
        MapGeometry.toScreen(0.0, -10.0, MapGeometry.turn(37f, false), 2f, out)
        assertNear(0f, out[0])
        assertNear(-20f, out[1])
        MapGeometry.toScreen(10.0, 0.0, 0f, 2f, out)
        assertNear(20f, out[0])
        assertNear(0f, out[1])
    }

    @Test
    fun `turning with the view puts the way the player looks at the top`() {
        // A yaw of 0 looks south (+z), 90 west (-x), 180 north, -90 east.
        for ((yaw, look) in listOf(0f to (0.0 to 1.0), 90f to (-1.0 to 0.0), 180f to (0.0 to -1.0), -90f to (1.0 to 0.0))) {
            MapGeometry.toScreen(look.first * 10, look.second * 10, MapGeometry.turn(yaw, true), 1f, out)
            assertNear(0f, out[0])
            assertNear(-10f, out[1])
        }
        // Looking south, east is on the left.
        MapGeometry.toScreen(10.0, 0.0, MapGeometry.turn(0f, true), 1f, out)
        assertNear(-10f, out[0])
    }

    @Test
    fun `toWorld undoes toScreen`() {
        for (yaw in listOf(0f, 33f, -120f, 271f)) {
            val turn = MapGeometry.turn(yaw, true)
            MapGeometry.toScreen(12.5, -7.25, turn, 0.75f, out)
            MapGeometry.toWorld(out[0], out[1], turn, 0.75f, world)
            assertEquals(12.5, world[0], 1e-3)
            assertEquals(-7.25, world[1], 1e-3)
        }
    }

    @Test
    fun `a circle leaves the corners out, a square keeps them`() {
        assertFalse(MapGeometry.inside(40f, 40f, 48f, true, 0f))
        assertTrue(MapGeometry.inside(40f, 40f, 48f, false, 0f))
        assertTrue(MapGeometry.inside(0f, 46f, 48f, true, 2f))
        assertFalse(MapGeometry.inside(0f, 47f, 48f, true, 2f))
    }

    @Test
    fun `a point beyond the edge is pulled in along its direction`() {
        MapGeometry.pullInside(100f, 0f, 48f, true, 2f, out)
        assertNear(46f, out[0])
        assertNear(0f, out[1])
        MapGeometry.pullInside(100f, 100f, 48f, false, 2f, out)
        assertNear(46f, out[0])
        assertNear(46f, out[1])
        MapGeometry.pullInside(10f, -5f, 48f, true, 2f, out)
        assertNear(10f, out[0])
        assertNear(-5f, out[1])
    }

    @Test
    fun `lines are cut to the circle`() {
        assertTrue(MapGeometry.clip(-100f, 0f, 100f, 0f, 48f, true, out))
        assertNear(-48f, out[0])
        assertNear(48f, out[2])
        assertTrue(MapGeometry.clip(-10f, 5f, 10f, 5f, 48f, true, out))
        assertNear(-10f, out[0])
        assertNear(10f, out[2])
        assertFalse(MapGeometry.clip(-100f, 60f, 100f, 60f, 48f, true, out))
        assertFalse(MapGeometry.clip(60f, 60f, 90f, 90f, 48f, true, out))
    }

    @Test
    fun `lines are cut to the square`() {
        assertTrue(MapGeometry.clip(0f, 0f, 100f, 100f, 48f, false, out))
        assertNear(0f, out[0])
        assertNear(48f, out[2])
        assertNear(48f, out[3])
        assertTrue(MapGeometry.clip(-100f, 47f, 100f, 47f, 48f, false, out))
        assertNear(-48f, out[0])
        assertNear(48f, out[2])
        assertFalse(MapGeometry.clip(-100f, 60f, 100f, 60f, 48f, false, out))
    }

    @Test
    fun `the zoom key steps through the ranges and starts over`() {
        var level = MapGeometry.DEFAULT_ZOOM
        val seen = ArrayList<Int>()
        repeat(MapGeometry.ZOOM_RADII.size) {
            level = MapGeometry.nextZoom(level)
            seen += MapGeometry.zoomRadius(level)
        }
        assertEquals(listOf(104, 160, 24, 40, 64), seen)
        assertEquals(24, MapGeometry.zoomRadius(-3))
        assertEquals(160, MapGeometry.zoomRadius(99))
    }

    @Test
    fun `a map view finds the block under a point and the point of a block`() {
        val view = MapView()
        view.centerX = 100.5
        view.centerZ = -40.25
        view.turn = MapGeometry.turn(45f, true)
        view.scale = 1.5f
        val point = FloatArray(2)
        view.offset(110.0, 64.0, -30.0, point)
        view.world(point[0], point[1], world)
        assertEquals(110.0, world[0], 1e-3)
        assertEquals(-30.0, world[1], 1e-3)
    }

    // ------------------------------------------------------------------- the location line

    @Test
    fun `the zone comes from the sidebar's location line`() {
        // Hypixel's sidebar, as getSidebarLines hands it over: color codes stripped.
        val hub = listOf("12/16/26 m42CH", " ", "Late Winter 14th", " 7:40pm ☽", " ⏣ Village", " ", "Purse: 1,523,004",
            "Bits: 2,415", " ", "www.hypixel.net")
        assertEquals("Village", MapLocation.zone(hub))
        assertEquals("Wizard Tower", MapLocation.zone(listOf(" ф Wizard Tower")))
        assertEquals("Kuudra's Hollow (T5)", MapLocation.zone(listOf(" ⏣ Kuudra's Hollow (T5)")))
        assertNull(MapLocation.zone(listOf("Purse: 10", "www.hypixel.net")))
        assertNull(MapLocation.zone(listOf(" ⏣ ")))
    }

    @Test
    fun `the line names the island and the zone once each`() {
        assertEquals("Hub · Village", MapLocation.label("Hub", "Village"))
        assertEquals("Crimson Isle", MapLocation.label("Crimson Isle", "Crimson Isle"))
        assertEquals("Village", MapLocation.label(null, "Village"))
        assertEquals("Dwarven Mines", MapLocation.label("Dwarven Mines", null))
        assertNull(MapLocation.label("", " "))
    }
}

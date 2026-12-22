package net.alpaka.addons.features.waypoints

import net.alpaka.addons.config.AlpakaConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class RoutesTest {
    @TempDir
    lateinit var dir: File

    private lateinit var route: WaypointGroup

    @BeforeEach
    fun setUp() {
        WaypointStore.useFile(File(dir, "alpaka-waypoints.json"))
        Routes.reset()
        route = WaypointGroup("Ruby", "Crystal Hollows", true)
        for (i in 0 until 5) route.waypoints.add(Waypoint(i * 10, 64, 0))
        WaypointStore.groups.add(route)
        val cfg = AlpakaConfig.instance
        cfg.waypointsRouteShowAll = false
        cfg.waypointsRouteNextCount = 2f
        cfg.waypointsBeam = true
    }

    @Test
    fun `a route starts at its first stop and moves on when the player stands on it`() {
        assertEquals(0, Routes.target(route))
        // Ten blocks short of the first stop: not there yet.
        assertFalse(Routes.advance(route, -10.0, 65.0, 0.5, 3.0))
        assertEquals(0, Routes.target(route))
        // Standing on the block: feet at its top.
        assertTrue(Routes.advance(route, 0.5, 65.0, 0.5, 3.0))
        assertEquals(1, Routes.target(route))
    }

    @Test
    fun `a route picks up at the stop nearest to the player`() {
        // Joining a lobby next to stop 4: that is the next stop, not stop 1.
        assertFalse(Routes.advance(route, 33.0, 65.0, 8.0, 3.0))
        assertEquals(3, Routes.target(route))
        // Walking on, the nearest stop is followed until one is reached.
        assertFalse(Routes.advance(route, 18.0, 65.0, 8.0, 3.0))
        assertEquals(2, Routes.target(route))
        assertTrue(Routes.advance(route, 20.5, 65.0, 0.5, 3.0))
        assertEquals(3, Routes.target(route))
        // From then on the route is walked in order: near stop 1 again, stop 4 stays next.
        assertFalse(Routes.advance(route, 2.0, 65.0, 8.0, 3.0))
        assertEquals(3, Routes.target(route))
        // A new island starts the search again.
        Routes.reset()
        Routes.advance(route, 2.0, 65.0, 8.0, 3.0)
        assertEquals(0, Routes.target(route))
    }

    @Test
    fun `a stop walked past does not hold the route up`() {
        Routes.setTarget(route, 1)
        // Stop 2 (x 10) left out; the player arrives at stop 3 (x 20).
        assertTrue(Routes.advance(route, 20.5, 65.0, 0.5, 3.0))
        assertEquals(3, Routes.target(route))
    }

    @Test
    fun `a close stop ahead does not skip the one between`() {
        val tight = WaypointGroup("Tight", "Crystal Hollows", true)
        // Stops 1 and 3 lie two blocks apart, stop 2 off to the side.
        tight.waypoints += listOf(Waypoint(0, 64, 0), Waypoint(0, 64, 20), Waypoint(2, 64, 0), Waypoint(40, 64, 0))
        Routes.setTarget(tight, 0)
        assertTrue(Routes.advance(tight, 0.5, 65.0, 0.5, 3.0))
        assertEquals(1, Routes.target(tight))
        // Still on stop 1, stop 3 is within reach but no nearer than stop 1: stop 2 stays next.
        assertFalse(Routes.advance(tight, 0.5, 65.0, 0.5, 3.0))
        assertFalse(Routes.advance(tight, 1.4, 65.0, 0.5, 3.0))
        assertEquals(1, Routes.target(tight))
    }

    @Test
    fun `the route is a loop`() {
        Routes.setTarget(route, 4)
        assertTrue(Routes.advance(route, 40.5, 65.0, 0.5, 3.0))
        assertEquals(0, Routes.target(route))
        Routes.step(route, -1)
        assertEquals(4, Routes.target(route))
        Routes.step(route, 7)
        assertEquals(1, Routes.target(route))
    }

    @Test
    fun `the reach is a sphere around the top of the block`() {
        val stop = Waypoint(0, 64, 0)
        assertTrue(Routes.reached(stop, 3.4, 65.0, 0.5, 3.0))
        assertFalse(Routes.reached(stop, 3.6, 65.0, 0.5, 3.0))
        assertFalse(Routes.reached(stop, 0.5, 69.0, 0.5, 3.0))
    }

    @Test
    fun `a target beyond a shortened route falls back into it`() {
        Routes.setTarget(route, 4)
        route.waypoints.removeAt(4)
        route.waypoints.removeAt(3)
        assertEquals(2, Routes.target(route))
        route.waypoints.clear()
        assertEquals(-1, Routes.target(route))
        assertFalse(Routes.advance(route, 0.0, 0.0, 0.0, 3.0))
    }

    @Test
    fun `the nearest stop is found`() {
        assertEquals(3, Routes.nearest(route, 31.0, 65.0, 2.0))
        assertEquals(-1, Routes.nearest(WaypointGroup(), 0.0, 0.0, 0.0))
    }

    @Test
    fun `a route shows the stop before, the next one and the stops ahead`() {
        Routes.setTarget(route, 2)
        WaypointRenderer.rebuild("Crystal Hollows", 0.0, 65.0, 0.0)
        val cfg = AlpakaConfig.instance
        val shown = WaypointRenderer.shown()
        assertEquals(listOf("3", "4", "5", "2"), shown.map { it.name })
        assertEquals(cfg.waypointsRouteCurrentColor, shown[0].color)
        assertTrue(shown[0].beam)
        assertEquals(cfg.waypointsRouteNextColor, shown[1].color)
        assertFalse(shown[1].beam)
        assertEquals(cfg.waypointsRoutePreviousColor, shown[3].color)
        // Lines from the next stop through the ones ahead.
        assertEquals(2, WaypointRenderer.shownSegments().size)
    }

    @Test
    fun `a short route shows no stop twice`() {
        route.waypoints.subList(2, 5).clear()
        AlpakaConfig.instance.waypointsRouteNextCount = 5f
        WaypointRenderer.rebuild("Crystal Hollows", 0.0, 65.0, 0.0)
        assertEquals(listOf("1", "2"), WaypointRenderer.shown().map { it.name })
    }

    @Test
    fun `the whole route is shown while building it`() {
        AlpakaConfig.instance.waypointsRouteShowAll = true
        WaypointRenderer.rebuild("Crystal Hollows", 0.0, 65.0, 0.0)
        assertEquals(5, WaypointRenderer.shown().size)
        assertEquals(4, WaypointRenderer.shownSegments().size)
    }

    @Test
    fun `a group is shown on its own island only, unless it is for every island`() {
        val places = WaypointGroup("Places", "Hub")
        places.waypoints.add(Waypoint(1, 2, 3, "Bank"))
        val anywhere = WaypointGroup("Notes", Islands.EVERYWHERE)
        anywhere.waypoints.add(Waypoint(4, 5, 6, "Note"))
        WaypointStore.groups += listOf(places, anywhere)

        WaypointRenderer.rebuild("Hub", 0.0, 65.0, 0.0)
        assertEquals(listOf("Bank", "Note"), WaypointRenderer.shown().map { it.name })
        WaypointRenderer.rebuild("The End", 0.0, 65.0, 0.0)
        assertEquals(listOf("Note"), WaypointRenderer.shown().map { it.name })

        places.enabled = false
        WaypointRenderer.rebuild("Hub", 0.0, 65.0, 0.0)
        assertEquals(listOf("Note"), WaypointRenderer.shown().map { it.name })
    }

    @Test
    fun `of a huge group only the nearest waypoints are drawn`() {
        val many = WaypointGroup("Many", "Hub")
        for (i in 0 until 1000) many.waypoints.add(Waypoint(i, 64, 0, "p$i"))
        WaypointStore.groups.add(many)
        WaypointRenderer.rebuild("Hub", 500.0, 65.0, 0.0)
        val shown = WaypointRenderer.shown()
        assertEquals(WaypointRenderer.MAX_PER_GROUP, shown.size)
        assertTrue(shown.all { it.x in 370..630 })

        // A step or two does not sort them again; a longer walk does.
        WaypointRenderer.rebuild("Hub", 502.0, 65.0, 0.0)
        assertEquals(shown.map { it.x }, WaypointRenderer.shown().map { it.x })
        WaypointRenderer.rebuild("Hub", 800.0, 65.0, 0.0)
        assertTrue(WaypointRenderer.shown().all { it.x in 670..999 })
    }

    @Test
    fun `far labels show the distance in steps of five metres`() {
        assertEquals(0, WaypointRenderer.shownMetres(0.4))
        assertEquals(7, WaypointRenderer.shownMetres(7.9))
        assertEquals(19, WaypointRenderer.shownMetres(19.99))
        assertEquals(20, WaypointRenderer.shownMetres(20.0))
        assertEquals(20, WaypointRenderer.shownMetres(24.9))
        assertEquals(135, WaypointRenderer.shownMetres(137.2))
    }

    @Test
    fun `groups and the target survive a save and a load`() {
        route.waypoints[0].name = "Start"
        WaypointStore.target = route
        WaypointStore.changed()
        val file = File(dir, "alpaka-waypoints.json")
        WaypointStore.useFile(file)
        assertTrue(WaypointStore.groups.isEmpty())
        WaypointStore.load()
        val loaded = WaypointStore.groups.single()
        assertEquals("Ruby", loaded.name)
        assertEquals("Crystal Hollows", loaded.island)
        assertTrue(loaded.route)
        assertEquals("Start", loaded.waypoints[0].name)
        assertEquals(5, loaded.waypoints.size)
        assertSame(loaded, WaypointStore.target)
    }

    @Test
    fun `a file with holes in it still loads`() {
        val file = File(dir, "alpaka-waypoints.json")
        file.writeText("""{"groups":[{"name":"Bare"},null,{"island":"Hub","waypoints":[{"x":1,"y":2,"z":3},null]}],"target":7}""")
        WaypointStore.useFile(file)
        WaypointStore.load()
        assertEquals(2, WaypointStore.groups.size)
        assertEquals(Islands.EVERYWHERE, WaypointStore.groups[0].island)
        assertTrue(WaypointStore.groups[0].waypoints.isEmpty())
        assertEquals("", WaypointStore.groups[1].name)
        assertEquals("", WaypointStore.groups[1].waypoints.single().name)
        assertNull(WaypointStore.target)
    }

    @Test
    fun `an unreadable file is kept aside, not overwritten`() {
        val file = File(dir, "alpaka-waypoints.json")
        file.writeText("{ this is not json")
        WaypointStore.useFile(file)
        WaypointStore.load()
        assertTrue(WaypointStore.groups.isEmpty())
        assertFalse(file.exists())
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("alpaka-waypoints.json.corrupt-") })
    }

    @Test
    fun `a file that cannot be read is left alone and never saved over`() {
        // A directory where the file should be reads like a file locked by another program: it is
        // there, but reading it fails.
        val file = File(dir, "alpaka-waypoints.json")
        assertTrue(file.mkdir())
        WaypointStore.useFile(file)
        WaypointStore.load()
        WaypointStore.groups.add(WaypointGroup("New"))
        WaypointStore.changed()
        assertTrue(file.isDirectory)
        assertFalse(dir.listFiles()!!.any { it.name.contains(".corrupt-") || it.name.endsWith(".tmp") })
    }

    @Test
    fun `new waypoints go to the target group, else to the island's own`() {
        // The target is a Crystal Hollows route: it takes waypoints there, not in the Hub.
        WaypointStore.target = route
        assertSame(route, WaypointStore.groupForNew("Crystal Hollows"))
        val hub = WaypointStore.groupForNew("Hub")
        assertEquals("Hub", hub.name)
        assertEquals("Hub", hub.island)
        assertFalse(hub.route)
        assertSame(hub, WaypointStore.groupForNew("Hub"))
        WaypointStore.target = null
        assertEquals("Crystal Hollows", WaypointStore.groupForNew("Crystal Hollows").name)
    }

    @Test
    fun `a new group gets a name no other has`() {
        assertEquals("Route", WaypointStore.freeName("Route"))
        assertEquals("ruby 2", WaypointStore.freeName("ruby"))
        WaypointStore.groups.add(WaypointGroup("Ruby 2"))
        assertEquals("Ruby 3", WaypointStore.freeName("Ruby"))
    }

    @Test
    fun `a moved stop takes its new place and the next stop stays the same waypoint`() {
        val stops = route.waypoints.toList()
        Routes.setTarget(route, 1)
        // Stop 1 dragged behind stop 4: the next stop, the old stop 2, is now the first.
        assertTrue(Routes.move(route, 0, 3))
        assertEquals(listOf(stops[1], stops[2], stops[3], stops[0], stops[4]), route.waypoints)
        assertSame(stops[1], route.waypoints[Routes.target(route)])
        // The next stop itself moved to the end: it stays the next one.
        assertTrue(Routes.move(route, 0, 4))
        assertSame(stops[1], route.waypoints[Routes.target(route)])
        assertEquals(4, Routes.target(route))
        // To its own place, or from nowhere: nothing moves.
        assertFalse(Routes.move(route, 2, 2))
        assertFalse(Routes.move(route, 7, 0))
        // A place past the end is the last one.
        assertTrue(Routes.move(route, 0, 99))
        assertSame(stops[2], route.waypoints.last())
    }

    @Test
    fun `moving a stop of a route not yet settled leaves it following the nearest stop`() {
        val stops = route.waypoints.toList()
        assertTrue(Routes.move(route, 4, 0))
        assertSame(stops[4], route.waypoints[0])
        // Next to the old stop 4, which is now stop 5: that is the next stop.
        Routes.advance(route, 33.0, 65.0, 8.0, 3.0)
        assertSame(stops[3], route.waypoints[Routes.target(route)])
    }
}

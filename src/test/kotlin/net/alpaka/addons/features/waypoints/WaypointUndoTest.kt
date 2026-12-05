package net.alpaka.addons.features.waypoints

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class WaypointUndoTest {
    @TempDir
    lateinit var dir: File

    @BeforeEach
    fun setUp() {
        WaypointStore.useFile(File(dir, "alpaka-waypoints.json"))
        WaypointUndo.clear()
    }

    private fun add(group: WaypointGroup, x: Int, madeGroup: Boolean = false): String {
        val waypoint = Waypoint(x, 64, 0)
        group.waypoints.add(waypoint)
        return WaypointUndo.remember(group, waypoint, madeGroup)
    }

    @Test
    fun `undo takes back exactly the waypoint that was added`() {
        val hub = WaypointGroup("Hub", "Hub").also { WaypointStore.groups.add(it) }
        hub.waypoints.add(Waypoint(1, 64, 0, "Bank"))
        val first = add(hub, 5)
        // A second one on the same block: the first button still means the first.
        val second = add(hub, 5)
        assertNotEquals(first, second)
        val kept = hub.waypoints[2]

        assertEquals(WaypointUndo.Result.REMOVED, WaypointUndo.undo(first))
        assertEquals(2, hub.waypoints.size)
        assertEquals("Bank", hub.waypoints[0].name)
        assertTrue(hub.waypoints[1] === kept)
    }

    @Test
    fun `a button works once`() {
        val hub = WaypointGroup("Hub", "Hub").also { WaypointStore.groups.add(it) }
        val token = add(hub, 5)
        assertEquals(WaypointUndo.Result.REMOVED, WaypointUndo.undo(token))
        assertEquals(WaypointUndo.Result.ALREADY_GONE, WaypointUndo.undo(token))
        assertTrue(hub.waypoints.isEmpty())
        assertEquals(WaypointUndo.Result.UNKNOWN, WaypointUndo.undo("made-up"))
    }

    @Test
    fun `a waypoint removed by hand in the meantime is already gone`() {
        val hub = WaypointGroup("Hub", "Hub").also { WaypointStore.groups.add(it) }
        val token = add(hub, 5)
        hub.waypoints.clear()
        assertEquals(WaypointUndo.Result.ALREADY_GONE, WaypointUndo.undo(token))

        val other = WaypointGroup("Other", "Hub").also { WaypointStore.groups.add(it) }
        val inDeleted = add(other, 7)
        WaypointStore.groups.remove(other)
        assertEquals(WaypointUndo.Result.ALREADY_GONE, WaypointUndo.undo(inDeleted))
    }

    @Test
    fun `the group made for a mistaken waypoint goes with it, any other group stays`() {
        val made = WaypointGroup("Hub", "Hub").also { WaypointStore.groups.add(it) }
        assertEquals(WaypointUndo.Result.REMOVED, WaypointUndo.undo(add(made, 5, madeGroup = true)))
        assertTrue(WaypointStore.groups.isEmpty())

        // Made for the first waypoint, but a second one was added since.
        val grown = WaypointGroup("Hub", "Hub").also { WaypointStore.groups.add(it) }
        val token = add(grown, 5, madeGroup = true)
        add(grown, 6)
        assertEquals(WaypointUndo.Result.REMOVED, WaypointUndo.undo(token))
        assertEquals(listOf(grown), WaypointStore.groups)

        // A route the player made stays, empty or not.
        val route = WaypointGroup("Ruby", "Hub", true).also { WaypointStore.groups.add(it) }
        assertEquals(WaypointUndo.Result.REMOVED, WaypointUndo.undo(add(route, 9)))
        assertTrue(route in WaypointStore.groups)
    }

    @Test
    fun `undo is saved`() {
        val hub = WaypointGroup("Hub", "Hub").also { WaypointStore.groups.add(it) }
        hub.waypoints.add(Waypoint(1, 64, 0, "Bank"))
        val token = add(hub, 5)
        WaypointStore.changed()
        WaypointUndo.undo(token)
        WaypointStore.useFile(File(dir, "alpaka-waypoints.json"))
        WaypointStore.load()
        assertEquals(listOf("Bank"), WaypointStore.groups.single().waypoints.map { it.name })
    }

    @Test
    fun `only the last additions can be taken back`() {
        val hub = WaypointGroup("Hub", "Hub").also { WaypointStore.groups.add(it) }
        val oldest = add(hub, 0)
        val tokens = (1..40).map { add(hub, it) }
        assertEquals(WaypointUndo.Result.UNKNOWN, WaypointUndo.undo(oldest))
        assertEquals(WaypointUndo.Result.REMOVED, WaypointUndo.undo(tokens.last()))
    }
}
